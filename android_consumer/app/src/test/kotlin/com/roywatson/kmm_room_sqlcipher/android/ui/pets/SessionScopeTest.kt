package com.roywatson.kmm_room_sqlcipher.android.ui.pets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SessionScopeTest {
    /** Stands in for the editor's or the list's ViewModel, which need an unlocked vault. */
    private class FormViewModel : ViewModel() {
        var text = ""
        var cleared = false

        override fun onCleared() {
            cleared = true
        }
    }

    private val scope = SessionScope()

    /** What viewModel(owner, key) does in the UI. */
    private fun formIn(owner: ViewModelStoreOwner): FormViewModel =
        ViewModelProvider.create(owner, viewModelFactory { initializer { FormViewModel() } })["form", FormViewModel::class]

    private fun navigation(): PetsNavigation =
        ViewModelProvider.create(scope, viewModelFactory { initializer { PetsNavigation() } })["navigation", PetsNavigation::class]

    @Test
    fun theOpenEditorKeepsItsFormAcrossRecreation() {
        val form = formIn(scope.editorOwner()).apply { text = "Biscuit" }
        // A rotation asks for the owner and the ViewModel again.
        assertSame(form, formIn(scope.editorOwner()))
        assertFalse(form.cleared)
    }

    /** Regression test for "Add pet" opening with the previous pet's data. */
    @Test
    fun aNewEditorVisitStartsWithAFreshForm() {
        val first = formIn(scope.editorOwner()).apply { text = "Biscuit" }
        scope.closeEditor()
        assertTrue(first.cleared)

        val second = formIn(scope.editorOwner())
        assertNotSame(first, second)
        assertEquals("", second.text)
    }

    @Test
    fun closingTheEditorKeepsTheList() {
        val list = formIn(scope)
        formIn(scope.editorOwner())
        scope.closeEditor()
        assertFalse(list.cleared)
        assertSame(list, formIn(scope))
    }

    @Test
    fun lockingClearsTheListAndTheEditor() {
        val list = formIn(scope)
        val editor = formIn(scope.editorOwner())
        scope.clear()
        assertTrue(list.cleared)
        assertTrue(editor.cleared)
    }

    @Test
    fun navigationLastsForTheSessionOnly() {
        navigation().editingId = PetsNavigation.NEW_PET
        assertEquals(PetsNavigation.NEW_PET, navigation().editingId)
        scope.clear()
        assertNull(navigation().editingId)
    }
}
