package space.breixopd.atn.library

import android.app.Application
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class ImportedTrack(
    val id: String,
    val title: String,
    val artist: String? = null,
    val fileName: String,
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
)

class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val libraryDir = File(application.filesDir, "imports")
    private val indexFile = File(application.filesDir, "library.json")
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    private val _tracks = MutableStateFlow<List<ImportedTrack>>(emptyList())
    val tracks: StateFlow<List<ImportedTrack>> = _tracks.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            libraryDir.mkdirs()
            _tracks.value = loadTracks()
        }
    }

    fun fileFor(track: ImportedTrack): File = File(libraryDir, track.fileName)

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val imported = uris.mapNotNull { uri -> importOne(uri) }
            if (imported.isNotEmpty()) {
                val updated = (imported + _tracks.value).distinctBy { it.fileName }
                _tracks.value = updated
                saveTracks(updated)
            }
        }
    }

    fun delete(track: ImportedTrack) {
        viewModelScope.launch(Dispatchers.IO) {
            File(libraryDir, track.fileName).delete()
            val updated = _tracks.value.filterNot { it.id == track.id }
            _tracks.value = updated
            saveTracks(updated)
        }
    }

    private fun importOne(uri: Uri): ImportedTrack? {
        val resolver = getApplication<Application>().contentResolver
        val displayName = resolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: "WKTT capture"

        val mimeType = resolver.getType(uri)
        val extension = displayName.substringAfterLast('.', "")
            .takeIf { it.isNotBlank() && it.length <= 5 }
            ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)
            ?: "audio"

        val id = UUID.randomUUID().toString()
        val fileName = "$id.$extension"
        val destination = File(libraryDir, fileName)

        runCatching {
            resolver.openInputStream(uri)?.use { input ->
                destination.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
        }.onFailure {
            destination.delete()
            return null
        }

        if (!destination.exists() || destination.length() == 0L) {
            destination.delete()
            return null
        }

        val metadata = readMetadata(uri)

        return ImportedTrack(
            id = id,
            title = metadata.title ?: displayName.substringBeforeLast('.').ifBlank { "WKTT capture" },
            artist = metadata.artist,
            fileName = fileName,
            durationMs = metadata.durationMs,
            sizeBytes = destination.length(),
            addedAt = System.currentTimeMillis(),
        )
    }

    private data class AudioMetadata(
        val title: String?,
        val artist: String?,
        val durationMs: Long,
    )

    private fun readMetadata(uri: Uri): AudioMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(getApplication(), uri)
            AudioMetadata(
                title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() },
                artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.takeIf { it.isNotBlank() },
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L,
            )
        } catch (_: Exception) {
            AudioMetadata(null, null, 0L)
        } finally {
            retriever.release()
        }
    }

    private fun loadTracks(): List<ImportedTrack> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<ImportedTrack>>(indexFile.readText())
                .filter { File(libraryDir, it.fileName).exists() }
                .sortedByDescending { it.addedAt }
        }.getOrDefault(emptyList())
    }

    private fun saveTracks(tracks: List<ImportedTrack>) {
        runCatching {
            indexFile.parentFile?.mkdirs()
            indexFile.writeText(json.encodeToString(tracks))
        }
    }
}
