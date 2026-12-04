package space.breixopd.atn.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import space.breixopd.atn.playback.PlaybackUiState
import space.breixopd.atn.playback.withActiveMedia

class LivePlaybackTimelineTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun durationArrivalKeepsTheSelectedTitleAndBufferingFeedback() {
        val localTitle = "Local duration fixture"
        val state = mutableStateOf(
            PlaybackUiState(positionMs = 62_000, isBuffering = true, playWhenReady = true)
                .withActiveMedia("file:duration-fixture", localTitle, "Imported audio"),
        )
        compose.setContent {
            MaterialTheme { OnAirCard(state.value, onPlayPause = {}) }
        }

        val progress = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
        val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        val elapsed = "%d:%02d".format(1, 2)
        val total = "%d:%02d".format(2, 4)
        compose.onNodeWithText(localTitle).assertExists()
        compose.onNodeWithText("EXPLICIT").assertDoesNotExist()
        compose.onNodeWithText("$elapsed elapsed").assertExists()
        compose.onNode(progress).assertDoesNotExist()
        compose.onNodeWithText("Buffering audio…").assert(polite)

        compose.runOnIdle { state.value = state.value.copy(durationMs = 124_000) }
        compose.onNodeWithText(localTitle).assertExists()
        compose.onNodeWithText("EXPLICIT").assertDoesNotExist()
        compose.onNodeWithText("$elapsed / $total").assertExists()
        compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.5f, 0f..1f)),
        ).assertExists()
        compose.onNodeWithText("Buffering audio…").assert(polite)
    }
}
