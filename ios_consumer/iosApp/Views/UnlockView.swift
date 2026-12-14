import SwiftUI

struct UnlockView: View {
    let isCreating: Bool

    @Environment(VaultModel.self) private var vault
    @State private var passphrase = ""
    @State private var confirmation = ""
    @State private var confirmErase = false
    @FocusState private var focusedField: Field?

    private enum Field { case passphrase, confirmation }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Spacer()
            Text(isCreating ? "Create your vault" : "Unlock your vault")
                .font(.largeTitle.bold())
            Text(isCreating
                 ? "Choose a passphrase of at least \(VaultModel.minimumPassphraseLength) characters. It can't be recovered, so keep it safe."
                 : "Your pet log is encrypted on this device.")
                .foregroundStyle(.secondary)

            SecureField("Passphrase", text: $passphrase)
                .textContentType(isCreating ? .newPassword : .password)
                .focused($focusedField, equals: .passphrase)
                .submitLabel(isCreating ? .next : .go)
                .onSubmit { isCreating ? (focusedField = .confirmation) : submit() }
                .textFieldStyle(.roundedBorder)

            if isCreating {
                SecureField("Confirm passphrase", text: $confirmation)
                    .textContentType(.newPassword)
                    .focused($focusedField, equals: .confirmation)
                    .submitLabel(.go)
                    .onSubmit(submit)
                    .textFieldStyle(.roundedBorder)
            }

            if let error = vault.error {
                ErrorMessage(error: error) { vault.error = nil }
            }

            Button(action: submit) {
                Group {
                    if vault.isWorking {
                        ProgressView()
                    } else {
                        Text(isCreating ? "Create vault" : "Unlock")
                    }
                }
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            .disabled(passphrase.isEmpty || vault.isWorking || isLockedOut)

            if !isCreating {
                Button("Forgot passphrase?") { confirmErase = true }
                    .frame(maxWidth: .infinity)
            }
            Spacer()
        }
        .padding(24)
        .onAppear { focusedField = .passphrase }
        .confirmationDialog("Erase vault?", isPresented: $confirmErase, titleVisibility: .visible) {
            Button("Erase", role: .destructive) {
                Task { await vault.erase() }
            }
        } message: {
            Text("This permanently deletes every pet in the log. There is no way to recover a forgotten passphrase.")
        }
    }

    private var isLockedOut: Bool {
        if case .lockedOut(let until, _) = vault.error { return until > .now }
        return false
    }

    private func submit() {
        guard !passphrase.isEmpty, !vault.isWorking, !isLockedOut else { return }
        // Clear the fields straight away so the passphrase lives in view state as briefly as possible.
        let secret = passphrase
        let confirmed = confirmation
        passphrase = ""
        confirmation = ""
        Task {
            if isCreating {
                await vault.create(passphrase: secret, confirmation: confirmed)
            } else {
                await vault.unlock(passphrase: secret)
            }
        }
    }
}

private struct ErrorMessage: View {
    let error: UnlockError
    let onLockoutEnded: () -> Void

    private static let damagedHint = "If you're sure the passphrase is right, the database file may be damaged."

    var body: some View {
        Group {
            switch error {
            case .passphraseTooShort(let minimum):
                Text("Use at least \(minimum) characters.")
            case .passphrasesDiffer:
                Text("The passphrases don't match.")
            case .wrongPassphrase:
                Text("Wrong passphrase.")
            case .lockedOut(let until, let mayBeDamaged):
                TimelineView(.periodic(from: .now, by: 1)) { context in
                    let seconds = max(0, Int(until.timeIntervalSince(context.date).rounded(.up)))
                    Text("Too many attempts. Try again in \(seconds) s." + (mayBeDamaged ? " \(Self.damagedHint)" : ""))
                        .onChange(of: seconds == 0) { _, ended in
                            if ended { onLockoutEnded() }
                        }
                }
            case .keyUnavailable:
                Text("This device's key is gone, so the vault can't be opened. Erase it to start over.")
            case .failed(let reason):
                Text(reason.message)
            }
        }
        .font(.callout)
        .foregroundStyle(.red)
    }
}

#Preview("Unlock") {
    UnlockView(isCreating: false)
        .environment(VaultModel())
}
