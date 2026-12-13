package engineer.cookie.webcammonitor.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import engineer.cookie.webcammonitor.R
import engineer.cookie.webcammonitor.data.AuthMode
import engineer.cookie.webcammonitor.data.ExportState
import engineer.cookie.webcammonitor.data.LocalMetadata
import engineer.cookie.webcammonitor.data.LocalRecording
import engineer.cookie.webcammonitor.data.RecordingItem
import engineer.cookie.webcammonitor.data.RecordingStore
import engineer.cookie.webcammonitor.data.RemoteRecording
import engineer.cookie.webcammonitor.data.Settings
import engineer.cookie.webcammonitor.data.SettingsDraft
import engineer.cookie.webcammonitor.data.SettingsError
import engineer.cookie.webcammonitor.data.SettingsRepository
import engineer.cookie.webcammonitor.data.SyncPlanner
import engineer.cookie.webcammonitor.data.ThumbnailStore
import engineer.cookie.webcammonitor.data.VideoMetadata
import engineer.cookie.webcammonitor.service.DownloadController
import engineer.cookie.webcammonitor.service.DownloadEvent
import engineer.cookie.webcammonitor.service.DownloadService
import engineer.cookie.webcammonitor.share.MediaStoreExporter
import engineer.cookie.webcammonitor.ssh.HostKeyStore
import engineer.cookie.webcammonitor.ssh.HostPin
import engineer.cookie.webcammonitor.ssh.PublicKeyInfo
import engineer.cookie.webcammonitor.ssh.SshAuth
import engineer.cookie.webcammonitor.ssh.SshClient
import engineer.cookie.webcammonitor.ssh.SshConfig
import engineer.cookie.webcammonitor.ssh.SshFailure
import engineer.cookie.webcammonitor.ssh.SshKeyManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface KeyUiState {
    data object Loading : KeyUiState

    data class Ready(val info: PublicKeyInfo) : KeyUiState

    data class Error(val message: String) : KeyUiState
}

sealed interface UiEvent {
    data class Message(val text: String, val isError: Boolean = false) : UiEvent

    data class HostKeyPrompt(val pin: HostPin) : UiEvent

    data class HostKeyChanged(val expected: HostPin, val actual: HostPin) : UiEvent
}

sealed interface TestOutcome {
    data class Ok(val count: Int) : TestOutcome

    data class Failed(val message: String) : TestOutcome

    data class HostKeyUnknown(val pin: HostPin) : TestOutcome

    data class HostKeyChanged(val expected: HostPin, val actual: HostPin) : TestOutcome
}

sealed interface InstallOutcome {
    data class Success(val installed: Boolean) : InstallOutcome

    data class Failed(val message: String) : InstallOutcome

    data class HostKeyUnknown(val pin: HostPin) : InstallOutcome

    data class HostKeyChanged(val expected: HostPin, val actual: HostPin) : InstallOutcome
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app: Application = getApplication()
    private val settingsRepository = SettingsRepository(app)
    private val store = RecordingStore(app)
    private val keyManager = SshKeyManager(app)
    private val hostKeyStore = HostKeyStore(app)

