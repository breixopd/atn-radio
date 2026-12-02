package space.breixopd.atn.net

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import space.breixopd.atn.data.ShowBrief
import java.io.IOException

class OpenAiScheduledReplayTest {
    private val brief = ShowBrief("test", "Test", null, emptyList(), emptyList())

    private fun script(words: Int): String {
        val spoken = List(words) { "word" }.joinToString(" ")
        val value = """{"title":"Episode","segments":[{"kind":"cold_open","speaker":"Buck","text":"$spoken","voice":"buck","speed":1.0}],"sources":[]}"""
        return """{"output":[{"type":"message","content":[{"type":"output_text","text":${JsonPrimitive(value)}}]}]}"""
    }

    private class Fake(private vararg val replies: Any) {
        val stages = mutableListOf<String>()
        val oneShots = mutableListOf<Boolean>()
        val transport = OkHttpClient.Builder().addInterceptor { chain ->
            val body = checkNotNull(chain.request().body)
            oneShots += body.isOneShot()
            val buffer = Buffer()
            body.writeTo(buffer)
            val payload = buffer.readUtf8()
            stages += when {
                "CURRENT EPISODE" in payload -> "expand"
                "Rewrite this episode" in payload -> "compress"
                else -> "draft"
            }
            val reply = replies[stages.lastIndex]
            if (reply is IOException) throw reply
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(reply as? Int ?: 200).message("fake")
                .body((reply as? String ?: "{}").toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
    }

    private fun run(fake: Fake, scheduled: Boolean = true) = runBlocking {
        OpenAiScriptClient("fake-only", "fake", scheduled, fake.transport)
            .writeScript(brief, 1, false)
    }

    @Test fun scheduledDraft429DoesNotReplay() {
        val fake = Fake(429)
        assertThrows(OpenAiException::class.java) { run(fake) }
        assertEquals(listOf("draft"), fake.stages)
        assertEquals(listOf(true), fake.oneShots)
    }

    @Test fun scheduledExpansionIOExceptionDoesNotReplayDraft() {
        val fake = Fake(script(25), IOException("ambiguous"))
        assertThrows(IOException::class.java) { run(fake) }
        assertEquals(listOf("draft", "expand"), fake.stages)
    }

    @Test fun scheduledCompression503DoesNotReplayEarlierStages() {
        val fake = Fake(script(25), script(180), 503)
        assertThrows(OpenAiException::class.java) { run(fake) }
        assertEquals(listOf("draft", "expand", "compress"), fake.stages)
    }

    @Test fun scheduledSuccessPreservesAllIntentionalStages() {
        val fake = Fake(script(25), script(180), script(145))
        assertEquals("Episode", run(fake).title)
        assertEquals(listOf("draft", "expand", "compress"), fake.stages)
        assertTrue(fake.oneShots.all { it })
    }

    @Test fun foregroundStillRetriesFailedExpansionFromDraft() {
        val fake = Fake(script(25), 503, script(145))
        assertEquals("Episode", run(fake, scheduled = false).title)
        assertEquals(listOf("draft", "expand", "draft"), fake.stages)
        assertFalse(fake.oneShots.any { it })
    }
}
