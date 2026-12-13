package engineer.cookie.webcammonitor.service

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface DownloadState {
    data object Idle : DownloadState

    data object Connecting : DownloadState

    data class Downloading(
        val name: String,
        val index: Int,
        val count: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : DownloadState

    data class Finishing(
        val name: String,
        val index: Int,
        val count: Int,
    ) : DownloadState

    data class Error(val message: String) : DownloadState
}

sealed interface DownloadEvent {
    data class Message(val text: String, val isError: Boolean = false) : DownloadEvent

    data class Complete(val downloaded: Int, val failed: Int) : DownloadEvent
}

/**
 * Process-wide bridge between the download service and the Compose UI.
 * The service and activity always run in the same process.
 */
object DownloadController {
    private val _state = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val state: StateFlow<DownloadState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<DownloadEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<DownloadEvent> = _events.asSharedFlow()

    val isActive: Boolean
        get() = when (_state.value) {
            is DownloadState.Connecting,
            is DownloadState.Downloading,
            is DownloadState.Finishing,
            -> true

            else -> false
        }

    val activeName: String?
        get() = when (val current = _state.value) {
            is DownloadState.Downloading -> current.name
            is DownloadState.Finishing -> current.name
            else -> null
        }

    internal fun setState(state: DownloadState) {
        _state.value = state
    }

    fun clearError() {
        if (_state.value is DownloadState.Error) {
            _state.value = DownloadState.Idle
        }
    }

    fun emit(event: DownloadEvent) {
        _events.tryEmit(event)
    }
}
