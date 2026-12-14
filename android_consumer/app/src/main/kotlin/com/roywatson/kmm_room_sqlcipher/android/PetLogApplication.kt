package com.roywatson.kmm_room_sqlcipher.android

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.roywatson.kmm_room_sqlcipher.PlatformContext
import com.roywatson.kmm_room_sqlcipher.vault.PetLogVault

class PetLogApplication : Application() {
    /** One vault per process. Manual DI keeps the focus on the library. */
    lateinit var vault: PetLogVault
        private set

    override fun onCreate() {
        super.onCreate()
        vault = PetLogVault(PlatformContext(this))

        // Lock as soon as the app is no longer visible: the key leaves memory and the user must
        // enter the passphrase again when they come back.
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) = vault.lock()
        })
    }
}
