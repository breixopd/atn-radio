package space.breixopd.atn.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import space.breixopd.atn.data.AtnSettings
import space.breixopd.atn.data.SettingsRepository
import space.breixopd.atn.data.TtsEngine
import space.breixopd.atn.data.VoiceModelRepository
import space.breixopd.atn.data.VoiceModelState
import space.breixopd.atn.data.currentLocalArea
import space.breixopd.atn.work.GenerationScheduler

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SettingsRepository(application)
    private val voiceModels = VoiceModelRepository(application)

    private val _settings = MutableStateFlow(AtnSettings())
    val settings: StateFlow<AtnSettings> = _settings.asStateFlow()

    private val _modelState = MutableStateFlow(voiceModels.state())
    val modelState: StateFlow<VoiceModelState> = _modelState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    private var areaRefresh: Job? = null

    init {
        viewModelScope.launch {
            repository.settings.collect { _settings.value = it }
        }
    }

    fun saveOpenAi(key: String, model: String) {
        viewModelScope.launch {
            try {
                repository.saveOpenAi(key, model)
                _message.value = "OpenAI settings saved."
            } catch (error: Exception) {
                _message.value = "Could not save OpenAI settings: ${error.message}"
            }
        }
    }

    fun saveAzure(key: String, region: String) {
        viewModelScope.launch {
            try {
                repository.saveAzure(key, region)
                _message.value = "Azure Speech settings saved."
            } catch (error: Exception) {
                _message.value = "Could not save Azure settings: ${error.message}"
            }
        }
    }

    fun setEngine(engine: TtsEngine) {
        viewModelScope.launch { repository.setTtsEngine(engine) }
    }

    fun downloadVoiceModel() {
        if (_modelState.value.downloading) return
        viewModelScope.launch {
            _modelState.value = VoiceModelState(downloading = true)
            try {
                voiceModels.download { progress ->
                    _modelState.value = VoiceModelState(
                        downloading = true,
                        progress = progress,
                    )
                }
                _modelState.value = VoiceModelState(installed = true)
                _message.value = "On-device voice model installed."
            } catch (error: Exception) {
                _modelState.value = VoiceModelState(
                    installed = voiceModels.isInstalled(),
                    error = error.message ?: "Voice model download failed.",
                )
            }
        }
    }

    fun setCity(city: String) {
        viewModelScope.launch { repository.setHomeCity(city) }
    }

    fun setExplicit(enabled: Boolean) {
        viewModelScope.launch { repository.setExplicit(enabled) }
    }

    fun setShowMinutes(minutes: Int) {
        viewModelScope.launch { repository.setShowMinutes(minutes) }
    }

    fun setLiveNews(enabled: Boolean) {
        viewModelScope.launch { repository.setLiveNews(enabled) }
    }

    fun setLiveWeather(enabled: Boolean) {
        viewModelScope.launch { repository.setLiveWeather(enabled) }
    }

    fun setUseDeviceArea(enabled: Boolean) {
        viewModelScope.launch {
            repository.setUseDeviceArea(enabled)
            if (enabled) refreshDeviceArea(force = true) else areaRefresh?.cancel()
        }
    }

    fun refreshDeviceArea(force: Boolean = false) {
        if (areaRefresh?.isActive == true) return
        areaRefresh = viewModelScope.launch {
            val settings = repository.snapshot()
            if (!settings.useDeviceArea || (!settings.liveNews && !settings.liveWeather)) return@launch
            val age = settings.deviceArea?.let { System.currentTimeMillis() - it.capturedAt }
            if (!force && age != null && age in 0..900_000L) return@launch
            currentLocalArea(getApplication())?.let { repository.saveDeviceArea(it) }
        }
    }

    fun setLiveSports(enabled: Boolean) {
        viewModelScope.launch { repository.setLiveSports(enabled) }
    }

    fun setAutoGenerate(enabled: Boolean) {
        viewModelScope.launch {
            repository.setAutoGenerate(enabled)
            if (enabled) {
                GenerationScheduler.schedule(getApplication())
                _message.value = "Daily generation starts around 6:00 AM when online, if no show is ready."
            } else {
                GenerationScheduler.cancel(getApplication())
                _message.value = "Daily generation turned off."
            }
        }
    }

    fun clearMessage() {
        _message.value = null
    }
}
