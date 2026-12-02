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
}
