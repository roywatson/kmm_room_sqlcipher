import SwiftUI

/// The vault's phase is the navigation: the pet list can't exist without the repository that only
/// an unlocked vault hands out.
struct RootView: View {
    @Environment(VaultModel.self) private var vault

    var body: some View {
        switch vault.phase {
        case .noVault:
            UnlockView(isCreating: true)
        case .locked:
            UnlockView(isCreating: false)
        case .unlocked(let session):
            PetListView(model: session)
                .id(ObjectIdentifier(session))
        }
    }
}
