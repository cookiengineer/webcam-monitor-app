package engineer.cookie.webcammonitor.data

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream

/** Extracts duration/dimensions and generates a small preview frame. */
object VideoMetadata {
    data class Info(
        val durationMs: Long,
        val width: Int,
        val height: Int,
    )

    fun read(file: File): Info {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            Info(
                durationMs = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L,
                width = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 0,
                height = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 0,
            )
        } catch (_: Throwable) {
            Info(0L, 0, 0)
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun writeThumbnail(file: File, destination: File): Boolean {
        val retriever = MediaMetadataRetriever()
        var bitmap: Bitmap? = null
        return try {
            retriever.setDataSource(file.absolutePath)
            val width = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val targetWidth = THUMBNAIL_WIDTH
            val targetHeight = if (width > 0 && height > 0) {
                (targetWidth.toLong() * height / width).toInt().coerceAtLeast(1)
            } else {
                THUMBNAIL_HEIGHT
            }

            bitmap = retriever.getScaledFrameAtTime(
                THUMBNAIL_TIME_US,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                targetWidth,
                targetHeight,
            ) ?: retriever.getFrameAtTime(
                THUMBNAIL_TIME_US,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
            )

            val frame = bitmap ?: return false
            destination.parentFile?.mkdirs()
            FileOutputStream(destination).use { output ->
                BufferedOutputStream(output).use { buffered ->
                    frame.compress(Bitmap.CompressFormat.JPEG, THUMBNAIL_QUALITY, buffered)
                }
            }
            true
        } catch (_: Throwable) {
            false
        } finally {
            bitmap?.recycle()
            runCatching { retriever.release() }
        }
    }

    private const val THUMBNAIL_WIDTH = 320
    private const val THUMBNAIL_HEIGHT = 180
    private const val THUMBNAIL_QUALITY = 80
    private const val THUMBNAIL_TIME_US = 1_000_000L
}
