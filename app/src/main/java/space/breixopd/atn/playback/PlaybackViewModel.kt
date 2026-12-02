package space.breixopd.atn.playback

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class PlaybackUiState(
    val connected: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val playWhenReady: Boolean = false,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val title: String = "The Truth with Buck Cannon",
    val subtitle: String = "Episode 001 · The War on Christmas Lights",
    val loaded: Boolean = false,
    val hasError: Boolean = false,
)

class PlaybackViewModel(application: Application) : AndroidViewModel(application) {

    private data class PlayRequest(
        val mediaId: String,
        val uri: String,
        val title: String,
        val artist: String,
        val subtitle: String,
    )

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val controllerFuture = MediaController.Builder(
        application,
        SessionToken(
            application,
            ComponentName(application, PlaybackService::class.java),
        ),
    ).buildAsync()

    private var controller: MediaController? = null
    private var pendingRequest: PlayRequest? = null
    private var progressJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            updateProgressLoop(isPlaying)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            _state.update { it.copy(playWhenReady = playWhenReady) }
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.update { it.copy(hasError = true) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _state.update {
                it.copy(
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    loaded = controller?.currentMediaItem != null,
                )
            }
            updateProgress()
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            _state.update {
                it.copy(
                    title = mediaMetadata.title?.toString() ?: it.title,
                    subtitle = mediaMetadata.albumTitle?.toString() ?: it.subtitle,
                )
            }
        }
    }

    init {
        controllerFuture.addListener(
            {
                runCatching { controllerFuture.get() }
                    .onSuccess { connectedController ->
                        controller = connectedController
                        connectedController.addListener(listener)
                        _state.update { it.copy(connected = true) }
                        updateProgress()
                        pendingRequest?.let { request ->
                            pendingRequest = null
                            play(request)
                        }
                    }
            },
            ContextCompat.getMainExecutor(application),
        )
    }

    fun playDemo() {
        play(
            PlayRequest(
                mediaId = DEMO_ID,
                uri = DEMO_URI,
                title = "The Truth with Buck Cannon",
                artist = "ATN Radio",
                subtitle = "Episode 001 · The War on Christmas Lights",
            ),
        )
    }

    fun playFile(
        file: File,
        title: String,
        subtitle: String,
        artist: String = "ATN Radio",
    ) {
        play(
            PlayRequest(
                mediaId = "file:${file.absolutePath}",
                uri = Uri.fromFile(file).toString(),
                title = title,
                artist = artist,
                subtitle = subtitle,
            ),
        )
    }

    private fun play(request: PlayRequest) {
        val player = controller
        if (player == null) {
            pendingRequest = request
            return
        }

        if (player.currentMediaItem?.mediaId == request.mediaId) {
            _state.update { it.copy(hasError = false) }
            playSelectedTrack(player)
            return
        }

        _state.update {
            it.copy(
                title = request.title,
                subtitle = request.subtitle,
                positionMs = 0L,
                durationMs = 0L,
                loaded = true,
                hasError = false,
            )
        }

        val item = MediaItem.Builder()
            .setMediaId(request.mediaId)
            .setUri(request.uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(request.title)
                    .setArtist(request.artist)
                    .setAlbumTitle(request.subtitle)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .build(),
            )
            .build()

        player.setMediaItem(item)
        player.prepare()
        player.play()
    }

    fun togglePlayPause() {
        val player = controller
        if (player == null) {
            playDemo()
            return
        }
        if (player.currentMediaItem == null) {
            playDemo()
            return
        }
        if (player.isPlaying || (player.playbackState == Player.STATE_BUFFERING && player.playWhenReady)) {
            player.pause()
        } else {
            _state.update { it.copy(hasError = false) }
            playSelectedTrack(player)
        }
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0L))
    }

    private fun updateProgressLoop(active: Boolean) {
        if (active) {
            if (progressJob?.isActive == true) return
            progressJob = viewModelScope.launch {
                while (isActive) {
                    updateProgress()
                    delay(500)
                }
            }
        } else {
            progressJob?.cancel()
            progressJob = null
            updateProgress()
        }
    }

    private fun updateProgress() {
        val player = controller ?: return
        _state.update {
            it.copy(
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = player.duration.coerceAtLeast(0L),
                isPlaying = player.isPlaying,
                playWhenReady = player.playWhenReady,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                loaded = player.currentMediaItem != null,
            )
        }
    }

    override fun onCleared() {
        progressJob?.cancel()
        controller?.removeListener(listener)
        controller?.release()
        controller = null
        if (!controllerFuture.isDone) controllerFuture.cancel(true)
        super.onCleared()
    }

    private companion object {
        const val DEMO_ID = "atn-demo-001"
        const val DEMO_URI = "asset:///demo/atn_demo.mp3"
    }
}
