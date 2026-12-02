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
