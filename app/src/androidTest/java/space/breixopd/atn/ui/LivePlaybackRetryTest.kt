package space.breixopd.atn.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import space.breixopd.atn.playback.PlaybackUiState
import space.breixopd.atn.playback.withActiveMedia

class LivePlaybackRetryTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun retryUsesTheFailedSelectionAndReportsIfTheSessionIsGone() {
        val failedId = "file:retry-fixture"
        val state = mutableStateOf(
            PlaybackUiState(hasError = true, failedMediaId = failedId, positionMs = 63_000)
                .withActiveMedia(failedId, "Local Retry fixture", "Imported audio"),
        )
        val retryIds = mutableListOf<String>()
        var ordinaryPlay = 0
        compose.setContent {
            MaterialTheme {
                OnAirCard(
                    state = state.value,
                    onRetry = {
                        retryIds += it
                        state.value = state.value.copy(failedMediaId = null)
                    },
                    onPlayPause = { ordinaryPlay++ },
                )
            }
        }

        val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        compose.onNodeWithText("Couldn’t play this audio. Tap Retry to try again.").assert(polite)
        compose.onNodeWithContentDescription("Play").assertDoesNotExist()
        compose.onNodeWithContentDescription("Retry").performClick()
        compose.runOnIdle {
            assertEquals(listOf(failedId), retryIds)
            assertEquals(0, ordinaryPlay)
        }
        compose.onNodeWithText("Local Retry fixture").assertExists()
        compose.onNodeWithText("${"%d:%02d".format(1, 3)} elapsed").assertExists()
        compose.onNodeWithContentDescription("Retry").assertIsNotEnabled()
        compose.onNodeWithText("Can’t retry this audio. Choose it again.").assert(polite)

        compose.runOnIdle { state.value = PlaybackUiState() }
        compose.onNodeWithContentDescription("Retry").assertDoesNotExist()
        compose.onNodeWithContentDescription("Play").performClick()
        compose.runOnIdle {
            assertEquals(1, ordinaryPlay)
            assertEquals(listOf(failedId), retryIds)
        }
    }

    @Test
    fun visibleRetryCannotRetargetToAnotherSelection() {
        val failedId = "file:original-error"
        val state = PlaybackUiState(hasError = true, failedMediaId = failedId)
            .withActiveMedia("file:now-selected", "Another selected track", "Imported audio")
        compose.setContent {
            MaterialTheme {
                OnAirCard(state, onRetry = { error("Stale Retry cannot target a different item") }) {}
            }
        }
        compose.onNodeWithText("Another selected track").assertExists()
        compose.onNodeWithContentDescription("Retry").assertIsNotEnabled()
        compose.onNodeWithText("Can’t retry this audio. Choose it again.").assertExists()
    }
}
