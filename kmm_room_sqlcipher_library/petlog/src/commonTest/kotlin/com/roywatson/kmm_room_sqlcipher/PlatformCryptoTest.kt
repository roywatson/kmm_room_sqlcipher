package com.roywatson.kmm_room_sqlcipher

import com.roywatson.kmm_room_sqlcipher.security.PlatformCrypto
import com.roywatson.kmm_room_sqlcipher.security.toHex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** Known-answer tests, so both platforms are checked against published vectors. */
class PlatformCryptoTest {
    // PBKDF2-HMAC-SHA256 vectors (RFC 7914 §11 / widely published RFC 6070-style vectors).
    @Test
    fun pbkdf2OneIteration() = assertEquals(
        "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b",
        PlatformCrypto.pbkdf2HmacSha256("password".toCharArray(), "salt".encodeToByteArray(), 1, 32).toHex(),
    )

    @Test
    fun pbkdf2TwoIterations() = assertEquals(
        "ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43",
        PlatformCrypto.pbkdf2HmacSha256("password".toCharArray(), "salt".encodeToByteArray(), 2, 32).toHex(),
    )

    @Test
    fun pbkdf2ManyIterations() = assertEquals(
        "c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a",
        PlatformCrypto.pbkdf2HmacSha256("password".toCharArray(), "salt".encodeToByteArray(), 4096, 32).toHex(),
    )

    // RFC 4231 test case 2.
    @Test
    fun hmacSha256() = assertEquals(
        "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843",
        PlatformCrypto.hmacSha256("Jefe".encodeToByteArray(), "what do ya want for nothing?".encodeToByteArray()).toHex(),
    )

    @Test
    fun randomBytesHaveRequestedSizeAndDiffer() {
        val a = PlatformCrypto.secureRandomBytes(32)
        val b = PlatformCrypto.secureRandomBytes(32)
        assertEquals(32, a.size)
        assertNotEquals(a.toHex(), b.toHex())
    }
}
