package engineer.cookie.webcammonitor.data

import java.io.File

/** A video that is already on the device. */
data class LocalRecording(
    val file: File,
    val metadata: LocalMetadata?,
    val sizeBytes: Long,
) {
    val name: String get() = file.name

    val displayName: String get() = RemotePath.displayName(file.name)

    val durationMs: Long get() = metadata?.durationMs ?: 0L

    val exportState: ExportState get() = metadata?.exportState ?: ExportState.NONE

    val hasPublicCopy: Boolean
        get() = metadata?.publicUri != null && metadata.exportState == ExportState.DONE
}
