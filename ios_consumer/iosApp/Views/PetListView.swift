import SwiftUI
import PetLogKit

struct PetListView: View {
    /// Owned by `VaultModel` for the length of the session; this view only observes it.
    let model: PetListModel
    @Environment(VaultModel.self) private var vault

    @State private var editing: EditorTarget?
    @State private var pendingDelete: Pet?

    var body: some View {
        NavigationStack {
            Group {
                if model.loadFailed {
                    ContentUnavailableView {
                        Label("Couldn't read the pet log", systemImage: "exclamationmark.triangle")
                    } description: {
                        Text("Please try again.")
                    } actions: {
                        Button("Retry") { model.retry() }
                    }
                } else if !model.isLoaded {
                    ProgressView()
                } else if model.pets.isEmpty {
                    ContentUnavailableView("No pets yet", systemImage: "pawprint", description: Text("Tap + to add one."))
                } else {
                    List(model.pets, id: \.id) { pet in
                        Button { editing = .existing(pet) } label: { PetRow(pet: pet) }
                            .foregroundStyle(.primary)
                            .swipeActions {
                                Button("Delete", systemImage: "trash", role: .destructive) { pendingDelete = pet }
                            }
                    }
                }
            }
            .navigationTitle("My pets")
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("Lock", systemImage: "lock.fill") { vault.lock() }
                }
                ToolbarItem(placement: .primaryAction) {
                    Button("Add pet", systemImage: "plus") { editing = .new }
                }
            }
            .sheet(item: $editing) { target in
                PetEditorView(repository: model.repository, pet: target.pet)
            }
            .alert(
                "The pet log couldn't be read or saved. Please try again.",
                isPresented: Binding(get: { model.storageError }, set: { model.storageError = $0 })
            ) {
                Button("OK", role: .cancel) {}
            }
            .confirmationDialog(
                "Delete \(pendingDelete?.name ?? "")?",
                isPresented: Binding(get: { pendingDelete != nil }, set: { if !$0 { pendingDelete = nil } }),
                titleVisibility: .visible,
                presenting: pendingDelete
            ) { pet in
                Button("Delete", role: .destructive) {
                    Task { await model.delete(pet) }
                }
            }
        }
        .onAppear { model.start() }
        .onDisappear { model.stop() }
    }
}

private enum EditorTarget: Identifiable {
    case new
    case existing(Pet)

    var id: Int64 {
        switch self {
        case .new: 0
        case .existing(let pet): pet.id
        }
    }

    var pet: Pet? {
        if case .existing(let pet) = self { return pet }
        return nil
    }
}

private struct PetRow: View {
    let pet: Pet

    var body: some View {
        HStack(spacing: 12) {
            Text(pet.species.emoji).font(.title)
            VStack(alignment: .leading, spacing: 2) {
                Text(pet.name).font(.headline)
                Text("\(pet.species.name) · \(pet.color) · \(pet.age) yr")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                if !pet.note.isEmpty {
                    Text(pet.note)
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                }
            }
        }
    }
}
