package com.roywatson.kmm_room_sqlcipher.android.ui.pets

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.roywatson.kmm_room_sqlcipher.android.ui.pets.PetsNavigation.Companion.NEW_PET
import com.roywatson.kmm_room_sqlcipher.vault.PetRepository

/**
 * List and editor for one unlocked session. The ViewModels live in [session] (see
 * [UnlockedSession]), so they are cleared when the vault locks and a new unlock never reuses state
 * from a previous session. The editor's ViewModel is also cleared every time the editor closes.
 */
@Composable
fun PetsRoute(repository: PetRepository, session: SessionScope, onLock: () -> Unit) {
    val navigation = viewModel(session, key = "navigation") { PetsNavigation() }
    val closeEditor = {
        navigation.editingId = null
        session.closeEditor()
    }

    when (val id = navigation.editingId) {
        null -> {
            val listViewModel = viewModel(session, key = "list") { PetListViewModel(repository) }
            val pets by listViewModel.pets.collectAsStateWithLifecycle()
            val storageError by listViewModel.storageError.collectAsStateWithLifecycle()
            val loadFailed by listViewModel.loadFailed.collectAsStateWithLifecycle()
            PetListScreen(
                pets = pets,
                storageError = storageError,
                loadFailed = loadFailed,
                onRetry = listViewModel::retry,
                onAdd = { navigation.editingId = NEW_PET },
                onEdit = { navigation.editingId = it.id },
                onDelete = listViewModel::delete,
                onErrorShown = listViewModel::errorShown,
                onLock = onLock,
            )
        }
        else -> {
            val editorViewModel = viewModel(session.editorOwner(), key = "editor") {
                PetEditorViewModel(repository, petId = id.takeUnless { it == NEW_PET })
            }
            BackHandler(onBack = closeEditor)
            PetEditorScreen(
                isNew = id == NEW_PET,
                form = editorViewModel.form,
                errors = editorViewModel.errors,
                isSaving = editorViewModel.isSaving,
                storageError = editorViewModel.storageError,
                notFound = editorViewModel.notFound,
                onChange = editorViewModel::update,
                onSave = { editorViewModel.save(onSaved = closeEditor) },
                onBack = closeEditor,
            )
        }
    }
}
