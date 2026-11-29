package space.breixopd.atn.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.breixopd.atn.data.GeneratedScript
import space.breixopd.atn.data.LocalArea
import space.breixopd.atn.data.NewsItem
import space.breixopd.atn.show.ShowStore

class LocalBriefTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun cachedAreaIsRoundedAndExpiresAfterOneDay() {
        val area = LocalArea.from(37.774929, -122.419416, "San Francisco", 1_000L)
        assertEquals(37.77, area.latitude, 0.0)
        assertEquals(-122.42, area.longitude, 0.0)
        assertTrue(area.isFresh(86_401_000L))
        assertFalse(area.isFresh(86_401_001L))
        assertFalse(area.isFresh(999L))
    }

    @Test
    fun nationalHeadlinesDoNotCrowdOutNearbyStories() {
        fun item(title: String) = NewsItem(title, "Test desk", "https://example.com", null, "")
        val national = (1..14).map { item("National item $it") }
        val local = (1..5).map { item("Local council agenda $it") }
        val selected = NewsClient().selectHeadlines(national, local + item("Fatal shooting reported"))
        assertEquals(12, selected.size)
        assertEquals(local.take(4), selected.takeLast(4))
    }

    @Test
    fun aVoiceAuditionDoesNotSatisfyTheDailyShowCheck() {
        val store = ShowStore(temp.newFolder("shows"))
        val script = GeneratedScript("Test show", emptyList())
        val preview = temp.newFile("preview.wav").apply { writeBytes(ByteArray(46)) }
        val show = temp.newFile("episode.wav").apply { writeBytes(ByteArray(46)) }
        store.save(script, preview, "test", preview = true)
        assertFalse(store.hasGeneratedSince(0))
        store.save(script, show, "test")
        assertTrue(store.hasGeneratedSince(0))
        assertFalse(store.hasGeneratedSince(Long.MAX_VALUE))
    }
}
