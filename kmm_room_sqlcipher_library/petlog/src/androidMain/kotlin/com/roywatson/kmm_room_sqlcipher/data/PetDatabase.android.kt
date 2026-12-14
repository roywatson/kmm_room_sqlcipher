package com.roywatson.kmm_room_sqlcipher.data

import androidx.room3.Room
import androidx.room3.RoomDatabase
import com.roywatson.kmm_room_sqlcipher.PlatformContext

internal actual fun petDatabaseBuilder(context: PlatformContext, path: String): RoomDatabase.Builder<PetDatabase> =
    Room.databaseBuilder<PetDatabase>(
        context = context.applicationContext,
        name = path,
        // Use the KSP-generated constructor rather than reflection, which also keeps R8 happy.
        factory = { PetDatabaseConstructor.initialize() },
    )
