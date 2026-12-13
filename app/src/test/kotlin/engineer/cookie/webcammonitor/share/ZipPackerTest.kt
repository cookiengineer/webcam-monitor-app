package engineer.cookie.webcammonitor.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipFile

class ZipPackerTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun storesVideoWithoutRecompression() {
        val source = temporaryFolder.newFile("2026-01-01_10-00-00.mp4")
        val payload = ByteArray(128 * 1024) { (it % 251).toByte() }
        source.writeBytes(payload)
        val destination = temporaryFolder.newFile("out.zip")

        ZipPacker.createZip(source, destination)

        ZipFile(destination).use { zip ->
            val entries = mutableListOf<java.util.zip.ZipEntry>()
            val enumeration = zip.entries()
            while (enumeration.hasMoreElements()) entries += enumeration.nextElement()
            val entry = entries.single()
            assertEquals("2026-01-01_10-00-00.mp4", entry.name)
            assertEquals(java.util.zip.ZipEntry.STORED, entry.method)
            assertEquals(payload.size.toLong(), entry.size)
            assertTrue(zip.getInputStream(entry).readBytes().contentEquals(payload))
        }
    }

    @Test
    fun replacesDotMp4WithDotZip() {
        val source = temporaryFolder.newFile("2026-01-01_10-00-00.mp4")
        assertEquals("2026-01-01_10-00-00.zip", ZipPacker.zipFileNameFor(source))
    }
}
