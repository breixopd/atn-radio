package space.breixopd.atn.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import space.breixopd.atn.data.NewsItem
import space.breixopd.atn.data.ShowBrief
import space.breixopd.atn.data.SportsResult
import space.breixopd.atn.data.WeatherReport

class OpenAiScriptParsingTest {

    private val client = OpenAiScriptClient("test-key", "gpt-5.4-mini")

    @Test
    fun parsesResponsesApiOutputAndNormalizesSegments() {
        val scriptJson = """
            {
              "title": "  Test Episode  ",
              "segments": [
                {
                  "kind": "cold_open",
                  "speaker": "Buck Cannon",
                  "text": "  Hello   America.\nThis is   a test. ",
                  "voice": "buck",
                  "speed": 1.4
                },
                {
                  "kind": "close",
                  "speaker": "Buck Cannon",
                  "text": "   ",
                  "voice": "buck",
                  "speed": 0.9
                },
                {
                  "kind": "ad",
                  "speaker": "Ad Voice",
                  "text": "Buy GritGravy.",
                  "voice": "ad_voice",
                  "speed": 0.8
                }
              ],
              "sources": []
            }
        """.trimIndent()
        val body = """
            {
              "output": [
                {
                  "type": "message",
                  "content": [
                    {"type": "output_text", "text": ${quote(scriptJson)}}
                  ]
                }
              ]
            }
        """.trimIndent()

        val script = client.parseScript(body)

        assertEquals("Test Episode", script.title)
        assertEquals(2, script.segments.size)
        assertEquals("Hello America. This is a test.", script.segments[0].text)
        assertEquals(1.15f, script.segments[0].speed, 0.001f)
        assertEquals(0.85f, script.segments[1].speed, 0.001f)
    }

    @Test(expected = OpenAiException::class)
    fun rejectsEmptyScript() {
        val scriptJson = """{"title":"Empty","segments":[],"sources":[]}"""
        val body = """
            {"output":[{"type":"message","content":[{"type":"output_text","text":${quote(scriptJson)}}]}]}
        """.trimIndent()
        client.parseScript(body)
    }

    @Test(expected = OpenAiException::class)
    fun rejectsUnreadableResponse() {
        client.parseScript("not json")
    }

    private fun quote(value: String): String =
        "\"" + value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n") + "\""
}

class ShowBriefPromptTest {

    @Test
    fun includesLiveDataAndExplicitLanguage() {
        val brief = ShowBrief(
            generatedAt = "Friday, November 27, 2026 at 6:00 AM",
            place = "Washington, DC",
            weather = WeatherReport("Washington, DC", 48, "partly cloudy", 55, 39, 20),
            scores = listOf(
                SportsResult("NFL", "Dallas Cowboys at Washington Commanders", "Final", "24–17"),
            ),
            headlines = listOf(
                NewsItem(
                    title = "Council approves traffic study",
                    outlet = "DCist",
                    url = "https://example.com/story",
                    publishedAt = null,
                    summary = "",
                ),
            ),
        )

        val prompt = brief.toPrompt(explicitLanguage = true)

        assertTrue(prompt.contains("48°F and partly cloudy"))
        assertTrue(prompt.contains("Dallas Cowboys at Washington Commanders"))
        assertTrue(prompt.contains("Council approves traffic study"))
        assertTrue(prompt.contains("Profanity is allowed"))
        assertTrue(prompt.contains("Standards Department"))
    }

    @Test
    fun cleanModeForbidsProfanity() {
        val brief = ShowBrief(
            generatedAt = "Friday, November 27, 2026",
            place = "Washington, DC",
            weather = null,
            scores = emptyList(),
            headlines = emptyList(),
        )

        val prompt = brief.toPrompt(explicitLanguage = false)

        assertTrue(prompt.contains("no profanity"))
        assertTrue(prompt.contains("Do not invent a forecast"))
        assertTrue(prompt.contains("Do not invent results"))
    }
}
