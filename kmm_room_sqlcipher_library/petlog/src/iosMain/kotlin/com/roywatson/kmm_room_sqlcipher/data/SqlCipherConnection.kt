@file:OptIn(ExperimentalForeignApi::class)

package com.roywatson.kmm_room_sqlcipher.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import cnames.structs.sqlite3
import cnames.structs.sqlite3_stmt
import kotlin.concurrent.Volatile
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocPointerTo
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.utf16
import kotlinx.cinterop.value
import sqlcipher.SQLITE_MISUSE
import sqlcipher.SQLITE_OK
import sqlcipher.sqlite3_close_v2
import sqlcipher.sqlite3_get_autocommit
import sqlcipher.sqlite3_prepare16_v2

internal class SqlCipherConnection(private val db: CPointer<sqlite3>) : SQLiteConnection {
    @Volatile
    private var isClosed = false

    override fun inTransaction(): Boolean {
        throwIfClosed()
        return sqlite3_get_autocommit(db) == 0
    }

    override fun prepare(sql: String): SQLiteStatement = memScoped {
        throwIfClosed()
        val stmtPointer = allocPointerTo<sqlite3_stmt>()
        // Kotlin/Native strings are UTF-16, so hand SQLite UTF-16 directly.
        val sqlUtf16 = sql.utf16
        val resultCode = sqlite3_prepare16_v2(
            db = db,
            zSql = sqlUtf16,
            nByte = sqlUtf16.size,
            ppStmt = stmtPointer.ptr,
            pzTail = null,
        )
        if (resultCode != SQLITE_OK) throwSQLiteException(resultCode, db.errorMessage())
        SqlCipherStatement(db, stmtPointer.value!!)
    }

    override fun close() {
        if (!isClosed) {
            isClosed = true
            // SQLCipher wipes the key schedule from memory when the connection closes.
            sqlite3_close_v2(db)
        }
    }

    private fun throwIfClosed() {
        if (isClosed) throwSQLiteException(SQLITE_MISUSE, "connection is closed")
    }
}
