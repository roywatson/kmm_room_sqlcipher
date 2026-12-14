import Foundation
import Observation
import PetLogKit

/// Live list of pets for one unlocked session. `VaultModel` owns it and calls `close()` on lock.
@MainActor
@Observable
final class PetListModel {
    private(set) var pets: [Pet] = []
    private(set) var isLoaded = false
    /// Set when the database fails after the pets were shown (not when the vault locks, which ends
    /// the session anyway).
    var storageError = false
    /// Set when the pets could not be read at all, so there is nothing to show but a Retry button.
    private(set) var loadFailed = false

    let repository: PetRepository
    private var subscription: PetsSubscription?
    private var isClosed = false

    init(repository: PetRepository) {
        self.repository = repository
    }

    func start() {
        guard subscription == nil, !isClosed else { return }
        // Kotlin calls both closures on the main thread, but its exported types can't say so.
        // assumeIsolated states it for Swift, and traps if it ever stops being true.
        subscription = repository.watchPets(
            onChange: { [weak self] pets in
                MainActor.assumeIsolated {
                    self?.pets = pets
                    self?.isLoaded = true
                }
            },
            onStorageError: { [weak self] in
                MainActor.assumeIsolated {
                    guard let self else { return }
                    if self.isLoaded { self.storageError = true } else { self.loadFailed = true }
                }
            }
        )
    }

    /// Reads the pets again after `loadFailed`.
    func retry() {
        loadFailed = false
        stop()
        start()
    }

    func stop() {
        subscription?.cancel()
        subscription = nil
    }

    /// The session ended: stop observing and drop the decrypted pets.
    func close() {
        isClosed = true
        stop()
        pets = []
        isLoaded = false
        loadFailed = false
    }

    func delete(_ pet: Pet) async {
        do {
            _ = try await repository.delete(id: pet.id)
        } catch {
            storageError = !error.isVaultLocked
        }
    }
}

extension Error {
    /// True if this is the library's `VaultLockedException`: the vault locked before or during the
    /// call. The repository's only other error is `PetStorageException`, a real database failure.
    var isVaultLocked: Bool {
        (self as NSError).kotlinException is VaultLockedException
    }
}
