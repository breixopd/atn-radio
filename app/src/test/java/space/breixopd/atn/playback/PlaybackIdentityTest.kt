package space.breixopd.atn.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackIdentityTest {
    @Test fun hydrationUsesTheAlreadySelectedTrackWithoutChangingPlayback() {
        val attached = PlaybackUiState(connected = true, positionMs = 8432L)
            .withActiveMedia("file:synthetic-import", " Imported field recording ", " WKTT capture ")
        assertEquals("file:synthetic-import", attached.mediaId)
        assertEquals("Imported field recording", attached.title)
        assertEquals("WKTT capture", attached.subtitle)
        assertEquals(8432L, attached.positionMs)
        assertTrue(attached.connected)
        assertTrue(attached.loaded)
        assertFalse(attached.showsDemoCard)
    }

    @Test fun newItemWithoutMetadataCannotInheritThePreviousTitleOrSubtitle() {
        val old = PlaybackUiState().withActiveMedia("file:old", "Old title", "Old description")
        val next = old.withActiveMedia("file:new", "  ", null)
        assertEquals("Current audio", next.title)
        assertEquals("Selected audio", next.subtitle)
        assertFalse(next.showsDemoCard)
    }

    @Test fun actualDemoIdentityAndIdlePreviewRetainStationBranding() {
        val demo = PlaybackUiState().withActiveMedia(ATN_DEMO_MEDIA_ID, null, null)
        assertTrue(demo.showsDemoCard)
        assertEquals("The Truth with Buck Cannon", demo.title)

        val imported = demo.withActiveMedia("file:demo-like-name", demo.title, null)
        assertFalse(imported.showsDemoCard)
        assertEquals(demo.title, imported.title)

        val cleared = imported.withActiveMedia(null, "Stale interstitial", "Stale subtitle")
        assertFalse(cleared.loaded)
        assertTrue(cleared.showsDemoCard)
        assertEquals(demo.title, cleared.title)
        assertEquals(demo.subtitle, cleared.subtitle)
    }
}
