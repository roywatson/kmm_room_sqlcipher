package com.roywatson.kmm_room_sqlcipher.data

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Update
import kotlinx.coroutines.flow.Flow

@Dao
internal interface PetDao {
    @Query("SELECT * FROM pets ORDER BY name COLLATE NOCASE, id")
    fun observeAll(): Flow<List<PetEntity>>

    @Query("SELECT * FROM pets WHERE id = :id")
    suspend fun getById(id: Long): PetEntity?

    @Query("SELECT COUNT(*) FROM pets")
    suspend fun count(): Int

    @Insert
    suspend fun insert(pet: PetEntity): Long

    @Update
    suspend fun update(pet: PetEntity): Int

    @Query("DELETE FROM pets WHERE id = :id")
    suspend fun deleteById(id: Long): Int
}
