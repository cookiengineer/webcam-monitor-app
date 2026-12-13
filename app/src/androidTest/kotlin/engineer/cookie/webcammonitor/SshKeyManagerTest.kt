package engineer.cookie.webcammonitor

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import engineer.cookie.webcammonitor.ssh.SshKeyCodec
import engineer.cookie.webcammonitor.ssh.SshKeyManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SshKeyManagerTest {
    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun generatesStoresAndDecryptsEd25519Key() {
        val manager = SshKeyManager(context)
        val info = manager.ensureKey()
        assertTrue(info.publicKeyLine.startsWith("ssh-ed25519 "))
        assertTrue(info.fingerprint.startsWith("SHA256:"))

        val privateKey = manager.privateKey()
        val inspected = SshKeyCodec.inspect(privateKey)
        assertEquals(info.publicKeyLine, inspected.publicKeyLine)
        assertEquals(info.fingerprint, inspected.fingerprint)
    }

    @Test
    fun regenerateCreatesADifferentKey() {
        val manager = SshKeyManager(context)
        val first = manager.ensureKey()
        val second = manager.regenerate()
        assertNotEquals(first.fingerprint, second.fingerprint)
        assertEquals(second.fingerprint, manager.ensureKey().fingerprint)
    }
}
