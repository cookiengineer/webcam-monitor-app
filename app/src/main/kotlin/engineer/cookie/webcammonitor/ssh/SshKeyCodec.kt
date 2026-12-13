package engineer.cookie.webcammonitor.ssh

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import java.io.ByteArrayOutputStream
import java.util.Base64

data class PublicKeyInfo(
    val publicKeyLine: String,
    val publicKeyBlobBase64: String,
    val fingerprint: String,
)

data class KeyMaterial(
    val privateKeyPem: ByteArray,
    val publicKey: PublicKeyInfo,
)

/** Ed25519 key generation and OpenSSH encoding, independent of the UI. */
object SshKeyCodec {
    private const val COMMENT = "webcam-monitor@android"

    fun generate(comment: String = COMMENT): KeyMaterial {
        JschSetup.configure()
        val jsch = JSch()
        val keyPair = requireNotNull(KeyPair.genKeyPair(jsch, KeyPair.ED25519, 0)) {
            "Could not generate an Ed25519 key pair"
        }
        keyPair.setPublicKeyComment(comment)
        val privateKey = ByteArrayOutputStream().use { output ->
            keyPair.writeOpenSSHv1PrivateKey(output, null)
            output.toByteArray()
        }
        val blob = requireNotNull(keyPair.publicKeyBlob) {
            "Generated key has no public key blob"
        }
        return KeyMaterial(
            privateKeyPem = privateKey,
            publicKey = publicKeyInfo(blob, comment),
        )
    }

    /** Recovers the public half from a stored private key (for example after prefs loss). */
    fun inspect(privateKeyPem: ByteArray, comment: String = COMMENT): PublicKeyInfo {
        JschSetup.configure()
        val jsch = JSch()
        val keyPair = KeyPair.load(jsch, privateKeyPem.copyOf(), null)
        val blob = requireNotNull(keyPair.publicKeyBlob) {
            "Stored key has no public key blob"
        }
        return publicKeyInfo(blob, comment)
    }

    fun publicKeyInfo(blob: ByteArray, comment: String = COMMENT): PublicKeyInfo {
        val type = SshWire.readString(blob)?.first ?: "ssh-ed25519"
        val encoded = Base64.getEncoder().encodeToString(blob)
        return PublicKeyInfo(
            publicKeyLine = "$type $encoded $comment",
            publicKeyBlobBase64 = encoded,
            fingerprint = SshWire.fingerprint(blob),
        )
    }
}
