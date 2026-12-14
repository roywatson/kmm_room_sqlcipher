package com.roywatson.kmm_room_sqlcipher.security

import com.roywatson.kmm_room_sqlcipher.PlatformContext

/**
 * A secret that is bound to this device and never leaves its protected store:
 *
 * - Android: a non-exportable HMAC-SHA256 key in the Android Keystore (StrongBox when available,
 *   otherwise the TEE). The HMAC is computed inside secure hardware.
 * - iOS: 32 random bytes in a Keychain item that is only readable while the device is unlocked
 *   and is never synced or restored to another device.
 *
 * Mixing this secret into the database key means a copied database file cannot be attacked
 * offline: without the device, even the right passphrase does not produce the key.
 */
internal interface DeviceKeyProtector {
    /**
     * False only if the device secret definitely doesn't exist. Throws
     * [DeviceKeyTemporarilyUnavailableException] if the key store can't answer right now.
     */
    fun hasKey(): Boolean

    /** Creates a fresh device secret, replacing any existing one. */
    fun createKey()

    /**
     * Returns HMAC-SHA256(deviceSecret, [input]). Throws [DeviceKeyUnavailableException] if the
     * secret is gone for good, or [DeviceKeyTemporarilyUnavailableException] if trying again may work.
     */
    fun bind(input: ByteArray): ByteArray

    fun deleteKey()
}

/** Android Keystore or iOS Keychain implementation. */
internal expect fun platformDeviceKeyProtector(context: PlatformContext): DeviceKeyProtector

/**
 * The device key is permanently gone, so the database can never be decrypted again. Anything that
 * might work on a later try is a [DeviceKeyTemporarilyUnavailableException] instead, because apps
 * answer this one by offering to erase the vault.
 */
internal class DeviceKeyUnavailableException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The key store refused or failed for now (device locked, secure hardware busy...). Try again later. */
internal class DeviceKeyTemporarilyUnavailableException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Thrown when the opened database engine is plain SQLite instead of SQLCipher. */
internal class EncryptionUnavailableException(message: String) : IllegalStateException(message)
