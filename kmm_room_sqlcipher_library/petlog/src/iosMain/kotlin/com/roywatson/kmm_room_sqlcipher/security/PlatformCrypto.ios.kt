@file:OptIn(ExperimentalForeignApi::class)

package com.roywatson.kmm_room_sqlcipher.security

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.Pinned
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CCHmac
import platform.CoreCrypto.CCKeyDerivationPBKDF
import platform.CoreCrypto.CCRandomGenerateBytes
import platform.CoreCrypto.kCCHmacAlgSHA256
import platform.CoreCrypto.kCCPBKDF2
import platform.CoreCrypto.kCCPRFHmacAlgSHA256
import platform.CoreCrypto.kCCSuccess

private const val SHA256_BYTES = 32

internal actual object PlatformCrypto {
    actual fun secureRandomBytes(size: Int): ByteArray {
        require(size > 0)
        val bytes = ByteArray(size)
        val status = bytes.usePinned { CCRandomGenerateBytes(it.addressOf(0), size.convert()) }
        check(status == kCCSuccess) { "CCRandomGenerateBytes failed: $status" }
        return bytes
    }

    actual fun pbkdf2HmacSha256(passphrase: CharArray, salt: ByteArray, iterations: Int, keyLengthBytes: Int): ByteArray {
        val derived = ByteArray(keyLengthBytes)
        passphrase.encodeUtf8().useThenWipe { password ->
            val status = password.usePinnedNonEmpty { passwordPin ->
                salt.usePinnedNonEmpty { saltPin ->
                    derived.usePinned { derivedPin ->
                        // Passing a pointer picks the raw-bytes overload. The other one takes the
                        // password as a Kotlin String, which could never be wiped.
                        CCKeyDerivationPBKDF(
                            algorithm = kCCPBKDF2,
                            password = passwordPin.addressOf(0),
                            passwordLen = password.size.convert(),
                            salt = saltPin.addressOf(0).reinterpret(),
                            saltLen = salt.size.convert(),
                            prf = kCCPRFHmacAlgSHA256,
                            rounds = iterations.convert(),
                            derivedKey = derivedPin.addressOf(0).reinterpret(),
                            derivedKeyLen = derived.size.convert(),
                        )
                    }
                }
            }
            check(status == kCCSuccess) { "CCKeyDerivationPBKDF failed: $status" }
        }
        return derived
    }

    actual fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = ByteArray(SHA256_BYTES)
        key.usePinnedNonEmpty { keyPin ->
            data.usePinnedNonEmpty { dataPin ->
                mac.usePinned { macPin ->
                    CCHmac(
                        kCCHmacAlgSHA256,
                        keyPin.addressOf(0),
                        key.size.convert(),
                        dataPin.addressOf(0),
                        data.size.convert(),
                        macPin.addressOf(0),
                    )
                }
            }
        }
        return mac
    }
}

/** Pins the array; an empty array is swapped for a 1-byte dummy so addressOf(0) is valid. */
private inline fun <R> ByteArray.usePinnedNonEmpty(block: (Pinned<ByteArray>) -> R): R =
    (if (isEmpty()) ByteArray(1) else this).usePinned(block)
