package com.roywatson.kmm_room_sqlcipher

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

/** From Android: `PetLogVault(PlatformContext(context))`. */
public actual class PlatformContext(context: Context) {
    /** Always the application context, so the vault never leaks an Activity. */
    internal val applicationContext: Context = context.applicationContext
}

internal actual fun currentTimeMillis(): Long = System.currentTimeMillis()

internal actual fun monotonicNow(context: PlatformContext): MonotonicTime {
    val bootCount = Settings.Global.getInt(context.applicationContext.contentResolver, Settings.Global.BOOT_COUNT, -1)
    return MonotonicTime(
        bootId = if (bootCount >= 0) bootCount.toString() else "",
        elapsedMillis = SystemClock.elapsedRealtime(),
    )
}
