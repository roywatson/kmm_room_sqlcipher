package com.roywatson.kmm_room_sqlcipher.android.ui.unlock

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.roywatson.kmm_room_sqlcipher.android.R
import com.roywatson.kmm_room_sqlcipher.android.ui.theme.PetLogTheme
import com.roywatson.kmm_room_sqlcipher.vault.PetLogVault
import com.roywatson.kmm_room_sqlcipher.vault.VaultFailure
import com.roywatson.kmm_room_sqlcipher.vault.VaultState
import kotlinx.coroutines.delay

@Composable
fun UnlockRoute(vault: PetLogVault, vaultState: VaultState) {
    val viewModel = viewModel { UnlockViewModel(vault) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isCreating = vaultState is VaultState.NoVault
    val persistedLockout = (vaultState as? VaultState.Locked)?.lockedOutUntilEpochMillis
    LaunchedEffect(persistedLockout) { viewModel.showLockout(persistedLockout) }

    UnlockScreen(
        isCreating = isCreating,
        uiState = uiState,
        onCreate = viewModel::create,
        onUnlock = viewModel::unlock,
        onErase = viewModel::erase,
        onLockoutEnded = viewModel::clearError,
    )
}

@Composable
fun UnlockScreen(
    isCreating: Boolean,
    uiState: UnlockUiState,
    onCreate: (passphrase: CharArray, confirmation: CharArray) -> Unit,
    onUnlock: (passphrase: CharArray) -> Unit,
    onErase: () -> Unit,
    onLockoutEnded: () -> Unit,
) {
    // Plain remember, not rememberTextFieldState(): that one is rememberSaveable, which would put
    // the typed passphrase into the Activity's saved instance state (a Bundle the system keeps,
    // and can write to disk, when the app is in the background).
    val passphrase = remember { TextFieldState() }
    val confirmation = remember { TextFieldState() }
    var revealed by remember { mutableStateOf(false) }
    var confirmErase by remember { mutableStateOf(false) }
    val lockedOut = uiState.error is UnlockError.LockedOut

    val submit = {
        // Copy straight from the field's buffer into a CharArray (no String), then clear the field.
        val secret = passphrase.toCharArrayAndClear()
        if (isCreating) onCreate(secret, confirmation.toCharArrayAndClear()) else onUnlock(secret)
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Text(
                text = stringResource(if (isCreating) R.string.unlock_title_create else R.string.unlock_title_unlock),
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = if (isCreating) {
                    stringResource(R.string.unlock_subtitle_create, PetLogVault.MIN_PASSPHRASE_LENGTH)
                } else {
                    stringResource(R.string.unlock_subtitle_unlock)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            PassphraseField(
                state = passphrase,
                label = stringResource(R.string.passphrase),
                revealed = revealed,
                imeAction = if (isCreating) ImeAction.Next else ImeAction.Done,
                trailing = {
                    TextButton(onClick = { revealed = !revealed }) {
                        Text(stringResource(if (revealed) R.string.hide else R.string.show))
                    }
                },
            )
            if (isCreating) {
                PassphraseField(
                    state = confirmation,
                    label = stringResource(R.string.confirm_passphrase),
                    revealed = revealed,
                    imeAction = ImeAction.Done,
                )
            }
            uiState.error?.let { error -> ErrorText(error, onLockoutEnded) }
            Button(
                onClick = submit,
                enabled = !uiState.isWorking && !lockedOut && passphrase.text.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (uiState.isWorking) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(if (isCreating) R.string.create_vault else R.string.unlock))
                }
            }
            if (!isCreating) {
                TextButton(onClick = { confirmErase = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text(stringResource(R.string.forgot_passphrase))
                }
            }
        }
    }

    if (confirmErase) {
        AlertDialog(
            onDismissRequest = { confirmErase = false },
            title = { Text(stringResource(R.string.erase_title)) },
            text = { Text(stringResource(R.string.erase_message)) },
            confirmButton = {
                TextButton(onClick = { confirmErase = false; onErase() }) {
                    Text(stringResource(R.string.erase), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmErase = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun PassphraseField(
    state: TextFieldState,
    label: String,
    revealed: Boolean,
    imeAction: ImeAction,
    trailing: @Composable (() -> Unit)? = null,
) {
    // SecureTextField masks input, blocks copy/cut, and disables keyboard learning.
    OutlinedSecureTextField(
        state = state,
        label = { Text(label) },
        textObfuscationMode = if (revealed) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
        trailingIcon = trailing,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ErrorText(error: UnlockError, onLockoutEnded: () -> Unit) {
    val message = when (error) {
        is UnlockError.PassphraseTooShort -> stringResource(R.string.error_passphrase_too_short, error.minimumLength)
        UnlockError.PassphrasesDiffer -> stringResource(R.string.error_passphrases_differ)
        UnlockError.WrongPassphrase -> stringResource(R.string.error_wrong_passphrase)
        is UnlockError.LockedOut -> {
            var secondsLeft by remember(error) { mutableLongStateOf(error.secondsLeft()) }
            LaunchedEffect(error) {
                while (secondsLeft > 0) {
                    delay(1_000)
                    secondsLeft = error.secondsLeft()
                }
                onLockoutEnded()
            }
            val lockedOut = stringResource(R.string.error_locked_out, secondsLeft.toInt())
            if (error.mayBeDamaged) lockedOut + " " + stringResource(R.string.error_may_be_damaged) else lockedOut
        }
        UnlockError.KeyUnavailable -> stringResource(R.string.error_key_unavailable)
        is UnlockError.Failed -> stringResource(error.reason.messageRes())
    }
    Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@StringRes
private fun VaultFailure.messageRes(): Int = when (this) {
    VaultFailure.AlreadyExists -> R.string.error_already_exists
    VaultFailure.NoVault -> R.string.error_no_vault
    VaultFailure.AlreadyUnlocked -> R.string.error_already_unlocked
    VaultFailure.MetadataUnreadable -> R.string.error_metadata_unreadable
    VaultFailure.MetadataUnsupported -> R.string.error_metadata_unsupported
    VaultFailure.DatabaseMissing -> R.string.error_database_missing
    VaultFailure.DeviceKeyTemporarilyUnavailable -> R.string.error_key_busy
    VaultFailure.EncryptionUnavailable -> R.string.error_encryption_unavailable
    VaultFailure.StorageError -> R.string.error_storage_failed
    VaultFailure.Unknown -> R.string.error_unknown
}

private fun UnlockError.LockedOut.secondsLeft(): Long =
    ((untilEpochMillis - System.currentTimeMillis() + 999) / 1_000).coerceAtLeast(0)

private fun TextFieldState.toCharArrayAndClear(): CharArray {
    val chars = CharArray(text.length) { text[it] }
    clearText()
    return chars
}

@Preview
@Composable
private fun UnlockScreenPreview() {
    PetLogTheme {
        UnlockScreen(
            isCreating = false,
            uiState = UnlockUiState(error = UnlockError.WrongPassphrase),
            onCreate = { _, _ -> },
            onUnlock = {},
            onErase = {},
            onLockoutEnded = {},
        )
    }
}
