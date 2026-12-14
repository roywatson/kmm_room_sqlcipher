package com.roywatson.kmm_room_sqlcipher.data

import androidx.room3.ConstructedBy
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.sqlite.SQLiteDriver
import com.roywatson.kmm_room_sqlcipher.PlatformContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

@Database(entities = [PetEntity::class], version = 1, exportSchema = true)
@ConstructedBy(PetDatabaseConstructor::class)
internal abstract class PetDatabase : RoomDatabase() {
    abstract fun petDao(): PetDao
}

/** Room's KSP processor generates the `actual` implementations of this object. */
@Suppress("KotlinNoActualForExpect")
internal expect object PetDatabaseConstructor : RoomDatabaseConstructor<PetDatabase> {
    override fun initialize(): PetDatabase
}

/** Platform-specific `Room.databaseBuilder(...)` call. */
internal expect fun petDatabaseBuilder(context: PlatformContext, path: String): RoomDatabase.Builder<PetDatabase>

/**
 * Builds the Room database on top of an SQLCipher [driver]. This is the single place where Room
 * meets SQLCipher: Room only ever talks to the androidx.sqlite [SQLiteDriver] abstraction.
 */
internal fun openPetDatabase(context: PlatformContext, path: String, driver: SQLiteDriver): PetDatabase =
    petDatabaseBuilder(context, path)
        .setDriver(driver)
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()
