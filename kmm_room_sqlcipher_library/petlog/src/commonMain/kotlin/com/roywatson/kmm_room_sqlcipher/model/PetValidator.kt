package com.roywatson.kmm_room_sqlcipher.model

/** The fields of a [PetDraft] that can be invalid. */
public enum class PetField { Name, Age, Color, Note }

/** What is wrong with a field. The apps supply the text. */
public enum class FieldError { Required, TooLong, OutOfRange }

/**
 * Validation rules shared by the library and both apps, so the UIs can show the same errors the
 * repository would return.
 */
public object PetValidator {
    public const val NAME_MAX_LENGTH: Int = 50
    public const val COLOR_MAX_LENGTH: Int = 30
    public const val NOTE_MAX_LENGTH: Int = 280
    public const val AGE_MIN: Int = 0
    public const val AGE_MAX: Int = 100

    /** Trims surrounding whitespace from the text fields. */
    public fun normalize(draft: PetDraft): PetDraft = draft.copy(
        name = draft.name.trim(),
        color = draft.color.trim(),
        note = draft.note.trim(),
    )

    /** Returns the problems with [draft], keyed by field. An empty map means the draft is valid. */
    public fun validate(draft: PetDraft): Map<PetField, FieldError> = buildMap {
        val normalized = normalize(draft)
        when {
            normalized.name.isEmpty() -> put(PetField.Name, FieldError.Required)
            normalized.name.length > NAME_MAX_LENGTH -> put(PetField.Name, FieldError.TooLong)
        }
        if (normalized.age !in AGE_MIN..AGE_MAX) put(PetField.Age, FieldError.OutOfRange)
        when {
            normalized.color.isEmpty() -> put(PetField.Color, FieldError.Required)
            normalized.color.length > COLOR_MAX_LENGTH -> put(PetField.Color, FieldError.TooLong)
        }
        if (normalized.note.length > NOTE_MAX_LENGTH) put(PetField.Note, FieldError.TooLong)
    }
}
