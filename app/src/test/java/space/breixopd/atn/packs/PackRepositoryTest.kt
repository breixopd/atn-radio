package space.breixopd.atn.packs

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.breixopd.atn.data.GeneratedScript
import space.breixopd.atn.show.ShowStore
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PackRepositoryTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun installAndRemoveLeaveExistingShowUntouched() = runBlocking {
        val shows = temp.newFolder("shows")
        val repository = PackRepository(shows, temp.newFolder("packs"))
        val store = ShowStore(shows)
        val render = temp.newFile("local.wav").apply { writeBytes(audio) }
        val local = store.save(GeneratedScript("My episode", emptyList()), render, "test")
        val zip = archive(show(local.meta.id) + show("pilot"))
        val pack = listing(zip, showCount = 2)

        assertEquals(1, repository.install(pack, zip))
        assertEquals(1, repository.installedCount(pack.id))
        repository.remove(pack)

        assertEquals(local.meta, store.list().single().meta)
        assertTrue(local.audioFile.isFile)
        assertFalse(render.exists())
        assertFalse(File(shows, "pilot").exists())
    }

    @Test
    fun rejectsInvalidMetadataBeforePublishingAnyShow() {
        val shows = temp.newFolder("shows")
        val repository = PackRepository(shows, temp.newFolder("packs"))
        val zip = archive(show("good") + show("bad", id = "../local"))
        val pack = listing(zip, showCount = 2)

        assertThrows(IOException::class.java) {
            runBlocking { repository.install(pack, zip) }
        }
        assertTrue(shows.list().orEmpty().isEmpty())
        assertFalse(zip.exists())
    }

    @Test
    fun rejectsWrongChecksumAndUnsafeArchivePath() {
        val shows = temp.newFolder("shows")
        val repository = PackRepository(shows, temp.newFolder("packs"))
        val valid = archive(show("pilot"))
        val unsafe = archive(show("pilot") + ("../other" to byteArrayOf(1)))

        assertThrows(IOException::class.java) {
            runBlocking { repository.install(listing(valid).copy(sha256 = "0".repeat(64)), valid) }
        }
        assertThrows(IOException::class.java) {
            runBlocking { repository.install(listing(unsafe), unsafe) }
        }
        assertTrue(shows.list().orEmpty().isEmpty())
        assertFalse(File(temp.root, "other").exists())
    }

    private fun metadata(id: String) =
        """{"id":"$id","title":"Pilot","createdAt":1,"durationMs":1,"engine":"test","segmentCount":1}"""

    private val script = """{"title":"Pilot","segments":[]}""".toByteArray()
    private val audio = ByteArray(48)

    private fun show(directory: String, id: String = directory) = mapOf(
        "shows/$directory/meta.json" to metadata(id).toByteArray(),
        "shows/$directory/script.json" to script,
        "shows/$directory/show.wav" to audio,
    )

    private fun archive(entries: Map<String, ByteArray>): File =
        File.createTempFile("pack-", ".zip", temp.root).also { file ->
            ZipOutputStream(file.outputStream()).use { zip ->
                entries.forEach { (path, bytes) ->
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
        }

    private fun listing(file: File, showCount: Int = 1): PackInfo {
        val hash = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
        return PackInfo(
            "pilot", "Pilot", "Test fixture", "https://example.com/pilot.zip",
            hash.joinToString("") { "%02x".format(it) }, file.length(), showCount,
        )
    }
}
