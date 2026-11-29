package space.breixopd.atn.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import space.breixopd.atn.data.AtnSettings
import space.breixopd.atn.data.SettingsRepository
import space.breixopd.atn.show.GenerationProgress
import space.breixopd.atn.show.GeneratedShow
import space.breixopd.atn.show.ShowGenerator
import space.breixopd.atn.show.ShowStore

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SettingsRepository(application)
    private val generator = ShowGenerator(application)
    private val store = ShowStore(application)

    private val _settings = MutableStateFlow(AtnSettings())
    val settings: StateFlow<AtnSettings> = _settings.asStateFlow()

    private val _progress = MutableStateFlow(GenerationProgress())
    val progress: StateFlow<GenerationProgress> = _progress.asStateFlow()
    private val _stopping = MutableStateFlow(false)
    val stopping: StateFlow<Boolean> = _stopping.asStateFlow()

    private val _shows = MutableStateFlow<List<GeneratedShow>>(emptyList())
    val shows: StateFlow<List<GeneratedShow>> = _shows.asStateFlow()

    private var generationJob: Job? = null

    init {
        viewModelScope.launch {
            repository.settings.collect { _settings.value = it }
        }
        refreshShows()
    }

    fun refreshShows() {
        viewModelScope.launch(Dispatchers.IO) {
            _shows.value = store.list()
        }
    }

    fun generate() {
        if (generationJob?.isCompleted == false) return
        val settings = _settings.value
        if (!settings.hasOpenAiKey) {
            _progress.value = GenerationProgress(
                error = "Add an OpenAI API key in Settings first.",
            )
            return
        }

        _progress.value = GenerationProgress(active = true, stage = "Waiting for the studio")
        generationJob = viewModelScope.launch {
            try {
                generator.generate(settings, refreshLocation = true) { progress ->
                    if (!_stopping.value) _progress.value = progress
                }
                refreshShows()
            } catch (cancelled: CancellationException) {
                _progress.value = GenerationProgress(stage = "Generation stopped")
                throw cancelled
            } catch (error: Exception) {
                if (!currentCoroutineContext().isActive) {
                    _progress.value = GenerationProgress(stage = "Generation stopped")
                } else if (_progress.value.error == null) {
                    _progress.value = GenerationProgress(
                        stage = "Generation failed",
                        error = error.message ?: error::class.simpleName,
                    )
                }
            } finally {
                _stopping.value = false
            }
        }
    }

    fun stopGeneration() {
        val job = generationJob ?: return
        if (!job.isActive) return
        _stopping.value = true
        job.cancel()
    }

    fun delete(show: GeneratedShow) {
        viewModelScope.launch(Dispatchers.IO) {
            store.delete(show)
            _shows.value = store.list()
        }
    }

    fun clearError() {
        if (_progress.value.error != null) {
            _progress.value = GenerationProgress()
        }
    }
}
