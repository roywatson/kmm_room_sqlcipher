package com.roywatson.kmm_room_sqlcipher.data

import androidx.room3.Room
import androidx.room3.RoomDatabase
import com.roywatson.kmm_room_sqlcipher.PlatformContext

internal actual fun petDatabaseBuilder(context: PlatformContext, path: String): RoomDatabase.Builder<PetDatabase> =
    Room.databaseBuilder<PetDatabase>(
        name = path,
        factory = { PetDatabaseConstructor.initialize() },
    )
