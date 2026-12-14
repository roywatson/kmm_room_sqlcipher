package com.roywatson.kmm_room_sqlcipher.vault

import com.roywatson.kmm_room_sqlcipher.data.PetDao
import com.roywatson.kmm_room_sqlcipher.data.toEntity
import com.roywatson.kmm_room_sqlcipher.data.toPet
import com.roywatson.kmm_room_sqlcipher.model.FieldError
import com.roywatson.kmm_room_sqlcipher.model.Pet
import com.roywatson.kmm_room_sqlcipher.model.PetDraft
import com.roywatson.kmm_room_sqlcipher.model.PetField
import com.roywatson.kmm_room_sqlcipher.model.PetValidator
import com.roywatson.kmm_room_sqlcipher.data.PetEntity
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

/** What [PetRepository.add] or [PetRepository.update] did. */
public sealed class SaveResult {
    /** [pet] as stored, with surrounding whitespace trimmed. */
    public data class Saved(val pet: Pet) : SaveResult()

    /** Nothing was written. [errors] has one entry per invalid field. */
    public data class Invalid(val errors: Map<PetField, FieldError>) : SaveResult()

    /** [PetRepository.update] found no pet with that id (for example, it was deleted). Nothing was written. */
    public data object NotFound : SaveResult()
}

/** The vault locked, before or during the call. Nothing was written. */
public class VaultLockedException : IllegalStateException("The vault is locked")

/** The encrypted database failed while the vault was open (for example, a disk error). */
public class PetStorageException(cause: Throwable) : Exception("The pet log could not be read or written", cause)

/**
 * Pet CRUD over the encrypted database. You only get one from an unlocked vault, and it stops
 * working as soon as the vault locks.
 *
 * Every call fails with exactly one of two exceptions, so callers (and Swift, which is told about
 * both through [Throws]) never see Room's or SQLite's own exception types:
 *
 * - [VaultLockedException] if the vault is locked, including when [PetLogVault.lock] closes the
 *   database while the call is already running.
 * - [PetStorageException] for any other database failure.
 */
public class PetRepository internal constructor(private val dao: PetDao) {
    private val closed = MutableStateFlow(false)

    /**
     * All pets ordered by name. Emits again after every change. The flow fails with
     * [VaultLockedException] or [PetStorageException], like the other calls, including when the
     * vault locks while it is being collected.
     */
    public fun observePets(): Flow<List<Pet>> =
        flow {
            ensureOpen()
            // When Room closes, its own flow may fail, complete or just stop emitting. The closed
            // signal makes every one of those end the same way, with VaultLockedException.
            val lockedSignal = closed.filter { it }.map<Boolean, List<PetEntity>> { throw VaultLockedException() }
            emitAll(merge(dao.observeAll(), lockedSignal))
        }
            .catch { throw translate(it) }
            .map { rows -> rows.map { it.toPet() } }

    /** The pet with this [id], or null. */
    @Throws(VaultLockedException::class, PetStorageException::class, CancellationException::class)
    public suspend fun get(id: Long): Pet? = guarded { dao.getById(id)?.toPet() }

    /** Validates [draft] and saves it as a new pet. */
    @Throws(VaultLockedException::class, PetStorageException::class, CancellationException::class)
    public suspend fun add(draft: PetDraft): SaveResult = guarded {
        val errors = PetValidator.validate(draft)
        if (errors.isNotEmpty()) return@guarded SaveResult.Invalid(errors)
        val normalized = PetValidator.normalize(draft)
        val id = dao.insert(normalized.toEntity())
        SaveResult.Saved(normalized.toEntity(id).toPet())
    }

    /** Validates [draft] and saves it over pet [id]. Gives [SaveResult.NotFound] if there is no such pet. */
    @Throws(VaultLockedException::class, PetStorageException::class, CancellationException::class)
    public suspend fun update(id: Long, draft: PetDraft): SaveResult = guarded {
        val errors = PetValidator.validate(draft)
        if (errors.isNotEmpty()) return@guarded SaveResult.Invalid(errors)
        val entity = PetValidator.normalize(draft).toEntity(id)
        // Room reports how many rows it changed: none means the pet is gone, and nothing was saved.
        if (dao.update(entity) == 0) SaveResult.NotFound else SaveResult.Saved(entity.toPet())
    }

    /** Returns true if a pet was deleted. */
    @Throws(VaultLockedException::class, PetStorageException::class, CancellationException::class)
    public suspend fun delete(id: Long): Boolean = guarded { dao.deleteById(id) > 0 }

    internal suspend fun count(): Int = dao.count()

    /** Called by the vault before it closes the database, so in-flight calls can tell why they failed. */
    internal fun close() {
        closed.value = true
    }

    private fun ensureOpen() {
        if (closed.value) throw VaultLockedException()
    }

    private inline fun <T> guarded(block: () -> T): T {
        ensureOpen()
        try {
            return block()
        } catch (e: Exception) {
            throw translate(e)
        }
    }

    /**
     * Maps a failure to the repository's contract. Room reports a database closed by [PetLogVault.lock]
     * with its own exception; [closed] is already set by then, so that becomes [VaultLockedException].
     */
    private fun translate(error: Throwable): Throwable = when {
        error !is Exception -> error // Errors such as OutOfMemoryError are not ours to translate.
        error is CancellationException || error is VaultLockedException || error is PetStorageException -> error
        closed.value -> VaultLockedException()
        else -> PetStorageException(error)
    }
}
