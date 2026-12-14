package com.roywatson.kmm_room_sqlcipher.data

import androidx.room3.Entity
import androidx.room3.PrimaryKey
import com.roywatson.kmm_room_sqlcipher.model.Pet
import com.roywatson.kmm_room_sqlcipher.model.PetDraft
import com.roywatson.kmm_room_sqlcipher.model.Species

/** Room row for a pet. Kept internal so the public API only exposes [Pet]. */
@Entity(tableName = "pets")
internal data class PetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val age: Int,
    val color: String,
    /** Room stores enums by name, so reordering [Species] never corrupts existing rows. */
    val species: Species,
    val note: String,
)

internal fun PetEntity.toPet(): Pet = Pet(id = id, name = name, age = age, color = color, species = species, note = note)

internal fun PetDraft.toEntity(id: Long = 0): PetEntity =
    PetEntity(id = id, name = name, age = age, color = color, species = species, note = note)
