package space.breixopd.atn.show

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import space.breixopd.atn.data.GeneratedScript
import java.io.File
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
)

data class GeneratedShow(
    val meta: ShowMeta,
    val directory: File,
    val script: GeneratedScript,
) {
    val audioFile: File get() = File(directory, meta.audioFile)
}

class ShowStore(context: Context) {

    private val root = File(context.filesDir, "shows")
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

    fun save(script: GeneratedScript, renderedAudio: File, engine: String): GeneratedShow {
        val now = System.currentTimeMillis()
        val id = "$now-${UUID.randomUUID().toString().take(8)}"
        val directory = File(root, id).apply { mkdirs() }
        val destination = File(directory, "show.wav")

        if (!renderedAudio.renameTo(destination)) {
            renderedAudio.copyTo(destination, overwrite = true)
            renderedAudio.delete()
        }

        val durationMs = ((destination.length() - 44L).coerceAtLeast(0L) / 2L) * 1000L / 24_000L
        val meta = ShowMeta(
            id = id,
            title = script.title,
            createdAt = now,
            durationMs = durationMs,
            engine = engine,
            segmentCount = script.segments.size,
        )

        File(directory, "script.json").writeText(json.encodeToString(script))
        File(directory, "meta.json").writeText(json.encodeToString(meta))
        return GeneratedShow(meta, directory, script)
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
