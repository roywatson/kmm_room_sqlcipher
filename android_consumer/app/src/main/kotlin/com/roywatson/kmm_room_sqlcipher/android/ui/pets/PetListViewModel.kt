package com.roywatson.kmm_room_sqlcipher.android.ui.pets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.roywatson.kmm_room_sqlcipher.model.Pet
import com.roywatson.kmm_room_sqlcipher.vault.PetRepository
import com.roywatson.kmm_room_sqlcipher.vault.PetStorageException
import com.roywatson.kmm_room_sqlcipher.vault.VaultLockedException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/** Lives only as long as one unlocked session (see [UnlockedSession]). */
class PetListViewModel(private val repository: PetRepository) : ViewModel() {
    private val _pets = MutableStateFlow<List<Pet>?>(null)

    /** `null` until the first query returns, so the UI can tell "loading" from "empty". */
    val pets: StateFlow<List<Pet>?> = _pets.asStateFlow()

    private val _storageError = MutableStateFlow(false)

    /** True after a database failure, until the screen has shown it. */
    val storageError: StateFlow<Boolean> = _storageError.asStateFlow()

    private val _loadFailed = MutableStateFlow(false)

    /** True if the pets could not be read at all, so there is nothing to show but a Retry button. */
    val loadFailed: StateFlow<Boolean> = _loadFailed.asStateFlow()

    private var observation: Job? = null

    init {
        observe()
    }

    /** Reads the pets again after [loadFailed]. */
    fun retry() {
        _loadFailed.value = false
        observe()
    }

    private fun observe() {
        observation?.cancel()
        observation = viewModelScope.launch {
            repository.observePets()
                .catch { error ->
                    // VaultLockedException: the screen is about to go away. Anything else is a
                    // PetStorageException (the repository guarantees it): tell the user.
                    if (error is PetStorageException) {
                        if (_pets.value == null) _loadFailed.value = true else _storageError.value = true
                    }
                }
                .collect { _pets.value = it }
        }
    }

    fun errorShown() {
        _storageError.value = false
    }

    /** The vault locked: drop the decrypted pets rather than wait for the garbage collector. */
    override fun onCleared() {
        _pets.value = null
    }

    fun delete(pet: Pet) {
        viewModelScope.launch {
            try {
                repository.delete(pet.id)
            } catch (_: VaultLockedException) {
                // The vault locked first; nothing was deleted and the list is about to go away.
            } catch (_: PetStorageException) {
                _storageError.value = true
            }
        }
    }
}
