package engineer.cookie.webcammonitor.data

import android.content.Context
import android.os.Environment
import java.io.File
import java.io.FileOutputStream

/**
 * Filesystem layout for downloaded recordings.
 *
 * Videos live in app-specific external storage, so no storage permission is
 * required. If external storage is unavailable, internal storage is used.
 *
 * Layout:
 *   <timestamp>.mp4        finished download
 *   <timestamp>.mp4.part   in-flight download
 *   <timestamp>.mp4.json   sidecar metadata
 *
 * Thumbnails are regenerable and live in the cache directory.
 */
class RecordingStore(context: Context) {
    private val appContext = context.applicationContext

    val recordingsDir: File by lazy {
        val external = appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            ?.resolve("Webcam Monitor")
        val dir = external ?: File(appContext.filesDir, "videos")
        dir.mkdirs()
        dir
    }

    val thumbnailsDir: File by lazy {
        File(appContext.cacheDir, "thumbnails").apply { mkdirs() }
    }

    fun listLocal(): List<LocalRecording> {
        val files = recordingsDir.listFiles() ?: return emptyList()
        return files
            .asSequence()
            .filter { it.isFile && RemotePath.isRecordingName(it.name) }
            .map { file -> toLocal(file) }
            .sortedByDescending { it.name }
            .toList()
    }

    fun toLocal(file: File): LocalRecording = LocalRecording(
        file = file,
        metadata = readMetadata(file),
        sizeBytes = file.length(),
    )

    fun finalFile(name: String): File {
        require(RemotePath.isSafeName(name)) { "Unsafe recording name: $name" }
        return File(recordingsDir, name)
    }

    fun partFile(name: String): File {
        require(RemotePath.isSafeName(name)) { "Unsafe recording name: $name" }
        return File(recordingsDir, "$name.part")
    }

    fun metadataFile(file: File): File = File(file.parentFile, file.name + ".json")

    fun thumbnailFile(file: File): File = File(thumbnailsDir, file.name + ".jpg")

    fun readMetadata(file: File): LocalMetadata? {
        val sidecar = metadataFile(file)
        if (!sidecar.isFile) return null
        return runCatching { LocalMetadata.fromJson(sidecar.readText()) }.getOrNull()
    }

    fun writeMetadata(file: File, metadata: LocalMetadata) {
        val sidecar = metadataFile(file)
        sidecar.parentFile?.mkdirs()
        val temp = File(sidecar.parentFile, sidecar.name + ".tmp")
        val bytes = metadata.toJson().toByteArray(Charsets.UTF_8)
        FileOutputStream(temp, false).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
        if (!temp.renameTo(sidecar)) {
            temp.copyTo(sidecar, overwrite = true)
            temp.delete()
        }
    }

    /**
     * Removes abandoned `.part` files. The active download, if any, is kept.
     */
    fun cleanupPartFiles(activeName: String?) {
        val files = recordingsDir.listFiles() ?: return
        for (file in files) {
            if (!file.isFile) continue
            if (!file.name.endsWith(".part")) continue
            if (activeName != null && file.name == "$activeName.part") continue
            file.delete()
        }
    }

    fun delete(local: LocalRecording): Boolean {
        val stillThere = local.file.exists()
        val fileDeleted = !stillThere || local.file.delete()
        val metadata = metadataFile(local.file)
        val metadataDeleted = !metadata.exists() || metadata.delete()
        thumbnailFile(local.file).delete()
        return fileDeleted && metadataDeleted
    }

    /** Updates just the export fields without touching the downloaded video. */
    fun updateExport(
        local: LocalRecording,
        publicUri: String?,
        publicName: String?,
        exportState: ExportState,
    ) {
        val current = local.metadata ?: LocalMetadata(
            remoteName = local.name,
            remoteSize = local.sizeBytes,
            downloadedAtEpochMs = local.file.lastModified(),
        )
        writeMetadata(
            local.file,
            current.copy(
                publicUri = publicUri,
                publicName = publicName,
                exportState = exportState,
            ),
        )
    }
}
