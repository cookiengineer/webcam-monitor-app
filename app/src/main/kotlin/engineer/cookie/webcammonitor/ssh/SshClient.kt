package engineer.cookie.webcammonitor.ssh

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpException
import com.jcraft.jsch.SftpProgressMonitor
import engineer.cookie.webcammonitor.data.RemotePath
import engineer.cookie.webcammonitor.data.RemoteRecording
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thin, synchronous SFTP client used by the download service and tests.
 *
 * The client is deliberately read-only for recordings. The only write
 * operation is appending the generated public key to the remote user's
 * `~/.ssh/authorized_keys`.
 */
class SshClient private constructor(
    private val remotePath: String,
    private val session: Session,
    private val sftp: ChannelSftp,
) : Closeable {
    private val closed = AtomicBoolean(false)
    private var resolvedDirectory: String? = null

    fun listRecordings(): List<RemoteRecording> {
        val directory = resolveDirectory()
        val entries = try {
            sftp.ls(directory)
        } catch (failure: SftpException) {
            throw mapSftp(failure, directory, transfer = false)
        }

        return entries.asSequence()
            .filter { entry -> !entry.attrs.isDir }
            .filter { entry -> RemotePath.isRecordingName(entry.filename) }
            .map { entry ->
                RemoteRecording(
                    name = entry.filename,
                    sizeBytes = entry.attrs.size,
                    modifiedAtEpochMs = entry.attrs.mTime.toLong() * 1_000L,
                )
            }
            .sortedByDescending { it.name }
            .toList()
    }

    /**
     * Downloads [name] into [destination]. Returns the number of bytes written.
     * The caller is responsible for the `.part` filename and the final rename.
     */
    fun download(
        name: String,
        destination: File,
        expectedSize: Long,
        onProgress: (downloaded: Long, total: Long) -> Boolean,
    ): Long {
        if (!RemotePath.isRecordingName(name)) {
            throw SshFailure.Transfer("Invalid recording name: $name")
        }
        val directory = resolveDirectory()
        val remotePath = "$directory/$name"
        destination.parentFile?.mkdirs()

        var total = expectedSize
        var transferred = 0L
        val monitor = object : SftpProgressMonitor {
            override fun init(op: Int, src: String?, dest: String?, max: Long) {
                if (max > 0L) total = max
                onProgress(0L, total)
            }

            override fun count(count: Long): Boolean {
                transferred += count
                return onProgress(transferred, total)
            }

            override fun end() = Unit
        }

        try {
            sftp.get(remotePath, destination.absolutePath, monitor, ChannelSftp.OVERWRITE)
        } catch (failure: SftpException) {
            throw mapSftp(failure, remotePath, transfer = true)
        }

        val written = destination.length()
        if (expectedSize > 0L && written != expectedSize) {
            throw SshFailure.Transfer(
                "Downloaded $written of $expectedSize bytes for $name",
            )
        }
        return written
    }

    /**
     * Appends [publicKeyLine] to `~/.ssh/authorized_keys`.
     * Returns false when the key is already present.
     */
    fun installPublicKey(publicKeyLine: String): Boolean {
        val home = runCatching { sftp.getHome() }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: runCatching { sftp.pwd() }.getOrNull()?.trim()
            ?: throw SshFailure.Transfer("Could not determine the remote home directory")

        val sshDirectory = "${home.trimEnd('/')}/.ssh"
        ensureDirectory(sshDirectory)
        // 448 decimal is 0700 octal; 384 decimal is 0600 octal.
        runCatching { sftp.chmod(448, sshDirectory) }

        val authorizedKeys = "$sshDirectory/authorized_keys"
        val existingBytes = readOptionalFile(authorizedKeys)
        val existing = existingBytes?.toString(Charsets.UTF_8).orEmpty()
        val keyParts = publicKeyLine.trim().split(Regex("\\s+"))
        val keyBody = keyParts.getOrNull(1)
            ?: throw SshFailure.Transfer("Invalid public key")
        if (existing.contains(keyBody)) return false

        val separator = if (existing.isEmpty() || existing.endsWith("\n")) "" else "\n"
        val content = existing + separator + publicKeyLine.trim() + "\n"
        val tempPath = "$authorizedKeys.tmp-${System.currentTimeMillis()}"
        try {
            ByteArrayInputStream(content.toByteArray(Charsets.UTF_8)).use { input ->
                sftp.put(input, tempPath)
            }
            runCatching { sftp.chmod(384, tempPath) }
            try {
                sftp.rename(tempPath, authorizedKeys)
            } catch (_: SftpException) {
                runCatching { sftp.rm(authorizedKeys) }
                sftp.rename(tempPath, authorizedKeys)
            }
            runCatching { sftp.chmod(384, authorizedKeys) }
        } catch (failure: SftpException) {
            runCatching { sftp.rm(tempPath) }
            throw SshFailure.Transfer(
                "Could not update authorized_keys: ${failure.message ?: failure.id}",
                failure,
            )
        }
        return true
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { sftp.disconnect() }
        runCatching { session.disconnect() }
    }

    private fun resolveDirectory(): String {
        resolvedDirectory?.let { return it }
        val home = runCatching { sftp.getHome() }.getOrNull().orEmpty()
        val pwd = runCatching { sftp.pwd() }.getOrNull().orEmpty()
        val resolved = RemotePath.normalize(
            path = remotePath,
            home = home.ifBlank { pwd.ifBlank { "/" } },
            pwd = pwd.ifBlank { "/" },
        )
        val attributes = try {
            sftp.stat(resolved)
        } catch (failure: SftpException) {
            throw mapSftp(failure, resolved, transfer = false)
        }
        if (!attributes.isDir) {
            throw SshFailure.RemotePath(resolved, "not a directory")
        }
        resolvedDirectory = resolved
        return resolved
    }

    private fun ensureDirectory(path: String) {
        val attributes = try {
            sftp.stat(path)
        } catch (_: SftpException) {
            null
        }
        if (attributes != null) {
            if (!attributes.isDir) throw SshFailure.Transfer("$path is not a directory")
            return
        }
        try {
            sftp.mkdir(path)
        } catch (failure: SftpException) {
            val after = runCatching { sftp.stat(path) }.getOrNull()
            if (after == null || !after.isDir) {
                throw SshFailure.Transfer(
                    "Could not create $path: ${failure.message ?: failure.id}",
                    failure,
                )
            }
        }
    }

    private fun readOptionalFile(path: String): ByteArray? {
        return try {
            val input: InputStream = sftp.get(path)
            input.use { readLimited(it) }
        } catch (failure: SftpException) {
            if (failure.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) null else {
                throw SshFailure.Transfer(
                    "Could not read $path: ${failure.message ?: failure.id}",
                    failure,
                )
            }
        }
    }

    private fun readLimited(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_AUTHORIZED_KEYS_BYTES) {
                throw SshFailure.Transfer("authorized_keys is unexpectedly large")
            }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun mapSftp(failure: SftpException, path: String, transfer: Boolean): SshFailure {
        val detail = failure.message ?: "SFTP error ${failure.id}"
        return when (failure.id) {
            ChannelSftp.SSH_FX_NO_SUCH_FILE ->
                if (transfer) {
                    SshFailure.Transfer("$path does not exist", failure)
                } else {
                    SshFailure.RemotePath(path, "no such file or directory", failure)
                }

            ChannelSftp.SSH_FX_PERMISSION_DENIED ->
                if (transfer) {
                    SshFailure.Transfer("permission denied for $path", failure)
                } else {
                    SshFailure.RemotePath(path, "permission denied", failure)
                }

            else ->
                if (transfer) {
                    SshFailure.Transfer(detail, failure)
                } else {
                    SshFailure.RemotePath(path, detail, failure)
                }
        }
    }

    companion object {
        private const val MAX_AUTHORIZED_KEYS_BYTES = 1 shl 20

        init {
            JschSetup.configure()
        }

        fun connect(config: SshConfig, expectedHostKey: HostPin?): SshClient {
            val pin = expectedHostKey?.takeIf { it.matches(config.host, config.port) }
            val repository = PinningHostKeyRepository(config.host, config.port, pin)
            val jsch = JSch()
            val session = jsch.getSession(config.username, config.host, config.port)
            session.hostKeyRepository = repository
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig(
                "PreferredAuthentications",
                when (config.auth) {
                    is SshAuth.Key -> "publickey"
                    is SshAuth.Password -> "password,keyboard-interactive"
                },
            )
            session.setServerAliveInterval(30_000)
            session.setServerAliveCountMax(3)

            when (val auth = config.auth) {
                is SshAuth.Key -> {
                    try {
                        jsch.addIdentity(
                            "webcam-monitor",
                            auth.privateKeyPem,
                            null,
                            null,
                        )
                    } catch (failure: JSchException) {
                        runCatching { session.disconnect() }
                        throw SshFailure.KeyUnavailable(
                            failure.message ?: "the private key could not be loaded",
                            failure,
                        )
                    }
                }

                is SshAuth.Password -> session.setPassword(auth.password)
            }

            try {
                session.connect(config.connectTimeoutMs)
            } catch (failure: JSchException) {
                repository.pending?.let { pending ->
                    runCatching { session.disconnect() }
                    throw SshFailure.UnknownHostKey(pending)
                }
                repository.changed?.let { changed ->
                    runCatching { session.disconnect() }
                    throw SshFailure.HostKeyChanged(
                        expected = pin ?: changed,
                        actual = changed,
                    )
                }
                runCatching { session.disconnect() }
                val message = failure.message ?: failure.toString()
                val normalized = message.lowercase()
                if (normalized.contains("auth") || normalized.contains("userauth")) {
                    throw SshFailure.Authentication(message, failure)
                }
                throw SshFailure.Connection(message, failure)
            }

            val channel = try {
                (session.openChannel("sftp") as ChannelSftp).apply {
                    connect(config.connectTimeoutMs)
                    runCatching { setBulkRequests(32) }
                }
            } catch (failure: JSchException) {
                runCatching { session.disconnect() }
                throw SshFailure.Connection(
                    "Could not open the SFTP subsystem: ${failure.message ?: failure}",
                    failure,
                )
            }

            return SshClient(config.remotePath, session, channel)
        }

    }
}
