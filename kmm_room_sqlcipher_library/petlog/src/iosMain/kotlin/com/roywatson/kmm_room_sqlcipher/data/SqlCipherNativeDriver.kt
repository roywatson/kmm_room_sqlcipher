@file:OptIn(ExperimentalForeignApi::class)

package com.roywatson.kmm_room_sqlcipher.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteException
import cnames.structs.sqlite3
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocPointerTo
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKStringFromUtf8
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import sqlcipher.SQLITE_OK
import sqlcipher.SQLITE_OPEN_CREATE
import sqlcipher.SQLITE_OPEN_FULLMUTEX
import sqlcipher.SQLITE_OPEN_READWRITE
import sqlcipher.sqlite3_close_v2
import sqlcipher.sqlite3_errmsg
import sqlcipher.sqlite3_extended_result_codes
import sqlcipher.sqlite3_key_v2
import sqlcipher.sqlite3_open_v2

internal actual fun createSqlCipherDriver(rawKeyLiteral: ByteArray): SQLiteDriver = SqlCipherNativeDriver(rawKeyLiteral)

/**
 * An androidx.sqlite [SQLiteDriver] for iOS that talks straight to SQLCipher's C API.
 *
 * androidx's own `NativeSQLiteDriver` links the system `libsqlite3`, which has no encryption and
 * would silently ignore the key. This driver is bound (via cinterop) to SQLCipher's header only,
 * and the app links SQLCipher.framework, so every `sqlite3_*` call below is SQLCipher's.
 *
 * Every connection is keyed with `sqlite3_key_v2` immediately after it is opened, before any
 * other statement can touch the file.
 */
internal class SqlCipherNativeDriver(
    /** SQLCipher raw-key literal `x'…'`. Not copied: the vault wipes it on lock. */
    private val keyLiteral: ByteArray,
) : SQLiteDriver {

    override fun open(fileName: String): SQLiteConnection = memScoped {
        val dbPointer = allocPointerTo<sqlite3>()
        val openResult = sqlite3_open_v2(
            filename = fileName,
            ppDb = dbPointer.ptr,
            flags = SQLITE_OPEN_READWRITE or SQLITE_OPEN_CREATE or SQLITE_OPEN_FULLMUTEX,
            zVfs = null,
        )
        val db = dbPointer.value
        if (openResult != SQLITE_OK || db == null) {
            val message = db?.errorMessage()
            sqlite3_close_v2(db)
            throwSQLiteException(openResult, message)
        }
        try {
            checkSqlite(sqlite3_extended_result_codes(db, 1), db)
            val keyResult = keyLiteral.usePinned { pinned ->
                // zDbName = null keys the "main" database.
                sqlite3_key_v2(db, null, pinned.addressOf(0), keyLiteral.size)
            }
            checkSqlite(keyResult, db)
        } catch (t: Throwable) {
            sqlite3_close_v2(db)
            throw t
        }
        SqlCipherConnection(db)
    }
}

internal fun CPointer<sqlite3>.errorMessage(): String? = sqlite3_errmsg(this)?.toKStringFromUtf8()

internal fun checkSqlite(resultCode: Int, db: CPointer<sqlite3>) {
    if (resultCode != SQLITE_OK) throwSQLiteException(resultCode, db.errorMessage())
}

/** Same message format as androidx.sqlite, which [isWrongKeyError] relies on. */
internal fun throwSQLiteException(resultCode: Int, message: String?): Nothing {
    throw SQLiteException(buildString {
        append("Error code: ").append(resultCode)
        if (message != null) append(", message: ").append(message)
    })
}
