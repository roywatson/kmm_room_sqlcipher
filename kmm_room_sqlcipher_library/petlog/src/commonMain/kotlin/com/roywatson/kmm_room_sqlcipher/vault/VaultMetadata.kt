package com.roywatson.kmm_room_sqlcipher.vault

import com.roywatson.kmm_room_sqlcipher.security.SALT_BYTES
import kotlinx.serialization.Serializable

/**
 * Non-secret vault metadata, stored as JSON next to the database. Nothing here helps an attacker:
 * the salt and iteration count are public by design, and the database key also needs the
 * passphrase and the device secret.
 */
@Serializable
internal data class VaultMetadata(
    val formatVersion: Int = CURRENT_FORMAT_VERSION,
    val kdf: String = KDF_NAME,
    val saltHex: String,
    val iterations: Int,
    val failedAttempts: Int = 0,
    /** Wall-clock end of the lockout, or 0. Only used when the monotonic reading below can't be. */
    val lockedOutUntilEpochMillis: Long = 0,
    /** Boot and monotonic time at which the lockout started. Null in metadata from older versions. */
    val lockoutBootId: String? = null,
    val lockoutStartedElapsedMillis: Long = 0,
    val lockoutDurationMillis: Long = 0,
) {
    companion object {
        const val CURRENT_FORMAT_VERSION = 1
        const val KDF_NAME = "PBKDF2-HMAC-SHA256+DEVICE-HMAC-SHA256"

        /** Bounds for a stored iteration count. Production uses 600,000; tests use 1,000. */
        const val MIN_ITERATIONS = 1_000
        const val MAX_ITERATIONS = 10_000_000
    }
}

/**
 * True if this version of the library can use the metadata as it is. A file written by a newer
 * version, or with values out of range (damage, or editing by hand), would otherwise derive a wrong
 * key, count as a wrong passphrase and lock the user out, make PBKDF2 run for hours, or give a
 * lockout that can't be computed.
 */
internal fun VaultMetadata.isSupported(): Boolean =
    formatVersion == VaultMetadata.CURRENT_FORMAT_VERSION &&
        kdf == VaultMetadata.KDF_NAME &&
        iterations in VaultMetadata.MIN_ITERATIONS..VaultMetadata.MAX_ITERATIONS &&
        saltHex.length == SALT_BYTES * 2 &&
        saltHex.all { it in '0'..'9' || it in 'a'..'f' } &&
        failedAttempts >= 0 &&
        lockedOutUntilEpochMillis >= 0 &&
        lockoutDurationMillis in 0..Backoff.MAX_LOCKOUT_MILLIS &&
        lockoutStartedElapsedMillis >= 0
