package com.roywatson.kmm_room_sqlcipher

import com.roywatson.kmm_room_sqlcipher.data.createSqlCipherDriver
import com.roywatson.kmm_room_sqlcipher.model.PetDraft
import com.roywatson.kmm_room_sqlcipher.model.Species
import com.roywatson.kmm_room_sqlcipher.security.DeviceKeyProtector
import com.roywatson.kmm_room_sqlcipher.security.DeviceKeyTemporarilyUnavailableException
import com.roywatson.kmm_room_sqlcipher.security.DeviceKeyUnavailableException
import com.roywatson.kmm_room_sqlcipher.security.deriveDatabaseKey
import com.roywatson.kmm_room_sqlcipher.security.hexToBytes
import com.roywatson.kmm_room_sqlcipher.security.sqlCipherRawKeyLiteral
import com.roywatson.kmm_room_sqlcipher.security.useThenWipe
import com.roywatson.kmm_room_sqlcipher.vault.Backoff
import com.roywatson.kmm_room_sqlcipher.vault.CreateResult
import com.roywatson.kmm_room_sqlcipher.vault.EraseResult
import com.roywatson.kmm_room_sqlcipher.vault.PetLogVault
import com.roywatson.kmm_room_sqlcipher.vault.SaveResult
import com.roywatson.kmm_room_sqlcipher.vault.UnlockResult
import com.roywatson.kmm_room_sqlcipher.vault.VaultFailure
import com.roywatson.kmm_room_sqlcipher.vault.VaultLockedException
import com.roywatson.kmm_room_sqlcipher.vault.VaultMetadata
import com.roywatson.kmm_room_sqlcipher.vault.VaultState
import com.roywatson.kmm_room_sqlcipher.vault.VaultStorage
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json

/**
 * End-to-end tests against real SQLCipher. Run on a device/emulator (androidDeviceTest) and on the
 * iOS simulator (iosTest); not on the Android host JVM, which has no SQLCipher native library.
 */
abstract class VaultContractTest {
    abstract fun platformContext(): PlatformContext

    internal abstract fun deviceKey(): DeviceKeyProtector

    private val context by lazy { platformContext() }
    private val key by lazy { deviceKey() }
    private var now = 1_000_000_000L
    private var elapsed = 5_000_000L
    private var bootId = "boot-1"

    /** Low iteration count keeps tests fast; production uses DEFAULT_PBKDF2_ITERATIONS. */
    private fun newVault(deviceKey: DeviceKeyProtector = key, workDispatcher: CoroutineDispatcher = Dispatchers.Default) =
        PetLogVault(
            context = context,
            storage = VaultStorage(context),
            deviceKey = deviceKey,
            kdfIterations = 1_000,
            clock = { now },
            monotonic = { MonotonicTime(bootId, elapsed) },
            workDispatcher = workDispatcher,
        )

    /** Real time passing: both clocks move. */
    private fun advanceTime(millis: Long) {
        now += millis
        elapsed += millis
    }

    private suspend fun createLockedVault() {
        val vault = newVault()
        assertIs<CreateResult.Success>(vault.create("correct horse".toCharArray()))
        vault.lock()
    }

    /** A locked vault that has just started its first lockout. */
    private suspend fun createLockedOutVault(): PetLogVault {
        createLockedVault()
        val vault = newVault()
        repeat(Backoff.FREE_ATTEMPTS) { assertIs<UnlockResult.WrongPassphrase>(vault.unlock("wrong passphrase".toCharArray())) }
        return vault
    }

    private fun assertFailedAttempts(expected: Int, vault: PetLogVault) {
        val metadata = assertNotNull(vault.storage.readMetadata())
        assertTrue("\"failedAttempts\":$expected," in metadata, metadata)
    }

    /** Wraps the real device key: runs [onHasKey], [onBind] and [onDelete] before the call they are named after. */
    private class SpyDeviceKey(private val delegate: DeviceKeyProtector) : DeviceKeyProtector by delegate {
        var onHasKey: () -> Unit = {}
        var onCreate: () -> Unit = {}
        var onBind: () -> Unit = {}
        var onDelete: () -> Unit = {}

