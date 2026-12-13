package engineer.cookie.webcammonitor.ssh

import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.UserInfo

/**
 * Host key repository that reports an unknown or changed key instead of
 * silently accepting it. The app prompts the user, stores the pin, and retries.
 */
internal class PinningHostKeyRepository(
    private val configuredHost: String,
    private val configuredPort: Int,
    private val expected: HostPin?,
) : HostKeyRepository {
    var pending: HostPin? = null
        private set

    var changed: HostPin? = null
        private set

    override fun check(host: String, key: ByteArray): Int {
        val pin = SshWire.hostPin(configuredHost, configuredPort, key)
        val known = expected
        if (known == null) {
            pending = pin
            return HostKeyRepository.NOT_INCLUDED
        }
        if (known.type == pin.type && known.keyBase64 == pin.keyBase64) {
            return HostKeyRepository.OK
        }
        changed = pin
        return HostKeyRepository.CHANGED
    }

    override fun add(hostkey: HostKey?, ui: UserInfo?) = Unit

    override fun remove(host: String?, type: String?) = Unit

    override fun remove(host: String?, type: String?, key: ByteArray?) = Unit

    override fun getKnownHostsRepositoryID(): String = "webcam-monitor"

    override fun getHostKey(): Array<HostKey> = emptyArray()

    override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
}
