package com.watube.yard.helpers

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import com.watube.yard.extensions.TAG
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

// region Privacy
/**
 * The Keystore key behind [AppLock]. The secure hardware of the phone only lets it work once,
 * right after the user has been recognized (strong biometric or device credential): a
 * successful operation proves the authentication, which a mere success callback does not.
 *
 * The key protects no stored data, so it can be replaced at any time without losing anything.
 */
object AppLockKey {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "com.watube.yard.app_lock"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val KEY_SIZE_BITS = 256

    /** What the key encrypts to prove it was unlocked: the content does not matter. */
    private val PROBE = ByteArray(16)

    /**
     * A cipher to hand to the biometric prompt, unusable until the user is recognized, or null
     * when the Keystore does not answer. Removing the screen lock of the phone invalidates the
     * key for good: a new one, as strict, then replaces it.
     */
    fun newCipher(): Cipher? = runCatching { initCipher() }
        .recoverCatching {
            keyStore().deleteEntry(KEY_ALIAS)
            initCipher()
        }
        .onFailure { Log.w(TAG(), "Keystore unavailable for the app lock", it) }
        .getOrNull()

    /**
     * Whether the Keystore accepts to run [cipher], which it refuses without authentication.
     * After a refusal the next attempt gets a new key, so that a broken one never locks the
     * user out for good; it asks for the authentication all the same.
     */
    fun isUnlocked(cipher: Cipher): Boolean = runCatching { cipher.doFinal(PROBE) }
        .onFailure {
            Log.w(TAG(), "App lock key still locked", it)
            runCatching { keyStore().deleteEntry(KEY_ALIAS) }
        }
        .isSuccess

    private fun initCipher(): Cipher = Cipher.getInstance(TRANSFORMATION).apply {
        init(Cipher.ENCRYPT_MODE, keyStore().getKey(KEY_ALIAS, null) as? SecretKey ?: generateKey())
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun generateKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .setUserAuthenticationRequired(true)
                // 0: one authentication per use, never a time window
                .setUserAuthenticationParameters(
                    0,
                    KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
                )
                .build()
        )
        return generator.generateKey()
    }
}
// endregion
