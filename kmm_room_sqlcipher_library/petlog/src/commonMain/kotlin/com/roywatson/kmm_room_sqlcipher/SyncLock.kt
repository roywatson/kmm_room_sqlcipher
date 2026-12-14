package com.roywatson.kmm_room_sqlcipher

/**
 * A plain blocking lock, for the few places where a coroutine Mutex can't be used because the
 * caller must not suspend (for example [com.roywatson.kmm_room_sqlcipher.vault.PetLogVault.lock],
 * which apps call from a lifecycle callback). Hold it only for short, non-suspending work.
 */
internal expect class SyncLock() {
    fun lock()

    fun unlock()
}

internal inline fun <T> SyncLock.runLocked(block: () -> T): T {
    lock()
    try {
        return block()
    } finally {
        unlock()
    }
}
