package space.breixopd.atn.playback

import androidx.media3.common.Player

/** Called only for a user playback request on the current media item. */
internal fun playSelectedTrack(player: Player) {
    if (player.playbackState == Player.STATE_IDLE) {
        // Keep the existing media item and its position; prepare does not seek.
        player.prepare()
    }
    player.play()
}

/** A failed request never selects or seeks, even if the session changed after the tap was offered. */
internal fun retrySelectedTrack(player: Player?, failedMediaId: String, onRetrying: () -> Unit): Boolean {
    if (player == null || player.currentMediaItem?.mediaId != failedMediaId) return false
    onRetrying()
    playSelectedTrack(player)
    return true
}
