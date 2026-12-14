package com.roywatson.kmm_room_sqlcipher.vault

import androidx.sqlite.SQLiteException
import com.roywatson.kmm_room_sqlcipher.security.DeviceKeyTemporarilyUnavailableException
import com.roywatson.kmm_room_sqlcipher.security.DeviceKeyUnavailableException
import com.roywatson.kmm_room_sqlcipher.security.EncryptionUnavailableException

/**
 * Why a vault operation failed. The library has no user-facing text: each app maps these to its own
 * localized messages.
 */
public enum class VaultFailure {
    /** [PetLogVault.create] was called, but there already is a vault. Only [PetLogVault.erase] removes one. */
    AlreadyExists,

    /** There is no vault to unlock. */
    NoVault,

    /** [PetLogVault.unlock] was called on an open vault. The passphrase was not checked. */
    AlreadyUnlocked,

    /** The vault's metadata can't be read: the device is locked (iOS), or the file is damaged. */
    MetadataUnreadable,

    /**
     * The vault's metadata was written by a newer version of the library, or holds values out of
     * range. Nothing was tried and no attempt was counted. Updating the app may help; otherwise the
     * vault can only be erased.
     */
    MetadataUnsupported,

    /** The database file is gone although the rest of the vault is there. */
    DatabaseMissing,

    /** The Keystore or Keychain refused or failed for now. Trying again later may work. */
    DeviceKeyTemporarilyUnavailable,

    /** The app was built without SQLCipher, so the library refused to open the database. */
    EncryptionUnavailable,

    /** Reading, writing or deleting the vault's files failed. */
    StorageError,

    /** Anything else. */
    Unknown,
}

/** A [VaultStorage] call failed. Wrapped because the platforms throw unrelated exception types. */
internal class VaultStorageException(cause: Throwable) : Exception(cause)

internal fun Throwable.toVaultFailure(): VaultFailure = when (this) {
    is EncryptionUnavailableException -> VaultFailure.EncryptionUnavailable
    is DeviceKeyTemporarilyUnavailableException -> VaultFailure.DeviceKeyTemporarilyUnavailable
    // unlock() reports a missing key as KeyUnavailable. Here it was create()'s brand-new key, so
    // nothing is lost and trying again is the right advice.
    is DeviceKeyUnavailableException -> VaultFailure.DeviceKeyTemporarilyUnavailable
    is VaultStorageException, is SQLiteException -> VaultFailure.StorageError
    else -> VaultFailure.Unknown
}
