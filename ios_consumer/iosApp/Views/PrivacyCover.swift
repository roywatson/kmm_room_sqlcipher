import SwiftUI

/// Shown over the app whenever it isn't active, so the app-switcher snapshot shows no pet data.
struct PrivacyCover: View {
    var body: some View {
        ZStack {
            Rectangle().fill(.background)
            Image(systemName: "lock.fill")
                .font(.system(size: 48))
                .foregroundStyle(.secondary)
        }
        .ignoresSafeArea()
    }
}

#Preview {
    PrivacyCover()
}
