package com.roywatson.kmm_room_sqlcipher

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.roywatson.kmm_room_sqlcipher.security.AndroidKeystoreDeviceKey
import com.roywatson.kmm_room_sqlcipher.security.DeviceKeyProtector
import com.roywatson.kmm_room_sqlcipher.vault.PetLogVault
import com.roywatson.kmm_room_sqlcipher.vault.VaultState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.runner.RunWith

/** Runs the vault contract against SQLCipher for Android and the real Android Keystore. */
@RunWith(AndroidJUnit4::class)
class AndroidVaultTest : VaultContractTest() {
    override fun platformContext() = PlatformContext(InstrumentationRegistry.getInstrumentation().targetContext)

    override fun deviceKey(): DeviceKeyProtector = AndroidKeystoreDeviceKey(alias = "petlog-test-device-key")

    /** AtomicFile's `.new` file is an unfinished write (API 30+), so it must not count as a vault. */
    @Test
    fun anUnfinishedFirstMetadataWriteIsNoVault() {
        val directory = File(InstrumentationRegistry.getInstrumentation().targetContext.noBackupFilesDir, "petlog")
        directory.mkdirs()
        File(directory, "petlog.db").writeBytes(ByteArray(16))
        File(directory, "vault.json.new").writeText("{\"formatVersion\":")
        assertEquals(VaultState.NoVault, PetLogVault(platformContext()).currentState)
    }
}
