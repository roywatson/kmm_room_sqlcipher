package com.roywatson.kmm_room_sqlcipher.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.roywatson.kmm_room_sqlcipher.android.ui.pets.PetsRoute
import com.roywatson.kmm_room_sqlcipher.android.ui.pets.UnlockedSession
import com.roywatson.kmm_room_sqlcipher.android.ui.unlock.UnlockRoute
import com.roywatson.kmm_room_sqlcipher.vault.PetLogVault
import com.roywatson.kmm_room_sqlcipher.vault.VaultState

/**
 * The vault's state is the navigation: nothing past the unlock screen can even be composed
 * without the [com.roywatson.kmm_room_sqlcipher.vault.PetRepository] that only an unlocked
 * vault provides.
 */
@Composable
fun PetLogApp(vault: PetLogVault) {
    val state by vault.state.collectAsStateWithLifecycle()
    val sessions = viewModel { UnlockedSession(vault) }
    val session by sessions.current.collectAsStateWithLifecycle()
    when (val current = state) {
        is VaultState.Unlocked -> {
            // For a frame the session may still be catching up with the state; show nothing until it has.
            session?.takeIf { it.pets === current.pets }?.let { active ->
                PetsRoute(repository = active.pets, session = active.scope, onLock = vault::lock)
            }
        }
        VaultState.NoVault, is VaultState.Locked -> UnlockRoute(vault = vault, vaultState = current)
    }
}
