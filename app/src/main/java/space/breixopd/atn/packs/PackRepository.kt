package space.breixopd.atn.packs

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import space.breixopd.atn.data.GeneratedScript
import space.breixopd.atn.net.atnHttp
import space.breixopd.atn.net.getRequest
import space.breixopd.atn.show.ShowMeta
import space.breixopd.atn.show.ShowStore
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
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
class PackRepository internal constructor(private val showsDir: File, private val packsDir: File) {

    constructor(context: Context) : this(File(context.filesDir, "shows"), File(context.cacheDir, "packs"))

    private val store = ShowStore(showsDir)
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
            val source = response.body?.source() ?: throw IOException("Pack index was empty.")
            if (source.request(MAX_INDEX_BYTES + 1)) throw IOException("Pack index is too large.")
            json.decodeFromString<PackIndex>(source.readUtf8()).packs
                .filter(::isValidPack)
                .distinctBy { it.id }
        }
    }

    suspend fun download(pack: PackInfo, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            if (!isValidPack(pack)) throw IOException("Invalid pack listing.")
            packsDir.mkdirs()
            val temp = File.createTempFile("pack-", ".zip", packsDir)
            try {
                val request = getRequest(pack.url, accept = "application/zip")
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Pack download failed: HTTP ${response.code}.")
                    }
                    val body = response.body ?: throw IOException("Pack download was empty.")
                    body.byteStream().use { input ->
                        temp.outputStream().use { output ->
                            copyBounded(input, output, pack.bytes) { copied ->
                                onProgress(copied.toFloat() / pack.bytes)
                            }
                        }
                    }
                }
                temp
            } catch (error: Exception) {
                temp.delete()
                throw error
            }
        }

    /** Returns the number of new shows installed. Existing show IDs are left alone. */
    suspend fun install(pack: PackInfo, zip: File): Int = withContext(Dispatchers.IO) {
        var staging: File? = null
        try {
            verify(pack, zip)
            showsDir.mkdirs()
            val unpacked = Files.createTempDirectory(showsDir.parentFile!!.toPath(), "pack-").toFile()
            staging = unpacked
            unzip(zip, unpacked)

            val directories = File(unpacked, "shows").listFiles().orEmpty()
            if (directories.size != pack.showCount) throw IOException("Pack show count did not match.")
            for (directory in directories) {
                val metaFile = File(directory, "meta.json")
                val scriptFile = File(directory, "script.json")
                val audioFile = File(directory, "show.wav")
                if (directory.list().orEmpty().toSet() != setOf("meta.json", "script.json", "show.wav") ||
                    !metaFile.isFile || !scriptFile.isFile || !audioFile.isFile ||
                    metaFile.length() > MAX_INDEX_BYTES || scriptFile.length() > MAX_INDEX_BYTES ||
                    audioFile.length() <= 44L
                ) {
                    throw IOException("Pack contains an incomplete show.")
                }
                val meta = json.decodeFromString<ShowMeta>(metaFile.readText())
                json.decodeFromString<GeneratedScript>(scriptFile.readText())
                if (!SAFE_ID.matches(meta.id) || meta.id != directory.name ||
                    meta.audioFile != "show.wav" || meta.scriptFile != "script.json"
                ) {
                    throw IOException("Pack contains invalid show metadata.")
                }
                metaFile.writeText(json.encodeToString(meta.copy(packId = pack.id)))
            }

            directories.count { directory ->
                val destination = File(showsDir, directory.name)
                if (destination.exists()) false
                else if (directory.renameTo(destination)) true
                else throw IOException("Could not save a show from this pack.")
            }
        } finally {
            staging?.deleteRecursively()
            zip.delete()
        }
    }

    fun installedCount(packId: String): Int =
        store.list().count { it.meta.packId == packId }

    suspend fun remove(pack: PackInfo) = withContext(Dispatchers.IO) {
        store.list()
            .filter { it.meta.packId == pack.id }
            .forEach { store.delete(it) }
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
                if (!output.path.startsWith(root.path + File.separator) ||
                    !PACK_PATH.matches(entry.name)
                ) {
                    throw IOException("Pack contains an unsafe path.")
                }
                if (entry.isDirectory) {
                    if (input.read() != -1) throw IOException("Pack directory has unexpected data.")
                    output.mkdirs()
                } else {
                    if (output.exists()) throw IOException("Pack contains a duplicate file.")
                    output.parentFile?.mkdirs()
                    output.outputStream().use { stream ->
                        extracted += copyBounded(input, stream, MAX_BYTES - extracted)
                    }
                }
                input.closeEntry()
            }
        }
    }

    private fun isValidPack(pack: PackInfo): Boolean =
        SAFE_ID.matches(pack.id) && pack.url.startsWith("https://") &&
            SHA256.matches(pack.sha256) && pack.bytes in 1..MAX_BYTES &&
            pack.showCount in 1..MAX_ENTRIES / 3

    private fun verify(pack: PackInfo, file: File) {
        if (!isValidPack(pack) || file.length() != pack.bytes) {
            throw IOException("Pack length did not match.")
        }
        if (!sha256(file).equals(pack.sha256, ignoreCase = true)) {
            throw IOException("Pack checksum did not match.")
        }
    }

    private fun copyBounded(
        input: InputStream,
        output: OutputStream,
        limit: Long,
        progress: (Long) -> Unit = {},
    ): Long {
        val buffer = ByteArray(64 * 1024)
        var copied = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return copied
            copied += read
            if (copied > limit) throw IOException("Pack exceeds its size limit.")
            output.write(buffer, 0, read)
            progress(copied)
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
        private const val MAX_INDEX_BYTES = 1024L * 1024
        private const val ID_PATTERN = "[A-Za-z0-9][A-Za-z0-9_-]{0,79}"
        private val SAFE_ID = Regex(ID_PATTERN)
        private val PACK_PATH = Regex("shows/(?:$ID_PATTERN/(?:meta\\.json|script\\.json|show\\.wav)?)?")
        private val SHA256 = Regex("[0-9a-fA-F]{64}")
    }
}
