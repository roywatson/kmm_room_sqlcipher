package com.roywatson.kmm_room_sqlcipher.vault

import androidx.sqlite.SQLiteDriver
import com.roywatson.kmm_room_sqlcipher.MonotonicTime
import com.roywatson.kmm_room_sqlcipher.PlatformContext
import com.roywatson.kmm_room_sqlcipher.SyncLock
import com.roywatson.kmm_room_sqlcipher.currentTimeMillis
import com.roywatson.kmm_room_sqlcipher.data.FailClosedSqlCipherDriver
import com.roywatson.kmm_room_sqlcipher.data.createSqlCipherDriver
import com.roywatson.kmm_room_sqlcipher.data.isWrongKeyError
import com.roywatson.kmm_room_sqlcipher.data.openPetDatabase
import com.roywatson.kmm_room_sqlcipher.data.verifyKey
import com.roywatson.kmm_room_sqlcipher.monotonicNow
import com.roywatson.kmm_room_sqlcipher.runLocked
import com.roywatson.kmm_room_sqlcipher.security.DEFAULT_PBKDF2_ITERATIONS
import com.roywatson.kmm_room_sqlcipher.security.DeviceKeyProtector
import com.roywatson.kmm_room_sqlcipher.security.DeviceKeyUnavailableException
import com.roywatson.kmm_room_sqlcipher.security.PlatformCrypto
import com.roywatson.kmm_room_sqlcipher.security.SALT_BYTES
import com.roywatson.kmm_room_sqlcipher.security.deriveDatabaseKey
import com.roywatson.kmm_room_sqlcipher.security.hexToBytes
import com.roywatson.kmm_room_sqlcipher.security.platformDeviceKeyProtector
import com.roywatson.kmm_room_sqlcipher.security.sqlCipherRawKeyLiteral
import com.roywatson.kmm_room_sqlcipher.security.toHex
import com.roywatson.kmm_room_sqlcipher.security.useThenWipe
import com.roywatson.kmm_room_sqlcipher.security.wipe
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * The entry point of the library: owns the encrypted pet database and its key.
 *
 * ```
 * NoVault --create()--> Unlocked --lock()--> Locked --unlock()--> Unlocked
 *    ^                                          |
 *    +------------------- erase() --------------+
 * ```
 *
 * Passphrases are passed as [CharArray] and **wiped by the vault** before the call returns, so
 * callers never need to remember to clear them. The database key exists in memory only while the
 * vault is unlocked and is wiped on [lock].
 *
 * [lock] also cancels a [create] or [unlock] that is still running: the vault does not open once
 * the app has asked it to lock, for example because it went to the background while the key was
 * being derived.
 */