        override fun createKey() {
            onCreate()
            delegate.createKey()
        }

        override fun hasKey(): Boolean {
            onHasKey()
            return delegate.hasKey()
        }

        override fun bind(input: ByteArray): ByteArray {
            onBind()
            return delegate.bind(input)
        }

        override fun deleteKey() {
            onDelete()
            delegate.deleteKey()
        }
    }

    /** Runs blocks on [Dispatchers.Default] and knows which threads are running one of them right now. */
    private class MarkingDispatcher : CoroutineDispatcher() {
        private val lock = SyncLock()
        private val busyThreads = mutableListOf<Any>()

        /** True only on a thread that is running one of this dispatcher's blocks, not merely while one runs somewhere. */
        val isCurrentThreadAWorker: Boolean
            get() {
                val thread = currentThreadKey()
                return lock.runLocked { busyThreads.any { it == thread } }
            }

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            Dispatchers.Default.dispatch(context, Runnable {
                val thread = currentThreadKey()
                lock.runLocked { busyThreads += thread }
                try {
                    block.run()
                } finally {
                    lock.runLocked { busyThreads.remove(thread) }
                }
            })
        }
    }

    private val biscuit = PetDraft(name = "Biscuit", age = 3, color = "Ginger", species = Species.Cat, note = "Loves boxes")

    @BeforeTest
    fun eraseBefore() = runTest { newVault().erase() }

    @AfterTest
    fun eraseAfter() = runTest { newVault().erase() }

    @Test
    fun createWriteLockUnlockRoundTrip() = runTest {
        val vault = newVault()
        assertIs<VaultState.NoVault>(vault.currentState)

        val created = assertIs<CreateResult.Success>(vault.create("correct horse".toCharArray()))
        assertIs<SaveResult.Saved>(created.pets.add(biscuit))
        vault.lock()
        assertIs<VaultState.Locked>(vault.currentState)

        // A brand-new vault object (like an app restart) sees the locked vault and can open it.
        val reopened = newVault()
        assertIs<VaultState.Locked>(reopened.currentState)
        val unlocked = assertIs<UnlockResult.Success>(reopened.unlock("correct horse".toCharArray()))
        val pets = unlocked.pets.observePets().first()
        assertEquals(listOf("Biscuit"), pets.map { it.name })
        reopened.lock()
    }

    @Test
    fun databaseFileIsEncrypted() = runTest {
        val vault = newVault()
        val created = assertIs<CreateResult.Success>(vault.create("correct horse".toCharArray()))
        created.pets.add(biscuit)
        vault.lock()

        val header = assertNotNull(vault.storage.readDatabaseHeader(16))
        assertEquals(16, header.size)
        assertFalse(header.contentEquals("SQLite format 3\u0000".encodeToByteArray()), "database header is plaintext")
    }

    @Test
    fun metadataRecordsItsFormatAndKdf() = runTest {
        val vault = newVault()
        assertIs<CreateResult.Success>(vault.create("correct horse".toCharArray()))
        vault.lock()

        val metadata = assertNotNull(vault.storage.readMetadata())
        assertTrue("\"formatVersion\":1" in metadata, metadata)
        assertTrue("\"kdf\":" in metadata, metadata)
    }

    @Test
    fun wrongPassphraseIsRejectedThenLocksOut() = runTest {
        val vault = newVault()
        assertIs<CreateResult.Success>(vault.create("correct horse".toCharArray()))
        vault.lock()

        repeat(Backoff.FREE_ATTEMPTS - 1) { earlier ->
            assertEquals(UnlockResult.WrongPassphrase(0, failedAttempts = earlier + 1), vault.unlock("wrong passphrase".toCharArray()))
        }
        assertEquals(
            UnlockResult.WrongPassphrase(Backoff.BASE_LOCKOUT_MILLIS, failedAttempts = Backoff.FREE_ATTEMPTS),
            vault.unlock("wrong passphrase".toCharArray()),
        )
        // Even the right passphrase is refused during the lockout...
        assertIs<UnlockResult.LockedOut>(vault.unlock("correct horse".toCharArray()))
        // ...and accepted once it has passed.
        advanceTime(Backoff.BASE_LOCKOUT_MILLIS)
        assertIs<UnlockResult.Success>(vault.unlock("correct horse".toCharArray()))
        vault.lock()
    }

    @Test
    fun repositoryStopsWorkingWhenLocked() = runTest {
        val vault = newVault()
        val created = assertIs<CreateResult.Success>(vault.create("correct horse".toCharArray()))
        vault.lock()
        assertFailsWith<VaultLockedException> { created.pets.add(biscuit) }
    }

    @Test
    fun passphraseIsWipedAfterUse() = runTest {
        val vault = newVault()
        val passphrase = "correct horse".toCharArray()
        vault.create(passphrase)
        assertTrue(passphrase.all { it == '\u0000' })
        vault.lock()
    }

    @Test
    fun shortPassphraseIsRejected() = runTest {
        val result = newVault().create("short".toCharArray())
        assertEquals(CreateResult.PassphraseTooShort(PetLogVault.MIN_PASSPHRASE_LENGTH), result)
    }

    @Test
    fun eraseRemovesDatabaseAndKey() = runTest {
        val vault = newVault()
        assertIs<CreateResult.Success>(vault.create("correct horse".toCharArray()))
        assertEquals(EraseResult.Success, vault.erase())
        assertIs<VaultState.NoVault>(vault.currentState)
        assertFalse(vault.storage.databaseExists())
        assertFalse(key.hasKey())
        assertIs<VaultState.NoVault>(newVault().currentState)
    }

    @Test
    fun updateAndDelete() = runTest {
        val vault = newVault()
        val pets = assertIs<CreateResult.Success>(vault.create("correct horse".toCharArray())).pets
        val saved = assertIs<SaveResult.Saved>(pets.add(biscuit)).pet
        assertIs<SaveResult.Saved>(pets.update(saved.id, saved.toDraft().copy(age = 4)))
        assertEquals(4, pets.get(saved.id)?.age)
        assertTrue(pets.delete(saved.id))
        assertTrue(pets.observePets().first().isEmpty())
        vault.lock()
    }

    @Test
    fun updatingADeletedPetIsNotFound() = runTest {
        val vault = newVault()
        val pets = assertIs<CreateResult.Success>(vault.create("correct horse".toCharArray())).pets
        val saved = assertIs<SaveResult.Saved>(pets.add(biscuit)).pet
        assertTrue(pets.delete(saved.id))
        assertEquals(SaveResult.NotFound, pets.update(saved.id, saved.toDraft().copy(age = 4)))
        assertTrue(pets.observePets().first().isEmpty(), "update must not bring the pet back")
        vault.lock()
    }

    @Test
    fun metadataFromANewerVersionIsRefusedWithoutCountingAnAttempt() = runTest {
        createLockedVault()
        val storage = newVault().storage
        val original = assertNotNull(storage.readMetadata())
        val newer = original.replace("\"formatVersion\":1,", "\"formatVersion\":2,")
        assertTrue(newer != original, original)
        storage.writeMetadata(newer)

        val vault = newVault()
        assertIs<VaultState.Locked>(vault.currentState, "a vault this version can't read is still a vault")
        assertEquals(UnlockResult.Failed(VaultFailure.MetadataUnsupported), vault.unlock("correct horse".toCharArray()))
        assertEquals(newer, storage.readMetadata(), "nothing was tried, so nothing was counted")
        assertIs<CreateResult.Failed>(vault.create("new passphrase".toCharArray()))
        assertTrue(storage.databaseExists())

        // The same vault in the supported format still opens.
        storage.writeMetadata(original)
        assertIs<UnlockResult.Success>(vault.unlock("correct horse".toCharArray()))
        vault.lock()
    }

    @Test
    fun outOfRangeIterationsAreRefused() = runTest {
        createLockedVault()
        val storage = newVault().storage
        val original = assertNotNull(storage.readMetadata())
        val tampered = original.replace("\"iterations\":1000,", "\"iterations\":${Int.MAX_VALUE},")
        assertTrue(tampered != original, original)
        storage.writeMetadata(tampered)

        assertEquals(UnlockResult.Failed(VaultFailure.MetadataUnsupported), newVault().unlock("correct horse".toCharArray()))
        assertEquals(tampered, storage.readMetadata())
    }

    @Test
    fun lockDuringUnlockKeepsTheVaultLocked() = runTest {
        createLockedVault()
        val spy = SpyDeviceKey(key)
        val vault = newVault(spy)
        assertIs<VaultState.Locked>(vault.currentState)

        // The app goes to the background while the key is still being derived.
        spy.onBind = { vault.lock() }
        assertEquals(UnlockResult.Interrupted, vault.unlock("correct horse".toCharArray()))
        assertIs<VaultState.Locked>(vault.currentState)
        // The right passphrase was never a failed attempt.
        assertTrue("\"failedAttempts\":0" in assertNotNull(vault.storage.readMetadata()))

        spy.onBind = {}
        assertIs<UnlockResult.Success>(vault.unlock("correct horse".toCharArray()))
        vault.lock()
    }

    @Test
    fun lockDuringCreateLeavesALockedVault() = runTest {
        val spy = SpyDeviceKey(key)
        val vault = newVault(spy)
        spy.onBind = { vault.lock() }
        assertEquals(CreateResult.Interrupted, vault.create("correct horse".toCharArray()))
        assertIs<VaultState.Locked>(vault.currentState)

        spy.onBind = {}
        assertIs<UnlockResult.Success>(vault.unlock("correct horse".toCharArray()))
        vault.lock()
    }

    @Test
    fun attemptIsCountedBeforeItIsTried() = runTest {
        createLockedVault()
        val spy = SpyDeviceKey(key)
        val vault = newVault(spy)
        var metadataDuringAttempt: String? = null
        // If the app were killed here, this is what the next launch would find on disk.
        spy.onBind = { metadataDuringAttempt = vault.storage.readMetadata() }

        assertEquals(UnlockResult.WrongPassphrase(0, failedAttempts = 1), vault.unlock("wrong passphrase".toCharArray()))
        assertTrue("\"failedAttempts\":1" in assertNotNull(metadataDuringAttempt))

        assertIs<UnlockResult.Success>(vault.unlock("correct horse".toCharArray()))
        assertTrue("\"failedAttempts\":2" in assertNotNull(metadataDuringAttempt))
        // Cleared once the passphrase turned out to be right.
        assertTrue("\"failedAttempts\":0" in assertNotNull(vault.storage.readMetadata()))
        vault.lock()
    }

    @Test
    fun unreadableMetadataKeepsTheVaultLockedAndCreateRefuses() = runTest {
        createLockedVault()
        // Stands in for metadata that can't be read right now (iOS data protection) or is damaged.
        newVault().storage.writeMetadata("not json")

        val vault = newVault()
        assertIs<VaultState.Locked>(vault.currentState, "an unreadable vault must never look like no vault")
        assertEquals(UnlockResult.Failed(VaultFailure.MetadataUnreadable), vault.unlock("correct horse".toCharArray()))
        // Even if an app calls create() anyway, the existing database is not deleted.
        assertIs<CreateResult.Failed>(vault.create("new passphrase".toCharArray()))
        assertTrue(vault.storage.databaseExists())
    }

    @Test
    fun createNeverDeletesAVaultOnDiskEvenWithStaleState() = runTest {
        val stale = newVault() // Sees NoVault.
        createLockedVault() // Another vault object creates the vault behind its back.

        assertEquals(CreateResult.Failed(VaultFailure.AlreadyExists), stale.create("new passphrase".toCharArray()))
        assertIs<VaultState.Locked>(stale.currentState)
        assertIs<UnlockResult.Success>(stale.unlock("correct horse".toCharArray()))
        stale.lock()
    }

    @Test
    fun eraseReportsAFailureInsteadOfThrowing() = runTest {
        createLockedVault()
        val spy = SpyDeviceKey(key)
        spy.onDelete = { throw IllegalStateException("simulated Keychain/Keystore failure") }

        val vault = newVault(spy)
        assertIs<EraseResult.Failed>(vault.erase())
        // The files were deleted before the key failed, and the state says so.
        assertFalse(vault.storage.databaseExists())
        assertIs<VaultState.NoVault>(vault.currentState)

        spy.onDelete = {}
        assertEquals(EraseResult.Success, vault.erase())
    }

    @Test
    fun repositoryFailsWithVaultLockedAfterLock() = runTest {
        val vault = newVault()
        val pets = assertIs<CreateResult.Success>(vault.create("correct horse".toCharArray())).pets
        val observation = pets.observePets() // Obtained while unlocked, collected after the lock.
        vault.lock()
        assertFailsWith<VaultLockedException> { observation.first() }
        assertFailsWith<VaultLockedException> { pets.get(1) }
        assertFailsWith<VaultLockedException> { pets.delete(1) }
    }

    @Test
    fun movingTheClockForwardDoesNotSkipTheLockout() = runTest {
        val vault = createLockedOutVault()
        now += 60 * 60_000L
        assertEquals(UnlockResult.LockedOut(Backoff.BASE_LOCKOUT_MILLIS), vault.unlock("correct horse".toCharArray()))
        // Nor does restarting the app; the UI gets an end time that fits the changed clock.
        assertEquals(VaultState.Locked(now + Backoff.BASE_LOCKOUT_MILLIS), newVault().currentState)

        elapsed += Backoff.BASE_LOCKOUT_MILLIS
        assertEquals(VaultState.Locked(null), newVault().currentState)
        assertIs<UnlockResult.Success>(vault.unlock("correct horse".toCharArray()))
        vault.lock()
    }

    @Test
    fun movingTheClockBackDoesNotStretchTheLockout() = runTest {
        val vault = createLockedOutVault()
        now -= 24 * 60 * 60_000L
        val result = assertIs<UnlockResult.LockedOut>(vault.unlock("correct horse".toCharArray()))
        assertTrue(result.retryAfterMillis <= Backoff.BASE_LOCKOUT_MILLIS, "$result")

        elapsed += Backoff.BASE_LOCKOUT_MILLIS
        assertIs<UnlockResult.Success>(vault.unlock("correct horse".toCharArray()))
        vault.lock()
    }

    @Test
    fun lockoutFollowsTheWallClockAfterAReboot() = runTest {
        createLockedOutVault()
        now += 10_000
        bootId = "boot-2"
        elapsed = 1_000

        val vault = newVault()
        val remaining = Backoff.BASE_LOCKOUT_MILLIS - 10_000
        assertEquals(VaultState.Locked(now + remaining), vault.currentState)
        assertEquals(UnlockResult.LockedOut(remaining), vault.unlock("correct horse".toCharArray()))

        advanceTime(remaining)
        assertIs<UnlockResult.Success>(vault.unlock("correct horse".toCharArray()))
        vault.lock()
    }

    @Test
    fun lockoutStillEndsAfterARebootWithTheClockMovedBack() = runTest {
        createLockedOutVault()
        now -= 24 * 60 * 60_000L
        bootId = "boot-2"
        elapsed = 1_000

        val vault = newVault()
        assertEquals(UnlockResult.LockedOut(Backoff.BASE_LOCKOUT_MILLIS), vault.unlock("correct horse".toCharArray()))
        // The wall clock is still a day behind, but the rest is now measured on this boot's clock.
        advanceTime(Backoff.BASE_LOCKOUT_MILLIS)
        assertIs<UnlockResult.Success>(vault.unlock("correct horse".toCharArray()))
        vault.lock()
    }

    @Test
    fun temporaryKeyErrorIsRetryableAndCostsNoAttempt() = runTest {
        createLockedVault()
        val spy = SpyDeviceKey(key)
        val vault = newVault(spy)
        val expected = UnlockResult.Failed(VaultFailure.DeviceKeyTemporarilyUnavailable)

        spy.onBind = { throw DeviceKeyTemporarilyUnavailableException("simulated") }
        assertEquals(expected, vault.unlock("correct horse".toCharArray()))
        assertFailedAttempts(0, vault)

        spy.onBind = {}
        spy.onHasKey = { throw DeviceKeyTemporarilyUnavailableException("simulated") }
        assertEquals(expected, vault.unlock("correct horse".toCharArray()))
        assertFailedAttempts(0, vault)

        spy.onHasKey = {}
        assertIs<UnlockResult.Success>(vault.unlock("correct horse".toCharArray()))
        vault.lock()
    }

    @Test
    fun missingDeviceKeyIsReportedAsKeyUnavailable() = runTest {
        createLockedVault()
        val spy = SpyDeviceKey(key)
        val vault = newVault(spy)
        spy.onBind = { throw DeviceKeyUnavailableException("simulated") }
        assertEquals(UnlockResult.KeyUnavailable, vault.unlock("correct horse".toCharArray()))
        assertFailedAttempts(0, vault)

        // The same when the key really is gone.
        spy.onBind = {}
        key.deleteKey()
        assertEquals(UnlockResult.KeyUnavailable, vault.unlock("correct horse".toCharArray()))
    }

    @Test
    fun missingDatabaseIsReportedAndNotRecreated() = runTest {
        createLockedVault()
        val vault = newVault()
        vault.storage.deleteDatabaseFiles()

        assertEquals(UnlockResult.Failed(VaultFailure.DatabaseMissing), vault.unlock("correct horse".toCharArray()))
        assertFalse(vault.storage.databaseExists())
        assertFailedAttempts(0, vault)
    }

    @Test
    fun platformMonotonicClockIsUsable() {
        val first = monotonicNow(context)
        val second = monotonicNow(context)
        assertTrue(first.bootId.isNotEmpty(), "no boot ID on this platform")
        assertEquals(first.bootId, second.bootId)
        assertTrue(first.elapsedMillis > 0)
        assertTrue(second.elapsedMillis >= first.elapsedMillis)
    }

    @Test
    fun unlockingAnOpenVaultIsRefused() = runTest {
        val vault = newVault()
        val pets = assertIs<CreateResult.Success>(vault.create("correct horse".toCharArray())).pets
        val passphrase = "wrong passphrase".toCharArray()
        assertEquals(UnlockResult.Failed(VaultFailure.AlreadyUnlocked), vault.unlock(passphrase))
        assertTrue(passphrase.all { it == '\u0000' })
        // The open session is untouched.
        assertIs<VaultState.Unlocked>(vault.currentState)
        assertIs<SaveResult.Saved>(pets.add(biscuit))
        vault.lock()
        assertEquals(UnlockResult.Failed(VaultFailure.NoVault), newVault().also { it.erase() }.unlock("correct horse".toCharArray()))
    }

    @Test
    fun reopeningRightAfterALockOnAnotherThreadWorks() = runTest {
        val vault = newVault()
        assertIs<CreateResult.Success>(vault.create("correct horse".toCharArray()))
        repeat(10) { round ->
            // lock() publishes Locked before it has closed the database; unlock() must wait for that.
            val locking = launch(Dispatchers.Default) { vault.lock() }
            vault.state.first { it is VaultState.Locked }
            val pets = assertIs<UnlockResult.Success>(vault.unlock("correct horse".toCharArray())).pets
            locking.join()
            assertIs<SaveResult.Saved>(pets.add(biscuit))
            assertEquals(round + 1, pets.observePets().first().size)
        }
        vault.lock()
    }

    @Test
    fun keyStoreIsNeverCalledOnTheCallersThread() = runTest {
        // Apps call create/unlock/erase from the main thread, so the Keystore/Keychain (and the
        // file I/O around it) must only ever be touched from the vault's own dispatcher.
        val worker = MarkingDispatcher()
        val spy = SpyDeviceKey(key)
        val onCaller = mutableListOf<String>()
        spy.onCreate = { if (!worker.isCurrentThreadAWorker) onCaller += "createKey" }
        spy.onHasKey = { if (!worker.isCurrentThreadAWorker) onCaller += "hasKey" }
        spy.onBind = { if (!worker.isCurrentThreadAWorker) onCaller += "bind" }
        spy.onDelete = { if (!worker.isCurrentThreadAWorker) onCaller += "deleteKey" }
        val vault = newVault(spy, worker)

        assertIs<CreateResult.Success>(vault.create("correct horse".toCharArray()))
        vault.lock()
        assertIs<UnlockResult.Success>(vault.unlock("correct horse".toCharArray()))
        vault.lock()
        assertEquals(EraseResult.Success, vault.erase())
        assertEquals(emptyList(), onCaller)
    }

    @Test
    fun damagedLockoutInMetadataNeitherCrashesNorCostsAnAttempt() = runTest {
        createLockedOutVault()
        val storage = newVault().storage
        val original = assertNotNull(storage.readMetadata())
        val damaged = original.replace("\"lockoutDurationMillis\":${Backoff.BASE_LOCKOUT_MILLIS}", "\"lockoutDurationMillis\":-1")
        assertTrue(damaged != original, original)
        storage.writeMetadata(damaged)

        // Constructing the vault used to throw here, which crashed the app at every launch.
        val vault = newVault()
        assertEquals(VaultState.Locked(null), vault.currentState)
        assertEquals(UnlockResult.Failed(VaultFailure.MetadataUnsupported), vault.unlock("correct horse".toCharArray()))
        assertEquals(damaged, storage.readMetadata(), "nothing was tried, so nothing was counted")
        // The way out still works.
        assertEquals(EraseResult.Success, vault.erase())
        assertEquals(VaultState.NoVault, vault.currentState)
    }

    @Test
    fun eraseOfAnOpenVaultReportsLockedBeforeDeleting() = runTest {
        val spy = SpyDeviceKey(key)
        val vault = newVault(spy)
        assertIs<CreateResult.Success>(vault.create("correct horse".toCharArray()))
        var stateWhileDeleting: VaultState? = null
        spy.onDelete = { stateWhileDeleting = vault.currentState }

        assertEquals(EraseResult.Success, vault.erase())
        assertEquals(VaultState.Locked(null), stateWhileDeleting, "nothing may show the open vault while it is deleted")
        assertEquals(VaultState.NoVault, vault.currentState)
    }

    @Test
    fun aRunningObservationFailsWithVaultLockedWhenTheVaultLocks() = runTest {
        val vault = newVault()
        val pets = assertIs<CreateResult.Success>(vault.create("correct horse".toCharArray())).pets
        // Both apps collect while unlocked and are still collecting when lock() closes Room.
        val firstList = CompletableDeferred<Unit>()
        val failure = async(Dispatchers.Default) {
            runCatching { pets.observePets().collect { firstList.complete(Unit) } }.exceptionOrNull()
        }
        firstList.await()
        vault.lock()
        // Real time, not runTest's virtual time: Room works on its own threads.
        val error = withContext(Dispatchers.Default) { withTimeout(10_000) { failure.await() } }
        assertIs<VaultLockedException>(error)
    }

    @Test
    fun aDatabaseRoomCanNotOpenFailsTheUnlock() = runTest {
        createLockedVault()
        val vault = newVault()
        val metadata = Json { ignoreUnknownKeys = true }
            .decodeFromString(VaultMetadata.serializer(), assertNotNull(vault.storage.readMetadata()))
        val keyLiteral = deriveDatabaseKey("correct horse".toCharArray(), metadata.saltHex.hexToBytes(), metadata.iterations, key)
            .useThenWipe(::sqlCipherRawKeyLiteral)
        createSqlCipherDriver(keyLiteral).open(vault.storage.databasePath).use { connection ->
            // As if a newer app version had upgraded the schema: Room has no migration back to 1.
            connection.prepare("PRAGMA user_version = 2").use { it.step() }
        }

        assertEquals(UnlockResult.Failed(VaultFailure.StorageError), vault.unlock("correct horse".toCharArray()))
        assertIs<VaultState.Locked>(vault.currentState)
        // The passphrase was right, so it never counts as a failed attempt.
        assertFailedAttempts(0, vault)
    }
}
