package com.roywatson.kmm_room_sqlcipher.android.ui.pets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.roywatson.kmm_room_sqlcipher.android.R
import com.roywatson.kmm_room_sqlcipher.android.ui.theme.PetLogTheme
import com.roywatson.kmm_room_sqlcipher.model.Pet
import com.roywatson.kmm_room_sqlcipher.model.Species

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PetListScreen(
    pets: List<Pet>?,
    storageError: Boolean,
    loadFailed: Boolean,
    onRetry: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (Pet) -> Unit,
    onDelete: (Pet) -> Unit,
    onErrorShown: () -> Unit,
    onLock: () -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<Pet?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val storageErrorMessage = stringResource(R.string.error_storage)
    LaunchedEffect(storageError) {
        if (storageError) {
            snackbarHostState.showSnackbar(storageErrorMessage)
            onErrorShown()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.pets_title)) },
                actions = {
                    IconButton(onClick = onLock) {
                        Icon(painterResource(R.drawable.ic_lock), contentDescription = stringResource(R.string.lock))
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.add_pet))
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                pets == null && loadFailed -> Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(R.string.error_load_failed), style = MaterialTheme.typography.bodyLarge)
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
                pets == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                pets.isEmpty() -> Text(
                    text = stringResource(R.string.no_pets),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.align(Alignment.Center),
                )
                else -> LazyColumn {
                    items(pets, key = { it.id }) { pet ->
                        PetRow(pet = pet, onClick = { onEdit(pet) }, onDelete = { pendingDelete = pet })
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    pendingDelete?.let { pet ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.delete_title, pet.name)) },
            confirmButton = {
                TextButton(onClick = { pendingDelete = null; onDelete(pet) }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun PetRow(pet: Pet, onClick: () -> Unit, onDelete: () -> Unit) {
    ListItem(
        onClick = onClick,
        leadingContent = { Text(pet.species.emoji, style = MaterialTheme.typography.headlineSmall) },
        supportingContent = {
            Column {
                Text(stringResource(R.string.pet_summary, pet.species.name, pet.color, pet.age))
                if (pet.note.isNotEmpty()) Text(pet.note, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        trailingContent = {
            IconButton(onClick = onDelete) {
                Icon(painterResource(R.drawable.ic_delete), contentDescription = stringResource(R.string.delete_pet, pet.name))
            }
        },
    ) {
        Text(pet.name)
    }
}

val Species.emoji: String
    get() = when (this) {
        Species.Cat -> "🐱"
        Species.Dog -> "🐶"
        Species.Bird -> "🐦"
        Species.Reptile -> "🦎"
        Species.Other -> "🐾"
    }

@Preview
@Composable
private fun PetListScreenPreview() {
    PetLogTheme {
        PetListScreen(
            pets = listOf(
                Pet(1, "Biscuit", 3, "Ginger", Species.Cat, "Loves boxes"),
                Pet(2, "Rex", 7, "Black", Species.Dog, ""),
            ),
            storageError = false,
            loadFailed = false,
            onRetry = {},
            onAdd = {},
            onEdit = {},
            onDelete = {},
            onErrorShown = {},
            onLock = {},
        )
    }
}
