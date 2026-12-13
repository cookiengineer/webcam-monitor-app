package engineer.cookie.webcammonitor.data

import org.json.JSONObject

enum class ExportState {
    NONE,
    DONE,
    FAILED,
}

/**
 * Sidecar stored next to a downloaded video as `<name>.mp4.json`.
 *
 * The MP4 file is the source of truth; the sidecar only carries information
 * that cannot be derived from the file cheaply: the remote size, the download
 * time, video dimensions, and MediaStore export status.
 */
data class LocalMetadata(
    val version: Int = 1,
    val remoteName: String,
    val remoteSize: Long,
    val downloadedAtEpochMs: Long,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val publicUri: String? = null,
    val publicName: String? = null,
    val exportState: ExportState = ExportState.NONE,
) {
    fun toJson(): String = JSONObject().apply {
        put("version", version)
        put("remoteName", remoteName)
        put("remoteSize", remoteSize)
        put("downloadedAtEpochMs", downloadedAtEpochMs)
        put("durationMs", durationMs)
        put("width", width)
        put("height", height)
        if (publicUri != null) put("publicUri", publicUri)
        if (publicName != null) put("publicName", publicName)
        put("exportState", exportState.name)
    }.toString(2)

    companion object {
        fun fromJson(json: String): LocalMetadata? = runCatching {
            val source = JSONObject(json)
            LocalMetadata(
                version = source.optInt("version", 1),
                remoteName = source.optString("remoteName"),
                remoteSize = source.optLong("remoteSize", 0L),
                downloadedAtEpochMs = source.optLong("downloadedAtEpochMs", 0L),
                durationMs = source.optLong("durationMs", 0L),
                width = source.optInt("width", 0),
                height = source.optInt("height", 0),
                publicUri = source.optString("publicUri").takeIf { it.isNotBlank() },
                publicName = source.optString("publicName").takeIf { it.isNotBlank() },
                exportState = runCatching {
                    ExportState.valueOf(source.optString("exportState", ExportState.NONE.name))
                }.getOrDefault(ExportState.NONE),
            )
        }.getOrNull()
    }
}
