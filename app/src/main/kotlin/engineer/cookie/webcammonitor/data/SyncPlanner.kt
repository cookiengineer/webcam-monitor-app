package engineer.cookie.webcammonitor.data

enum class ItemState {
    REMOTE_ONLY,
    DOWNLOADED,
    SIZE_MISMATCH,
    LOCAL_ONLY,
}

data class RecordingItem(
    val name: String,
    val remote: RemoteRecording?,
    val local: LocalRecording?,
    val state: ItemState,
) {
    val displayName: String get() = RemotePath.displayName(name)

    val sizeBytes: Long get() = local?.sizeBytes ?: remote?.sizeBytes ?: 0L

    val isDownloaded: Boolean get() = state == ItemState.DOWNLOADED
}

/**
 * Merges the server listing with the local downloads.
 *
 * A local file is considered complete only when its size matches the remote
 * size. The sidecar's recorded remote size catches a file that was truncated
 * after download.
 */
object SyncPlanner {
    fun merge(
        remote: List<RemoteRecording>,
        local: List<LocalRecording>,
    ): List<RecordingItem> {
        val localByName = local.associateBy { it.name }
        val remoteByName = remote.associateBy { it.name }
        val names = (localByName.keys + remoteByName.keys).toSortedSet(compareByDescending { it })

        return names.map { name ->
            val remoteFile = remoteByName[name]
            val localFile = localByName[name]
            val state = when {
                remoteFile != null && localFile != null -> {
                    val sidecarSize = localFile.metadata?.remoteSize
                    if (localFile.sizeBytes == remoteFile.sizeBytes &&
                        (sidecarSize == null || sidecarSize == remoteFile.sizeBytes)
                    ) {
                        ItemState.DOWNLOADED
                    } else {
                        ItemState.SIZE_MISMATCH
                    }
                }

                localFile != null -> ItemState.LOCAL_ONLY
                else -> ItemState.REMOTE_ONLY
            }
            RecordingItem(
                name = name,
                remote = remoteFile,
                local = localFile,
                state = state,
            )
        }
    }

    fun downloadCandidates(items: List<RecordingItem>): List<RecordingItem> =
        items.filter {
            it.state == ItemState.REMOTE_ONLY || it.state == ItemState.SIZE_MISMATCH
        }

    fun totalRemoteBytes(items: List<RecordingItem>): Long =
        items.sumOf { it.remote?.sizeBytes ?: 0L }
}
