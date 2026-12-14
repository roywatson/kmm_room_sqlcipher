package com.roywatson.kmm_room_sqlcipher.model

/** A pet that has been saved to the encrypted log. */
public data class Pet(
    val id: Long,
    val name: String,
    val age: Int,
    val color: String,
    val species: Species,
    val note: String,
) {
    /** The editable fields, to pre-fill an editor or change one of them. */
    public fun toDraft(): PetDraft = PetDraft(name = name, age = age, color = color, species = species, note = note)
}

/** The user-editable fields of a pet, before it has an id. */
public data class PetDraft(
    val name: String,
    val age: Int,
    val color: String,
    val species: Species,
    val note: String,
)
