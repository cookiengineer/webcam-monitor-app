package engineer.cookie.webcammonitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SyncPlannerTest {
    private fun local(
        name: String,
        size: Long,
        remoteSize: Long? = size,
    ): LocalRecording = LocalRecording(
        file = File("/tmp/$name"),
        metadata = remoteSize?.let {
            LocalMetadata(
                remoteName = name,
                remoteSize = it,
                downloadedAtEpochMs = 1L,
            )
        },
        sizeBytes = size,
    )

    private fun remote(name: String, size: Long): RemoteRecording =
        RemoteRecording(name, size, 1L)

    @Test
    fun marksMatchingSizesAsDownloaded() {
        val items = SyncPlanner.merge(
            remote = listOf(remote("b.mp4", 100L)),
            local = listOf(local("b.mp4", 100L)),
        )
        assertEquals(ItemState.DOWNLOADED, items.single().state)
    }

    @Test
    fun detectsChangedRemoteSize() {
        val items = SyncPlanner.merge(
            remote = listOf(remote("b.mp4", 120L)),
            local = listOf(local("b.mp4", 100L)),
        )
        assertEquals(ItemState.SIZE_MISMATCH, items.single().state)
    }

    @Test
    fun detectsTruncatedLocalCopy() {
        val items = SyncPlanner.merge(
            remote = listOf(remote("b.mp4", 100L)),
            local = listOf(local("b.mp4", 100L, remoteSize = 120L)),
        )
        assertEquals(ItemState.SIZE_MISMATCH, items.single().state)
    }

    @Test
    fun keepsRemoteOnlyAndLocalOnlyEntries() {
        val items = SyncPlanner.merge(
            remote = listOf(remote("remote.mp4", 10L)),
            local = listOf(local("local.mp4", 20L)),
        )
        assertEquals(2, items.size)
        assertEquals(ItemState.REMOTE_ONLY, items[0].state)
        assertEquals(ItemState.LOCAL_ONLY, items[1].state)
    }

    @Test
    fun sortsNewestFirst() {
        val items = SyncPlanner.merge(
            remote = listOf(
                remote("2026-01-01_10-00-00.mp4", 1L),
                remote("2026-01-02_10-00-00.mp4", 1L),
            ),
            local = emptyList(),
        )
        assertEquals("2026-01-02_10-00-00.mp4", items[0].name)
        assertEquals("2026-01-01_10-00-00.mp4", items[1].name)
    }

    @Test
    fun downloadCandidatesIncludeMismatches() {
        val items = SyncPlanner.merge(
            remote = listOf(
                remote("a.mp4", 10L),
                remote("b.mp4", 20L),
                remote("c.mp4", 30L),
            ),
            local = listOf(
                local("b.mp4", 10L),
                local("c.mp4", 30L),
            ),
        )
        val candidates = SyncPlanner.downloadCandidates(items)
        assertEquals(setOf("a.mp4", "b.mp4"), candidates.map { it.name }.toSet())
        assertEquals(30L, SyncPlanner.totalRemoteBytes(candidates))
    }

    @Test
    fun downloadedCountIsConsistent() {
        val items = SyncPlanner.merge(
            remote = listOf(remote("a.mp4", 10L), remote("b.mp4", 20L)),
            local = listOf(local("b.mp4", 20L)),
        )
        assertTrue(items.first { it.name == "b.mp4" }.isDownloaded)
    }
}
