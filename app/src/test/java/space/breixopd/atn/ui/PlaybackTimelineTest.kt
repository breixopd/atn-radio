package space.breixopd.atn.ui

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class PlaybackTimelineTest {
    @Test
    fun unknownDurationReportsElapsedWithoutFalseZeroPercent() {
        for (duration in listOf(C.TIME_UNSET, -1L, 0L)) {
            val timeline = PlaybackTimeline(62_000, duration)
            assertEquals("1:02 elapsed", timeline.label(::clock))
            assertNull(timeline.progressFraction)
        }
    }

    @Test
    fun knownDurationKeepsTheClockAndDeterminateProgress() {
        val timeline = PlaybackTimeline(62_000, 124_000)
        assertEquals("1:02 / 2:04", timeline.label(::clock))
        assertEquals(0.5f, timeline.progressFraction!!, 0f)
    }

    @Test
    fun progressIsClampedWithoutRewritingTheObservedClock() {
        val beforeStart = PlaybackTimeline(-9_000, 4_000)
        assertEquals("0:00 / 0:04", beforeStart.label(::clock))
        assertEquals(0f, beforeStart.progressFraction!!, 0f)

        val beyondDuration = PlaybackTimeline(5_000, 4_000)
        assertEquals("0:05 / 0:04", beyondDuration.label(::clock))
        assertEquals(1f, beyondDuration.progressFraction!!, 0f)
    }

    @Test
    fun largeDurationsKeepFiniteProgress() {
        assertEquals(0.5f, PlaybackTimeline(Long.MAX_VALUE / 2, Long.MAX_VALUE).progressFraction!!, 0f)
    }

    private fun clock(ms: Long): String =
        String.format(Locale.ROOT, "%d:%02d", ms / 60_000L, ms / 1_000L % 60L)
}
