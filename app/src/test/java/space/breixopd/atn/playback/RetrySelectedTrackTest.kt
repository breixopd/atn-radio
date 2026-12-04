package space.breixopd.atn.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RetrySelectedTrackTest {
    @Test
    fun lostControllerOrSelectionDoesNotRequestPlayback() {
        assertFalse(retrySelectedTrack(null, FAILED_ID) { error("Retry cannot start without a controller") })
        val unavailable = Fixture(null, Player.STATE_IDLE)
        assertFalse(retrySelectedTrack(unavailable.player, FAILED_ID) { error("Retry cannot start without audio") })
        assertTrue(unavailable.actions.isEmpty())
    }

    @Test
    fun differentSelectionIncludingDemoDoesNotInheritTheRetry() {
        for (replacement in listOf("file:other", ATN_DEMO_MEDIA_ID)) {
            val fixture = Fixture(replacement, Player.STATE_IDLE)
            assertFalse(retrySelectedTrack(fixture.player, FAILED_ID) { error("Retry cannot start another item") })
            assertTrue(fixture.actions.isEmpty())
            assertEquals(replacement, fixture.selected?.mediaId)
        }
    }

    @Test
    fun idleMatchingItemPreparesAndPlaysWithoutReplacingItOrSeeking() {
        val fixture = Fixture(FAILED_ID, Player.STATE_IDLE)
        val oldItem = fixture.selected
        assertTrue(retrySelectedTrack(fixture.player, FAILED_ID) { fixture.actions += "clear-error" })
        assertEquals(listOf("clear-error", "prepare", "play"), fixture.actions)
        assertSame(oldItem, fixture.selected)
    }

    @Test
    fun readyAndBufferingMatchingItemsDoNotPrepareAgain() {
        for (s in listOf(Player.STATE_READY, Player.STATE_BUFFERING)) {
            val fixture = Fixture(FAILED_ID, s)
            assertTrue(retrySelectedTrack(fixture.player, FAILED_ID) { fixture.actions += "clear-error" })
            assertEquals(listOf("clear-error", "play"), fixture.actions)
        }
    }

    private class Fixture(mediaId: String?, state: Int) {
        val selected = mediaId?.let { MediaItem.Builder().setMediaId(it).build() }
        val actions = mutableListOf<String>()
        val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            when (method.name) {
                "getCurrentMediaItem" -> selected
                "getPlaybackState" -> state
                "prepare", "play" -> {
                    actions += method.name
                    null
                }
                // A seek, replacement, stop, or unrelated command fails the test.
                else -> error("Unexpected player operation: ${method.name}")
            }
        } as Player
    }

    private companion object {
        const val FAILED_ID = "file:failed-fixture"
    }
}
