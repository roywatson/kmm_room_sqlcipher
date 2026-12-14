package com.roywatson.kmm_room_sqlcipher

import com.roywatson.kmm_room_sqlcipher.vault.Backoff
import kotlin.test.Test
import kotlin.test.assertEquals

class BackoffTest {
    @Test
    fun firstFailuresAreFree() = (0 until Backoff.FREE_ATTEMPTS).forEach { assertEquals(0, Backoff.lockoutMillisAfter(it)) }

    @Test
    fun lockoutDoublesAndCaps() {
        assertEquals(30_000, Backoff.lockoutMillisAfter(5))
        assertEquals(60_000, Backoff.lockoutMillisAfter(6))
        assertEquals(120_000, Backoff.lockoutMillisAfter(7))
        assertEquals(Backoff.MAX_LOCKOUT_MILLIS, Backoff.lockoutMillisAfter(20))
        assertEquals(Backoff.MAX_LOCKOUT_MILLIS, Backoff.lockoutMillisAfter(Int.MAX_VALUE))
    }
}
