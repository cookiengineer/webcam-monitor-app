package engineer.cookie.webcammonitor.ssh

import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.auth.password.PasswordAuthenticator
import org.apache.sshd.server.auth.pubkey.PublickeyAuthenticator
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SshClientIntegrationTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var server: SshServer
    private lateinit var root: File
    private lateinit var payload: ByteArray
    private var port: Int = 0

    private val config get() = SshConfig(
        host = "127.0.0.1",
        port = port,
        username = "test",
        remotePath = "/remote",
        auth = SshAuth.Password("secret"),
        connectTimeoutMs = 10_000,
    )

    @Before
    fun setUp() {
        root = temporaryFolder.newFolder("root")
        val remote = File(root, "remote").apply { mkdirs() }
        payload = ByteArray(64 * 1024) { (it % 253).toByte() }
        File(remote, "2026-01-01_10-00-00.mp4").writeBytes(payload)
        File(remote, "2026-01-01_10-00-00.mp4.part").writeBytes(ByteArray(10))
        File(remote, "notes.txt").writeText("ignore")

        server = SshServer.setUpDefaultServer()
        server.host = "127.0.0.1"
        server.port = 0
        server.keyPairProvider = SimpleGeneratorHostKeyProvider(
            File(temporaryFolder.root, "hostkey.ser").toPath(),
        )
        server.passwordAuthenticator = PasswordAuthenticator { username, password, _ ->
            username == "test" && password == "secret"
        }
        server.publickeyAuthenticator = PublickeyAuthenticator { username, _, _ ->
            username == "test"
        }
        server.subsystemFactories = listOf(SftpSubsystemFactory())
        server.fileSystemFactory = VirtualFileSystemFactory(root.toPath())
        server.start()
        port = server.port
    }

    @After
    fun tearDown() {
        runCatching { server.stop(true) }
    }

    @Test
    fun unknownHostKeyIsReportedAndCanBePinned() {
        val unknown = assertThrows(SshFailure.UnknownHostKey::class.java) {
            SshClient.connect(config, null)
        }
        assertTrue(unknown.pin.fingerprint.startsWith("SHA256:"))
        assertEquals("127.0.0.1", unknown.pin.host)
        assertEquals(port, unknown.pin.port)

        SshClient.connect(config, unknown.pin).use { client ->
            val recordings = client.listRecordings()
            assertEquals(1, recordings.size)
            assertEquals("2026-01-01_10-00-00.mp4", recordings.single().name)
            assertEquals(payload.size.toLong(), recordings.single().sizeBytes)
        }
    }

    @Test
    fun downloadsOnlyCompleteRecordings() {
        val pin = pin()
        SshClient.connect(config, pin).use { client ->
            val recording = client.listRecordings().single()
            val destination = temporaryFolder.newFile("downloaded.mp4")
            var progressCalls = 0
            val written = client.download(
                recording.name,
                destination,
                recording.sizeBytes,
            ) { _, _ ->
                progressCalls += 1
                true
            }
            assertEquals(payload.size.toLong(), written)
            assertArrayEquals(payload, destination.readBytes())
            assertTrue(progressCalls > 0)
        }
    }

    @Test
    fun keyAuthenticationWorksWithGeneratedEd25519Key() {
        val pin = pin()
        val material = SshKeyCodec.generate()
        SshClient.connect(
            config.copy(auth = SshAuth.Key(material.privateKeyPem)),
            pin,
        ).use { client ->
            assertEquals(1, client.listRecordings().size)
        }
    }

    @Test
    fun changedHostKeyIsRejected() {
        val pin = pin()
        val wrong = pin.copy(
            type = "ssh-rsa",
            keyBase64 = "AAAA",
            fingerprint = "SHA256:wrong",
        )
        val changed = assertThrows(SshFailure.HostKeyChanged::class.java) {
            SshClient.connect(config, wrong)
        }
        assertEquals(pin.fingerprint, changed.actual.fingerprint)
    }

    @Test
    fun installsPublicKeyIntoAuthorizedKeys() {
        val pin = pin()
        val material = SshKeyCodec.generate()
        SshClient.connect(config, pin).use { client ->
            assertTrue(client.installPublicKey(material.publicKey.publicKeyLine))
            // Installing the same key twice is a no-op.
            assertFalse(client.installPublicKey(material.publicKey.publicKeyLine))
        }
        val authorized = File(root, ".ssh/authorized_keys")
        assertTrue(authorized.isFile)
        assertTrue(authorized.readText().contains(material.publicKey.publicKeyLine))
    }

    private fun pin(): HostPin {
        val unknown = assertThrows(SshFailure.UnknownHostKey::class.java) {
            SshClient.connect(config, null)
        }
        return unknown.pin
    }
}
