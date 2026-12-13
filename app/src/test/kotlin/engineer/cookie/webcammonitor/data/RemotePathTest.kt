package engineer.cookie.webcammonitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemotePathTest {
    @Test
    fun normalizesAbsolutePath() {
        assertEquals(
            "/home/admin/Webcam_Backup",
            RemotePath.normalize("/home/admin/Webcam_Backup/", "/home/admin", "/home/admin"),
        )
    }

    @Test
    fun expandsHomePath() {
        assertEquals(
            "/home/admin/Webcam_Backup",
            RemotePath.normalize("~/Webcam_Backup", "/home/admin", "/"),
        )
    }

    @Test
    fun resolvesRelativePathAgainstPwd() {
        assertEquals(
            "/srv/webcam/Backup",
            RemotePath.normalize("Backup", "/home/admin", "/srv/webcam"),
        )
    }

    @Test
    fun collapsesDuplicateSlashes() {
        assertEquals(
            "/srv/webcam/Backup",
            RemotePath.normalize("//srv//webcam//Backup", "/home/admin", "/"),
        )
    }

    @Test
    fun acceptsTimestampMp4() {
        assertTrue(RemotePath.isRecordingName("2026-01-01_10-00-00.mp4"))
        assertTrue(RemotePath.isRecordingName("2026-01-01_10-00-00.MP4"))
    }

    @Test
    fun rejectsPartialAndUnrelatedFiles() {
        assertFalse(RemotePath.isRecordingName("2026-01-01_10-00-00.mp4.part"))
        assertFalse(RemotePath.isRecordingName("ignore.txt"))
        assertFalse(RemotePath.isRecordingName(".hidden.mp4"))
    }

    @Test
    fun rejectsPathTraversal() {
        assertFalse(RemotePath.isRecordingName("../2026-01-01_10-00-00.mp4"))
        assertFalse(RemotePath.isRecordingName("dir/2026-01-01_10-00-00.mp4"))
        assertFalse(RemotePath.isRecordingName(".mp4"))
    }

    @Test
    fun formatsTimestampForDisplay() {
        assertEquals(
            "2026-01-01 10:00:00",
            RemotePath.displayName("2026-01-01_10-00-00.mp4"),
        )
    }

    @Test
    fun keepsOtherNamesReadable() {
        assertEquals("backup", RemotePath.displayName("backup.mp4"))
    }
}
