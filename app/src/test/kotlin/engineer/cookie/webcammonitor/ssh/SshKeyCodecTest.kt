package engineer.cookie.webcammonitor.ssh

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class SshKeyCodecTest {
    @Test
    fun generatesOpenSshEd25519Key() {
        val material = SshKeyCodec.generate()
        val pem = material.privateKeyPem.toString(Charsets.UTF_8)
        assertTrue(pem.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----"))
        assertTrue(pem.contains("-----END OPENSSH PRIVATE KEY-----"))
        assertTrue(material.publicKey.publicKeyLine.startsWith("ssh-ed25519 "))
        assertTrue(material.publicKey.fingerprint.startsWith("SHA256:"))
    }

    @Test
    fun publicKeyAndFingerprintCanBeRecoveredFromPrivateKey() {
        val material = SshKeyCodec.generate()
        val recovered = SshKeyCodec.inspect(material.privateKeyPem)
        assertEquals(
            material.publicKey.publicKeyLine,
            recovered.publicKeyLine,
        )
        assertEquals(
            material.publicKey.fingerprint,
            recovered.fingerprint,
        )
    }

    @Test
    fun jschCanLoadTheGeneratedKey() {
        val material = SshKeyCodec.generate()
        JschSetup.configure()
        val loaded = KeyPair.load(JSch(), material.privateKeyPem.copyOf(), null)
        val blob = requireNotNull(loaded.publicKeyBlob)
        assertArrayEquals(
            Base64.getDecoder().decode(material.publicKey.publicKeyBlobBase64),
            blob,
        )
        assertEquals("ssh-ed25519", loaded.keyTypeString)
    }

    @Test
    fun eachKeyIsUnique() {
        val first = SshKeyCodec.generate()
        val second = SshKeyCodec.generate()
        assertTrue(first.publicKey.publicKeyLine != second.publicKey.publicKeyLine)
    }
}
