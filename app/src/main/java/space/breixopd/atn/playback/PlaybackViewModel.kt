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

internal const val ATN_DEMO_MEDIA_ID = "atn-demo-001"
private const val DEMO_TITLE = "The Truth with Buck Cannon"
private const val DEMO_SUBTITLE = "Episode 001 · The War on Christmas Lights"

data class PlaybackUiState(
    val connected: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val playWhenReady: Boolean = false,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val title: String = DEMO_TITLE,
    val subtitle: String = DEMO_SUBTITLE,
    val loaded: Boolean = false,
    val hasError: Boolean = false,
    val mediaId: String? = null,
    val failedMediaId: String? = null,
)

internal val PlaybackUiState.showsDemoCard: Boolean
    get() = !loaded || mediaId == ATN_DEMO_MEDIA_ID

internal fun PlaybackUiState.withActiveMedia(
    mediaId: String?,
    title: CharSequence?,
    subtitle: CharSequence?,
): PlaybackUiState {
    if (mediaId == null) {
        return copy(loaded = false, mediaId = null, title = DEMO_TITLE, subtitle = DEMO_SUBTITLE)
    }
    val demo = mediaId == ATN_DEMO_MEDIA_ID
    return copy(
        mediaId = mediaId,
        loaded = true,
        title = title.displayTextOr(if (demo) DEMO_TITLE else "Current audio"),
        subtitle = subtitle.displayTextOr(if (demo) DEMO_SUBTITLE else "Selected audio"),
    )
}

private fun CharSequence?.displayTextOr(fallback: String): String =
    this?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: fallback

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
            val failedMediaId = controller?.takeIf { it.isConnected }?.currentMediaItem?.mediaId
            _state.update { it.copy(hasError = true, failedMediaId = failedMediaId) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _state.update {
                it.copy(
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                )
            }
            updateProgress()
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_MEDIA_METADATA_CHANGED)) {
                updateActiveMedia(player)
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
                        updateActiveMedia(connectedController)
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
                mediaId = ATN_DEMO_MEDIA_ID,
                uri = DEMO_URI,
                title = DEMO_TITLE,
                artist = "ATN Radio",
                subtitle = DEMO_SUBTITLE,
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
            _state.update { it.copy(hasError = false, failedMediaId = null) }
            playSelectedTrack(player)
            return
        }

        _state.update {
            it.withActiveMedia(request.mediaId, request.title, request.subtitle).copy(
                positionMs = 0L,
                durationMs = 0L,
                hasError = false,
                failedMediaId = null,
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

    fun retryPlayback(failedMediaId: String) {
        val failure = _state.value
        if (!failure.hasError || failure.failedMediaId != failedMediaId) return

        val player = controller?.takeIf { it.isConnected }
        val requested = retrySelectedTrack(player, failedMediaId) {
            _state.update { it.copy(hasError = false, failedMediaId = null) }
        }
        if (!requested) {
            _state.update { it.copy(hasError = true, failedMediaId = null) }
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

    private fun updateActiveMedia(player: Player) {
        val item = player.currentMediaItem
        val itemMetadata = item?.mediaMetadata
        val sessionMetadata = player.mediaMetadata
        _state.update {
            it.withActiveMedia(
                mediaId = item?.mediaId,
                title = itemMetadata?.title?.takeIf { value -> value.isNotBlank() } ?: sessionMetadata.title,
                subtitle = itemMetadata?.albumTitle?.takeIf { value -> value.isNotBlank() } ?: sessionMetadata.albumTitle,
            )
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
        const val DEMO_URI = "asset:///demo/atn_demo.mp3"
    }
}
