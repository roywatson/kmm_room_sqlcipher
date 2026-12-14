import PetLogKit

extension VaultFailure {
    /// The library only says what failed; the wording is the app's. (Kotlin exports enum entries in
    /// lowercase, and as class properties, so the `switch` needs a `default`.)
    var message: String {
        switch self {
        case .alreadyexists:
            "A vault already exists on this device."
        case .novault:
            "There is no vault on this device."
        case .alreadyunlocked:
            "The vault is already open."
        case .metadataunreadable:
            "The vault can't be read right now. Make sure the device is unlocked and try again."
        case .metadataunsupported:
            "This vault was made by a newer version of the app, or its settings file is damaged. Update the app; if that doesn't help, the vault can only be erased."
        case .databasemissing:
            "The vault's database file is missing. Erase the vault to start over."
        case .devicekeytemporarilyunavailable:
            "This device's secure key store isn't available right now. Please try again."
        case .encryptionunavailable:
            "This version of the app can't encrypt data, so the vault was not opened."
        case .storageerror:
            "The vault's files couldn't be read or written. Please try again."
        default:
            "Something went wrong. Please try again."
        }
    }
}
