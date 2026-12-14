package com.roywatson.kmm_room_sqlcipher.security

/**
 * The few cryptographic primitives the library needs, backed by each platform's vetted
 * implementation (javax.crypto on Android, CommonCrypto on iOS). Nothing is hand-rolled.
 */
internal expect object PlatformCrypto {
    /** Cryptographically secure random bytes. */
    fun secureRandomBytes(size: Int): ByteArray

    /** PBKDF2 with HMAC-SHA256. The passphrase is not modified; the caller wipes it. */
    fun pbkdf2HmacSha256(passphrase: CharArray, salt: ByteArray, iterations: Int, keyLengthBytes: Int): ByteArray

    /** HMAC-SHA256 of [data] under [key]. */
    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray
}
