package com.roywatson.kmm_room_sqlcipher

import com.roywatson.kmm_room_sqlcipher.security.DeviceKeyTemporarilyUnavailableException
import com.roywatson.kmm_room_sqlcipher.security.EncryptionUnavailableException
import com.roywatson.kmm_room_sqlcipher.vault.Backoff
import com.roywatson.kmm_room_sqlcipher.vault.UnlockResult
import com.roywatson.kmm_room_sqlcipher.vault.VaultFailure
import com.roywatson.kmm_room_sqlcipher.vault.VaultStorageException
import com.roywatson.kmm_room_sqlcipher.vault.toVaultFailure
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VaultFailureTest {
    @Test
    fun exceptionsMapToFailures() {
        assertEquals(VaultFailure.EncryptionUnavailable, EncryptionUnavailableException("x").toVaultFailure())
        assertEquals(VaultFailure.DeviceKeyTemporarilyUnavailable, DeviceKeyTemporarilyUnavailableException("x").toVaultFailure())
        assertEquals(VaultFailure.StorageError, VaultStorageException(IllegalStateException("disk full")).toVaultFailure())
        assertEquals(VaultFailure.Unknown, IllegalStateException("x").toVaultFailure())
    }

    @Test
    fun damageIsOnlyMentionedAfterRepeatedFailures() {
        assertFalse(UnlockResult.WrongPassphrase(0, failedAttempts = Backoff.FREE_ATTEMPTS - 1).databaseMayBeDamaged)
        assertTrue(UnlockResult.WrongPassphrase(30_000, failedAttempts = Backoff.FREE_ATTEMPTS).databaseMayBeDamaged)
    }
}
