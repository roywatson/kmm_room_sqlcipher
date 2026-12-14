package com.roywatson.kmm_room_sqlcipher.vault

/** Where the vault is in its lifecycle. */
public sealed class VaultState {
    /** No vault on this device yet: the app should ask the user to choose a passphrase. */
    public data object NoVault : VaultState()

    /** A vault exists and is locked. [lockedOutUntilEpochMillis] is set during a lockout. */
    public data class Locked(val lockedOutUntilEpochMillis: Long?) : VaultState()

    /** The database is open. Use [pets] to read and write. */
    public data class Unlocked(val pets: PetRepository) : VaultState()
}

/** What [PetLogVault.create] did. */
public sealed class CreateResult {
    /** The vault is open. */
    public data class Success(val pets: PetRepository) : CreateResult()

    /** Nothing was created. */
    public data class PassphraseTooShort(val minimumLength: Int) : CreateResult()

    /**
     * The vault was created, but [PetLogVault.lock] was called before it finished opening, so it
     * is locked. Unlock it with the same passphrase.
     */
    public data object Interrupted : CreateResult()

    /** Creation failed and was rolled back. */
    public data class Failed(val reason: VaultFailure) : CreateResult()
}

/** What [PetLogVault.unlock] did. */
public sealed class UnlockResult {
    /** The vault is open and earlier failures are forgotten. */
    public data class Success(val pets: PetRepository) : UnlockResult()

    /**
     * Wrong passphrase, for the [failedAttempts]th time in a row. [lockedOutForMillis] is greater
     * than 0 once the lockout has started.
     *
     * SQLCipher can't tell a wrong key from a damaged file: both fail the same check on the first
     * page. See [databaseMayBeDamaged].
     */
    public data class WrongPassphrase(val lockedOutForMillis: Long, val failedAttempts: Int) : UnlockResult() {
        /**
         * True after enough failures in a row that the app should mention the other explanation: if
         * the user is sure of the passphrase, the database file may be damaged.
         */
        public val databaseMayBeDamaged: Boolean get() = failedAttempts >= Backoff.FREE_ATTEMPTS
    }

    /** Too many recent failures; try again after [retryAfterMillis]. */
    public data class LockedOut(val retryAfterMillis: Long) : UnlockResult()

    /**
     * The device secret is definitely gone (for example, the Keystore was reset), so the database
     * can never be decrypted again. The only way forward is [PetLogVault.erase]. A key store that
     * only fails for the moment gives [Failed] instead, and the same passphrase can be tried again.
     */
    public data object KeyUnavailable : UnlockResult()

    /**
     * [PetLogVault.lock] was called while the unlock was in progress (for example, the app went to
     * the background), so the vault stayed locked. The passphrase was not wrong and counts as no
     * failed attempt; the app can simply show the unlock screen again.
     */
    public data object Interrupted : UnlockResult()

    /** The passphrase could not be checked, which doesn't count as a failed attempt. */
    public data class Failed(val reason: VaultFailure) : UnlockResult()
}

/** What [PetLogVault.erase] did. */
public sealed class EraseResult {
    /** Nothing is left; a new vault can be created. */
    public data object Success : EraseResult()

    /**
     * Part of the vault could not be deleted. [PetLogVault.state] reflects what is left on disk;
     * calling [PetLogVault.erase] again is safe.
     */
    public data class Failed(val reason: VaultFailure) : EraseResult()
}
