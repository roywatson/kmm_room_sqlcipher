import SwiftUI
import PetLogKit

/// Add or edit a pet. Validation comes from the shared Kotlin `PetValidator`.
struct PetEditorView: View {
    let repository: PetRepository
    /// `nil` when adding a new pet.
    let pet: Pet?

    @Environment(\.dismiss) private var dismiss
    @State private var name: String
    @State private var age: String
    @State private var color: String
    @State private var species: Species
    @State private var note: String
    @State private var errors: [PetField: FieldError] = [:]
    @State private var showErrors = false
    @State private var isSaving = false
    @State private var storageError = false
    /// The pet was deleted while the editor was open, so there is nothing left to save.
    @State private var notFound = false

    /// The fields start from `pet` here rather than in `onAppear`, which can run again and would
    /// then overwrite what the user typed.
    init(repository: PetRepository, pet: Pet?) {
        self.repository = repository
        self.pet = pet
        _name = State(initialValue: pet?.name ?? "")
        _age = State(initialValue: pet.map { String($0.age) } ?? "")
        _color = State(initialValue: pet?.color ?? "")
        _species = State(initialValue: pet?.species ?? .cat)
        _note = State(initialValue: pet?.note ?? "")
    }

    var body: some View {
        NavigationStack {
            Form {
                if storageError {
                    Text("The pet log couldn't be saved. Please try again.")
                        .foregroundStyle(.red)
                }
                if notFound {
                    Text("This pet no longer exists, so your changes can't be saved.")
                        .foregroundStyle(.red)
                }
                Section {
                    LabeledField("Name", text: $name, error: errors[.name])
                        .textInputAutocapitalization(.words)
                    // An empty age reaches the validator as -1 (out of range); say "Required" like the other fields.
                    LabeledField("Age (years)", text: $age, error: errors[.age].map { age.isEmpty ? .required : $0 })
                        .keyboardType(.numberPad)
                    LabeledField("Color", text: $color, error: errors[.color])
                        .textInputAutocapitalization(.words)
                    Picker("Species", selection: $species) {
                        ForEach(Species.entries, id: \.self) { species in
                            Text(species.label).tag(species)
                        }
                    }
                }
                Section("Note (optional)") {
                    TextField("Note", text: $note, axis: .vertical)
                        .lineLimit(3...6)
                    if let error = errors[.note] {
                        Text(message(for: error)).font(.footnote).foregroundStyle(.red)
                    }
                }
            }
            .navigationTitle(pet == nil ? "New pet" : "Edit pet")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save", action: save).disabled(isSaving || notFound)
                }
            }
            .onChange(of: draft) { _, newDraft in
                if showErrors { errors = PetValidator.shared.validate(draft: newDraft) }
            }
        }
    }

    /// Age stays text while editing so the field can be empty; -1 makes an empty age invalid.
    private var draft: PetDraft {
        PetDraft(name: name, age: Int32(age) ?? -1, color: color, species: species, note: note)
    }

    private func save() {
        isSaving = true
        storageError = false
        Task {
            defer { isSaving = false }
            let result: SaveResult
            do {
                if let pet {
                    result = try await repository.update(id: pet.id, draft: draft)
                } else {
                    result = try await repository.add(draft: draft)
                }
            } catch {
                // VaultLockedException: the sheet disappears with the list. Otherwise the database failed.
                storageError = !error.isVaultLocked
                return
            }
            switch result {
            case is SaveResult.Saved:
                dismiss()
            case let invalid as SaveResult.Invalid:
                showErrors = true
                errors = invalid.errors
            case is SaveResult.NotFound:
                notFound = true
            default:
                break
            }
        }
    }
}

private struct LabeledField: View {
    let title: String
    @Binding var text: String
    let error: FieldError?

    init(_ title: String, text: Binding<String>, error: FieldError?) {
        self.title = title
        self._text = text
        self.error = error
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            TextField(title, text: $text)
            if let error {
                Text(message(for: error)).font(.footnote).foregroundStyle(.red)
            }
        }
    }
}

private func message(for error: FieldError) -> String {
    switch error {
    case .required: "Required"
    case .toolong: "Too long" // Kotlin exports `TooLong` as `toolong`.
    default: "Enter 0 to 100"
    }
}
