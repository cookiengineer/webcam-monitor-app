package engineer.cookie.webcammonitor.ssh

import java.util.Base64

/** Configuration for one SFTP connection. */
data class SshConfig(
    val host: String,
    val port: Int,
    val username: String,
    val remotePath: String,
    val auth: SshAuth,
    val connectTimeoutMs: Int = 15_000,
)

sealed interface SshAuth {
    data class Key(val privateKeyPem: ByteArray) : SshAuth
    data class Password(val password: String) : SshAuth
}

/**
 * A pinned SSH host key. The key is stored as Base64 so the data class has
 * value equality and is easy to persist in preferences.
 */
data class HostPin(
    val host: String,
    val port: Int,
    val type: String,
    val keyBase64: String,
    val fingerprint: String,
) {
    val keyBytes: ByteArray get() = Base64.getDecoder().decode(keyBase64)

    fun matches(host: String, port: Int): Boolean = this.host == host && this.port == port
}
