package com.roywatson.kmm_room_sqlcipher.android.ui.pets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.roywatson.kmm_room_sqlcipher.android.R
import com.roywatson.kmm_room_sqlcipher.android.ui.theme.PetLogTheme
import com.roywatson.kmm_room_sqlcipher.model.FieldError
import com.roywatson.kmm_room_sqlcipher.model.PetField
import com.roywatson.kmm_room_sqlcipher.model.PetValidator
import com.roywatson.kmm_room_sqlcipher.model.Species

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PetEditorScreen(
    isNew: Boolean,
    form: PetForm,
    errors: Map<PetField, FieldError>,
    isSaving: Boolean,
    storageError: Boolean,
    notFound: Boolean,
    onChange: ((PetForm) -> PetForm) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (isNew) R.string.new_pet else R.string.edit_pet)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    TextButton(onClick = onSave, enabled = !isSaving && !notFound) { Text(stringResource(R.string.save)) }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (storageError) {
                Text(stringResource(R.string.error_storage), color = MaterialTheme.colorScheme.error)
            }
            if (notFound) {
                Text(stringResource(R.string.error_pet_not_found), color = MaterialTheme.colorScheme.error)
            }
            FormField(
                value = form.name,
                onValueChange = { value -> onChange { it.copy(name = value) } },
                label = stringResource(R.string.field_name),
                error = errors[PetField.Name],
                capitalization = KeyboardCapitalization.Words,
            )
            FormField(
                value = form.age,
                onValueChange = { value -> onChange { it.copy(age = value.filter(Char::isDigit).take(3)) } },
                label = stringResource(R.string.field_age),
                // An empty age reaches the validator as -1 (out of range); say "Required" like the other fields.
                error = errors[PetField.Age]?.let { if (form.age.isEmpty()) FieldError.Required else it },
                keyboardType = KeyboardType.Number,
            )
            FormField(
                value = form.color,
                onValueChange = { value -> onChange { it.copy(color = value) } },
                label = stringResource(R.string.field_color),
                error = errors[PetField.Color],
                capitalization = KeyboardCapitalization.Words,
            )
            SpeciesPicker(selected = form.species, onSelect = { species -> onChange { it.copy(species = species) } })
            FormField(
                value = form.note,
                onValueChange = { value -> onChange { it.copy(note = value) } },
                label = stringResource(R.string.field_note),
                error = errors[PetField.Note],
                singleLine = false,
                capitalization = KeyboardCapitalization.Sentences,
                supporting = "${form.note.length} / ${PetValidator.NOTE_MAX_LENGTH}",
            )
        }
    }
}

@Composable
private fun FormField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    error: FieldError?,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    singleLine: Boolean = true,
    supporting: String? = null,
) {
    val errorText = error?.let { errorMessage(it) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        isError = error != null,
        supportingText = (errorText ?: supporting)?.let { text -> { Text(text) } },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            capitalization = capitalization,
            imeAction = if (singleLine) ImeAction.Next else ImeAction.Default,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun errorMessage(error: FieldError): String = when (error) {
    FieldError.Required -> stringResource(R.string.error_required)
    FieldError.TooLong -> stringResource(R.string.error_too_long)
    FieldError.OutOfRange -> stringResource(R.string.error_out_of_range, PetValidator.AGE_MIN, PetValidator.AGE_MAX)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeciesPicker(selected: Species, onSelect: (Species) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = "${selected.emoji}  ${selected.name}",
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.field_species)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            Species.entries.forEach { species ->
                DropdownMenuItem(
                    text = { Text("${species.emoji}  ${species.name}") },
                    onClick = {
                        onSelect(species)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Preview
@Composable
private fun PetEditorScreenPreview() {
    PetLogTheme {
        PetEditorScreen(
            isNew = true,
            form = PetForm(name = "Biscuit", age = "3", color = "", species = Species.Cat),
            errors = mapOf(PetField.Color to FieldError.Required),
            isSaving = false,
            storageError = false,
            notFound = false,
            onChange = {},
            onSave = {},
            onBack = {},
        )
    }
}
