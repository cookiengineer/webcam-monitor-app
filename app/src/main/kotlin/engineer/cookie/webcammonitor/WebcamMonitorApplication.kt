package engineer.cookie.webcammonitor

import android.app.Application
import engineer.cookie.webcammonitor.service.DownloadNotifications
import engineer.cookie.webcammonitor.share.ShareManager

class WebcamMonitorApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        DownloadNotifications.createChannel(this)
        ShareManager.cleanupCache(this)
    }
}
