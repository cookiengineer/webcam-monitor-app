package engineer.cookie.webcammonitor.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small secret store backed by an AES-256-GCM key in the Android Keystore.
 *
 * The password and the SSH private key are never written to disk in plaintext.
 * The Keystore key does not require user authentication, because background
 * downloads must be able to access it while the screen is off.
 */
class SecretStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    fun setPassword(password: String?) {
        if (password.isNullOrEmpty()) {
            preferences.edit().remove(KEY_PASSWORD).apply()
            return
        }
        val encrypted = encrypt(password.toByteArray(Charsets.UTF_8))
        preferences.edit()
            .putString(KEY_PASSWORD, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .apply()
    }

    fun hasPassword(): Boolean = !preferences.getString(KEY_PASSWORD, null).isNullOrBlank()

    fun getPassword(): String? {
        val encoded = preferences.getString(KEY_PASSWORD, null) ?: return null
        return runCatching {
            val encrypted = Base64.decode(encoded, Base64.NO_WRAP)
            String(decrypt(encrypted), Charsets.UTF_8)
        }.getOrNull()
    }

    fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain)
        return iv + ciphertext
    }

    fun decrypt(encrypted: ByteArray): ByteArray {
        require(encrypted.size > IV_LENGTH) { "Encrypted blob is too short" }
        val iv = encrypted.copyOfRange(0, IV_LENGTH)
        val ciphertext = encrypted.copyOfRange(IV_LENGTH, encrypted.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getOrCreateKey(),
            GCMParameterSpec(TAG_LENGTH_BITS, iv),
        )
        return cipher.doFinal(ciphertext)
    }

    private fun getOrCreateKey(): SecretKey {
        synchronized(KEY_LOCK) {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            val generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                ANDROID_KEYSTORE,
            )
            generator.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            return generator.generateKey()
        }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "webcam_monitor_secrets"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val TAG_LENGTH_BITS = 128
        const val PREFERENCES_NAME = "webcam_monitor_secrets"
        const val KEY_PASSWORD = "password"
        val KEY_LOCK = Any()
    }
}
