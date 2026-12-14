package com.roywatson.kmm_room_sqlcipher.android.ui.pets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import com.roywatson.kmm_room_sqlcipher.vault.PetLogVault
import com.roywatson.kmm_room_sqlcipher.vault.PetRepository
import com.roywatson.kmm_room_sqlcipher.vault.VaultState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The repository of one unlocked session and the [SessionScope] its ViewModels live in. */
class ActiveSession internal constructor(val pets: PetRepository, val scope: SessionScope)

/**
 * Owns the ViewModels of one unlocked session and clears them the moment the vault locks.
 *
 * ViewModels in the Activity's store would live as long as the Activity and keep the last pets
 * they loaded, decrypted, in memory after the vault locked. Here they live in a separate
 * [SessionScope] per session. It survives configuration changes (this class is itself an
 * Activity-scoped ViewModel) but is cleared as soon as the vault leaves the Unlocked state.
 * That is watched here rather than in the UI, because the UI stops collecting while the app is in
 * the background, which is exactly when the vault locks. Composition only reads [current], so it
 * never creates or clears a scope itself.
 */
class UnlockedSession(vault: PetLogVault) : ViewModel() {
    private val _current = MutableStateFlow<ActiveSession?>(null)

    /** The session that is open now, or null while the vault is locked. */
    val current: StateFlow<ActiveSession?> = _current.asStateFlow()

    init {
        viewModelScope.launch {
            vault.state.collect { state ->
                val pets = (state as? VaultState.Unlocked)?.pets
                if (pets !== _current.value?.pets) {
                    end()
                    // A new session gets a new, empty scope.
                    if (pets != null) _current.value = ActiveSession(pets, SessionScope())
                }
            }
        }
    }

    private fun end() {
        _current.value?.scope?.clear() // Calls onCleared() on every ViewModel of the session.
        _current.value = null
    }

    override fun onCleared() = end()
}

/**
 * ViewModel stores for one unlocked session: one for the list, which lasts the whole session, and
 * one for the editor, which lasts one visit to the editor. Without the second, coming back to the
 * editor would find the previous visit's form (a new pet would open pre-filled with the last one).
 */
class SessionScope internal constructor() : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()

    private var editorStore: ViewModelStore? = null

    /** The store of the editor that is open now. Survives configuration changes until [closeEditor]. */
    fun editorOwner(): ViewModelStoreOwner {
        val store = editorStore ?: ViewModelStore().also { editorStore = it }
        return object : ViewModelStoreOwner {
            override val viewModelStore = store
        }
    }

    /** The editor closed (saved, back, or cancelled): drop its ViewModel and the form it held. */
    fun closeEditor() {
        editorStore?.clear()
        editorStore = null
    }

    internal fun clear() {
        closeEditor()
        viewModelStore.clear()
    }
}
