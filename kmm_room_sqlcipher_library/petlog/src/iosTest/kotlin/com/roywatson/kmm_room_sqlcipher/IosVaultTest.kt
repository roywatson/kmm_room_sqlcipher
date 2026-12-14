package com.roywatson.kmm_room_sqlcipher

import com.roywatson.kmm_room_sqlcipher.security.DeviceKeyProtector
import com.roywatson.kmm_room_sqlcipher.security.KeychainDeviceKey

/**
 * Runs the vault contract against SQLCipher.framework on the iOS simulator.
 *
 * Kotlin/Native tests run as a bare simulator process without an app bundle, where the Keychain can
 * refuse access (errSecMissingEntitlement). In that case the test falls back to an in-memory device
 * key; the database encryption is still exercised for real.
 */
class IosVaultTest : VaultContractTest() {
    override fun platformContext() = PlatformContext()

    override fun deviceKey(): DeviceKeyProtector {
        val keychain = KeychainDeviceKey(account = "device-key.test")
        return runCatching { keychain.createKey(); keychain.deleteKey(); keychain }
            .getOrElse {
                println("Keychain unavailable in this test process (${it.message}); using InMemoryDeviceKey")
                InMemoryDeviceKey()
            }
    }
}
