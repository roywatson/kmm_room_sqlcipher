import Foundation
import Observation
import PetLogKit

/// Swift-side view of the vault's state. The session's list model (and the repository it holds)
/// only exists while unlocked.
enum VaultPhase {
    case noVault
    case locked
    case unlocked(PetListModel)
}

enum UnlockError: Equatable {
    case passphraseTooShort(Int)
    case passphrasesDiffer
    case wrongPassphrase
    /// `mayBeDamaged`: after this many failures the database, not the passphrase, may be the problem.
    case lockedOut(until: Date, mayBeDamaged: Bool = false)
    case keyUnavailable
    case failed(VaultFailure)
}

/// Wraps the Kotlin `PetLogVault` for SwiftUI.
@MainActor
@Observable
final class VaultModel {
    private(set) var phase: VaultPhase = .noVault
    private(set) var isWorking = false
    var error: UnlockError?

    static let minimumPassphraseLength = Int(PetLogVault.companion.MIN_PASSPHRASE_LENGTH)

    private let vault = PetLogVault(context: PlatformContext())

    init() {
        refreshPhase()
    }

    func create(passphrase: String, confirmation: String) async {
        guard passphrase == confirmation else {
            error = .passphrasesDiffer
            return
        }
        await perform {
            let result = try await self.vault.create(passphrase: passphrase.kotlinCharArray())
            switch result {
            case is CreateResult.Success, is CreateResult.Interrupted:
                // The vault's own state is the truth: lock() may have run while we were awaiting.
                self.refreshPhase()
                return nil
            case let tooShort as CreateResult.PassphraseTooShort:
                return .passphraseTooShort(Int(tooShort.minimumLength))
            case let failed as CreateResult.Failed:
                return .failed(failed.reason)
            default:
                return .failed(.unknown)
            }
        }
    }

    func unlock(passphrase: String) async {
        await perform {
            let result = try await self.vault.unlock(passphrase: passphrase.kotlinCharArray())
            switch result {
            case is UnlockResult.Success, is UnlockResult.Interrupted:
                // Interrupted: the app locked the vault mid-unlock (it went to the background).
                // Either way the vault's own state is the truth: lock() may have run while we
                // were awaiting, and must win.
                self.refreshPhase()
                return nil
            case let wrong as UnlockResult.WrongPassphrase:
                return wrong.lockedOutForMillis > 0
                    ? .lockedOut(
                        until: Date(timeIntervalSinceNow: Double(wrong.lockedOutForMillis) / 1000),
                        mayBeDamaged: wrong.databaseMayBeDamaged
                    )
                    : .wrongPassphrase
            case let lockedOut as UnlockResult.LockedOut:
                return .lockedOut(until: Date(timeIntervalSinceNow: Double(lockedOut.retryAfterMillis) / 1000))
            case is UnlockResult.KeyUnavailable:
                return .keyUnavailable
            case let failed as UnlockResult.Failed:
                return .failed(failed.reason)
            default:
                return .failed(.unknown)
            }
        }
    }

    /// Locks the vault (also stopping an unlock that is still deriving the key) and drops the
    /// session's decrypted pets.
    func lock() {
        vault.lock()
        refreshPhase()
    }

    func erase() async {
        await perform {
            let result = try await self.vault.erase()
            // Whatever happened, the vault's state shows what is left on disk.
            self.refreshPhase()
            if let failed = result as? EraseResult.Failed {
                return .failed(failed.reason)
            }
            return nil
        }
    }

    private func perform(_ action: @escaping () async throws -> UnlockError?) async {
        guard !isWorking else { return }
        isWorking = true
        defer { isWorking = false }
        do {
            error = try await action()
        } catch {
            // The vault reports failures as results; only cancellation ends up here.
            self.error = .failed(.unknown)
        }
    }

    private func refreshPhase() {
        let state = vault.currentState
        // Leaving (or replacing) a session: stop observing and clear its pets now, not whenever
        // SwiftUI gets round to releasing the views.
        if case .unlocked(let session) = phase,
           (state as? VaultState.Unlocked)?.pets !== session.repository {
            session.close()
        }
        switch state {
        case let unlocked as VaultState.Unlocked:
            if case .unlocked(let session) = phase, session.repository === unlocked.pets { return }
            phase = .unlocked(PetListModel(repository: unlocked.pets))
        case let locked as VaultState.Locked:
            phase = .locked
            if let until = locked.lockedOutUntilEpochMillis {
                var mayBeDamaged = false
                if case .lockedOut(_, let hint) = error { mayBeDamaged = hint }
                error = .lockedOut(
                    until: Date(timeIntervalSince1970: Double(until.int64Value) / 1000),
                    mayBeDamaged: mayBeDamaged
                )
            }
        default:
            phase = .noVault
        }
    }
}

private extension String {
    /// Copies the passphrase's UTF-16 code units into a Kotlin `CharArray`, which the vault wipes
    /// after use. (Swift `String` itself is immutable and can't be wiped; see the README.)
    func kotlinCharArray() -> KotlinCharArray {
        var units = Array(utf16)
        defer { units.withUnsafeMutableBufferPointer { $0.update(repeating: 0) } }
        let chars = KotlinCharArray(size: Int32(units.count))
        for (index, unit) in units.enumerated() {
            chars.set(index: Int32(index), value: unit)
        }
        return chars
    }
}
