package com.roywatson.kmm_room_sqlcipher.android.ui.pets

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

/**
 * Which screen of the unlocked session shows. It lives in the session's store (see [SessionScope]),
 * so it survives rotation, and a new unlock always starts at the list.
 */
class PetsNavigation : ViewModel() {
    /** The pet being edited, [NEW_PET] for a new one, or null while the list shows. */
    var editingId by mutableStateOf<Long?>(null)

    companion object {
        /** Room ids start at 1, so 0 can stand for "a new pet". */
        const val NEW_PET = 0L
    }
}
