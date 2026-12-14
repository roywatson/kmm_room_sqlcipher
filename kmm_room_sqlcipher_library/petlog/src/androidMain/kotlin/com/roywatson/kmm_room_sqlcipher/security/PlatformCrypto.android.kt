package com.roywatson.kmm_room_sqlcipher.security

import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal actual object PlatformCrypto {
    private val secureRandom = SecureRandom()

    actual fun secureRandomBytes(size: Int): ByteArray = ByteArray(size).also(secureRandom::nextBytes)

    actual fun pbkdf2HmacSha256(passphrase: CharArray, salt: ByteArray, iterations: Int, keyLengthBytes: Int): ByteArray {
        // PBEKeySpec copies the passphrase; clearPassword() wipes that copy.
        val spec = PBEKeySpec(passphrase, salt, iterations, keyLengthBytes * 8)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    actual fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(data)
        }
}
