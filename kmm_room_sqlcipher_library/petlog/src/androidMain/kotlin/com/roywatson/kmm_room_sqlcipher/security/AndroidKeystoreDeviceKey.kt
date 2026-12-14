package com.roywatson.kmm_room_sqlcipher.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import com.roywatson.kmm_room_sqlcipher.PlatformContext
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

internal actual fun platformDeviceKeyProtector(context: PlatformContext): DeviceKeyProtector = AndroidKeystoreDeviceKey()

/**
 * The device secret is an HMAC-SHA256 key generated inside the Android Keystore. It is
 * non-exportable: the app can ask the Keystore to compute an HMAC with it, but the key bytes never
 * enter the app's memory.
 *
 * - Backed by StrongBox (a dedicated secure element) when the device has one, otherwise the TEE.
 * - `setUnlockedDeviceRequired(true)`: unusable while the device is locked.
 */
internal class AndroidKeystoreDeviceKey(
    private val alias: String = "com.roywatson.kmm_room_sqlcipher.petlog.device-key.v1",
) : DeviceKeyProtector {

    /** Lazy, so that creating the vault at app start doesn't load the Keystore on the main thread. */
    private val keyStore: KeyStore by lazy { KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) } }

    /**
     * Uses getKey() rather than containsAlias(), which also returns false when the Keystore merely
     * fails to answer. getKey() returns null only if the key doesn't exist.
     */
    override fun hasKey(): Boolean = translatingErrors { keyStore.getKey(alias, null) != null }

    override fun createKey() = translatingErrors {
        deleteKey()
        try {
            generateKey(strongBox = true)
        } catch (e: Exception) {
            // StrongBox is optional. Besides StrongBoxUnavailableException, some devices report its
            // problems as a ProviderException or KeyStoreException, so any failure falls back to the
            // TEE, and only a failure there is reported.
            generateKey(strongBox = false)
        }
    }

    override fun bind(input: ByteArray): ByteArray = translatingErrors {
        val key = keyStore.getKey(alias, null) as? SecretKey
            ?: throw DeviceKeyUnavailableException("Device key not found")
        Mac.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256).run {
            init(key)
            doFinal(input)
        }
    }

    override fun deleteKey() = translatingErrors {
        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
    }

    /** Only a missing or permanently invalidated key is gone for good; any other failure may pass. */
    private inline fun <T> translatingErrors(block: () -> T): T =
        try {
            block()
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw DeviceKeyUnavailableException("Device key permanently invalidated", e)
        } catch (e: GeneralSecurityException) {
            throw DeviceKeyTemporarilyUnavailableException("Device key unusable right now", e)
        } catch (e: ProviderException) {
            // Unchecked; Mac.doFinal() reports Keystore failures this way.
            throw DeviceKeyTemporarilyUnavailableException("Device key unusable right now", e)
        }

    private fun generateKey(strongBox: Boolean) {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUnlockedDeviceRequired(true)
            .setIsStrongBoxBacked(strongBox)
            .build()
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, ANDROID_KEYSTORE).run {
            init(spec)
            generateKey()
        }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
