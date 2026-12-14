import PetLogKit

extension Species {
    var emoji: String {
        switch self {
        case .cat: "🐱"
        case .dog: "🐶"
        case .bird: "🐦"
        case .reptile: "🦎"
        default: "🐾"
        }
    }

    var label: String { "\(emoji)  \(name)" }
}
