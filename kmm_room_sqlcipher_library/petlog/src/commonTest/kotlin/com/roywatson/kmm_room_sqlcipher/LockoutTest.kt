package com.roywatson.kmm_room_sqlcipher

import com.roywatson.kmm_room_sqlcipher.vault.Backoff
import com.roywatson.kmm_room_sqlcipher.vault.VaultMetadata
import com.roywatson.kmm_room_sqlcipher.vault.remainingLockoutMillis
import com.roywatson.kmm_room_sqlcipher.vault.withFailedAttempt
import com.roywatson.kmm_room_sqlcipher.vault.withoutFailedAttempts
import kotlin.test.Test
import kotlin.test.assertEquals

class LockoutTest {
    private val wall = 1_000_000_000L
    private val start = MonotonicTime("boot-1", 5_000_000)
    private val duration = Backoff.BASE_LOCKOUT_MILLIS
    private val clean = VaultMetadata(saltHex = "00", iterations = 1)
    private val lockedOut = clean.copy(failedAttempts = Backoff.FREE_ATTEMPTS - 1).withFailedAttempt(wall, start)

    @Test
    fun noLockoutMeansNothingRemains() {
        assertEquals(0, remainingLockoutMillis(clean, wall, start))
        assertEquals(0, remainingLockoutMillis(clean.withFailedAttempt(wall, start), wall, start))
        assertEquals(clean, lockedOut.withoutFailedAttempts())
    }

    @Test
    fun sameBootIgnoresTheWallClock() {
        val later = start.copy(elapsedMillis = start.elapsedMillis + 10_000)
        for (wallNow in listOf(0, wall, wall * 2)) {
            assertEquals(duration, remainingLockoutMillis(lockedOut, wallNow, start))
            assertEquals(duration - 10_000, remainingLockoutMillis(lockedOut, wallNow, later))
        }
        assertEquals(0, remainingLockoutMillis(lockedOut, wall, start.copy(elapsedMillis = start.elapsedMillis + duration)))
    }

    @Test
    fun anotherBootUsesTheClampedWallClock() {
        val rebooted = MonotonicTime("boot-2", 9_000_000)
        assertEquals(duration - 10_000, remainingLockoutMillis(lockedOut, wall + 10_000, rebooted))
        assertEquals(duration, remainingLockoutMillis(lockedOut, 0, rebooted))
        assertEquals(0, remainingLockoutMillis(lockedOut, wall + duration, rebooted))
    }

    @Test
    fun lowerUptimeCountsAsARebootWhenBootsHaveNoId() {
        val unidentified = clean.copy(failedAttempts = Backoff.FREE_ATTEMPTS - 1)
            .withFailedAttempt(wall, MonotonicTime("", 5_000_000))
        assertEquals(duration - 10_000, remainingLockoutMillis(unidentified, wall + 10_000, MonotonicTime("", 1_000)))
        assertEquals(duration - 10_000, remainingLockoutMillis(unidentified, wall * 2, MonotonicTime("", 5_010_000)))
    }

    @Test
    fun metadataFromOlderVersionsUsesTheWallClockUpToTheMaximum() {
        val old = clean.copy(failedAttempts = 5, lockedOutUntilEpochMillis = wall + duration)
        assertEquals(duration, remainingLockoutMillis(old, wall, start))
        assertEquals(Backoff.MAX_LOCKOUT_MILLIS, remainingLockoutMillis(old, 0, start))
        assertEquals(0, remainingLockoutMillis(old, wall + duration, start))
    }

    @Test
    fun damagedDurationsNeverThrowAndAreClamped() {
        val rebooted = MonotonicTime("boot-2", 9_000_000)
        val negative = lockedOut.copy(lockoutDurationMillis = -1)
        assertEquals(0, remainingLockoutMillis(negative, wall, start))
        assertEquals(0, remainingLockoutMillis(negative, wall, rebooted))
        val huge = lockedOut.copy(lockoutDurationMillis = Long.MAX_VALUE, lockedOutUntilEpochMillis = Long.MAX_VALUE)
        assertEquals(Backoff.MAX_LOCKOUT_MILLIS, remainingLockoutMillis(huge, wall, start))
        assertEquals(Backoff.MAX_LOCKOUT_MILLIS, remainingLockoutMillis(huge, wall, rebooted))
    }
}
