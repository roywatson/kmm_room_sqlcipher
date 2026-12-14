package com.roywatson.kmm_room_sqlcipher.vault

/**
 * Lockout policy for wrong passphrases: the first `FREE_ATTEMPTS - 1` failures cost nothing, the
 * [FREE_ATTEMPTS]th starts a 30 s lockout, and each further failure doubles it, up to 15 min.
 *
 * This is defence in depth. The main protection against guessing is that the key can only be
 * derived on this device (see DeviceKeyProtector), and each guess costs a 600k-iteration PBKDF2.
 */
internal object Backoff {
    const val FREE_ATTEMPTS = 5
    const val BASE_LOCKOUT_MILLIS = 30_000L
    const val MAX_LOCKOUT_MILLIS = 15 * 60_000L

    fun lockoutMillisAfter(failedAttempts: Int): Long {
        if (failedAttempts < FREE_ATTEMPTS) return 0
        val doublings = (failedAttempts - FREE_ATTEMPTS).coerceAtMost(30)
        return (BASE_LOCKOUT_MILLIS shl doublings).coerceAtMost(MAX_LOCKOUT_MILLIS)
    }
}
