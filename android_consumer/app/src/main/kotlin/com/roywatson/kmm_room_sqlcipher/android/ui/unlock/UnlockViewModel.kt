package com.roywatson.kmm_room_sqlcipher.android.ui.unlock

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.roywatson.kmm_room_sqlcipher.vault.CreateResult
import com.roywatson.kmm_room_sqlcipher.vault.EraseResult
import com.roywatson.kmm_room_sqlcipher.vault.PetLogVault
import com.roywatson.kmm_room_sqlcipher.vault.UnlockResult
import com.roywatson.kmm_room_sqlcipher.vault.VaultFailure
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface UnlockError {
    data class PassphraseTooShort(val minimumLength: Int) : UnlockError
    data object PassphrasesDiffer : UnlockError
    data object WrongPassphrase : UnlockError

    /** [mayBeDamaged]: after this many failures the database, not the passphrase, may be the problem. */
    data class LockedOut(val untilEpochMillis: Long, val mayBeDamaged: Boolean = false) : UnlockError
    data object KeyUnavailable : UnlockError
    data class Failed(val reason: VaultFailure) : UnlockError
}

data class UnlockUiState(
    val isWorking: Boolean = false,
    val error: UnlockError? = null,
)

/**
 * Turns passphrase submissions into vault calls. Passphrases arrive as [CharArray]s; the vault
 * wipes them, and this class wipes any it does not pass on.
 */
class UnlockViewModel(private val vault: PetLogVault) : ViewModel() {
    private val _uiState = MutableStateFlow(UnlockUiState())
    val uiState: StateFlow<UnlockUiState> = _uiState.asStateFlow()

    fun create(passphrase: CharArray, confirmation: CharArray) {
        val matches = passphrase.contentEquals(confirmation)
        confirmation.fill('\u0000')
        if (!matches) {
            passphrase.fill('\u0000')
            _uiState.update { it.copy(error = UnlockError.PassphrasesDiffer) }
            return
        }
        perform {
            when (val result = vault.create(passphrase)) {
                // The app locked the vault while it was opening; it exists and the unlock screen shows.
                is CreateResult.Success, CreateResult.Interrupted -> null
                is CreateResult.PassphraseTooShort -> UnlockError.PassphraseTooShort(result.minimumLength)
                is CreateResult.Failed -> UnlockError.Failed(result.reason)
            }
        }
    }

    fun unlock(passphrase: CharArray) = perform {
        when (val result = vault.unlock(passphrase)) {
            is UnlockResult.Success -> null
            is UnlockResult.WrongPassphrase ->
                if (result.lockedOutForMillis > 0) {
                    UnlockError.LockedOut(System.currentTimeMillis() + result.lockedOutForMillis, result.databaseMayBeDamaged)
                } else {
                    UnlockError.WrongPassphrase
                }
            is UnlockResult.LockedOut -> UnlockError.LockedOut(System.currentTimeMillis() + result.retryAfterMillis)
            UnlockResult.KeyUnavailable -> UnlockError.KeyUnavailable
            // The app locked the vault mid-unlock (it went to the background): not an error.
            UnlockResult.Interrupted -> null
            is UnlockResult.Failed -> UnlockError.Failed(result.reason)
        }
    }

    fun erase() = perform {
        when (val result = vault.erase()) {
            EraseResult.Success -> null
            // The vault's state shows what is left; the user can simply try again.
            is EraseResult.Failed -> UnlockError.Failed(result.reason)
        }
    }

    fun clearError() = _uiState.update { it.copy(error = null) }

    /** Shows a lockout that was recorded on disk, e.g. before the app was restarted. */
    fun showLockout(untilEpochMillis: Long?) {
        if (untilEpochMillis != null && untilEpochMillis > System.currentTimeMillis()) {
            _uiState.update {
                // The vault's state can arrive after the result that started this lockout: keep its hint.
                val mayBeDamaged = (it.error as? UnlockError.LockedOut)?.mayBeDamaged ?: false
                it.copy(error = UnlockError.LockedOut(untilEpochMillis, mayBeDamaged))
            }
        }
    }

    private fun perform(action: suspend () -> UnlockError?) {
        if (_uiState.value.isWorking) return
        _uiState.value = UnlockUiState(isWorking = true)
        viewModelScope.launch {
            _uiState.value = UnlockUiState(isWorking = false, error = action())
        }
    }
}
