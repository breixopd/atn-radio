package space.breixopd.atn.library

import android.app.Application
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.system.Os
import android.webkit.MimeTypeMap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import space.breixopd.atn.AtnApp
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.UUID

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val library = (application as AtnApp).library
    val tracks = library.tracks
    val error = library.error

    init {
        viewModelScope.launch(Dispatchers.IO) { library.load() }
    }

    fun fileFor(track: ImportedTrack): File = library.fileFor(track)

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) { library.importUris(uris) }
    }

    fun delete(track: ImportedTrack) {
        viewModelScope.launch(Dispatchers.IO) { library.delete(track.id) }
    }

    fun dismissError() = library.dismissError()
}

internal class LibraryStore(private val application: Application) {
    private val libraryDir = File(application.filesDir, "imports")
    private val indexFile = File(application.filesDir, "library.json")
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }
    private val index = LibraryIndex(::readTracks, ::writeTracks, ::removeCopy)
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    val tracks = index.tracks

    fun fileFor(track: ImportedTrack): File = File(libraryDir, track.fileName)

    fun dismissError() { _error.value = null }

    suspend fun load() = attempt("Couldn’t read your Library. Your local audio hasn’t been changed.") {
        index.load()
    }

    suspend fun importUris(uris: List<Uri>) =
        attempt("Couldn’t save the import. Your original audio hasn’t been changed.") {
            index.load()
            libraryDir.mkdirs()
            val copies = mutableListOf<ImportedTrack>()
            var committed = false
            try {
                var skipped = false
                for (uri in uris.distinct()) {
                    val copy = try {
                        importOne(uri)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    }
                    if (copy == null) skipped = true else copies += copy
                }
                index.add(copies)
                committed = true
                if (skipped) _error.value = "Some audio couldn’t be imported. Your original files haven’t changed."
            } finally {
                if (!committed) copies.forEach { removeCopy(it) }
            }
        }

    suspend fun delete(id: String) =
        attempt("Couldn’t remove this item. Your local audio hasn’t been changed.") {
            if (!index.remove(id)) {
                _error.value = "Removed from Library, but couldn’t clear its local copy."
            }
        }

    private suspend fun attempt(message: String, action: suspend () -> Unit) {
        try {
            action()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            _error.value = message
        }
    }

    private fun removeCopy(track: ImportedTrack): Boolean = runCatching {
        val directory = libraryDir.canonicalFile
        val copy = File(directory, track.fileName)
        if (copy.parentFile != directory || copy.name != track.fileName) return@runCatching false
        Files.deleteIfExists(copy.toPath())
        true
    }.getOrDefault(false)

    private fun importOne(uri: Uri): ImportedTrack? {
        val resolver = application.contentResolver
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
        val extension = sequenceOf(
            displayName.substringAfterLast('.', ""),
            MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType).orEmpty(),
        ).firstOrNull { it.length in 1..5 && it.all(Char::isLetterOrDigit) } ?: "audio"

        val id = UUID.randomUUID().toString()
        val fileName = "$id.$extension"
        val destination = File(libraryDir, fileName)
        var created = false
        var completed = false
        try {
            resolver.openInputStream(uri)?.use { input ->
                Files.newOutputStream(destination.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { output ->
                    created = true
                    input.copyTo(output)
                }
            } ?: return null
            if (destination.length() == 0L) return null

            val metadata = readMetadata(uri)
            val track = ImportedTrack(
                id = id,
                title = metadata.title ?: displayName.substringBeforeLast('.').ifBlank { "WKTT capture" },
                artist = metadata.artist,
                fileName = fileName,
                durationMs = metadata.durationMs,
                sizeBytes = destination.length(),
            )
            completed = true
            return track
        } finally {
            if (created && !completed) runCatching { destination.delete() }
        }
    }

    private data class AudioMetadata(
        val title: String?,
        val artist: String?,
        val durationMs: Long,
    )

    private fun readMetadata(uri: Uri): AudioMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(application, uri)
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

    private fun readTracks(): List<ImportedTrack> {
        if (!indexFile.exists()) return emptyList()
        return json.decodeFromString<List<ImportedTrack>>(indexFile.readText())
            .filter { File(libraryDir, it.fileName).exists() }
            .sortedByDescending { it.addedAt }
    }

    private fun writeTracks(tracks: List<ImportedTrack>) {
        val staged = File.createTempFile(".atn-library-", ".json.tmp", indexFile.parentFile)
        try {
            FileOutputStream(staged).use { output ->
                output.write(json.encodeToString(tracks).toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            // Both paths are siblings; rename atomically replaces the old index on Android.
            Os.rename(staged.absolutePath, indexFile.absolutePath)
        } finally {
            runCatching { staged.delete() }
        }
    }
}
