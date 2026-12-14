@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.roywatson.kmm_room_sqlcipher.vault

import com.roywatson.kmm_room_sqlcipher.PlatformContext
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readBytes
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSDataWritingAtomic
import platform.Foundation.NSDataWritingFileProtectionComplete
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileProtectionComplete
import platform.Foundation.NSFileProtectionKey
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile

/**
 * Lives in `Application Support/petlog/`:
 *
 * - NSFileProtectionComplete: the files are encrypted by iOS Data Protection and unreadable while
 *   the device is locked (on top of SQLCipher's own encryption).
 * - Excluded from iCloud and Finder backups.
 */
internal actual class VaultStorage actual constructor(context: PlatformContext) {
    private val fileManager = NSFileManager.defaultManager
    private val directory: String = run {
        val base = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true)
            .first() as String
        "$base/petlog"
    }
    private val metadataPath = "$directory/vault.json"
    private val protectComplete = mapOf<Any?, Any?>(NSFileProtectionKey to NSFileProtectionComplete)

    actual val databasePath: String
        get() {
            ensureDirectory()
            return "$directory/petlog.db"
        }

    actual fun databaseExists(): Boolean = fileManager.fileExistsAtPath("$directory/petlog.db")

    actual fun metadataExists(): Boolean = fileManager.fileExistsAtPath(metadataPath)

    actual fun readMetadata(): String? {
        if (!metadataExists()) return null
        // Fails while the device is locked (NSFileProtectionComplete). That is "can't read now",
        // never "no vault", so it must not come back as null.
        return NSString.stringWithContentsOfFile(metadataPath, NSUTF8StringEncoding, null)
            ?: error("Vault metadata exists but could not be read")
    }

    actual fun writeMetadata(json: String) {
        ensureDirectory()
        val data = NSString.create(string = json).dataUsingEncoding(NSUTF8StringEncoding)
            ?: error("Could not encode vault metadata")
        check(data.writeToFile(metadataPath, NSDataWritingAtomic or NSDataWritingFileProtectionComplete, null)) {
            "Could not write vault metadata"
        }
    }

    actual fun hardenDatabaseFiles() {
        existingDatabaseFiles().forEach { fileManager.setAttributes(protectComplete, ofItemAtPath = it, error = null) }
    }

    actual fun readDatabaseHeader(byteCount: Int): ByteArray? {
        val data: NSData = fileManager.contentsAtPath("$directory/petlog.db") ?: return null
        val length = minOf(byteCount, data.length.toInt())
        return data.bytes?.readBytes(length) ?: ByteArray(0)
    }

    actual fun deleteDatabaseFiles() {
        existingDatabaseFiles().forEach { check(fileManager.removeItemAtPath(it, null)) { "Could not delete the database" } }
    }

    actual fun deleteAll() {
        if (fileManager.fileExistsAtPath(directory)) {
            check(fileManager.removeItemAtPath(directory, null)) { "Could not delete the vault files" }
        }
    }

    private fun existingDatabaseFiles(): List<String> =
        listOf("", "-wal", "-shm", "-journal")
            .map { "$directory/petlog.db$it" }
            .filter { fileManager.fileExistsAtPath(it) }

    private fun ensureDirectory() {
        if (fileManager.fileExistsAtPath(directory)) return
        // New files inherit the directory's protection class.
        fileManager.createDirectoryAtPath(directory, withIntermediateDirectories = true, attributes = protectComplete, error = null)
        NSURL.fileURLWithPath(directory).setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
    }
}
