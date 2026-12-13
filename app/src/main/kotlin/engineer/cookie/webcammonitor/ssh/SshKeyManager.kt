package engineer.cookie.webcammonitor.ssh

import android.content.Context
import engineer.cookie.webcammonitor.data.SecretStore
import java.io.File

/**
 * Generates and stores the app's Ed25519 key.
 *
 * The private key is written encrypted with the Android Keystore. Only the
 * public key and its fingerprint are stored in preferences.
 */
class SshKeyManager(context: Context) {
    private val appContext = context.applicationContext
    private val secretStore = SecretStore(appContext)
    private val sshDirectory = File(appContext.filesDir, "ssh")
    private val privateKeyFile = File(sshDirectory, "id_ed25519.enc")
    private val preferences = appContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    fun ensureKey(): PublicKeyInfo = synchronized(KEY_LOCK) {
        if (privateKeyFile.isFile) {
            existingPublicInfo()?.let { return@synchronized it }
            // Preferences were lost but the encrypted private key survived.
            val recovered = runCatching {
                val info = SshKeyCodec.inspect(readPrivateKey())
                storePublicInfo(info)
                info
            }.getOrNull()
            if (recovered != null) return@synchronized recovered
        }
        regenerateLocked()
    }

    fun regenerate(): PublicKeyInfo = synchronized(KEY_LOCK) {
        regenerateLocked()
    }

    fun privateKey(): ByteArray = synchronized(KEY_LOCK) {
        if (!privateKeyFile.isFile) {
            throw SshFailure.KeyUnavailable("no key has been generated")
        }
        try {
            secretStore.decrypt(privateKeyFile.readBytes())
        } catch (failure: Throwable) {
            throw SshFailure.KeyUnavailable(
                "the stored key could not be decrypted",
                failure,
            )
        }
    }

    private fun regenerateLocked(): PublicKeyInfo {
        val material = SshKeyCodec.generate()
        sshDirectory.mkdirs()
        privateKeyFile.writeBytes(secretStore.encrypt(material.privateKeyPem))
        privateKeyFile.setReadable(true, true)
        privateKeyFile.setWritable(true, true)
        privateKeyFile.setExecutable(false, false)
        storePublicInfo(material.publicKey)
        return material.publicKey
    }

    fun existingPublicInfo(): PublicKeyInfo? {
        val line = preferences.getString(KEY_PUBLIC_LINE, null) ?: return null
        val fingerprint = preferences.getString(KEY_FINGERPRINT, null) ?: return null
        val blob = preferences.getString(KEY_PUBLIC_BLOB, null) ?: return null
        if (line.isBlank() || fingerprint.isBlank()) return null
        return PublicKeyInfo(line, blob, fingerprint)
    }

    private fun readPrivateKey(): ByteArray = secretStore.decrypt(privateKeyFile.readBytes())

    private fun storePublicInfo(info: PublicKeyInfo) {
        preferences.edit()
            .putString(KEY_PUBLIC_LINE, info.publicKeyLine)
            .putString(KEY_PUBLIC_BLOB, info.publicKeyBlobBase64)
            .putString(KEY_FINGERPRINT, info.fingerprint)
            .apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "webcam_monitor_key"
        const val KEY_PUBLIC_LINE = "public_line"
        const val KEY_PUBLIC_BLOB = "public_blob"
        const val KEY_FINGERPRINT = "fingerprint"
        val KEY_LOCK = Any()
    }
}
