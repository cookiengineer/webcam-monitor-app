package engineer.cookie.webcammonitor.ssh

/** User-facing SSH failures. The UI maps these to actionable messages. */
sealed class SshFailure(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    class UnknownHostKey(val pin: HostPin) :
        SshFailure("The server host key is not trusted yet.")

    class HostKeyChanged(
        val expected: HostPin,
        val actual: HostPin,
    ) : SshFailure("The server host key changed.")

    class Authentication(detail: String, cause: Throwable? = null) :
        SshFailure("SSH authentication failed: $detail", cause)

    class Connection(detail: String, cause: Throwable? = null) :
        SshFailure("Could not connect: $detail", cause)

    class RemotePath(val path: String, detail: String, cause: Throwable? = null) :
        SshFailure("Backup folder $path is not available: $detail", cause)

    class Transfer(detail: String, cause: Throwable? = null) :
        SshFailure("Transfer failed: $detail", cause)

    class KeyUnavailable(detail: String, cause: Throwable? = null) :
        SshFailure("SSH key unavailable: $detail", cause)
}
