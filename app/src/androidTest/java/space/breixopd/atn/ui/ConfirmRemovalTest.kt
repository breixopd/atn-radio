package space.breixopd.atn.ui

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ConfirmRemovalTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cancellationAndChangingRowsNeverRemoveAnItem() {
        val item = mutableStateOf("First show")
        val removed = mutableListOf<String>()
        compose.setContent {
            val title = item.value
            ConfirmRemoval(title, title, "Removes local audio.", { removed.add(title) }) { ask ->
                Button(onClick = ask) { Text("Open removal") }
            }
        }
        compose.onNodeWithText("Open removal").performClick()
        compose.onNodeWithText("Remove “First show”?").assertIsDisplayed()
        compose.onNodeWithText("Keep it").performClick()
        compose.onNodeWithText("Remove from device").assertDoesNotExist()
        compose.onNodeWithText("Open removal").performClick()
        compose.runOnIdle {
            assertEquals(emptyList<String>(), removed)
            item.value = "Second show"
        }
        compose.onNodeWithText("Remove from device").assertDoesNotExist()
        compose.onNodeWithText("Open removal").performClick()
        compose.onNodeWithText("Remove “Second show”?").assertIsDisplayed()
        compose.onNodeWithText("Remove from device").performClick()
        compose.onNodeWithText("Remove from device").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("Second show"), removed) }
    }
}
