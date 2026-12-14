package com.roywatson.kmm_room_sqlcipher

/**
 * What the library needs from the host platform: an Android `Context` on Android, nothing on iOS.
 */
public expect class PlatformContext

/** Wall-clock time. The user can change it, so the lockout relies on it only after a reboot. */
internal expect fun currentTimeMillis(): Long

/**
 * Time since the device started, including sleep. Changing the date and time doesn't affect it, but
 * it restarts at every boot, so two readings are only comparable if their [bootId] is the same.
 * [bootId] is empty if the platform doesn't say which boot this is.
 */
internal data class MonotonicTime(val bootId: String, val elapsedMillis: Long)

internal expect fun monotonicNow(context: PlatformContext): MonotonicTime
