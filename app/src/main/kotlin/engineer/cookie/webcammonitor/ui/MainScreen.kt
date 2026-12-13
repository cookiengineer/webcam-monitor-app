package engineer.cookie.webcammonitor.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import engineer.cookie.webcammonitor.R
import engineer.cookie.webcammonitor.data.ItemState
import engineer.cookie.webcammonitor.data.LocalRecording
import engineer.cookie.webcammonitor.data.RecordingItem
import engineer.cookie.webcammonitor.data.SyncPlanner
import engineer.cookie.webcammonitor.data.ThumbnailStore
import engineer.cookie.webcammonitor.service.DownloadState
import engineer.cookie.webcammonitor.share.ShareManager
import engineer.cookie.webcammonitor.share.ZipPacker
import engineer.cookie.webcammonitor.ssh.HostPin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val recordings by viewModel.items.collectAsStateWithLifecycle()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle()
    val syncError by viewModel.syncError.collectAsStateWithLifecycle()
    val keyState by viewModel.keyState.collectAsStateWithLifecycle()
    val hostPin by viewModel.hostPin.collectAsStateWithLifecycle()
    val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var showSettings by rememberSaveable { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<LocalRecording?>(null) }
    var zipInProgress by remember { mutableStateOf<String?>(null) }
    var hostKeyPrompt by remember { mutableStateOf<HostPin?>(null) }
    var hostKeyChanged by remember { mutableStateOf<Pair<HostPin, HostPin>?>(null) }
    var pendingDownload by remember { mutableStateOf<List<RecordingItem>?>(null) }
    var pendingStartNames by remember { mutableStateOf<List<String>?>(null) }
    var showNotificationRationale by remember { mutableStateOf(false) }

    fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val names = pendingStartNames
        pendingStartNames = null
        if (!granted) showNotificationRationale = true
        if (names != null) viewModel.download(names)
    }

    fun startDownload(names: List<String>) {
        if (names.isEmpty()) return
        if (!hasNotificationPermission()) {
            pendingStartNames = names
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.download(names)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is UiEvent.Message -> snackbarHostState.showSnackbar(event.text)
                is UiEvent.HostKeyPrompt -> hostKeyPrompt = event.pin
                is UiEvent.HostKeyChanged ->
                    hostKeyChanged = event.expected to event.actual
            }
        }
    }

    LifecycleResumeEffect(Unit) {
        viewModel.refreshLocal()
        onPauseOrDispose { }
    }

    val candidates = remember(recordings) { SyncPlanner.downloadCandidates(recordings) }
    val downloadedCount = remember(recordings) { recordings.count { it.isDownloaded } }
    val freeBytes by produceState(
        initialValue = viewModel.recordingsDir.usableSpace,
        key1 = recordings,
        key2 = downloadState,
    ) {
        value = viewModel.recordingsDir.usableSpace
    }

    val isActiveDownload = downloadState is DownloadState.Connecting ||
        downloadState is DownloadState.Downloading ||
        downloadState is DownloadState.Finishing
    val activeItemName = when (val state = downloadState) {
        is DownloadState.Downloading -> state.name
        is DownloadState.Finishing -> state.name
        else -> null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                actions = {
                    if (syncing) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .size(20.dp)
                                .padding(end = 8.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        IconButton(
                            onClick = { viewModel.refreshRemote() },
                            enabled = !isActiveDownload,
                        ) {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.refresh),
                            )
                        }
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(
                            Icons.Rounded.Settings,
                            contentDescription = stringResource(R.string.settings),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SyncPanel(
                    settingsConfigured = settings.isConfigured,
                    syncing = syncing,
                    downloadState = downloadState,
                    newCount = candidates.size,
                    newBytes = SyncPlanner.totalRemoteBytes(candidates),
                    downloadedCount = downloadedCount,
                    freeBytes = freeBytes,
                    lastSyncAt = settings.lastSyncAt,
                    error = syncError,
                    onPrimary = {
                        when {
                            isActiveDownload -> viewModel.cancelDownload()
                            !settings.isConfigured -> showSettings = true
                            candidates.isNotEmpty() -> pendingDownload = candidates
                            else -> viewModel.refreshRemote()
                        }
                    },
                    onRetry = { viewModel.refreshRemote() },
                )
            }

            if (!settings.isConfigured) {
                item {
                    Text(
                        text = stringResource(R.string.not_configured_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                Text(
                    text = stringResource(R.string.recordings),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                )
            }

            if (recordings.isEmpty()) {
                item { EmptyRecordings() }
            } else {
                items(recordings, key = { it.name }) { item ->
                    RecordingCard(
                        item = item,
                        downloadState = downloadState,
                        activeItemName = activeItemName,
                        zipInProgress = zipInProgress == item.name,
                        thumbnailFile = item.local?.let { viewModel.thumbnailFile(it) },
                        onPlay = {
                            item.local?.let { local ->
                                context.startActivity(
                                    PlayerActivity.intent(context, local),
                                )
                            }
                        },
                        onDownload = {
                            if (item.remote != null) startDownload(listOf(item.name))
                        },
                        onShareRaw = {
                            item.local?.let { local ->
                                runCatching { ShareManager.shareVideo(context, local) }
                                    .onFailure { failure ->
                                        scope.launch {
                                            snackbarHostState.showSnackbar(
                                                context.getString(
                                                    R.string.share_failed,
                                                    failure.message ?: "unknown error",
                                                ),
                                            )
                                        }
                                    }
                            }
                        },
                        onShareZip = {
                            item.local?.let { local ->
                                scope.launch {
                                    zipInProgress = item.name
                                    try {
                                        val zip = withContext(Dispatchers.IO) {
                                            val required =
                                                local.file.length() + 50L * 1024L * 1024L
                                            val free = context.cacheDir.usableSpace
                                            if (free in 1 until required) {
                                                throw IOException("not enough free space")
                                            }
                                            val destination =
                                                ShareManager.zipDestination(context, local)
                                            ZipPacker.createZip(local.file, destination)
                                            destination
                                        }
                                        ShareManager.shareZip(context, zip)
                                    } catch (failure: Throwable) {
                                        snackbarHostState.showSnackbar(
                                            context.getString(
                                                R.string.zip_failed,
                                                failure.message ?: "unknown error",
                                            ),
                                        )
                                    } finally {
                                        zipInProgress = null
                                    }
                                }
                            }
                        },
                        onSaveToMovies = { item.local?.let(viewModel::saveToMovies) },
                        onDelete = { item.local?.let { deleteCandidate = it } },
                    )
                }
            }
        }
    }

    if (showSettings) {
        SettingsSheet(
            settings = settings,
            keyState = keyState,
            hostPin = hostPin,
            recordingsDir = viewModel.recordingsDir,
            hasStoredPassword = viewModel.hasStoredPassword(),
            onSave = viewModel::saveSettings,
            onTest = viewModel::testConnection,
            onInstall = viewModel::installKey,
            onRegenerateKey = viewModel::regenerateKey,
            onForgetHostKey = viewModel::forgetHostKey,
            onTrustHostKey = viewModel::trustHostKey,
            onMessage = { text -> scope.launch { snackbarHostState.showSnackbar(text) } },
            onDismiss = { showSettings = false },
        )
    }

    pendingDownload?.let { pending ->
        val totalBytes = SyncPlanner.totalRemoteBytes(pending)
        AlertDialog(
            onDismissRequest = { pendingDownload = null },
            title = { Text(stringResource(R.string.download_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.download_confirm_message,
                        pending.size,
                        formatBytes(context, totalBytes),
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val names = pending.map { it.name }
                        pendingDownload = null
                        startDownload(names)
                    },
                ) { Text(stringResource(R.string.download_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDownload = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    deleteCandidate?.let { recording ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text(stringResource(R.string.delete_recording_title)) },
            text = { Text(stringResource(R.string.delete_recording_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteCandidate = null
                        viewModel.delete(recording)
                    },
                ) { Text(stringResource(R.string.delete_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    hostKeyPrompt?.let { pin ->
        AlertDialog(
            onDismissRequest = { hostKeyPrompt = null },
            title = { Text(stringResource(R.string.host_key_unknown_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.host_key_unknown_message,
                        "${pin.host}:${pin.port}",
                        pin.fingerprint,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        hostKeyPrompt = null
                        viewModel.trustHostKey(pin)
                    },
                ) { Text(stringResource(R.string.host_key_trust)) }
            },
            dismissButton = {
                TextButton(onClick = { hostKeyPrompt = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    hostKeyChanged?.let { (expected, actual) ->
        AlertDialog(
            onDismissRequest = { hostKeyChanged = null },
            title = { Text(stringResource(R.string.host_key_changed_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.host_key_changed_message,
                        expected.fingerprint,
                        actual.fingerprint,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        hostKeyChanged = null
                        viewModel.trustHostKey(actual)
                    },
                ) { Text(stringResource(R.string.host_key_forget_and_trust)) }
            },
            dismissButton = {
                TextButton(onClick = { hostKeyChanged = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showNotificationRationale) {
        AlertDialog(
            onDismissRequest = { showNotificationRationale = false },
            title = { Text(stringResource(R.string.permission_notifications_title)) },
            text = { Text(stringResource(R.string.permission_notifications_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showNotificationRationale = false
                        openAppSettings(context)
                    },
                ) { Text(stringResource(R.string.permission_settings)) }
            },
            dismissButton = {
                TextButton(onClick = { showNotificationRationale = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun SyncPanel(
    settingsConfigured: Boolean,
    syncing: Boolean,
    downloadState: DownloadState,
    newCount: Int,
    newBytes: Long,
    downloadedCount: Int,
    freeBytes: Long,
    lastSyncAt: Long,
    error: String?,
    onPrimary: () -> Unit,
    onRetry: () -> Unit,
) {
    val context = LocalContext.current
    val isActive = downloadState is DownloadState.Connecting ||
        downloadState is DownloadState.Downloading ||
        downloadState is DownloadState.Finishing
    val progress = downloadState as? DownloadState.Downloading

    val statusColor = when {
        downloadState is DownloadState.Error -> MaterialTheme.colorScheme.error
        isActive -> MaterialTheme.colorScheme.tertiary
        settingsConfigured -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline
    }
    val statusText = when {
        !settingsConfigured -> stringResource(R.string.not_configured)
        downloadState is DownloadState.Error -> stringResource(R.string.notification_error)
        downloadState is DownloadState.Connecting -> stringResource(R.string.connecting)
        downloadState is DownloadState.Finishing -> stringResource(R.string.preparing)
        progress != null -> stringResource(R.string.downloading)
        syncing -> stringResource(R.string.listing)
        newCount > 0 -> stringResource(R.string.new_count, newCount)
        else -> stringResource(R.string.up_to_date)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(statusColor),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelLarge,
                    color = statusColor,
                )
            }

            Spacer(Modifier.height(12.dp))

            FilledIconButton(
                onClick = onPrimary,
                enabled = !syncing || isActive,
                modifier = Modifier.size(96.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = if (isActive) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    contentColor = if (isActive) {
                        MaterialTheme.colorScheme.onError
                    } else {
                        MaterialTheme.colorScheme.onPrimary
                    },
                ),
            ) {
                when {
                    isActive -> Icon(
                        painter = painterResource(R.drawable.ic_stop),
                        contentDescription = stringResource(R.string.stop_sync),
                        modifier = Modifier.size(40.dp),
                    )

                    syncing -> CircularProgressIndicator(
                        modifier = Modifier.size(36.dp),
                        strokeWidth = 3.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )

                    else -> Icon(
                        painter = painterResource(
                            if (settingsConfigured && newCount == 0) {
                                R.drawable.ic_sync
                            } else {
                                R.drawable.ic_download
                            },
                        ),
                        contentDescription = stringResource(R.string.sync),
                        modifier = Modifier.size(42.dp),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = when {
                    progress != null -> {
                        val percent = if (progress.totalBytes > 0L) {
                            ((progress.downloadedBytes * 100L) / progress.totalBytes)
                                .toInt()
                                .coerceIn(0, 100)
                        } else {
                            0
                        }
                        stringResource(
                            R.string.progress_summary_name,
                            progress.index,
                            progress.count,
                            percent,
                            progress.name,
                        )
                    }

                    !settingsConfigured -> stringResource(R.string.not_configured_hint)
                    newCount > 0 -> stringResource(
                        R.string.download_new_size,
                        newCount,
                        formatBytes(context, newBytes),
                    )
                    else -> stringResource(
                        R.string.last_sync,
                        relativeTime(lastSyncAt),
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(16.dp))

            if (progress != null) {
                val fraction = if (progress.totalBytes > 0L) {
                    (progress.downloadedBytes.toFloat() / progress.totalBytes)
                        .coerceIn(0f, 1f)
                } else {
                    0f
                }
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.downloaded_count, downloadedCount),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Text(
                        text = stringResource(
                            R.string.free_space,
                            formatBytes(context, freeBytes),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (settingsConfigured) {
                    Text(
                        text = stringResource(R.string.last_sync, relativeTime(lastSyncAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRetry) {
                        Text(stringResource(R.string.retry))
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyRecordings() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_videocam),
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.outline,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.no_recordings),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.no_recordings_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RecordingCard(
    item: RecordingItem,
    downloadState: DownloadState,
    activeItemName: String?,
    zipInProgress: Boolean,
    thumbnailFile: File?,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onShareRaw: () -> Unit,
    onShareZip: () -> Unit,
    onSaveToMovies: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var shareMenuExpanded by remember { mutableStateOf(false) }
    var overflowExpanded by remember { mutableStateOf(false) }
    val local = item.local
    val isActive = activeItemName == item.name
    val progress = (downloadState as? DownloadState.Downloading)
        ?.takeIf { it.name == item.name }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Thumbnail(
                    file = thumbnailFile,
                    modifier = Modifier
                        .size(width = 88.dp, height = 52.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = buildString {
                            append(formatBytes(context, item.sizeBytes))
                            if (item.isDownloaded && item.local != null &&
                                item.local.durationMs > 0L
                            ) {
                                append(" • ")
                                append(formatDuration(item.local.durationMs))
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when (item.state) {
                            ItemState.DOWNLOADED -> stringResource(R.string.downloaded)
                            ItemState.REMOTE_ONLY -> stringResource(R.string.remote_only)
                            ItemState.LOCAL_ONLY -> stringResource(R.string.local_only)
                            ItemState.SIZE_MISMATCH -> stringResource(R.string.size_mismatch)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = when (item.state) {
                            ItemState.SIZE_MISMATCH -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    ExportStatus(item)
                }

                if (local != null && item.state == ItemState.SIZE_MISMATCH) {
                    IconButton(
                        onClick = onDownload,
                        enabled = !isActive,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_download),
                            contentDescription = stringResource(R.string.redownload),
                        )
                    }
                }

                if (local != null) {
                    if (item.state != ItemState.SIZE_MISMATCH) {
                        IconButton(
                            onClick = onPlay,
                            enabled = !isActive && !zipInProgress,
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.play),
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { shareMenuExpanded = true },
                                enabled = !isActive && !zipInProgress,
                            ) {
                                Icon(
                                    Icons.Rounded.Share,
                                    contentDescription = stringResource(R.string.share),
                                )
                            }
                            DropdownMenu(
                                expanded = shareMenuExpanded,
                                onDismissRequest = { shareMenuExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.share_raw)) },
                                    onClick = {
                                        shareMenuExpanded = false
                                        onShareRaw()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.share_zip)) },
                                    onClick = {
                                        shareMenuExpanded = false
                                        onShareZip()
                                    },
                                    enabled = !zipInProgress,
                                )
                            }
                        }
                    }

                    Box {
                        IconButton(onClick = { overflowExpanded = true }) {
                            Icon(
                                Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.more_actions),
                            )
                        }
                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { overflowExpanded = false },
                        ) {
                            if (item.state != ItemState.SIZE_MISMATCH &&
                                item.local?.exportState != engineer.cookie.webcammonitor.data.ExportState.DONE
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.save_to_movies)) },
                                    onClick = {
                                        overflowExpanded = false
                                        onSaveToMovies()
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.delete_local),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    overflowExpanded = false
                                    onDelete()
                                },
                            )
                        }
                    }
                } else {
                    IconButton(
                        onClick = onDownload,
                        enabled = !isActive,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_download),
                            contentDescription = stringResource(
                                if (item.state == ItemState.SIZE_MISMATCH) {
                                    R.string.redownload
                                } else {
                                    R.string.download
                                },
                            ),
                        )
                    }
                }
            }

            if (progress != null) {
                Spacer(Modifier.height(8.dp))
                val fraction = if (progress.totalBytes > 0L) {
                    (progress.downloadedBytes.toFloat() / progress.totalBytes)
                        .coerceIn(0f, 1f)
                } else {
                    0f
                }
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(
                        R.string.of_total,
                        formatBytes(context, progress.downloadedBytes),
                        formatBytes(context, progress.totalBytes),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            if (item.state == ItemState.SIZE_MISMATCH) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.incomplete_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (zipInProgress) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.zip_preparing),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExportStatus(item: RecordingItem) {
    val local = item.local ?: return
    if (item.state == ItemState.SIZE_MISMATCH) return
    when (local.exportState) {
        engineer.cookie.webcammonitor.data.ExportState.DONE -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.public_copy_done),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        engineer.cookie.webcammonitor.data.ExportState.FAILED -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.public_copy_failed),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        engineer.cookie.webcammonitor.data.ExportState.NONE -> Unit
    }
}

@Composable
private fun Thumbnail(file: File?, modifier: Modifier = Modifier) {
    val bitmap by produceState<android.graphics.Bitmap?>(
        initialValue = null,
        key1 = file?.absolutePath,
        key2 = file?.lastModified(),
    ) {
        value = withContext(Dispatchers.IO) {
            file?.let { ThumbnailStore.load(it) }
        }
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = modifier,
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    painter = painterResource(R.drawable.ic_videocam),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
    }
}

private fun formatBytes(context: Context, bytes: Long): String =
    Formatter.formatShortFileSize(context, bytes.coerceAtLeast(0L))

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1_000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
    }
}

private fun relativeTime(epochMs: Long): String {
    if (epochMs <= 0L) return "never"
    return DateUtils.getRelativeTimeSpanString(
        epochMs,
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS,
    ).toString()
}

private fun openAppSettings(context: Context) {
    val intent = Intent(
        AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    )
    context.startActivity(intent)
}
