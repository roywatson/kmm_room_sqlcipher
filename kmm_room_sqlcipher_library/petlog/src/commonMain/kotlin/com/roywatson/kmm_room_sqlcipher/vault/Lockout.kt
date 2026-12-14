package com.roywatson.kmm_room_sqlcipher.vault

import com.roywatson.kmm_room_sqlcipher.MonotonicTime

/**
 * How long the lockout recorded in [metadata] still lasts, or 0 if there is none. Never throws, even
 * for values out of range: this runs in the vault's constructor, which must not fail.
 */
internal fun remainingLockoutMillis(metadata: VaultMetadata, wallNow: Long, monotonicNow: MonotonicTime): Long {
    if (metadata.lockedOutUntilEpochMillis <= 0) return 0
    // Clamped so a damaged duration can neither throw (an empty coerceIn range) nor lock for longer than the policy allows.
    val duration = metadata.lockoutDurationMillis.coerceIn(0, Backoff.MAX_LOCKOUT_MILLIS)
    if (metadata.isLockoutMeasuredBy(monotonicNow)) {
        val elapsed = monotonicNow.elapsedMillis - metadata.lockoutStartedElapsedMillis
        return (duration - elapsed).coerceIn(0, duration)
    }
    // The monotonic clock restarts at every boot, so after a reboot (or with metadata from a version
    // that didn't record it) only the wall clock can tell how much time has passed. Clamping means a
    // clock that was moved back never shows more than the lockout's own length.
    val longest = if (metadata.lockoutBootId == null) Backoff.MAX_LOCKOUT_MILLIS else duration
    return (metadata.lockedOutUntilEpochMillis - wallNow).coerceIn(0, longest)
}

/**
 * True if the lockout started in the current boot, so the monotonic clock can measure it. Uptime
 * lower than at the start proves a reboot even if the platform can't identify boots (empty IDs).
 */
internal fun VaultMetadata.isLockoutMeasuredBy(now: MonotonicTime): Boolean =
    lockoutBootId == now.bootId && now.elapsedMillis >= lockoutStartedElapsedMillis

/** Counts one more failure and starts the lockout it earns, if any. */
internal fun VaultMetadata.withFailedAttempt(wallNow: Long, monotonicNow: MonotonicTime): VaultMetadata {
    val attempts = failedAttempts + 1
    return copy(failedAttempts = attempts).withLockout(Backoff.lockoutMillisAfter(attempts), wallNow, monotonicNow)
}

/** Forgets all failures, after the right passphrase. */
internal fun VaultMetadata.withoutFailedAttempts(): VaultMetadata = copy(failedAttempts = 0).withoutLockout()

/** Records a lockout of [durationMillis] starting now, on both clocks. */
internal fun VaultMetadata.withLockout(durationMillis: Long, wallNow: Long, monotonicNow: MonotonicTime): VaultMetadata =
    if (durationMillis <= 0) {
        withoutLockout()
    } else {
        copy(
            lockedOutUntilEpochMillis = wallNow + durationMillis,
            lockoutBootId = monotonicNow.bootId,
            lockoutStartedElapsedMillis = monotonicNow.elapsedMillis,
            lockoutDurationMillis = durationMillis,
        )
    }

private fun VaultMetadata.withoutLockout(): VaultMetadata = copy(
    lockedOutUntilEpochMillis = 0,
    lockoutBootId = null,
    lockoutStartedElapsedMillis = 0,
    lockoutDurationMillis = 0,
)
