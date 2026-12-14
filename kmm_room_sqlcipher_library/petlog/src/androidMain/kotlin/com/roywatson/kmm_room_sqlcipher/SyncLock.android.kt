package com.roywatson.kmm_room_sqlcipher

import java.util.concurrent.locks.ReentrantLock

internal actual class SyncLock actual constructor() {
    private val delegate = ReentrantLock()

    actual fun lock() = delegate.lock()

    actual fun unlock() = delegate.unlock()
}
