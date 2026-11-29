package space.breixopd.atn.tts

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import space.breixopd.atn.data.Delivery
import space.breixopd.atn.data.ScriptSegment

class DeliveryTest {
    @Test
    fun oldScriptsDefaultToNeutral() {
        val segment = Json.decodeFromString<ScriptSegment>(
            """{"kind":"caller","speaker":"Marcy","text":"Hi, Buck.","voice":"caller_female"}""",
        )
        assertEquals(Delivery.NEUTRAL, segment.delivery)
        assertEquals(1f, segment.delivery.speed(segment.speed), 0f)
    }

    @Test
    fun azureMapsHeatedDeliveryWithoutChangingTheVoice() {
        val text = "City Hall said <more> & then it left."
        val neutral = azureSsml(text, VoiceRole.BUCK, 1f, Delivery.NEUTRAL)
        val heated = azureSsml(text, VoiceRole.BUCK, 1f, Delivery.HEATED)
        assertTrue(heated.contains("""<mstts:express-as style="angry">"""))
        assertTrue(heated.contains("""<voice name="${VoiceRole.BUCK.azureVoice}">"""))
        assertTrue(neutral.contains("""<voice name="${VoiceRole.BUCK.azureVoice}">"""))
        assertTrue(heated.contains("&lt;more&gt; &amp;"))
        assertFalse(azureSsml(text, VoiceRole.PRODUCER, 1f, Delivery.HEATED).contains("<mstts:express-as"))
    }
}
