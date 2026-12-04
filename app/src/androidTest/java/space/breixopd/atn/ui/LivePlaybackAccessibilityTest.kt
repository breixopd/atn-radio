package space.breixopd.atn.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import space.breixopd.atn.playback.ATN_DEMO_MEDIA_ID
import space.breixopd.atn.playback.PlaybackUiState

class LivePlaybackAccessibilityTest {
    @get:Rule val compose = createComposeRule()

    @Test fun bufferingExposesPauseAndPlaybackStatus() {
        val state = mutableStateOf(PlaybackUiState(loaded = true, isBuffering = true, playWhenReady = true))
        compose.setContent {
            MaterialTheme {
                OnAirCard(state.value) {
                    state.value = state.value.copy(playWhenReady = !state.value.playWhenReady)
                }
            }
        }
        val button = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
        val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        compose.onNodeWithText("Buffering audio…").assert(polite)
        compose.onNodeWithContentDescription("Pause").assert(button).performClick()
        compose.onNodeWithText("Paused while buffering").assert(polite)
        compose.onNodeWithContentDescription("Play").assert(button).performClick()
        compose.onNodeWithText("Buffering audio…").assert(polite)
    }
    @Test fun activeLocalAudioShowsItsTitleWithoutDemoCopyOrRating() {
        val state = mutableStateOf(PlaybackUiState())
        compose.setContent {
            MaterialTheme {
                OnAirCard(state.value) {}
            }
        }
        val demoTitle = "The Truth\nwith Buck Cannon"
        val demoDescription = "Buck has opinions. The Standards Department has a headache."
        val localTitle = "Synthetic field recording"
        compose.onNodeWithText(demoTitle).assertExists()

        compose.runOnIdle {
            state.value = PlaybackUiState(
                loaded = true,
                mediaId = "file:local-fixture",
                title = localTitle,
                subtitle = "WKTT capture",
                positionMs = 12000L,
                durationMs = 120000L,
            )
        }
        compose.onNodeWithText(localTitle).assertExists()
        compose.onNodeWithText("WKTT capture").assertExists()
        compose.onNodeWithText(demoTitle).assertDoesNotExist()
        compose.onNodeWithText(demoDescription).assertDoesNotExist()
        compose.onNodeWithText("EXPLICIT").assertDoesNotExist()
        compose.onNodeWithContentDescription("Play").assertExists()

        compose.runOnIdle {
            state.value = PlaybackUiState(loaded = true, mediaId = ATN_DEMO_MEDIA_ID)
        }
        compose.onNodeWithText(demoTitle).assertExists()
        compose.onNodeWithText("EXPLICIT").assertExists()
    }
}
