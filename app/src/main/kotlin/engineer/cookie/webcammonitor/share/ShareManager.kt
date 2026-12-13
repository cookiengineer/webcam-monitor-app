package engineer.cookie.webcammonitor.share

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import engineer.cookie.webcammonitor.data.LocalRecording
import java.io.File

object ShareManager {
    const val MIME_MP4 = "video/mp4"
    const val MIME_ZIP = "application/zip"

    fun shareVideo(context: Context, recording: LocalRecording) {
        shareFile(
            context = context,
            file = recording.file,
            mimeType = MIME_MP4,
            subject = recording.displayName,
        )
    }

    fun shareZip(context: Context, zipFile: File) {
        shareFile(
            context = context,
            file = zipFile,
            mimeType = MIME_ZIP,
            subject = zipFile.name,
        )
    }

    fun zipDestination(context: Context, recording: LocalRecording): File {
        val directory = File(context.cacheDir, "shared").apply { mkdirs() }
        return File(directory, ZipPacker.zipFileNameFor(recording.file))
    }

    fun cleanupCache(context: Context) {
        ZipPacker.cleanupCache(File(context.cacheDir, "shared"))
    }

    private fun shareFile(
        context: Context,
        file: File,
        mimeType: String,
        subject: String,
    ) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            clipData = ClipData.newUri(context.contentResolver, subject, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooser = Intent.createChooser(intent, subject)
        if (context !is Activity) {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
