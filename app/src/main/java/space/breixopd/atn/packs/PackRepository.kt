package space.breixopd.atn.packs

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import space.breixopd.atn.net.atnHttp
import space.breixopd.atn.net.getRequest
import space.breixopd.atn.show.ShowMeta
import space.breixopd.atn.show.ShowStore
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

@Serializable
data class PackInfo(
    val id: String,
    val title: String,
    val description: String,
    val url: String,
    val sha256: String,
    val bytes: Long,
    val showCount: Int,
    val createdAt: String? = null,
)

@Serializable
private data class PackIndex(val packs: List<PackInfo> = emptyList())

/**
 * Packs are plain ZIPs of complete show directories:
 *
 *   shows/<show-id>/{meta.json,script.json,show.wav}
 *
 * They are published as public Gitea generic packages and verified by length and SHA-256
 * before a single byte is copied into the show library.
 */
class PackRepository(context: Context) {

    private val appContext = context.applicationContext
    private val showsDir = File(appContext.filesDir, "shows")
    private val packsDir = File(appContext.cacheDir, "packs")
    private val store = ShowStore(appContext)
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    private val http = atnHttp.newBuilder()
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.MINUTES)
        .build()

    suspend fun fetchIndex(): List<PackInfo> = withContext(Dispatchers.IO) {
        val request = getRequest(INDEX_URL, accept = "application/json")
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Pack index failed: HTTP ${response.code}.")
            }
            val body = response.body?.string().orEmpty()
            json.decodeFromString<PackIndex>(body).packs
                .filter { it.id.isNotBlank() && it.url.startsWith("https://") }
        }
    }

    suspend fun download(pack: PackInfo, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            packsDir.mkdirs()
            val target = File(packsDir, "${pack.id}.zip")
            val temp = File(packsDir, "${pack.id}.download")
            temp.delete()

            val request = getRequest(pack.url, accept = "application/zip")
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Pack download failed: HTTP ${response.code}.")
                }
                val body = response.body ?: throw IOException("Pack download was empty.")
                val total = body.contentLength()
                body.byteStream().use { input ->
                    temp.outputStream().use { output ->
                        val buffer = ByteArray(256 * 1024)
                        var copied = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            if (total > 0) {
                                onProgress((copied.toFloat() / total).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }

            if (pack.bytes > 0 && temp.length() != pack.bytes) {
                temp.delete()
                throw IOException("Pack download was incomplete. Try again on Wi-Fi.")
            }
            if (pack.sha256.isNotBlank() && sha256(temp) != pack.sha256.lowercase()) {
                temp.delete()
                throw IOException("Pack checksum did not match. Try again.")
            }
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            onProgress(1f)
            target
        }

    /** Returns the number of new shows installed. Existing show IDs are left alone. */
    suspend fun install(pack: PackInfo, zip: File): Int = withContext(Dispatchers.IO) {
        val unpacked = File(packsDir, "${pack.id}-unpacked")
        unpacked.deleteRecursively()
        unpacked.mkdirs()
        unzip(zip, unpacked)

        val showsRoot = File(unpacked, "shows").takeIf { it.isDirectory } ?: unpacked
        var installed = 0
        showsRoot.listFiles().orEmpty().filter { it.isDirectory }.forEach { directory ->
            val metaFile = File(directory, "meta.json")
            val scriptFile = File(directory, "script.json")
            val audioFile = File(directory, "show.wav")
            if (!metaFile.exists() || !scriptFile.exists() || !audioFile.exists()) return@forEach

            val meta = runCatching {
                json.decodeFromString<ShowMeta>(metaFile.readText())
            }.getOrNull() ?: return@forEach
            if (meta.id.isBlank() || audioFile.length() <= 44L) return@forEach

            val destination = File(showsDir, meta.id)
            if (destination.exists()) {
                // A user may already have generated this exact show. Claim it for the pack so
                // the UI can show it as installed and Remove can clean it up.
                val existingMeta = File(destination, "meta.json")
                val existing = runCatching {
                    json.decodeFromString<ShowMeta>(existingMeta.readText())
                }.getOrNull()
                if (existing != null && existing.packId.isNullOrBlank()) {
                    existingMeta.writeText(json.encodeToString(existing.copy(packId = pack.id)))
                    installed++
                }
                return@forEach
            }
            destination.mkdirs()
            audioFile.copyTo(File(destination, "show.wav"), overwrite = false)
            scriptFile.copyTo(File(destination, "script.json"), overwrite = false)
            File(destination, "meta.json").writeText(
                json.encodeToString(meta.copy(packId = pack.id)),
            )
            installed++
        }

        unpacked.deleteRecursively()
        zip.delete()
        installed
    }

    fun installedCount(packId: String): Int =
        store.list().count { it.meta.packId == packId }

    suspend fun remove(pack: PackInfo) = withContext(Dispatchers.IO) {
        store.list()
            .filter { it.meta.packId == pack.id }
            .forEach { store.delete(it) }
        File(packsDir, "${pack.id}.zip").delete()
    }

    private fun unzip(zip: File, target: File) {
        val root = target.canonicalFile
        var entries = 0
        var extracted = 0L
        ZipInputStream(zip.inputStream().buffered()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                entries++
                if (entries > MAX_ENTRIES) throw IOException("Pack has too many files.")
                val output = File(target, entry.name).canonicalFile
                if (output != root && !output.path.startsWith(root.path + File.separator)) {
                    throw IOException("Pack contains an unsafe path.")
                }
                if (entry.isDirectory) {
                    output.mkdirs()
                } else {
                    output.parentFile?.mkdirs()
                    output.outputStream().use { stream ->
                        val copied = input.copyTo(stream, bufferSize = 256 * 1024)
                        extracted += copied
                        if (extracted > MAX_BYTES) throw IOException("Pack is too large.")
                    }
                }
                input.closeEntry()
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val INDEX_URL =
            "https://git.breixopd.space/brei-bcb22a9e/atn-radio/raw/branch/main/packs/index.json"
        private const val MAX_ENTRIES = 2_000
        private const val MAX_BYTES = 500L * 1024 * 1024
    }
}
