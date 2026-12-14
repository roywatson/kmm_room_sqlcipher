package com.roywatson.kmm_room_sqlcipher

import platform.Foundation.NSThread

internal actual fun currentThreadKey(): Any = NSThread.currentThread
