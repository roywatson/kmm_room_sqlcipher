package com.roywatson.kmm_room_sqlcipher.security

/** Domain-separation label so the device secret's HMAC output can't be reused for anything else. */
private val DATABASE_KEY_LABEL = "petlog/sqlcipher-key/v1".encodeToByteArray()

/** OWASP's 2023 recommendation for PBKDF2-HMAC-SHA256. */
internal const val DEFAULT_PBKDF2_ITERATIONS = 600_000

internal const val SALT_BYTES = 16

/**
 * Derives the 32-byte SQLCipher key:
 *
 * ```
 * passphraseKey = PBKDF2-HMAC-SHA256(passphrase, salt, iterations, 32)
 * databaseKey   = HMAC-SHA256(deviceSecret, label || passphraseKey)
 * ```
 *
 * The slow PBKDF2 step makes passphrase guessing expensive. The device-bound HMAC step means
 * guessing is only possible on this device, where the vault also enforces a lockout.
 * Every intermediate buffer is wiped before returning.
 */
internal fun deriveDatabaseKey(
    passphrase: CharArray,
    salt: ByteArray,
    iterations: Int,
    deviceKey: DeviceKeyProtector,
): ByteArray =
    PlatformCrypto.pbkdf2HmacSha256(passphrase, salt, iterations, DATABASE_KEY_BYTES).useThenWipe { passphraseKey ->
        (DATABASE_KEY_LABEL + passphraseKey).useThenWipe { input -> deviceKey.bind(input) }
    }
