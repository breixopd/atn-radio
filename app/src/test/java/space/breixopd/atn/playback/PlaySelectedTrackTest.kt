package space.breixopd.atn.playback

import androidx.media3.common.Player
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaySelectedTrackTest {
    @Test
    fun userRetryRepreparesIdleItemWithoutReplacingOrSeeking() {
        assertEquals(listOf("prepare", "play"), playbackCalls(Player.STATE_IDLE))
    }

    @Test
    fun readyOrBufferingItemIsNotReprepared() {
        assertEquals(listOf("play"), playbackCalls(Player.STATE_READY))
        assertEquals(listOf("play"), playbackCalls(Player.STATE_BUFFERING))
    }

    @Test
    fun endedItemSeeksBeforePlayingAgain() {
        assertEquals(listOf("seekToDefaultPosition", "play"), playbackCalls(Player.STATE_ENDED))
    }

    private fun playbackCalls(state: Int): List<String> {
        val calls = mutableListOf<String>()
        val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            when (method.name) {
                "getPlaybackState" -> state
                "prepare", "seekToDefaultPosition", "play" -> {
                    calls += method.name
                    null
                }
                else -> error("Unexpected player operation: ${method.name}")
            }
        } as Player
        playSelectedTrack(player)
        return calls
    }
}
