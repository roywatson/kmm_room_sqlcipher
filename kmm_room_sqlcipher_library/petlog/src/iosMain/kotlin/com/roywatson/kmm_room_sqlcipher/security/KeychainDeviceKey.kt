@file:OptIn(ExperimentalForeignApi::class)

package com.roywatson.kmm_room_sqlcipher.security

import com.roywatson.kmm_room_sqlcipher.PlatformContext
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanFalse
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleWhenUnlockedThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecAttrSynchronizable
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

internal actual fun platformDeviceKeyProtector(context: PlatformContext): DeviceKeyProtector = KeychainDeviceKey()

/**
 * The device secret is 32 random bytes in a Keychain generic-password item:
 *
 * - `kSecAttrAccessibleWhenUnlockedThisDeviceOnly`: readable only while the device is unlocked,
 *   never included in backups, never migrated to another device.
 * - `kSecAttrSynchronizable = false`: never synced through iCloud Keychain.
 *
 * The secret is read only for the moment it takes to compute one HMAC, then wiped.
 * (Secure Enclave keys are asymmetric and can't compute an HMAC, so the Keychain is the
 * idiomatic home for a symmetric device secret on iOS.)
 */
internal class KeychainDeviceKey(
    private val service: String = "com.roywatson.kmm_room_sqlcipher.petlog",
    private val account: String = "device-key.v1",
) : DeviceKeyProtector {

    override fun hasKey(): Boolean =
        when (val status = withQuery { query -> SecItemCopyMatching(query, null) }) {
            errSecSuccess -> true
            errSecItemNotFound -> false
            // For example errSecInteractionNotAllowed while the device is locked: the item may well exist.
            else -> throw DeviceKeyTemporarilyUnavailableException("Keychain lookup failed (OSStatus $status)")
        }

    override fun createKey() {
        deleteKey()
        PlatformCrypto.secureRandomBytes(32).useThenWipe { secret ->
            val data = secret.usePinned { CFDataCreate(null, it.addressOf(0).reinterpret(), secret.size.convert()) }
            try {
                val status = withQuery { query ->
                    CFDictionaryAddValue(query, kSecValueData, data)
                    CFDictionaryAddValue(query, kSecAttrAccessible, kSecAttrAccessibleWhenUnlockedThisDeviceOnly)
                    CFDictionaryAddValue(query, kSecAttrSynchronizable, kCFBooleanFalse)
                    SecItemAdd(query, null)
                }
                if (status != errSecSuccess) throw DeviceKeyTemporarilyUnavailableException("Keychain add failed (OSStatus $status)")
            } finally {
                CFRelease(data)
            }
        }
    }

    override fun bind(input: ByteArray): ByteArray =
        readSecret().useThenWipe { secret -> PlatformCrypto.hmacSha256(secret, input) }

    override fun deleteKey() {
        val status = withQuery { query -> SecItemDelete(query) }
        if (status != errSecSuccess && status != errSecItemNotFound) {
            throw DeviceKeyTemporarilyUnavailableException("Keychain delete failed (OSStatus $status)")
        }
    }

    private fun readSecret(): ByteArray = memScoped {
        val result = alloc<CFTypeRefVar>()
        val status = withQuery { query ->
            CFDictionaryAddValue(query, kSecReturnData, kCFBooleanTrue)
            CFDictionaryAddValue(query, kSecMatchLimit, kSecMatchLimitOne)
            SecItemCopyMatching(query, result.ptr)
        }
        when (status) {
            errSecSuccess -> {
                val data: CFDataRef = result.value?.reinterpret()
                    ?: throw DeviceKeyTemporarilyUnavailableException("Keychain returned no data")
                try {
                    val length = CFDataGetLength(data).toInt()
                    CFDataGetBytePtr(data)?.reinterpret<ByteVar>()?.readBytes(length)
                        ?: throw DeviceKeyTemporarilyUnavailableException("Keychain returned no data")
                } finally {
                    CFRelease(data)
                }
            }
            errSecItemNotFound -> throw DeviceKeyUnavailableException("Device key not found")
            else -> throw DeviceKeyTemporarilyUnavailableException("Keychain read failed (OSStatus $status)")
        }
    }

    /** Builds the base query identifying our item, runs [block] with it, then releases everything. */
    private inline fun <R> withQuery(block: (CFMutableDictionaryRef?) -> R): R {
        val query = CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        val serviceRef = CFStringCreateWithCString(null, service, kCFStringEncodingUTF8)
        val accountRef = CFStringCreateWithCString(null, account, kCFStringEncodingUTF8)
        try {
            CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(query, kSecAttrService, serviceRef)
            CFDictionaryAddValue(query, kSecAttrAccount, accountRef)
            return block(query)
        } finally {
            CFRelease(serviceRef)
            CFRelease(accountRef)
            CFRelease(query)
        }
    }
}

