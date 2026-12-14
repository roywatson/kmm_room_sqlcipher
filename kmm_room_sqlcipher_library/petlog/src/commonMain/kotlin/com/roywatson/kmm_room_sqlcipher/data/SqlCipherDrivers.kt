package com.roywatson.kmm_room_sqlcipher.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import com.roywatson.kmm_room_sqlcipher.security.EncryptionUnavailableException

/**
 * Creates the platform's SQLCipher-backed [SQLiteDriver]:
 *
 * - Android: `net.zetetic.database.sqlcipher.driver.SQLCipherDriver` (SQLCipher for Android).
 * - iOS: [com.roywatson.kmm_room_sqlcipher.data.SqlCipherNativeDriver], our own driver over
 *   SQLCipher's C API.
 *
 * [rawKeyLiteral] is the key in SQLCipher's `x'…'` form. The driver keeps a reference to it (not a
 * copy) so the vault can wipe it when it locks.
 */
internal expect fun createSqlCipherDriver(rawKeyLiteral: ByteArray): SQLiteDriver

/**
 * Wraps a driver and refuses to hand out a connection unless SQLCipher is really the engine.
 *
 * If the build accidentally links the system SQLite instead of SQLCipher, `PRAGMA key` is silently
 * ignored and the database is written in plaintext. `PRAGMA cipher_version` only returns a row on
 * SQLCipher, so checking it turns that silent failure into a loud one.
 */
internal class FailClosedSqlCipherDriver(private val delegate: SQLiteDriver) : SQLiteDriver by delegate {
    override fun open(fileName: String): SQLiteConnection {
        val connection = delegate.open(fileName)
        try {
            val cipherVersion = connection.prepare("PRAGMA cipher_version").use { statement ->
                if (statement.step()) statement.getText(0) else null
            }
            if (cipherVersion.isNullOrBlank()) {
                throw EncryptionUnavailableException("SQLCipher is not the active SQLite engine; refusing to open the database")
            }
            // Ask SQLCipher to zero its internal buffers when it frees them.
            connection.prepare("PRAGMA cipher_memory_security = ON").use { it.step() }
        } catch (t: Throwable) {
            connection.close()
            throw t
        }
        return connection
    }
}

/** Opens a connection and reads from it, which fails if the key is wrong. */
internal fun SQLiteDriver.verifyKey(path: String) {
    open(path).use { connection ->
        connection.prepare("SELECT count(*) FROM sqlite_master").use { it.step() }
    }
}

/** SQLite's primary result code for "file is not a database". */
private const val SQLITE_NOTADB = 26

/** "code: 26" (androidx.sqlite and our iOS driver) or "code 26" (SQLCipher for Android). */
private val RESULT_CODE = Regex("""\bcode:?\s*(\d+)""", RegexOption.IGNORE_CASE)

/**
 * True if [error] is SQLCipher's "wrong key" failure: SQLITE_NOTADB (26), reported as
 * "file is not a database" when the page HMAC check fails on the first read.
 *
 * The result code is compared exactly. A substring test for "code: 26" would also match
 * extended codes such as 266 (SQLITE_IOERR_READ), turning a disk error into a wrong passphrase
 * and a failed attempt. The message text is only used when there is no code in the message.
 */
internal fun isWrongKeyError(error: Throwable): Boolean =
    generateSequence(error) { it.cause }.any { cause ->
        val message = cause.message.orEmpty()
        val code = RESULT_CODE.find(message)?.groupValues?.get(1)?.toIntOrNull()
        if (code != null) code == SQLITE_NOTADB else "file is not a database" in message.lowercase()
    }
