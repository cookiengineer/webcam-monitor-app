package engineer.cookie.webcammonitor.share

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import engineer.cookie.webcammonitor.data.LocalRecording
import java.io.File

data class PublicCopy(
    val uri: String,
    val displayName: String,
)

/**
 * Copies a downloaded video into the public Movies collection so it survives
 * an uninstall. The app-private file remains the working copy for playback
 * and sharing.
 */
object MediaStoreExporter {
    private const val MIME_TYPE = "video/mp4"

    fun export(context: Context, recording: LocalRecording): Result<PublicCopy> {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, recording.file.name)
            put(MediaStore.Video.Media.TITLE, recording.displayName)
            put(MediaStore.Video.Media.MIME_TYPE, MIME_TYPE)
            put(
                MediaStore.Video.Media.RELATIVE_PATH,
                "${Environment.DIRECTORY_MOVIES}/Webcam Monitor",
            )
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }

        val resolver = context.contentResolver
        val collection = MediaStore.Video.Media.getContentUri(
            MediaStore.VOLUME_EXTERNAL_PRIMARY,
        )
        val uri: Uri = runCatching { resolver.insert(collection, values) }.getOrNull()
            ?: return Result.failure(
                IllegalStateException("MediaStore rejected the recording"),
            )

        return try {
            resolver.openOutputStream(uri)?.use { output ->
                recording.file.inputStream().use { input ->
                    input.copyTo(output, 64 * 1024)
                }
            } ?: throw IllegalStateException("MediaStore returned no output stream")

            val publish = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            resolver.update(uri, publish, null, null)
            Result.success(PublicCopy(uri.toString(), recording.file.name))
        } catch (throwable: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            Result.failure(throwable)
        }
    }

    fun delete(context: Context, publicUri: String?) {
        if (publicUri.isNullOrBlank()) return
        val uri = runCatching { Uri.parse(publicUri) }.getOrNull() ?: return
        runCatching { context.contentResolver.delete(uri, null, null) }
    }
}
