package space.breixopd.atn.library

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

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

/** The in-memory view and its index are committed together, after the first load. */
internal class LibraryIndex(
    private val read: () -> List<ImportedTrack>,
    private val write: (List<ImportedTrack>) -> Unit,
    private val removeCopy: (ImportedTrack) -> Boolean,
) {
    private val mutation = Mutex()
    private var loaded = false
    private val _tracks = MutableStateFlow<List<ImportedTrack>>(emptyList())
    val tracks = _tracks.asStateFlow()

    suspend fun load() {
        mutation.withLock { current() }
    }

    suspend fun add(copies: List<ImportedTrack>) {
        if (copies.isEmpty()) return
        mutation.withLock {
            commit((copies + current()).distinctBy { it.fileName })
        }
    }

    suspend fun remove(id: String): Boolean = mutation.withLock {
        val current = current()
        val track = current.firstOrNull { it.id == id } ?: return@withLock true
        commit(current.filterNot { it.id == id })
        removeCopy(track)
    }

    private fun current(): List<ImportedTrack> {
        if (!loaded) {
            _tracks.value = read()
            loaded = true
        }
        return _tracks.value
    }

    private fun commit(updated: List<ImportedTrack>) {
        write(updated)
        _tracks.value = updated
    }
}
