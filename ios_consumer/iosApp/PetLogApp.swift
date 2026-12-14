import SwiftUI

@main
struct PetLogApp: App {
    @State private var vault = VaultModel()
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(vault)
                // Hide pet data from the app switcher snapshot whenever the app isn't active.
                .overlay {
                    if scenePhase != .active {
                        PrivacyCover()
                    }
                }
        }
        .onChange(of: scenePhase) { _, phase in
            // Lock as soon as the app goes to the background: the key leaves memory and the
            // passphrase is needed again on return.
            if phase == .background {
                vault.lock()
            }
        }
    }
}
