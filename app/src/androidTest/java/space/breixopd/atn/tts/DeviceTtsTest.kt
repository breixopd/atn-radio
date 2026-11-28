package space.breixopd.atn.tts

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class DeviceTtsTest {

    @Test(timeout = 300_000)
    fun kokoroSynthesizesAudibleSpeech() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val engine = DeviceVoiceEngine(context)
        try {
            val samples = engine.synthesize(
                "This is Buck Cannon with a test of the ATN emergency broadcast system. " +
                    "It is not a test, damn it.",
                VoiceRole.BUCK,
                1.0f,
            )
            assertTrue("Expected at least half a second of audio", samples.size > ATN_SAMPLE_RATE / 2)
            assertTrue("Expected audible samples", samples.any { abs(it) > 0.01f })
        } finally {
            engine.close()
        }
    }
}
