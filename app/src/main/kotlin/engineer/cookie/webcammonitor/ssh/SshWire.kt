package engineer.cookie.webcammonitor.ssh

import java.security.MessageDigest
import java.util.Base64

/** Minimal SSH wire-format helpers used for host key fingerprints. */
object SshWire {
    fun readString(blob: ByteArray, offset: Int = 0): Pair<String, Int>? {
        if (offset < 0 || offset + 4 > blob.size) return null
        val length = ((blob[offset].toInt() and 0xff) shl 24) or
            ((blob[offset + 1].toInt() and 0xff) shl 16) or
            ((blob[offset + 2].toInt() and 0xff) shl 8) or
            (blob[offset + 3].toInt() and 0xff)
        if (length < 0 || offset + 4 + length > blob.size) return null
        val value = String(blob, offset + 4, length, Charsets.UTF_8)
        return value to (offset + 4 + length)
    }

    fun fingerprint(blob: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(blob)
        val encoded = Base64.getEncoder().withoutPadding().encodeToString(digest)
        return "SHA256:$encoded"
    }

    fun hostPin(host: String, port: Int, blob: ByteArray): HostPin {
        val type = readString(blob)?.first ?: "unknown"
        return HostPin(
            host = host,
            port = port,
            type = type,
            keyBase64 = Base64.getEncoder().encodeToString(blob),
            fingerprint = fingerprint(blob),
        )
    }
}
