package com.roywatson.kmm_room_sqlcipher.security

/*
 * Helpers for handling secret material. Keys and passphrases live in mutable arrays (never in
 * String, which is immutable and can't be cleared) and are overwritten as soon as they are no
 * longer needed.
 */

internal fun ByteArray.wipe() = fill(0)

internal fun CharArray.wipe() = fill('\u0000')

/** Runs [block] with this array, then wipes it whatever the outcome. */
internal inline fun <R> ByteArray.useThenWipe(block: (ByteArray) -> R): R =
    try {
        block(this)
    } finally {
        wipe()
    }

private val HEX_DIGITS = "0123456789abcdef".encodeToByteArray()

/**
 * Encodes a 32-byte key as SQLCipher's raw-key literal `x'<64 hex digits>'`, as ASCII bytes in a
 * buffer that the caller can wipe.
 *
 * Passing a raw key tells SQLCipher to use it directly as the AES key instead of running its own
 * PBKDF2 over it. We have already done a slow, salted, device-bound derivation, so a second one
 * would only add latency.
 */
internal fun sqlCipherRawKeyLiteral(key: ByteArray): ByteArray {
    require(key.size == DATABASE_KEY_BYTES) { "SQLCipher raw keys are $DATABASE_KEY_BYTES bytes" }
    val literal = ByteArray(key.size * 2 + 3)
    literal[0] = 'x'.code.toByte()
    literal[1] = '\''.code.toByte()
    key.forEachIndexed { index, byte ->
        val value = byte.toInt() and 0xff
        literal[2 + index * 2] = HEX_DIGITS[value ushr 4]
        literal[3 + index * 2] = HEX_DIGITS[value and 0x0f]
    }
    literal[literal.lastIndex] = '\''.code.toByte()
    return literal
}

internal const val DATABASE_KEY_BYTES = 32

/**
 * UTF-8 encodes a passphrase into a new array without creating an intermediate String, so the
 * result can be wiped. Unpaired surrogates become U+FFFD, the same as String.encodeToByteArray().
 */
internal fun CharArray.encodeUtf8(): ByteArray {
    var size = 0
    forEachCodePoint { codePoint ->
        size += when {
            codePoint < 0x80 -> 1
            codePoint < 0x800 -> 2
            codePoint < 0x10000 -> 3
            else -> 4
        }
    }
    val out = ByteArray(size)
    var i = 0
    forEachCodePoint { cp ->
        when {
            cp < 0x80 -> out[i++] = cp.toByte()
            cp < 0x800 -> {
                out[i++] = (0xC0 or (cp shr 6)).toByte()
                out[i++] = (0x80 or (cp and 0x3F)).toByte()
            }
            cp < 0x10000 -> {
                out[i++] = (0xE0 or (cp shr 12)).toByte()
                out[i++] = (0x80 or ((cp shr 6) and 0x3F)).toByte()
                out[i++] = (0x80 or (cp and 0x3F)).toByte()
            }
            else -> {
                out[i++] = (0xF0 or (cp shr 18)).toByte()
                out[i++] = (0x80 or ((cp shr 12) and 0x3F)).toByte()
                out[i++] = (0x80 or ((cp shr 6) and 0x3F)).toByte()
                out[i++] = (0x80 or (cp and 0x3F)).toByte()
            }
        }
    }
    return out
}

private inline fun CharArray.forEachCodePoint(action: (Int) -> Unit) {
    var index = 0
    while (index < size) {
        val char = this[index]
        val next = getOrNull(index + 1)
        when {
            char.isHighSurrogate() && next != null && next.isLowSurrogate() -> {
                action(0x10000 + ((char.code - 0xD800) shl 10) + (next.code - 0xDC00))
                index += 2
            }
            char.isSurrogate() -> {
                action(0xFFFD)
                index++
            }
            else -> {
                action(char.code)
                index++
            }
        }
    }
}

internal fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

internal fun String.hexToBytes(): ByteArray {
    require(length % 2 == 0) { "Hex string must have an even length" }
    return ByteArray(length / 2) { index -> substring(index * 2, index * 2 + 2).toInt(16).toByte() }
}
