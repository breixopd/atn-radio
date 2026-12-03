package space.breixopd.atn.playback

import androidx.media3.common.Player

/** Called only for a user playback request on the current media item. */
internal fun playSelectedTrack(player: Player) {
    when (player.playbackState) {
        // Keep the existing media item and its position; prepare does not seek.
        Player.STATE_IDLE -> player.prepare()
        // Media3's play() does not rewind an item that has already finished.
        Player.STATE_ENDED -> player.seekToDefaultPosition()
    }
    player.play()
}
