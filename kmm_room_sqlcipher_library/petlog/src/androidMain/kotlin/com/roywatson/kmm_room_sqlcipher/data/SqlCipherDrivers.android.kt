package com.roywatson.kmm_room_sqlcipher.data

import androidx.sqlite.SQLiteDriver
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver

/** SQLCipher for Android ships its native library but leaves loading it to the app. */
private val sqlCipherLibraryLoaded: Unit by lazy { System.loadLibrary("sqlcipher") }

internal actual fun createSqlCipherDriver(rawKeyLiteral: ByteArray): SQLiteDriver {
    sqlCipherLibraryLoaded
    // SQLCipherDriver keeps this array (no copy) for every connection it opens, so the vault can
    // wipe it after closing the database. No hook and the default error handler.
    return SQLCipherDriver(rawKeyLiteral, null, null)
}
