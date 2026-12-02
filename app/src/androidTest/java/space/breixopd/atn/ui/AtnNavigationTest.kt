package space.breixopd.atn.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AtnNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun fullLargeLabelsFitAndRemainSelectable() {
        val selected = mutableStateOf("live")
        compose.setContent {
            val physicalDensity = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(physicalDensity, 2f)) {
                MaterialTheme {
                    Box(Modifier.width(320.dp)) {
                        AtnNavigation(selected.value) { selected.value = it }
                    }
                }
            }
        }
        val labels = listOf("LIVE", "LIBRARY", "STUDIO", "SETTINGS")
        compose.waitForIdle()
        val observations = labels.associateWith { label ->
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val result = layouts.single()
            val input = result.layoutInput
            val diagnostic = "$label: constraints=${input.constraints} size=${result.size} " +
                "paragraph=${result.multiParagraph.width}x${result.multiParagraph.height} " +
                "lineCount=${result.lineCount} lineRight=${result.getLineRight(0)} " +
                "lineBottom=${result.getLineBottom(0)} widthOverflow=${result.didOverflowWidth} " +
                "heightOverflow=${result.didOverflowHeight} scale=${input.density.fontScale} " +
                "density=${input.density.density} fontSize=${input.style.fontSize} lineHeight=${input.style.lineHeight}"
            result to diagnostic
        }
        val details = observations.values.joinToString(" | ") { it.second }
        for (label in labels) {
            val result = observations.getValue(label).first
            assertEquals(details, 1, result.lineCount)
            assertFalse(details, result.hasVisualOverflow)
            val tab = compose.onNodeWithText(label)
            assertTrue("$label tap target is too short", tab.getUnclippedBoundsInRoot().height >= 48.dp)
            tab.performClick().assertIsSelected()
        }
    }
}
