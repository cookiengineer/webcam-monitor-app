package engineer.cookie.webcammonitor.data

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Pure helpers for remote SFTP paths and recording filenames.
 *
 * gowebcam writes `YYYY-MM-DD_HH-MM-SS.mp4` and uploads atomically via a
 * `.part` suffix, so incomplete uploads must never appear in the app list.
 */
object RemotePath {
    private const val RECORDING_EXTENSION = ".mp4"
    private const val PART_SUFFIX = ".part"

    private val TIMESTAMP = Regex(
        """^(\d{4}-\d{2}-\d{2})_(\d{2})-(\d{2})-(\d{2})(?:\.mp4)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val DISPLAY_FORMAT = DateTimeFormatter.ofPattern(
        "yyyy-MM-dd HH:mm:ss",
        Locale.ROOT,
    )

    fun normalize(path: String, home: String, pwd: String): String {
        val trimmed = path.trim().ifEmpty { "/" }
        val expanded = when {
            trimmed == "~" -> home
            trimmed.startsWith("~/") -> home.trimEnd('/') + "/" + trimmed.removePrefix("~/")
            trimmed.startsWith("/") -> trimmed
            else -> pwd.trimEnd('/') + "/" + trimmed.trimStart('/')
        }
        val normalized = expanded.replace(Regex("/{2,}"), "/")
        return if (normalized.length > 1) normalized.trimEnd('/') else normalized
    }

    fun isRecordingName(name: String): Boolean {
        if (!isSafeName(name)) return false
        if (!name.endsWith(RECORDING_EXTENSION, ignoreCase = true)) return false
        return !name.endsWith(PART_SUFFIX, ignoreCase = true)
    }

    fun isSafeName(name: String): Boolean {
        if (name.isBlank() || name.length > 255) return false
        if (name == "." || name == "..") return false
        if (name.startsWith(".")) return false
        if (name.contains('/') || name.contains('\\')) return false
        if (name.any { it.code < 0x20 || it.code == 0x7f }) return false
        return true
    }

    fun displayName(name: String): String {
        val match = TIMESTAMP.matchEntire(name) ?: return name.substringBeforeLast('.')
        val date = match.groupValues[1]
        val hour = match.groupValues[2]
        val minute = match.groupValues[3]
        val second = match.groupValues[4]
        return runCatching {
            LocalDateTime.parse(
                "${date}T$hour:$minute:$second",
                DateTimeFormatter.ISO_LOCAL_DATE_TIME,
            ).format(DISPLAY_FORMAT)
        }.getOrDefault("$date $hour:$minute:$second")
    }
}
