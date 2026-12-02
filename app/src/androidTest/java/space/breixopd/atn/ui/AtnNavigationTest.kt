package space.breixopd.atn.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AtnNavigationTest {
    @get:Rule val compose = createComposeRule()
    private val labels = listOf("LIVE", "LIBRARY", "STUDIO", "SETTINGS")

    @Composable
    private fun NarrowLargeText(content: @Composable () -> Unit) {
        val physicalDensity = LocalDensity.current.density
        CompositionLocalProvider(LocalDensity provides Density(physicalDensity, 2f)) {
            MaterialTheme { Box(Modifier.width(320.dp)) { content() } }
        }
    }

    private fun layout(label: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(label, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    // Compose's paragraph canvas can be wider than the glyphs drawn in the measured text node.
    private fun completeLineFits(result: TextLayoutResult, label: String): Boolean {
        if (result.lineCount != 1 || result.isLineEllipsized(0) ||
            result.getLineEnd(0, visibleEnd = true) != label.length || result.layoutInput.text.text != label) return false
        return result.getLineLeft(0) >= -0.5f && result.getLineRight(0) <= result.size.width + 0.5f &&
            result.getLineTop(0) >= -0.5f && result.getLineBottom(0) <= result.size.height + 0.5f &&
            label.indices.all { offset ->
                val glyph = result.getBoundingBox(offset)
                glyph.left >= -0.5f && glyph.right <= result.size.width + 0.5f
            }
    }

    private fun details(label: String, result: TextLayoutResult) =
        "$label size=${result.size} lines=${result.lineCount} lineRight=${result.getLineRight(0)} " +
            "lineBottom=${result.getLineBottom(0)} scale=${result.layoutInput.density.fontScale}"

    @Test fun fullLargeLabelsFitAndRemainSelectable() {
        val selected = mutableStateOf("live")
        compose.setContent { NarrowLargeText { AtnNavigation(selected.value) { selected.value = it } } }
        compose.waitForIdle()
        for (label in labels) {
            val result = layout(label)
            assertTrue(details(label, result), completeLineFits(result, label))
            val tab = compose.onNodeWithText(label)
            assertTrue("$label tap target is too short", tab.getUnclippedBoundsInRoot().height >= 48.dp)
            tab.performClick().assertIsSelected()
        }
    }

    @Test fun originalOneRowFailsTheSameVisibleTextOracle() {
        // Same one-row Material3 components and label defaults as canonical pre-adaptive navigation.
        compose.setContent {
            NarrowLargeText {
                NavigationBar {
                    labels.forEach { label ->
                        NavigationBarItem(selected = label == "LIVE", onClick = {}, icon = {
                            Box(Modifier.width(24.dp))
                        }, label = { Text(label, style = MaterialTheme.typography.labelMedium) })
                    }
                }
            }
        }
        compose.waitForIdle()
        val measured = labels.associateWith(::layout)
        assertTrue(measured.entries.joinToString { details(it.key, it.value) },
            measured.any { (label, result) -> !completeLineFits(result, label) })
    }
}
