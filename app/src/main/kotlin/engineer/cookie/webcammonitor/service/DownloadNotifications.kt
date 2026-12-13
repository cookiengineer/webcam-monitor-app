package engineer.cookie.webcammonitor.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import engineer.cookie.webcammonitor.R
import engineer.cookie.webcammonitor.ui.MainActivity

object DownloadNotifications {
    const val CHANNEL_ID = "downloads"
    const val NOTIFICATION_ID = 2001
    private const val ERROR_NOTIFICATION_ID = 2002

    fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_download),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(
                R.string.notification_channel_download_description,
            )
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        manager.createNotificationChannel(channel)
    }

    fun build(context: Context, state: DownloadState): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentIntent(contentIntent(context))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        when (state) {
            DownloadState.Idle -> {
                builder
                    .setContentTitle(context.getString(R.string.app_name))
                    .setContentText(context.getString(R.string.ready))
                    .setOngoing(false)
                    .setShowWhen(false)
            }

            DownloadState.Connecting -> {
                builder
                    .setContentTitle(context.getString(R.string.notification_connecting))
                    .setContentText(context.getString(R.string.notification_tap))
                    .setOngoing(true)
                    .setShowWhen(false)
                    .setProgress(0, 0, true)
                    .addAction(
                        R.drawable.ic_stop,
                        context.getString(R.string.notification_stop),
                        stopIntent(context),
                    )
            }

            is DownloadState.Downloading -> {
                val percent = if (state.totalBytes > 0L) {
                    ((state.downloadedBytes * 100L) / state.totalBytes).toInt().coerceIn(0, 100)
                } else {
                    0
                }
                builder
                    .setContentTitle(context.getString(R.string.notification_downloading))
                    .setContentText(
                        context.getString(
                            R.string.notification_downloading_text,
                            state.index,
                            state.count,
                            percent,
                        ),
                    )
                    .setSubText(state.name)
                    .setOngoing(true)
                    .setShowWhen(false)
                    .setProgress(
                        100,
                        percent,
                        state.totalBytes <= 0L,
                    )
                    .addAction(
                        R.drawable.ic_stop,
                        context.getString(R.string.notification_stop),
                        stopIntent(context),
                    )
            }

            is DownloadState.Finishing -> {
                builder
                    .setContentTitle(
                        context.getString(R.string.notification_finishing, state.name),
                    )
                    .setContentText(
                        context.getString(
                            R.string.notification_downloading_text,
                            state.index,
                            state.count,
                            100,
                        ),
                    )
                    .setOngoing(true)
                    .setShowWhen(false)
                    .setProgress(0, 0, true)
            }

            is DownloadState.Error -> {
                builder
                    .setContentTitle(context.getString(R.string.notification_error))
                    .setContentText(state.message)
                    .setOngoing(false)
                    .setAutoCancel(true)
                    .setShowWhen(false)
            }
        }

        return builder.build()
    }

    @SuppressLint("MissingPermission")
    fun update(context: Context, state: DownloadState) {
        if (!notificationsEnabled(context)) return
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, build(context, state))
        }
    }

    @SuppressLint("MissingPermission")
    fun postError(context: Context, message: String) {
        if (!notificationsEnabled(context)) return
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(context.getString(R.string.notification_error))
            .setContentText(message)
            .setContentIntent(contentIntent(context))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(ERROR_NOTIFICATION_ID, notification)
        }
    }

    fun cancel(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        }
    }

    private fun notificationsEnabled(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return runCatching {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }.getOrDefault(true)
    }

    private fun contentIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun stopIntent(context: Context): PendingIntent {
        val intent = Intent(context, DownloadService::class.java).apply {
            action = DownloadService.ACTION_STOP
        }
        return PendingIntent.getService(
            context,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
