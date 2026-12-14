@file:OptIn(ExperimentalForeignApi::class)

package com.roywatson.kmm_room_sqlcipher

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import platform.darwin.sysctlbyname
import platform.posix.CLOCK_MONOTONIC_RAW
import platform.posix.clock_gettime_nsec_np
import platform.posix.size_tVar

/** iOS needs no context. From Swift: `PetLogVault(context: PlatformContext())`. */
public actual class PlatformContext

internal actual fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

/** CLOCK_MONOTONIC_RAW keeps counting during sleep and ignores every clock adjustment. */
internal actual fun monotonicNow(context: PlatformContext): MonotonicTime =
    MonotonicTime(
        bootId = bootSessionId(),
        elapsedMillis = (clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW.convert()) / 1_000_000u).toLong(),
    )

/** A UUID that changes at every boot. (kern.boottime won't do: it moves when the clock is changed.) */
private fun bootSessionId(): String = memScoped {
    val capacity = 64
    val buffer = allocArray<ByteVar>(capacity)
    val size = alloc<size_tVar>().apply { value = capacity.convert() }
    if (sysctlbyname("kern.bootsessionuuid", buffer, size.ptr, null, 0u) == 0) buffer.toKString() else ""
}
