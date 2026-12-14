package com.roywatson.kmm_room_sqlcipher

import com.roywatson.kmm_room_sqlcipher.model.FieldError
import com.roywatson.kmm_room_sqlcipher.model.PetDraft
import com.roywatson.kmm_room_sqlcipher.model.PetField
import com.roywatson.kmm_room_sqlcipher.model.PetValidator
import com.roywatson.kmm_room_sqlcipher.model.Species
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PetValidatorTest {
    private val valid = PetDraft(name = "Biscuit", age = 3, color = "Ginger", species = Species.Cat, note = "Loves boxes")

    @Test
    fun validDraftHasNoErrors() = assertTrue(PetValidator.validate(valid).isEmpty())

    @Test
    fun blankRequiredFieldsAreReported() {
        val errors = PetValidator.validate(valid.copy(name = "  ", color = ""))
        assertEquals(mapOf(PetField.Name to FieldError.Required, PetField.Color to FieldError.Required), errors)
    }

    @Test
    fun lengthAndRangeLimitsAreEnforced() {
        val errors = PetValidator.validate(
            valid.copy(
                name = "n".repeat(PetValidator.NAME_MAX_LENGTH + 1),
                age = PetValidator.AGE_MAX + 1,
                color = "c".repeat(PetValidator.COLOR_MAX_LENGTH + 1),
                note = "x".repeat(PetValidator.NOTE_MAX_LENGTH + 1),
            ),
        )
        assertEquals(
            mapOf(
                PetField.Name to FieldError.TooLong,
                PetField.Age to FieldError.OutOfRange,
                PetField.Color to FieldError.TooLong,
                PetField.Note to FieldError.TooLong,
            ),
            errors,
        )
    }

    @Test
    fun negativeAgeIsOutOfRange() =
        assertEquals(mapOf(PetField.Age to FieldError.OutOfRange), PetValidator.validate(valid.copy(age = -1)))

    @Test
    fun normalizeTrimsText() =
        assertEquals(valid, PetValidator.normalize(valid.copy(name = " Biscuit ", color = "Ginger\n", note = " Loves boxes")))
}
