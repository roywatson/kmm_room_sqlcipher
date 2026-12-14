package com.roywatson.kmm_room_sqlcipher

import com.roywatson.kmm_room_sqlcipher.data.isWrongKeyError
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WrongKeyErrorTest {
    @Test
    fun notADatabaseIsAWrongKey() {
        // androidx.sqlite and the iOS driver
        assertTrue(isWrongKeyError(Exception("Error code: 26, message: file is not a database")))
        // SQLCipher for Android
        assertTrue(isWrongKeyError(Exception("file is not a database (code 26 SQLITE_NOTADB)")))
        // No code at all: fall back to SQLite's message
        assertTrue(isWrongKeyError(Exception("file is not a database")))
    }

    @Test
    fun extendedCodesStartingWith26AreNotAWrongKey() {
        // 266 is SQLITE_IOERR_READ: a disk error must never count as a wrong passphrase.
        assertFalse(isWrongKeyError(Exception("Error code: 266, message: disk I/O error")))
        assertFalse(isWrongKeyError(Exception("disk I/O error (code 266 SQLITE_IOERR_READ)")))
        assertFalse(isWrongKeyError(Exception("Error code: 2600")))
    }

    @Test
    fun otherErrorsAreNotAWrongKey() {
        assertFalse(isWrongKeyError(Exception("Error code: 14, message: unable to open database file")))
        assertFalse(isWrongKeyError(IllegalStateException("boom")))
    }

    @Test
    fun causesAreSearched() {
        val wrapped = RuntimeException("open failed", Exception("Error code: 26, message: file is not a database"))
        assertTrue(isWrongKeyError(wrapped))
    }
}
