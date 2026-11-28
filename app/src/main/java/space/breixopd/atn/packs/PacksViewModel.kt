package space.breixopd.atn.packs

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PacksUiState(
    val loading: Boolean = false,
    val packs: List<PackInfo> = emptyList(),
    val installed: Map<String, Int> = emptyMap(),
    val downloadingId: String? = null,
    val progress: Float = 0f,
    val message: String? = null,
    val error: String? = null,
)

class PacksViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = PackRepository(application)

    private val _state = MutableStateFlow(PacksUiState())
    val state: StateFlow<PacksUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        if (_state.value.loading) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val packs = repository.fetchIndex()
                val installed = installedCounts(packs)
                _state.update {
                    it.copy(loading = false, packs = packs, installed = installed)
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        loading = false,
                        error = error.message ?: "Could not load packs.",
                    )
                }
            }
        }
    }

    fun download(pack: PackInfo) {
        if (_state.value.downloadingId != null) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    downloadingId = pack.id,
                    progress = 0f,
                    error = null,
                    message = null,
                )
            }
            try {
                val zip = repository.download(pack) { progress ->
                    _state.update { it.copy(progress = progress) }
                }
                val count = repository.install(pack, zip)
                val installed = installedCounts(_state.value.packs)
                _state.update {
                    it.copy(
                        downloadingId = null,
                        progress = 1f,
                        installed = installed,
                        message = if (count > 0) {
                            "Installed $count show${if (count == 1) "" else "s"} from ${pack.title}. " +
                                "Open Studio to play."
                        } else {
                            "No new shows added. Existing copies were left untouched."
                        },
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        downloadingId = null,
                        progress = 0f,
                        error = error.message ?: "Pack download failed.",
                    )
                }
            }
        }
    }

    fun remove(pack: PackInfo) {
        viewModelScope.launch {
            try {
                repository.remove(pack)
                val installed = installedCounts(_state.value.packs)
                _state.update {
                    it.copy(
                        installed = installed,
                        message = "Removed ${pack.title}.",
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(error = error.message ?: "Could not remove pack.")
                }
            }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null, error = null) }
    }

    private suspend fun installedCounts(packs: List<PackInfo>): Map<String, Int> =
        withContext(Dispatchers.IO) {
            packs.associate { pack -> pack.id to repository.installedCount(pack.id) }
        }
}
