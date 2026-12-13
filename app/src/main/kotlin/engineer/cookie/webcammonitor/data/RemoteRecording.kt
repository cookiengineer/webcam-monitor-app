package engineer.cookie.webcammonitor.data

data class RemoteRecording(
    val name: String,
    val sizeBytes: Long,
    val modifiedAtEpochMs: Long,
)
