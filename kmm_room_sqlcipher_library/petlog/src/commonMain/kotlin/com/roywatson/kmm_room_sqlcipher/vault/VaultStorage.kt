package com.roywatson.kmm_room_sqlcipher.vault

import com.roywatson.kmm_room_sqlcipher.PlatformContext

/**
 * App-private files of the vault: the encrypted database and a small metadata file. Both are kept
 * out of device backups.
 *
 * - Android: `noBackupFilesDir/petlog/`
 * - iOS: `Application Support/petlog/`, with NSFileProtectionComplete and excluded from backup
 */
internal expect class VaultStorage(context: PlatformContext) {
    val databasePath: String

    fun databaseExists(): Boolean

    /** True if a metadata file exists, even if it can't be read right now. */
    fun metadataExists(): Boolean

    /**
     * The metadata, or null if there is no metadata file. Throws if the file exists but can't be
     * read (for example, iOS data protection while the device is locked).
     */
    fun readMetadata(): String?

    /** Writes the metadata atomically (write to a temp file, then rename). */
    fun writeMetadata(json: String)

    /** Applies the strongest file protection to the database files once they exist. */
    fun hardenDatabaseFiles()

    /** First [byteCount] bytes of the database file, for tests that check it isn't plaintext. */
    fun readDatabaseHeader(byteCount: Int): ByteArray?

    /** Deletes only the database files and keeps the metadata, for tests of a database that went missing. */
    fun deleteDatabaseFiles()

    /** Deletes the database (including -wal/-shm/-journal) and the metadata. Throws if any of it is left. */
    fun deleteAll()
}
