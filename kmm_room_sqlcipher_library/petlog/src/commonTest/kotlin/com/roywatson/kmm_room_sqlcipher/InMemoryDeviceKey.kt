package com.roywatson.kmm_room_sqlcipher

import com.roywatson.kmm_room_sqlcipher.security.DeviceKeyProtector
import com.roywatson.kmm_room_sqlcipher.security.DeviceKeyUnavailableException
import com.roywatson.kmm_room_sqlcipher.security.PlatformCrypto
import com.roywatson.kmm_room_sqlcipher.security.wipe

/** Test double for environments without Keystore/Keychain access. */
internal class InMemoryDeviceKey : DeviceKeyProtector {
    private var secret: ByteArray? = null

    override fun hasKey() = secret != null

    override fun createKey() {
        deleteKey()
        secret = PlatformCrypto.secureRandomBytes(32)
    }

    override fun bind(input: ByteArray): ByteArray =
        PlatformCrypto.hmacSha256(secret ?: throw DeviceKeyUnavailableException("No key"), input)

    override fun deleteKey() {
        secret?.wipe()
        secret = null
    }
}
