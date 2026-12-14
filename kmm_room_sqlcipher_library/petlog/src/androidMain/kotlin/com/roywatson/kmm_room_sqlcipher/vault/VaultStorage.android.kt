package com.roywatson.kmm_room_sqlcipher.vault

import android.util.AtomicFile
import com.roywatson.kmm_room_sqlcipher.PlatformContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/**
 * Lives in `noBackupFilesDir`, which Android never includes in cloud backup or device transfer.
 * The app's manifest additionally disables backup altogether.
 */
internal actual class VaultStorage actual constructor(context: PlatformContext) {
    private val directory = File(context.applicationContext.noBackupFilesDir, "petlog")
    private val databaseFile = File(directory, "petlog.db")
    private val metadataBaseFile = File(directory, "vault.json")
    private val metadataFile = AtomicFile(metadataBaseFile)

    actual val databasePath: String
        get() {
            directory.mkdirs()
            return databaseFile.absolutePath
        }

    actual fun databaseExists(): Boolean = databaseFile.exists()

    /**
     * The legacy `.bak` file (API 28-29) holds valid data while AtomicFile writes. A `.new` file
     * (API 30+) never does: it is an unfinished write, which readFully() deletes. Counting it would
     * report a vault after a create() that died during its first metadata write.
     */
    actual fun metadataExists(): Boolean =
        listOf("", ".bak").any { File(directory, metadataBaseFile.name + it).exists() }

    actual fun readMetadata(): String? =
        try {
            // readFully() also recovers from an interrupted write, so don't check baseFile first.
            metadataFile.readFully().decodeToString()
        } catch (_: FileNotFoundException) {
            null
        }

    actual fun writeMetadata(json: String) {
        directory.mkdirs()
        val stream = metadataFile.startWrite()
        try {
            stream.write(json.encodeToByteArray())
            metadataFile.finishWrite(stream)
        } catch (e: Exception) {
            metadataFile.failWrite(stream)
            throw e
        }
    }

    /** App-private storage is already sandboxed and encrypted by Android's file-based encryption. */
    actual fun hardenDatabaseFiles() = Unit

    actual fun readDatabaseHeader(byteCount: Int): ByteArray? =
        databaseFile.takeIf { it.exists() }?.inputStream()?.use { input ->
            val header = ByteArray(byteCount)
            val read = input.read(header)
            header.copyOf(maxOf(read, 0))
        }

    actual fun deleteDatabaseFiles() {
        listOf("", "-wal", "-shm", "-journal")
            .map { File(directory, databaseFile.name + it) }
            .filter { it.exists() }
            .forEach { if (!it.delete()) throw IOException("Could not delete ${it.name}") }
    }

    actual fun deleteAll() {
        if (!directory.deleteRecursively()) throw IOException("Could not delete the vault files")
    }
}
