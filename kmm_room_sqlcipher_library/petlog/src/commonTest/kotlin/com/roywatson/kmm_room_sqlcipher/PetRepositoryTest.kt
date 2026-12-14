package com.roywatson.kmm_room_sqlcipher

import com.roywatson.kmm_room_sqlcipher.data.PetDao
import com.roywatson.kmm_room_sqlcipher.data.PetEntity
import com.roywatson.kmm_room_sqlcipher.model.PetDraft
import com.roywatson.kmm_room_sqlcipher.model.Species
import com.roywatson.kmm_room_sqlcipher.vault.PetRepository
import com.roywatson.kmm_room_sqlcipher.vault.PetStorageException
import com.roywatson.kmm_room_sqlcipher.vault.VaultLockedException
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest

/**
 * The repository's error contract, without a database: callers only ever see
 * [VaultLockedException] or [PetStorageException], never Room's or SQLite's own exceptions.
 * (On iOS anything else would cross a @Throws boundary and abort the app.)
 */
class PetRepositoryTest {
    private val biscuit = PetDraft(name = "Biscuit", age = 3, color = "Ginger", species = Species.Cat, note = "")

    /** A DAO whose every call runs [onCall]: here, to simulate what Room does when the vault locks. */
    private class FakeDao(private val onCall: () -> Unit) : PetDao {
        override fun observeAll(): Flow<List<PetEntity>> = flow { onCall() }

        override suspend fun getById(id: Long): PetEntity? = onCall().let { null }

        override suspend fun count(): Int = onCall().let { 0 }

        override suspend fun insert(pet: PetEntity): Long = onCall().let { 1 }

        override suspend fun update(pet: PetEntity): Int = onCall().let { 1 }

        override suspend fun deleteById(id: Long): Int = onCall().let { 1 }
    }

    @Test
    fun lockDuringACallBecomesVaultLocked() = runTest {
        lateinit var repository: PetRepository
        // lock() marks the repository closed, then closes the database under the running call.
        repository = PetRepository(
            FakeDao {
                repository.close()
                throw IllegalStateException("Connection pool is closed")
            },
        )
        assertFailsWith<VaultLockedException> { repository.add(biscuit) }
    }

    @Test
    fun lockDuringObservationBecomesVaultLocked() = runTest {
        lateinit var repository: PetRepository
        repository = PetRepository(
            FakeDao {
                repository.close()
                throw IllegalStateException("Connection pool is closed")
            },
        )
        assertFailsWith<VaultLockedException> { repository.observePets().first() }
    }

    @Test
    fun otherDatabaseErrorsBecomePetStorageException() = runTest {
        val repository = PetRepository(FakeDao { throw IllegalStateException("disk I/O error") })
        assertIs<IllegalStateException>(assertFailsWith<PetStorageException> { repository.delete(1) }.cause)
        assertFailsWith<PetStorageException> { repository.observePets().first() }
    }

    @Test
    fun observePetsIsLazySoAClosedRepositoryFailsOnCollection() = runTest {
        val repository = PetRepository(FakeDao {})
        repository.close()
        val pets = repository.observePets() // Must not throw here; Swift can't catch it.
        assertFailsWith<VaultLockedException> { pets.first() }
    }
}
