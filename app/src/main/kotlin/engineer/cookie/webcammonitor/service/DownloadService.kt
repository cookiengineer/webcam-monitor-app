package engineer.cookie.webcammonitor.service

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import engineer.cookie.webcammonitor.R
import engineer.cookie.webcammonitor.data.LocalMetadata
import engineer.cookie.webcammonitor.data.RecordingStore
import engineer.cookie.webcammonitor.data.SettingsRepository
import engineer.cookie.webcammonitor.data.VideoMetadata
import engineer.cookie.webcammonitor.ssh.HostKeyStore
import engineer.cookie.webcammonitor.ssh.SshAuth
import engineer.cookie.webcammonitor.ssh.SshClient
import engineer.cookie.webcammonitor.ssh.SshConfig
import engineer.cookie.webcammonitor.ssh.SshFailure
import engineer.cookie.webcammonitor.ssh.SshKeyManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Sequential SFTP downloader that keeps running while the screen is off or the
 * task is swiped away. Downloads are crash-safe: each file is written to
 * `<name>.mp4.part` and renamed only after the remote size is verified.
 */
class DownloadService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var keyManager: SshKeyManager
    private lateinit var hostKeyStore: HostKeyStore
    private lateinit var store: RecordingStore

    private var job: Job? = null
    @Volatile
    private var client: SshClient? = null
    @Volatile
    private var activePart: File? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val cancelled = AtomicBoolean(false)

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(this)
        keyManager = SshKeyManager(this)
        hostKeyStore = HostKeyStore(this)
        store = RecordingStore(this)
        DownloadNotifications.createChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val names = intent.getStringArrayListExtra(EXTRA_NAMES).orEmpty()
                startDownload(names)
            }

            ACTION_STOP -> stopDownload()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep downloading when the user swipes the task away.
    }

    override fun onDestroy() {
        job?.cancel()
        job = null
        runCatching { client?.close() }
        client = null
        cancelled.set(true)
        activePart?.delete()
        activePart = null
        releaseWakeLock()
        if (DownloadController.state.value !is DownloadState.Error) {
            DownloadController.setState(DownloadState.Idle)
        }
        DownloadNotifications.cancel(this)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startDownload(names: List<String>) {
        if (job?.isActive == true) return
        cancelled.set(false)
        store.cleanupPartFiles(DownloadController.activeName)

        val connecting = DownloadState.Connecting
        DownloadController.setState(connecting)
        startForegroundCompat(connecting)
        acquireWakeLock()

        job = serviceScope.launch {
            runDownloads(names.filter { it.isNotBlank() }.distinct())
        }
    }

    private suspend fun runDownloads(names: List<String>) {
        var downloaded = 0
        var failed = 0
        try {
            if (names.isEmpty()) {
                throw SshFailure.Connection("no recordings selected")
            }
            val settings = settingsRepository.settings.value
            if (!settings.isConfigured) {
                throw SshFailure.Connection("configure the storage server in Settings")
            }

            val auth = when (settings.authMode) {
                engineer.cookie.webcammonitor.data.AuthMode.KEY -> {
                    keyManager.ensureKey()
                    SshAuth.Key(keyManager.privateKey())
                }

                engineer.cookie.webcammonitor.data.AuthMode.PASSWORD ->
                    SshAuth.Password(
                        settingsRepository.password()
                            ?: throw SshFailure.Authentication("no password stored"),
                    )
            }

            val config = SshConfig(
                host = settings.host,
                port = settings.port,
                username = settings.username,
                remotePath = settings.remotePath,
                auth = auth,
            )

            val newClient = SshClient.connect(
                config,
                hostKeyStore.get(settings.host, settings.port),
            )
            client = newClient

            val remote = newClient.listRecordings().associateBy { it.name }
            val queue = names.filter { remote.containsKey(it) }
            if (queue.isEmpty()) {
                DownloadController.emit(DownloadEvent.Complete(0, 0))
                return
            }

            for ((index, name) in queue.withIndex()) {
                if (cancelled.get()) break
                val recording = remote[name] ?: continue
                try {
                    downloadOne(
                        newClient,
                        name = name,
                        remoteSize = recording.sizeBytes,
                        index = index + 1,
                        count = queue.size,
                    )
                    downloaded += 1
                } catch (cancelledError: CancellationException) {
                    throw cancelledError
                } catch (failure: Throwable) {
                    if (cancelled.get()) break
                    failed += 1
                    DownloadController.emit(
                        DownloadEvent.Message(
                            getString(
                                R.string.download_failed,
                                failure.message ?: failure.javaClass.simpleName,
                            ),
                            isError = true,
                        ),
                    )
                }
            }

            if (cancelled.get()) {
                DownloadController.emit(
                    DownloadEvent.Message(getString(R.string.cancelled)),
                )
            } else {
                DownloadController.emit(DownloadEvent.Complete(downloaded, failed))
            }
        } catch (cancelledError: CancellationException) {
            DownloadController.emit(
                DownloadEvent.Message(getString(R.string.cancelled)),
            )
        } catch (failure: Throwable) {
            if (!cancelled.get()) {
                val message = failure.message ?: failure.javaClass.simpleName
                val error = DownloadState.Error(message)
                DownloadController.setState(error)
                DownloadNotifications.postError(this, message)
                DownloadController.emit(
                    DownloadEvent.Message(
                        getString(R.string.download_failed, message),
                        isError = true,
                    ),
                )
            }
        } finally {
            runCatching { client?.close() }
            client = null
            releaseWakeLock()
            if (DownloadController.state.value !is DownloadState.Error) {
                DownloadController.setState(DownloadState.Idle)
            }
            DownloadNotifications.cancel(this)
            stopForegroundCompat()
            stopSelf()
        }
    }

    private fun downloadOne(
        ssh: SshClient,
        name: String,
        remoteSize: Long,
        index: Int,
        count: Int,
    ) {
        val free = store.recordingsDir.usableSpace
        if (free in 1 until remoteSize + RESERVE_BYTES) {
            throw SshFailure.Transfer(getString(R.string.storage_low))
        }

        val part = store.partFile(name)
        part.delete()
        activePart = part

        updateState(
            DownloadState.Downloading(
                name = name,
                index = index,
                count = count,
                downloadedBytes = 0L,
                totalBytes = remoteSize,
            ),
        )

        var lastUpdate = 0L
        var lastPercent = -1
        ssh.download(name, part, remoteSize) { downloaded, total ->
            if (cancelled.get()) {
                false
            } else {
                val now = SystemClock.elapsedRealtime()
                val percent = if (total > 0L) ((downloaded * 100L) / total).toInt() else -1
                if (now - lastUpdate >= PROGRESS_INTERVAL_MS || percent != lastPercent) {
                    lastUpdate = now
                    lastPercent = percent
                    updateState(
                        DownloadState.Downloading(
                            name = name,
                            index = index,
                            count = count,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                        ),
                    )
                }
                true
            }
        }

        if (cancelled.get()) {
            part.delete()
            activePart = null
            return
        }

        val finalFile = store.finalFile(name)
        if (finalFile.exists() && !finalFile.delete()) {
            throw SshFailure.Transfer("Could not replace the existing local file")
        }
        val renamed = part.renameTo(finalFile) || runCatching {
            part.copyTo(finalFile, overwrite = true)
            part.delete()
            true
        }.getOrDefault(false)
        activePart = null
        if (!renamed) {
            throw SshFailure.Transfer("Could not finalise the downloaded file")
        }

        updateState(
            DownloadState.Finishing(
                name = name,
                index = index,
                count = count,
            ),
        )

        val info = VideoMetadata.read(finalFile)
        store.writeMetadata(
            finalFile,
            LocalMetadata(
                remoteName = name,
                remoteSize = remoteSize,
                downloadedAtEpochMs = System.currentTimeMillis(),
                durationMs = info.durationMs,
                width = info.width,
                height = info.height,
            ),
        )
        runCatching {
            VideoMetadata.writeThumbnail(finalFile, store.thumbnailFile(finalFile))
        }
    }

    private fun updateState(state: DownloadState) {
        DownloadController.setState(state)
        if (!cancelled.get()) {
            DownloadNotifications.update(this, state)
        }
    }

    private fun stopDownload() {
        cancelled.set(true)
        runCatching { client?.close() }
        job?.cancel()
        activePart?.delete()
        activePart = null
        releaseWakeLock()
        DownloadController.setState(DownloadState.Idle)
        DownloadNotifications.cancel(this)
        stopForegroundCompat()
        stopSelf()
    }

    @SuppressLint("MissingPermission", "WakelockTimeout")
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val powerManager = getSystemService(PowerManager::class.java) ?: return
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "WebcamMonitor:download",
        ).apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { lock ->
            if (lock.isHeld) runCatching { lock.release() }
        }
        wakeLock = null
    }

    private fun startForegroundCompat(state: DownloadState) {
        startForeground(
            DownloadNotifications.NOTIFICATION_ID,
            DownloadNotifications.build(this, state),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    private fun stopForegroundCompat() {
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    companion object {
        const val ACTION_START = "engineer.cookie.webcammonitor.action.DOWNLOAD_START"
        const val ACTION_STOP = "engineer.cookie.webcammonitor.action.DOWNLOAD_STOP"
        private const val EXTRA_NAMES = "names"
        private const val PROGRESS_INTERVAL_MS = 250L
        private const val RESERVE_BYTES = 64L * 1024L * 1024L

        fun start(context: Context, names: List<String>) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_START
                putStringArrayListExtra(EXTRA_NAMES, ArrayList(names))
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
