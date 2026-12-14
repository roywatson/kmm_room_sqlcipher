package com.roywatson.kmm_room_sqlcipher

import com.roywatson.kmm_room_sqlcipher.security.encodeUtf8
import com.roywatson.kmm_room_sqlcipher.security.hexToBytes
import com.roywatson.kmm_room_sqlcipher.security.sqlCipherRawKeyLiteral
import com.roywatson.kmm_room_sqlcipher.security.toHex
import com.roywatson.kmm_room_sqlcipher.security.useThenWipe
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SecretsTest {
    @Test
    fun utf8EncodingMatchesStringEncoding() {
        listOf("", "password", "pässwörd", "日本語のパス", "emoji 🐶🐱", "mixed ✓ 🦎 ok").forEach { text ->
            assertContentEquals(text.encodeToByteArray(), text.toCharArray().encodeUtf8(), "for '$text'")
        }
    }

    @Test
    fun unpairedSurrogateBecomesReplacementCharacter() {
        val chars = charArrayOf('a', '\uD83D', 'b')
        assertContentEquals(byteArrayOf(0x61, 0xEF.toByte(), 0xBF.toByte(), 0xBD.toByte(), 0x62), chars.encodeUtf8())
    }

    @Test
    fun rawKeyLiteralHasSqlCipherFormat() {
        val key = ByteArray(32) { it.toByte() }
        val literal = sqlCipherRawKeyLiteral(key).decodeToString()
        assertEquals("x'000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f'", literal)
    }

    @Test
    fun rawKeyLiteralRejectsWrongKeySize() {
        assertFailsWith<IllegalArgumentException> { sqlCipherRawKeyLiteral(ByteArray(16)) }
    }

    @Test
    fun useThenWipeZeroesTheArray() {
        val secret = byteArrayOf(1, 2, 3)
        secret.useThenWipe { }
        assertTrue(secret.all { it == 0.toByte() })
    }

    @Test
    fun hexRoundTrip() {
        val bytes = byteArrayOf(0, 15, 16, -1, 127, -128)
        assertEquals("000f10ff7f80", bytes.toHex())
        assertContentEquals(bytes, bytes.toHex().hexToBytes())
    }
}
