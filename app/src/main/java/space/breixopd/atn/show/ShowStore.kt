package space.breixopd.atn.show

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import space.breixopd.atn.data.GeneratedScript
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.UUID

@Serializable
data class ShowMeta(
    val id: String,
    val title: String,
    val createdAt: Long,
    val durationMs: Long,
    val engine: String,
    val segmentCount: Int,
    val audioFile: String = "show.wav",
    val scriptFile: String = "script.json",
    val packId: String? = null,
    val preview: Boolean = false,
)

data class GeneratedShow(
    val meta: ShowMeta,
    val directory: File,
    val script: GeneratedScript,
) {
    val audioFile: File get() = File(directory, meta.audioFile)
}

class ShowStore internal constructor(private val root: File) {

    constructor(context: Context) : this(File(context.filesDir, "shows"))
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    fun list(): List<GeneratedShow> {
        root.mkdirs()
        return root.listFiles()
            .orEmpty()
            .filter { it.isDirectory }
            .mapNotNull { directory -> read(directory) }
            .sortedByDescending { it.meta.createdAt }
    }

    fun latest(): GeneratedShow? = list().firstOrNull()

    fun hasGeneratedSince(since: Long): Boolean = root.listFiles().orEmpty().any { directory ->
        val meta = runCatching {
            json.decodeFromString<ShowMeta>(File(directory, "meta.json").readText())
        }.getOrNull()
        meta != null && meta.packId == null && !meta.preview && meta.createdAt >= since &&
            File(directory, meta.audioFile).isFile && File(directory, meta.scriptFile).isFile
    }

    fun save(script: GeneratedScript, renderedAudio: File, engine: String, preview: Boolean = false): GeneratedShow {
        val now = System.currentTimeMillis()
        val id = "$now-${UUID.randomUUID().toString().take(8)}"
        val durationMs = ((renderedAudio.length() - 44L).coerceAtLeast(0L) / 2L) * 1000L / 24_000L
        val meta = ShowMeta(
            id = id,
            title = script.title,
            createdAt = now,
            durationMs = durationMs,
            engine = engine,
            segmentCount = script.segments.size,
            preview = preview,
        )

        root.mkdirs()
        val directory = File(root, id)
        val staging = Files.createTempDirectory(root.absoluteFile.parentFile!!.toPath(), "show-").toFile()
        try {
            val destination = File(staging, meta.audioFile)
            if (!renderedAudio.renameTo(destination)) {
                renderedAudio.copyTo(destination)
            }
            File(staging, meta.scriptFile).writeText(json.encodeToString(script))
            File(staging, "meta.json").writeText(json.encodeToString(meta))
            if (!staging.renameTo(directory)) throw IOException("Could not save the finished show.")
            renderedAudio.delete()
            return GeneratedShow(meta, directory, script)
        } finally {
            staging.deleteRecursively()
        }
    }

    fun delete(show: GeneratedShow) {
        show.directory.deleteRecursively()
    }

    private fun read(directory: File): GeneratedShow? = runCatching {
        val metaFile = File(directory, "meta.json")
        val scriptFile = File(directory, "script.json")
        if (!metaFile.exists() || !scriptFile.exists()) return null
        val meta = json.decodeFromString<ShowMeta>(metaFile.readText())
        val script = json.decodeFromString<GeneratedScript>(scriptFile.readText())
        if (!File(directory, meta.audioFile).exists()) return null
        GeneratedShow(meta, directory, script)
    }.getOrNull()
}