public class PetLogVault internal constructor(
    private val context: PlatformContext,
    internal val storage: VaultStorage,
    private val deviceKey: DeviceKeyProtector,
    private val kdfIterations: Int,
    private val clock: () -> Long,
    private val monotonic: () -> MonotonicTime,
    /** Where all file, key-store and database work runs, so apps can call from the main thread. */
    private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    /**
     * Cheap enough for the main thread at app start: it reads one small metadata file to find the
     * initial [state]. The database, the Keystore/Keychain and key derivation are not touched until
     * [create] or [unlock], which do all of that work off the calling thread.
     */
    public constructor(context: PlatformContext) : this(
        context = context,
        storage = VaultStorage(context),
        deviceKey = platformDeviceKeyProtector(context),
        kdfIterations = DEFAULT_PBKDF2_ITERATIONS,
        clock = ::currentTimeMillis,
        monotonic = { monotonicNow(context) },
    )

    /** Serializes create, unlock and erase, which can take a while (key derivation, file I/O). */
    private val mutex = Mutex()

    /**
     * Guards [session], [lockGeneration] and changes to [_state]. [lock] must not suspend, so it
     * can't wait for [mutex]; this short blocking lock makes it atomic with publishing a session.
     * Never held during I/O, because apps call [lock] on the main thread.
     */
    private val stateLock = SyncLock()

    /**
     * Held while [lock] closes a session it has already taken out of [session]. Opening or erasing
     * waits for it: SQLite deletes the `-wal` file by name when it closes, which must not hit the
     * file of a database created in the meantime. Always taken after [stateLock], never before.
     */
    private val closingLock = SyncLock()
    private val json = Json {
        ignoreUnknownKeys = true
        // Always write formatVersion and kdf, so a future version can tell which format it is reading.
        encodeDefaults = true
    }
    private var session: Session? = null

    /** The metadata as last read or written, so [lock] can publish a state without reading the disk. */
    @Volatile
    private var lastMetadata: VaultMetadata? = null

    /** Incremented by every [lock] call. An open that started before a lock must not publish. */
    private var lockGeneration = 0L

    private val _state = MutableStateFlow(initialState())

    /** Observe this to drive navigation (Android: collectAsStateWithLifecycle). */
    public val state: StateFlow<VaultState> = _state.asStateFlow()

    /** Snapshot of [state], convenient from Swift. */
    public val currentState: VaultState get() = _state.value

    /**
     * Creates a new vault protected by [passphrase] and opens it. Leftovers of a create() that never
     * finished are removed first, but an existing vault is never touched: that takes [erase].
     * [passphrase] is wiped.
     */
    public suspend fun create(passphrase: CharArray): CreateResult {
        val generation = currentLockGeneration()
        return try {
            // Everything, including the first checks of the disk, runs off the caller's (main) thread.
            mutex.withLock { withContext(workDispatcher) { createUnderLock(passphrase, generation) } }
        } finally {
            passphrase.wipe()
        }
    }

    private suspend fun createUnderLock(passphrase: CharArray, generation: Long): CreateResult {
        if (_state.value !is VaultState.NoVault) return CreateResult.Failed(VaultFailure.AlreadyExists)
        // Never delete a vault that is on disk, even if the state says otherwise: create()
        // starts by deleting files, and only erase() may destroy data.
        if (vaultExistsOnDisk()) {
            val existing = initialState()
            stateLock.runLocked { _state.value = existing }
            return CreateResult.Failed(VaultFailure.AlreadyExists)
        }
        if (passphrase.size < MIN_PASSPHRASE_LENGTH) return CreateResult.PassphraseTooShort(MIN_PASSPHRASE_LENGTH)

        var opened: Session? = null
        return try {
            awaitClosingSession()
            storing { storage.deleteAll() }
            deviceKey.createKey()
            val metadata = VaultMetadata(
                saltHex = PlatformCrypto.secureRandomBytes(SALT_BYTES).useThenWipe { it.toHex() },
                iterations = kdfIterations,
            )
            opened = openSession(deriveKeyLiteral(passphrase, metadata))
            // The first query makes Room create the schema, which writes the encrypted file.
            opened.repository.count()
            storing { storage.hardenDatabaseFiles() }
            saveMetadata(metadata)
            if (publish(opened, generation)) {
                CreateResult.Success(opened.repository)
            } else {
                // The vault exists now; it just isn't open.
                stateLock.runLocked { _state.value = VaultState.Locked(null) }
                CreateResult.Interrupted
            }
        } catch (c: CancellationException) {
            rollBackCreate(opened)
            throw c
        } catch (t: Throwable) {
            rollBackCreate(opened)
            CreateResult.Failed(t.toVaultFailure())
        }
    }

    /**
     * Unlocks the vault with [passphrase], which is wiped. An open vault is left alone and gives
     * [VaultFailure.AlreadyUnlocked], so a success always means the passphrase was checked.
     */
    public suspend fun unlock(passphrase: CharArray): UnlockResult {
        val generation = currentLockGeneration()
        return try {
            // Everything, including the Keystore/Keychain lookup, runs off the caller's (main) thread.
            mutex.withLock { withContext(workDispatcher) { unlockUnderLock(passphrase, generation) } }
        } finally {
            passphrase.wipe()
        }
    }

    private suspend fun unlockUnderLock(passphrase: CharArray, generation: Long): UnlockResult {
        val current = _state.value
        if (current is VaultState.Unlocked) return UnlockResult.Failed(VaultFailure.AlreadyUnlocked)
        if (current is VaultState.NoVault) return UnlockResult.Failed(VaultFailure.NoVault)
        // Opening a missing file would create a new, empty database with whatever key was typed.
        if (!storage.databaseExists()) return UnlockResult.Failed(VaultFailure.DatabaseMissing)

        val metadata = when (val read = readMetadataResult()) {
            is MetadataRead.Valid -> read.metadata
            MetadataRead.Unreadable -> return UnlockResult.Failed(VaultFailure.MetadataUnreadable)
            // Checked before anything is tried, so a format this version can't use never costs an attempt.
            MetadataRead.Unsupported -> return UnlockResult.Failed(VaultFailure.MetadataUnsupported)
        }
        val remaining = remainingLockoutMillis(metadata)
        if (remaining > 0) {
            rebaseLockoutAfterReboot(metadata, remaining)
            return UnlockResult.LockedOut(remaining)
        }
        val hasKey = runCatching { deviceKey.hasKey() }.getOrElse { return UnlockResult.Failed(it.toVaultFailure()) }
        if (!hasKey) return UnlockResult.KeyUnavailable

        return attemptUnlock(passphrase, metadata, generation)
    }

    /**
     * The attempt is counted as a failure *before* it is tried and the count is cleared only when
     * the passphrase turns out to be right. Otherwise killing the app between a wrong guess and
     * the write would give an attacker free guesses.
     */
    private suspend fun attemptUnlock(passphrase: CharArray, metadata: VaultMetadata, generation: Long): UnlockResult {
        val failed = metadata.withFailedAttempt(clock(), monotonic())
        try {
            saveMetadata(failed)
        } catch (t: Throwable) {
            // Fail closed: never try a passphrase that couldn't be counted.
            return UnlockResult.Failed(t.toVaultFailure())
        }

        val opened = try {
            awaitClosingSession()
            openSession(deriveKeyLiteral(passphrase, metadata))
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (isWrongKeyError(t)) return wrongPassphrase(failed)
            // Not a guess (device key gone or busy, disk error...): put the counter back as it was.
            val _ = runCatching { saveMetadata(metadata) }
            return if (t is DeviceKeyUnavailableException) UnlockResult.KeyUnavailable else UnlockResult.Failed(t.toVaultFailure())
        }

        // Right passphrase: forget the failures, even if Room can't open or a lock() means we don't open the vault.
        try {
            saveMetadata(metadata.withoutFailedAttempts())
        } catch (t: Throwable) {
            opened.closeQuietly()
            return UnlockResult.Failed(t.toVaultFailure())
        }
        // Room opens its connections and checks the schema on the first query. Run one here, as
        // create() does, so a database Room can't open (say, after an app downgrade) fails the
        // unlock instead of showing up later as a storage error on the list screen.
        try {
            opened.repository.count()
        } catch (t: Throwable) {
            opened.closeQuietly()
            if (t is CancellationException) throw t
            return UnlockResult.Failed(t.toVaultFailure().takeUnless { it == VaultFailure.Unknown } ?: VaultFailure.StorageError)
        }
        return if (publish(opened, generation)) UnlockResult.Success(opened.repository) else UnlockResult.Interrupted
    }

    /**
     * Closes the database and wipes the key from memory. Also stops any [create] or [unlock] that
     * is in progress from opening the vault. Safe to call at any time, from any thread.
     *
     * [state] changes and the repository stops working first; closing the database, which can take
     * a moment, happens after that but before this returns.
     */
    public fun lock() {
        val closing = stateLock.runLocked {
            lockGeneration++
            val current = takeSession() ?: return
            _state.value = lockedState(lastMetadata)
            closingLock.lock()
            current
        }
        try {
            // The state already says Locked and the key is wiped even if closing fails: lock() must
            // not throw, because apps call it from lifecycle callbacks (and Swift can't catch it).
            closing.closeQuietly()
        } finally {
            closingLock.unlock()
        }
    }

    /**
     * Permanently deletes the database, its metadata and the device secret. Never throws: if
     * something can't be deleted the result says so, and [state] shows what is left on disk, so
     * the app can simply offer to try again.
     */
    public suspend fun erase(): EraseResult = mutex.withLock {
        withContext(workDispatcher) {
            // Report Locked first, so nothing keeps showing the open vault while its files are deleted.
            stateLock.runLocked { takeSession()?.also { _state.value = VaultState.Locked(null) } }?.closeQuietly()
            awaitClosingSession()
            lastMetadata = null
            val failure = runCatching { storing { storage.deleteAll() } }.exceptionOrNull()
                ?: runCatching { deviceKey.deleteKey() }.exceptionOrNull()
            val remaining = initialState()
            stateLock.runLocked { _state.value = remaining }
            if (failure == null) EraseResult.Success else EraseResult.Failed(failure.toVaultFailure())
        }
    }

    /** Removes the session and makes its repository refuse new calls. The caller must close it. */
    private fun takeSession(): Session? {
        val current = session
        session = null
        current?.repository?.close()
        return current
    }

    private fun awaitClosingSession() = closingLock.runLocked { }

    private fun currentLockGeneration(): Long = stateLock.runLocked { lockGeneration }

    /**
     * Makes [opened] the vault's session and reports Unlocked, unless [lock] was called after
     * [generation] was read. In that case [opened] is closed (wiping its key) and false is returned.
     */
    private fun publish(opened: Session, generation: Long): Boolean {
        val published = stateLock.runLocked {
            if (lockGeneration != generation) {
                false
            } else {
                session = opened
                _state.value = VaultState.Unlocked(opened.repository)
                true
            }
        }
        if (!published) opened.closeQuietly()
        return published
    }

    /**
     * Locked whenever the vault's files are on disk, even if the metadata can't be read right now
     * (iOS data protection, a damaged file). Reporting NoVault there would invite create(), which
     * deletes the existing vault. unlock() reports the unreadable metadata instead.
     */
    private fun initialState(): VaultState =
        if (vaultExistsOnDisk()) {
            lockedState(readMetadata())
        } else {
            VaultState.NoVault
        }

    /**
     * Metadata is written last by create(), so a database without it is a create() that never
     * finished; there is nothing in it to keep.
     */
    private fun vaultExistsOnDisk(): Boolean = storage.metadataExists() && storage.databaseExists()

    private fun deriveKeyLiteral(passphrase: CharArray, metadata: VaultMetadata): ByteArray =
        deriveDatabaseKey(passphrase, metadata.saltHex.hexToBytes(), metadata.iterations, deviceKey)
            .useThenWipe(::sqlCipherRawKeyLiteral)

    /**
     * Opens Room on SQLCipher with [keyLiteral]. The key is checked on a separate connection first,
     * so a wrong passphrase is reported before Room is built. On failure the key is wiped.
     */
    private fun openSession(keyLiteral: ByteArray): Session {
        try {
            val driver: SQLiteDriver = FailClosedSqlCipherDriver(createSqlCipherDriver(keyLiteral))
            driver.verifyKey(storage.databasePath)
            val database = openPetDatabase(context, storage.databasePath, driver)
            return Session(database::close, keyLiteral, PetRepository(database.petDao()))
        } catch (t: Throwable) {
            keyLiteral.wipe()
            throw t
        }
    }

    private fun remainingLockoutMillis(metadata: VaultMetadata): Long =
        if (metadata.lockedOutUntilEpochMillis == 0L) 0 else remainingLockoutMillis(metadata, clock(), monotonic())

    /** The Locked state for [metadata], with the end of the lockout (if any) as a wall-clock time for the UI. */
    private fun lockedState(metadata: VaultMetadata?): VaultState.Locked {
        val remaining = metadata?.let(::remainingLockoutMillis) ?: 0
        return VaultState.Locked(if (remaining > 0) clock() + remaining else null)
    }

    /**
     * After a reboot the rest of the lockout is measured on this boot's monotonic clock from here on.
     * Otherwise a wall clock that was set back would keep the vault locked until it caught up.
     */
    private fun rebaseLockoutAfterReboot(metadata: VaultMetadata, remainingMillis: Long) {
        val now = monotonic()
        if (metadata.isLockoutMeasuredBy(now)) return
        // Best effort: if this can't be written, the wall clock still decides, as before.
        val _ = runCatching { saveMetadata(metadata.withLockout(remainingMillis, clock(), now)) }
    }

    /** The failure in [failed] is already on disk; just report it. */
    private fun wrongPassphrase(failed: VaultMetadata): UnlockResult {
        val locked = lockedState(failed)
        stateLock.runLocked { _state.value = locked }
        return UnlockResult.WrongPassphrase(remainingLockoutMillis(failed), failed.failedAttempts)
    }

    private fun rollBackCreate(opened: Session?) {
        opened?.closeQuietly()
        // Best effort: the original failure is what gets reported.
        val _ = runCatching { storage.deleteAll() }
        val _ = runCatching { deviceKey.deleteKey() }
    }

    /** Null if the metadata is missing, unreadable, damaged or in a format this version can't use. */
    private fun readMetadata(): VaultMetadata? = (readMetadataResult() as? MetadataRead.Valid)?.metadata

    private fun readMetadataResult(): MetadataRead {
        val metadata = runCatching {
            storage.readMetadata()?.let { text -> json.decodeFromString(VaultMetadata.serializer(), text) }
        }.getOrNull() ?: return MetadataRead.Unreadable
        if (!metadata.isSupported()) return MetadataRead.Unsupported
        lastMetadata = metadata
        return MetadataRead.Valid(metadata)
    }

    private sealed interface MetadataRead {
        data class Valid(val metadata: VaultMetadata) : MetadataRead

        /** Missing, not readable right now (iOS data protection), or not valid JSON. */
        data object Unreadable : MetadataRead

        /** Valid JSON, but a newer format or values out of range: see [isSupported]. */
        data object Unsupported : MetadataRead
    }

    private fun saveMetadata(metadata: VaultMetadata) {
        storing { storage.writeMetadata(json.encodeToString(VaultMetadata.serializer(), metadata)) }
        lastMetadata = metadata
    }

    private inline fun storing(block: () -> Unit) =
        try {
            block()
        } catch (e: Exception) {
            throw VaultStorageException(e)
        }

    public companion object {
        /** Shortest passphrase [create] accepts, in UTF-16 code units. */
        public const val MIN_PASSPHRASE_LENGTH: Int = 8
    }
}

/** Everything that exists only while unlocked. */
internal class Session(
    private val closeDatabase: () -> Unit,
    private val keyLiteral: ByteArray,
    val repository: PetRepository,
) {
    /** Stops the repository and closes the database. The key is wiped even if closing fails. */
    fun close() {
        try {
            repository.close()
            closeDatabase()
        } finally {
            keyLiteral.wipe()
        }
    }

    /** [close] for paths that must not throw. A failed close leaves nothing to undo: the key is gone. */
    fun closeQuietly() {
        val _ = runCatching { close() }
    }
}