    private val _remote = MutableStateFlow<List<RemoteRecording>>(emptyList())
    private val _local = MutableStateFlow<List<LocalRecording>>(emptyList())
    private val _syncing = MutableStateFlow(false)
    private val _syncError = MutableStateFlow<String?>(null)
    private val _keyState = MutableStateFlow<KeyUiState>(KeyUiState.Loading)
    private val _hostPin = MutableStateFlow<HostPin?>(null)
    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 32)

    val settings: StateFlow<Settings> = settingsRepository.settings
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()
    val syncError: StateFlow<String?> = _syncError.asStateFlow()
    val keyState: StateFlow<KeyUiState> = _keyState.asStateFlow()
    val hostPin: StateFlow<HostPin?> = _hostPin.asStateFlow()
    val downloadState = DownloadController.state
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    val items: StateFlow<List<RecordingItem>> = combine(_remote, _local) { remote, local ->
        SyncPlanner.merge(remote, local)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val recordingsDir: File get() = store.recordingsDir

    private var refreshJob: Job? = null
    private var autoRefreshStarted = false

    init {
        refreshLocal()
        ensureKey()
        refreshHostPin()
        viewModelScope.launch {
            DownloadController.events.collect { event ->
                when (event) {
                    is DownloadEvent.Message ->
                        _events.emit(UiEvent.Message(event.text, event.isError))

                    is DownloadEvent.Complete -> {
                        refreshLocal()
                        val text = when {
                            event.downloaded == 0 && event.failed == 0 ->
                                app.getString(R.string.up_to_date)

                            event.failed == 0 ->
                                app.getString(R.string.download_complete, event.downloaded)

                            else -> app.getString(
                                R.string.download_complete_with_errors,
                                event.downloaded,
                                event.failed,
                            )
                        }
                        _events.emit(UiEvent.Message(text, event.failed > 0))
                    }
                }
            }
        }
        viewModelScope.launch {
            val current = settings.value
            if (!autoRefreshStarted && current.isConfigured && current.autoRefreshOnLaunch) {
                autoRefreshStarted = true
                refreshRemote(showErrors = false)
            }
        }
    }

    fun refreshLocal() {
        viewModelScope.launch(Dispatchers.IO) {
            store.cleanupPartFiles(DownloadController.activeName)
            val local = store.listLocal().map { item ->
                if (item.metadata == null) backfill(item) else item
            }
            _local.value = local
        }
    }

    fun refreshRemote(showErrors: Boolean = true) {
        if (refreshJob?.isActive == true) return
        val current = settings.value
        if (!current.isConfigured) {
            if (showErrors) {
                _events.tryEmit(
                    UiEvent.Message(app.getString(R.string.not_configured_hint), true),
                )
            }
            return
        }

        DownloadController.clearError()
        refreshJob = viewModelScope.launch(Dispatchers.IO) {
            _syncing.value = true
            _syncError.value = null
            try {
                val config = buildConfig(current)
                val remote = SshClient.connect(
                    config,
                    hostKeyStore.get(current.host, current.port),
                ).use { client -> client.listRecordings() }
                _remote.value = remote
                settingsRepository.updateLastSync(System.currentTimeMillis())
            } catch (failure: SshFailure.UnknownHostKey) {
                _events.emit(UiEvent.HostKeyPrompt(failure.pin))
            } catch (failure: SshFailure.HostKeyChanged) {
                _events.emit(UiEvent.HostKeyChanged(failure.expected, failure.actual))
            } catch (failure: Throwable) {
                val message = failure.message ?: failure.javaClass.simpleName
                _syncError.value = message
                if (showErrors) {
                    _events.emit(
                        UiEvent.Message(
                            app.getString(R.string.sync_failed, message),
                            true,
                        ),
                    )
                }
            } finally {
                _syncing.value = false
            }
        }
    }

    fun trustHostKey(pin: HostPin) {
        hostKeyStore.store(pin)
        refreshHostPin()
        _events.tryEmit(
            UiEvent.Message(app.getString(R.string.host_key_trusted, pin.fingerprint)),
        )
        refreshRemote(showErrors = true)
    }

    fun forgetHostKey() {
        hostKeyStore.clear()
        refreshHostPin()
        _events.tryEmit(
            UiEvent.Message(app.getString(R.string.host_key_forget_message)),
        )
    }

    fun download(names: List<String>) {
        if (names.isEmpty()) return
        val current = settings.value
        if (!current.isConfigured) {
            _events.tryEmit(
                UiEvent.Message(app.getString(R.string.not_configured_hint), true),
            )
            return
        }
        if (DownloadController.isActive) return
        if (hostKeyStore.get(current.host, current.port) == null) {
            _events.tryEmit(
                UiEvent.Message(app.getString(R.string.host_key_mismatch), true),
            )
            refreshRemote(showErrors = true)
            return
        }
        DownloadService.start(app, names)
    }

    fun cancelDownload() {
        DownloadService.stop(app)
    }

    fun delete(local: LocalRecording) {
        viewModelScope.launch(Dispatchers.IO) {
            ThumbnailStore.evict(store.thumbnailFile(local.file))
            MediaStoreExporter.delete(app, local.metadata?.publicUri)
            val deleted = store.delete(local)
            if (!deleted) {
                _events.emit(
                    UiEvent.Message(app.getString(R.string.delete_failed), true),
                )
            }
            refreshLocal()
        }
    }

    fun saveToMovies(local: LocalRecording) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = MediaStoreExporter.export(app, local)
            result.onSuccess { copy ->
                store.updateExport(local, copy.uri, copy.displayName, ExportState.DONE)
                _events.emit(
                    UiEvent.Message(app.getString(R.string.saved_to_movies)),
                )
            }.onFailure {
                store.updateExport(local, null, null, ExportState.FAILED)
                _events.emit(
                    UiEvent.Message(
                        app.getString(R.string.save_to_movies_failed),
                        true,
                    ),
                )
            }
            refreshLocal()
        }
    }

    fun regenerateKey() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { keyManager.regenerate() }
                .onSuccess { info ->
                    _keyState.value = KeyUiState.Ready(info)
                    _events.emit(
                        UiEvent.Message(app.getString(R.string.key_regenerated)),
                    )
                }
                .onFailure { failure ->
                    val message = failure.message ?: failure.javaClass.simpleName
                    _keyState.value = KeyUiState.Error(message)
                    _events.emit(
                        UiEvent.Message(
                            app.getString(R.string.key_generation_failed, message),
                            true,
                        ),
                    )
                }
        }
    }

    fun saveSettings(draft: SettingsDraft, password: String): SettingsError? {
        val error = draft.validate(settingsRepository.hasStoredPassword(), password)
        if (error != null) return error

        try {
            settingsRepository.save(
                host = draft.host.trim(),
                port = draft.portOrNull() ?: 22,
                username = draft.username.trim(),
                remotePath = draft.remotePath.trim(),
                authMode = draft.authMode,
                autoRefreshOnLaunch = draft.autoRefreshOnLaunch,
                password = password.ifEmpty { null },
            )
        } catch (failure: Throwable) {
            val message = failure.message ?: failure.javaClass.simpleName
            _events.tryEmit(
                UiEvent.Message(
                    app.getString(R.string.settings_save_failed, message),
                    true,
                ),
            )
            return SettingsError.SAVE_FAILED
        }
        _events.tryEmit(
            UiEvent.Message(app.getString(R.string.settings_saved)),
        )
        refreshHostPin()
        refreshJob?.cancel()
        refreshJob = null
        refreshRemote(showErrors = true)
        return null
    }

    suspend fun testConnection(
        draft: SettingsDraft,
        password: String,
    ): TestOutcome = withContext(Dispatchers.IO) {
        val error = draft.validate(settingsRepository.hasStoredPassword(), password)
        if (error != null) return@withContext TestOutcome.Failed(errorText(error))

        val draftSettings = draft.toSettings(settingsRepository.settings.value.lastSyncAt)
        try {
            val config = buildConfig(draftSettings, password.ifEmpty { null })
            val count = SshClient.connect(
                config,
                hostKeyStore.get(draftSettings.host, draftSettings.port),
            ).use { client -> client.listRecordings().size }
            TestOutcome.Ok(count)
        } catch (failure: SshFailure.UnknownHostKey) {
            TestOutcome.HostKeyUnknown(failure.pin)
        } catch (failure: SshFailure.HostKeyChanged) {
            TestOutcome.HostKeyChanged(failure.expected, failure.actual)
        } catch (failure: Throwable) {
            TestOutcome.Failed(failure.message ?: failure.javaClass.simpleName)
        }
    }

    suspend fun installKey(
        draft: SettingsDraft,
        password: String,
    ): InstallOutcome = withContext(Dispatchers.IO) {
        if (password.isEmpty()) {
            return@withContext InstallOutcome.Failed(
                app.getString(R.string.missing_password),
            )
        }
        val error = draft.validate(true, password)
        if (error != null) return@withContext InstallOutcome.Failed(errorText(error))

        val base = draft.toSettings(settingsRepository.settings.value.lastSyncAt)
        try {
            val info = keyManager.ensureKey()
            _keyState.value = KeyUiState.Ready(info)

            val passwordConfig = buildConfig(
                base.copy(authMode = AuthMode.PASSWORD),
                password,
            )
            val installed = SshClient.connect(
                passwordConfig,
                hostKeyStore.get(base.host, base.port),
            ).use { client -> client.installPublicKey(info.publicKeyLine) }

            // Verify key-only login before switching the saved settings.
            val keyConfig = buildConfig(base.copy(authMode = AuthMode.KEY), null)
            SshClient.connect(
                keyConfig,
                hostKeyStore.get(base.host, base.port),
            ).use { client -> client.listRecordings() }

            settingsRepository.save(
                host = base.host,
                port = base.port,
                username = base.username,
                remotePath = base.remotePath,
                authMode = AuthMode.KEY,
                autoRefreshOnLaunch = base.autoRefreshOnLaunch,
                password = null,
            )
            refreshHostPin()
            refreshRemote(showErrors = true)
            InstallOutcome.Success(installed)
        } catch (failure: SshFailure.UnknownHostKey) {
            InstallOutcome.HostKeyUnknown(failure.pin)
        } catch (failure: SshFailure.HostKeyChanged) {
            InstallOutcome.HostKeyChanged(failure.expected, failure.actual)
        } catch (failure: Throwable) {
            InstallOutcome.Failed(failure.message ?: failure.javaClass.simpleName)
        }
    }

    private fun buildConfig(
        settings: Settings,
        passwordOverride: String? = null,
    ): SshConfig {
        val auth = when (settings.authMode) {
            AuthMode.KEY -> {
                val info = keyManager.ensureKey()
                _keyState.value = KeyUiState.Ready(info)
                SshAuth.Key(keyManager.privateKey())
            }

            AuthMode.PASSWORD -> {
                val password = passwordOverride ?: settingsRepository.password()
                    ?: throw SshFailure.Authentication("no password stored")
                SshAuth.Password(password)
            }
        }
        return SshConfig(
            host = settings.host,
            port = settings.port,
            username = settings.username,
            remotePath = settings.remotePath,
            auth = auth,
        )
    }

    private fun ensureKey() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { keyManager.ensureKey() }
                .onSuccess { _keyState.value = KeyUiState.Ready(it) }
                .onFailure {
                    _keyState.value = KeyUiState.Error(
                        it.message ?: it.javaClass.simpleName,
                    )
                }
        }
    }

    private fun refreshHostPin() {
        _hostPin.value = hostKeyStore.get(settings.value.host, settings.value.port)
    }

    fun thumbnailFile(local: LocalRecording): File = store.thumbnailFile(local.file)

    fun hasStoredPassword(): Boolean = settingsRepository.hasStoredPassword()

    private fun backfill(local: LocalRecording): LocalRecording {
        return runCatching {
            val info = VideoMetadata.read(local.file)
            store.writeMetadata(
                local.file,
                LocalMetadata(
                    remoteName = local.name,
                    remoteSize = local.sizeBytes,
                    downloadedAtEpochMs = local.file.lastModified(),
                    durationMs = info.durationMs,
                    width = info.width,
                    height = info.height,
                ),
            )
            runCatching {
                VideoMetadata.writeThumbnail(
                    local.file,
                    store.thumbnailFile(local.file),
                )
            }
            store.toLocal(local.file)
        }.getOrDefault(local)
    }

    private fun errorText(error: SettingsError): String = app.getString(
        when (error) {
            SettingsError.MISSING_HOST -> R.string.missing_host
            SettingsError.INVALID_PORT -> R.string.invalid_port
            SettingsError.MISSING_USERNAME -> R.string.missing_username
            SettingsError.MISSING_PATH -> R.string.missing_path
            SettingsError.MISSING_PASSWORD -> R.string.missing_password
            SettingsError.SAVE_FAILED -> R.string.settings_save_failed_short
        },
    )
}
