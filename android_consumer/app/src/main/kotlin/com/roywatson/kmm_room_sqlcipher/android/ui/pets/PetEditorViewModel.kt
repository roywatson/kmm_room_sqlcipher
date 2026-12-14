package com.roywatson.kmm_room_sqlcipher.android.ui.pets

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.roywatson.kmm_room_sqlcipher.model.FieldError
import com.roywatson.kmm_room_sqlcipher.model.PetDraft
import com.roywatson.kmm_room_sqlcipher.model.PetField
import com.roywatson.kmm_room_sqlcipher.model.PetValidator
import com.roywatson.kmm_room_sqlcipher.model.Species
import com.roywatson.kmm_room_sqlcipher.vault.PetRepository
import com.roywatson.kmm_room_sqlcipher.vault.PetStorageException
import com.roywatson.kmm_room_sqlcipher.vault.SaveResult
import com.roywatson.kmm_room_sqlcipher.vault.VaultLockedException
import kotlinx.coroutines.launch

/** What the form holds. Age stays text while editing so the field can be empty. */
data class PetForm(
    val name: String = "",
    val age: String = "",
    val color: String = "",
    val species: Species = Species.Cat,
    val note: String = "",
) {
    fun toDraft() = PetDraft(name = name, age = age.toIntOrNull() ?: -1, color = color, species = species, note = note)
}

/** [petId] is null for a new pet. Lives for one visit to the editor (see [SessionScope]). */
class PetEditorViewModel(private val repository: PetRepository, private val petId: Long?) : ViewModel() {
    var form by mutableStateOf(PetForm())
        private set

    /** Errors are only shown after the first save attempt, then update live. */
    var errors by mutableStateOf<Map<PetField, FieldError>>(emptyMap())
        private set

    var isSaving by mutableStateOf(false)
        private set

    /** The database failed to load or save the pet (not a lock, which closes the editor anyway). */
    var storageError by mutableStateOf(false)
        private set

    /** The pet no longer exists (deleted elsewhere), so there is nothing to edit or save. */
    var notFound by mutableStateOf(false)
        private set

    private var showErrors = false

    init {
        if (petId != null) {
            viewModelScope.launch {
                try {
                    val pet = repository.get(petId)
                    if (pet == null) {
                        notFound = true
                    } else {
                        form = PetForm(pet.name, pet.age.toString(), pet.color, pet.species, pet.note)
                    }
                } catch (_: VaultLockedException) {
                    // The vault locked first; the editor is about to go away.
                } catch (_: PetStorageException) {
                    storageError = true
                }
            }
        }
    }

    fun update(transform: (PetForm) -> PetForm) {
        form = transform(form)
        if (showErrors) errors = PetValidator.validate(form.toDraft())
    }

    fun save(onSaved: () -> Unit) {
        if (isSaving || notFound) return
        isSaving = true
        storageError = false
        viewModelScope.launch {
            val draft = form.toDraft()
            val result = try {
                if (petId == null) repository.add(draft) else repository.update(petId, draft)
            } catch (_: VaultLockedException) {
                return@launch // The vault locked first; the editor is about to go away.
            } catch (_: PetStorageException) {
                storageError = true
                return@launch
            } finally {
                isSaving = false
            }
            when (result) {
                is SaveResult.Saved -> onSaved()
                is SaveResult.Invalid -> {
                    showErrors = true
                    errors = result.errors
                }
                SaveResult.NotFound -> notFound = true
            }
        }
    }

    /** The editor closed or the vault locked: drop the decrypted form rather than wait for the GC. */
    override fun onCleared() {
        form = PetForm()
        errors = emptyMap()
    }
}
