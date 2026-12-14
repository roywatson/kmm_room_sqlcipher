package com.roywatson.kmm_room_sqlcipher

import platform.Foundation.NSRecursiveLock

internal actual class SyncLock actual constructor() {
    private val delegate = NSRecursiveLock()

    actual fun lock() = delegate.lock()

    actual fun unlock() = delegate.unlock()
}
