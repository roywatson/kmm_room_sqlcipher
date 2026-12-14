package com.roywatson.kmm_room_sqlcipher

import com.roywatson.kmm_room_sqlcipher.vault.Backoff
import com.roywatson.kmm_room_sqlcipher.vault.VaultMetadata
import com.roywatson.kmm_room_sqlcipher.vault.isSupported
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VaultMetadataTest {
    private val valid = VaultMetadata(saltHex = "00112233445566778899aabbccddeeff", iterations = 600_000)

    @Test
    fun currentFormatIsSupported() {
        assertTrue(valid.isSupported())
    }

    @Test
    fun newerFormatOrOtherKdfIsNotSupported() {
        assertFalse(valid.copy(formatVersion = VaultMetadata.CURRENT_FORMAT_VERSION + 1).isSupported())
        assertFalse(valid.copy(kdf = "ARGON2ID").isSupported())
    }

    @Test
    fun iterationsMustBeInRange() {
        assertTrue(valid.copy(iterations = VaultMetadata.MIN_ITERATIONS).isSupported())
        assertTrue(valid.copy(iterations = VaultMetadata.MAX_ITERATIONS).isSupported())
        listOf(-1, 0, VaultMetadata.MIN_ITERATIONS - 1, VaultMetadata.MAX_ITERATIONS + 1, Int.MAX_VALUE).forEach {
            assertFalse(valid.copy(iterations = it).isSupported(), "iterations = $it")
        }
    }

    @Test
    fun saltMustBeSixteenBytesOfLowercaseHex() {
        assertFalse(valid.copy(saltHex = valid.saltHex.drop(2)).isSupported(), "too short")
        assertFalse(valid.copy(saltHex = valid.saltHex + "00").isSupported(), "too long")
        assertFalse(valid.copy(saltHex = valid.saltHex.uppercase()).isSupported(), "uppercase")
        assertFalse(valid.copy(saltHex = "g" + valid.saltHex.drop(1)).isSupported(), "not hex")
    }

    @Test
    fun negativeFailedAttemptsAreNotSupported() {
        assertFalse(valid.copy(failedAttempts = -1).isSupported())
    }

    @Test
    fun lockoutFieldsMustBeInRange() {
        val lockedOut = valid.copy(
            failedAttempts = 5,
            lockedOutUntilEpochMillis = 1_000_000,
            lockoutBootId = "boot-1",
            lockoutStartedElapsedMillis = 5_000,
            lockoutDurationMillis = Backoff.MAX_LOCKOUT_MILLIS,
        )
        assertTrue(lockedOut.isSupported())
        assertFalse(lockedOut.copy(lockoutDurationMillis = -1).isSupported(), "negative duration")
        assertFalse(lockedOut.copy(lockoutDurationMillis = Backoff.MAX_LOCKOUT_MILLIS + 1).isSupported(), "too long")
        assertFalse(lockedOut.copy(lockoutStartedElapsedMillis = -1).isSupported(), "negative start")
        assertFalse(lockedOut.copy(lockedOutUntilEpochMillis = -1).isSupported(), "negative end")
    }
}
