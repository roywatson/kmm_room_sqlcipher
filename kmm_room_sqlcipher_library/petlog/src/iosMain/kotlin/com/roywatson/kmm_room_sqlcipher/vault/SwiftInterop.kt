package com.roywatson.kmm_room_sqlcipher.vault

import com.roywatson.kmm_room_sqlcipher.model.Pet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/*
 * Small, dependency-free bridges for Swift. Extensions on Kotlin classes are exported as
 * Objective-C category methods, so Swift calls them like normal methods:
 *
 *     let subscription = repository.watchPets(
 *         onChange: { pets in ... },
 *         onStorageError: { ... }
 *     )
 *     subscription.cancel()
 */

/** A handle to a running observation. Call [cancel] to stop it. */
public class PetsSubscription internal constructor(private val scope: CoroutineScope) {
    /** Stops the observation. Safe to call more than once. */
    public fun cancel(): Unit = scope.cancel()
}

/**
 * Calls [onChange] with the current pets and after every change. If the database fails, calls
 * [onStorageError] once and the observation ends. Both callbacks run on the main thread.
 *
 * The observation ends quietly when the vault locks. No exception is passed on, because a Kotlin
 * exception must never cross into Swift.
 */
public fun PetRepository.watchPets(
    onChange: (List<Pet>) -> Unit,
    onStorageError: () -> Unit,
): PetsSubscription {
    val scope = MainScope()
    observePets()
        .onEach(onChange)
        .catch { error -> if (error is PetStorageException) onStorageError() }
        .launchIn(scope)
    return PetsSubscription(scope)
}

