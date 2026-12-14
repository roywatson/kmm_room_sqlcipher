package com.roywatson.kmm_room_sqlcipher

import com.roywatson.kmm_room_sqlcipher.data.PetDao
import com.roywatson.kmm_room_sqlcipher.data.PetEntity
import com.roywatson.kmm_room_sqlcipher.vault.PetRepository
import com.roywatson.kmm_room_sqlcipher.vault.Session
import com.roywatson.kmm_room_sqlcipher.vault.VaultLockedException
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.test.runTest

class SessionTest {
    /** Never reached: a closed repository refuses every call before it gets to the DAO. */
    private object UnusedDao : PetDao {
        override fun observeAll(): Flow<List<PetEntity>> = error("unused")
        override suspend fun getById(id: Long): PetEntity? = error("unused")
        override suspend fun count(): Int = error("unused")
        override suspend fun insert(pet: PetEntity): Long = error("unused")
        override suspend fun update(pet: PetEntity): Int = error("unused")
        override suspend fun deleteById(id: Long): Int = error("unused")
    }

    @Test
    fun keyIsWipedAndRepositoryClosedEvenIfTheDatabaseFailsToClose() = runTest {
        val key = "x'00112233'".encodeToByteArray()
        val repository = PetRepository(UnusedDao)
        val session = Session({ throw IllegalStateException("simulated close failure") }, key, repository)

        assertFailsWith<IllegalStateException> { session.close() }
        assertTrue(key.all { it == 0.toByte() }, "the key must be wiped")
        assertFailsWith<VaultLockedException> { repository.get(1) }
    }

    @Test
    fun closeQuietlyNeverThrows() {
        val key = "x'00112233'".encodeToByteArray()
        Session({ throw IllegalStateException("simulated close failure") }, key, PetRepository(UnusedDao)).closeQuietly()
        assertTrue(key.all { it == 0.toByte() }, "the key must be wiped")
    }
}
