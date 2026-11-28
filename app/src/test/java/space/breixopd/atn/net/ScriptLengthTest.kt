package space.breixopd.atn.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import space.breixopd.atn.data.GeneratedScript
import space.breixopd.atn.data.ScriptSegment

class ScriptLengthTest {

    private val client = OpenAiScriptClient("test-key", "gpt-5.4-mini")

    @Test
    fun countsSpokenWordsAcrossSegments() {
        val script = script(
            "One two three. Four five six.",
            "That is the show. Goodbye.",
        )
        assertEquals(11, client.spokenWords(script))
    }

    @Test
    fun trimsLongestSegmentAndProtectsClose() {
        val script = script(
            "One two three. Four five six. Seven eight nine.",
            "That is the show. Goodbye.",
        )
        val trimmed = client.enforceWordLimit(script, 6)

        assertTrue(client.spokenWords(trimmed) <= 6)
        assertEquals("That is the show. Goodbye.", trimmed.segments.last().text)
    }

    @Test
    fun leavesShortScriptAlone() {
        val script = script("One two three.", "That is the show.")
        assertEquals(script, client.enforceWordLimit(script, 100))
    }

    private fun script(vararg texts: String): GeneratedScript = GeneratedScript(
        title = "Test Episode",
        segments = texts.mapIndexed { index, text ->
            ScriptSegment(
                kind = if (index == texts.lastIndex) "close" else "commentary",
                speaker = "Buck Cannon",
                text = text,
                voice = "buck",
            )
        },
    )
}
