@file:OptIn(ExperimentalForeignApi::class)

package com.roywatson.kmm_room_sqlcipher.data

import androidx.sqlite.SQLiteStatement
import cnames.structs.sqlite3
import cnames.structs.sqlite3_stmt
import kotlin.concurrent.Volatile
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toCValues
import kotlinx.cinterop.toKStringFromUtf16
import kotlinx.cinterop.utf16
import sqlcipher.SQLITE_DONE
import sqlcipher.SQLITE_MISUSE
import sqlcipher.SQLITE_NOMEM
import sqlcipher.SQLITE_NULL
import sqlcipher.SQLITE_OK
import sqlcipher.SQLITE_RANGE
import sqlcipher.SQLITE_ROW
import sqlcipher.petlog_sqlite_transient
import sqlcipher.sqlite3_bind_blob
import sqlcipher.sqlite3_bind_double
import sqlcipher.sqlite3_bind_int64
import sqlcipher.sqlite3_bind_null
import sqlcipher.sqlite3_bind_text16
import sqlcipher.sqlite3_clear_bindings
import sqlcipher.sqlite3_column_blob
import sqlcipher.sqlite3_column_bytes
import sqlcipher.sqlite3_column_count
import sqlcipher.sqlite3_column_double
import sqlcipher.sqlite3_column_int64
import sqlcipher.sqlite3_column_name16
import sqlcipher.sqlite3_column_text16
import sqlcipher.sqlite3_column_type
import sqlcipher.sqlite3_errcode
import sqlcipher.sqlite3_finalize
import sqlcipher.sqlite3_reset
import sqlcipher.sqlite3_step
import sqlcipher.sqlite3_stmt_busy

/** A prepared statement. Mirrors androidx's NativeSQLiteStatement, bound to SQLCipher. */
internal class SqlCipherStatement(
    private val db: CPointer<sqlite3>,
    private val stmt: CPointer<sqlite3_stmt>,
) : SQLiteStatement {
    @Volatile
    private var isClosed = false

    override fun bindBlob(index: Int, value: ByteArray) {
        throwIfClosed()
        checkResult(sqlite3_bind_blob(stmt, index, value.toCValues(), value.size, petlog_sqlite_transient()))
    }

    override fun bindDouble(index: Int, value: Double) {
        throwIfClosed()
        checkResult(sqlite3_bind_double(stmt, index, value))
    }

    override fun bindLong(index: Int, value: Long) {
        throwIfClosed()
        checkResult(sqlite3_bind_int64(stmt, index, value))
    }

    override fun bindText(index: Int, value: String) {
        throwIfClosed()
        // `utf16` is zero-terminated; the byte length excludes the terminator.
        val valueUtf16 = value.utf16
        checkResult(sqlite3_bind_text16(stmt, index, valueUtf16, valueUtf16.size - 2, petlog_sqlite_transient()))
    }

    override fun bindNull(index: Int) {
        throwIfClosed()
        checkResult(sqlite3_bind_null(stmt, index))
    }

    override fun getBlob(index: Int): ByteArray {
        throwIfInvalidRead(index)
        val blob = sqlite3_column_blob(stmt, index)
        val size = sqlite3_column_bytes(stmt, index)
        if (blob == null) throwIfOutOfMemory()
        return if (blob != null && size > 0) blob.readBytes(size) else ByteArray(0)
    }

    override fun getDouble(index: Int): Double {
        throwIfInvalidRead(index)
        return sqlite3_column_double(stmt, index)
    }

    override fun getLong(index: Int): Long {
        throwIfInvalidRead(index)
        return sqlite3_column_int64(stmt, index)
    }

    override fun getText(index: Int): String {
        throwIfInvalidRead(index)
        val text = sqlite3_column_text16(stmt, index)
        if (text == null) {
            throwIfOutOfMemory()
            return ""
        }
        return text.reinterpret<UShortVar>().toKStringFromUtf16()
    }

    override fun isNull(index: Int): Boolean = getColumnType(index) == SQLITE_NULL

    override fun getColumnType(index: Int): Int {
        throwIfInvalidRead(index)
        return sqlite3_column_type(stmt, index)
    }

    override fun getColumnCount(): Int {
        throwIfClosed()
        return sqlite3_column_count(stmt)
    }

    override fun getColumnName(index: Int): String {
        throwIfClosed()
        throwIfInvalidColumn(index)
        val name = sqlite3_column_name16(stmt, index) ?: throw OutOfMemoryError()
        return name.reinterpret<UShortVar>().toKStringFromUtf16()
    }

    override fun step(): Boolean {
        throwIfClosed()
        return when (val resultCode = sqlite3_step(stmt)) {
            SQLITE_ROW -> true
            SQLITE_DONE -> false
            else -> throwSQLiteException(resultCode, db.errorMessage())
        }
    }

    override fun reset() {
        throwIfClosed()
        checkResult(sqlite3_reset(stmt))
    }

    override fun clearBindings() {
        throwIfClosed()
        checkResult(sqlite3_clear_bindings(stmt))
    }

    override fun close() {
        if (!isClosed) {
            isClosed = true
            sqlite3_finalize(stmt)
        }
    }

    private fun checkResult(resultCode: Int) {
        if (resultCode != SQLITE_OK) throwSQLiteException(resultCode, db.errorMessage())
    }

    private fun throwIfClosed() {
        if (isClosed) throwSQLiteException(SQLITE_MISUSE, "statement is closed")
    }

    private fun throwIfInvalidRead(index: Int) {
        throwIfClosed()
        if (sqlite3_stmt_busy(stmt) == 0) throwSQLiteException(SQLITE_MISUSE, "no row")
        throwIfInvalidColumn(index)
    }

    private fun throwIfInvalidColumn(index: Int) {
        if (index < 0 || index >= getColumnCount()) throwSQLiteException(SQLITE_RANGE, "column index out of range")
    }

    private fun throwIfOutOfMemory() {
        if (sqlite3_errcode(db) == SQLITE_NOMEM) throw OutOfMemoryError()
    }
}
