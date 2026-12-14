import PetLogKit
import XCTest

/// Runs the vault inside the real app, where the Keychain works. The library's own iOS tests run in
/// a bare process without Keychain access and use an in-memory device key instead.
///
/// The vault lives in the app's own container, so this must never touch one that is already there.
@MainActor
final class KeychainVaultTests: XCTestCase {
    private var createdVault: PetLogVault?

    override func tearDown() async throws {
        // Only ever erases what this test created.
        if let vault = createdVault {
            _ = try await vault.erase()
            createdVault = nil
        }
    }

    func testCreateLockUnlockAndEraseWithTheRealKeychain() async throws {
        let vault = PetLogVault(context: PlatformContext())
        guard vault.currentState is VaultState.NoVault else {
            throw XCTSkip("This app already has a vault; not touching it. Erase it or use another simulator.")
        }

        let created = try await vault.create(passphrase: chars("correct horse"))
        XCTAssertTrue(created is CreateResult.Success, "\(created)")
        createdVault = vault
        vault.lock()
        XCTAssertTrue(vault.currentState is VaultState.Locked)

        let wrong = try await vault.unlock(passphrase: chars("wrong passphrase"))
        XCTAssertEqual((wrong as? UnlockResult.WrongPassphrase)?.failedAttempts, 1, "\(wrong)")

        // A new vault object, as after an app restart, has to get the secret back from the Keychain.
        let reopened = PetLogVault(context: PlatformContext())
        let unlocked = try await reopened.unlock(passphrase: chars("correct horse"))
        XCTAssertTrue(unlocked is UnlockResult.Success, "\(unlocked)")
        reopened.lock()

        let erased = try await reopened.erase()
        XCTAssertTrue(erased is EraseResult.Success, "\(erased)")
        XCTAssertTrue(reopened.currentState is VaultState.NoVault)
    }

    private func chars(_ text: String) -> KotlinCharArray {
        let units = Array(text.utf16)
        let chars = KotlinCharArray(size: Int32(units.count))
        for (index, unit) in units.enumerated() {
            chars.set(index: Int32(index), value: unit)
        }
        return chars
    }
}
