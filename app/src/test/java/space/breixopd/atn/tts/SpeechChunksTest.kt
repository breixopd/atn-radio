package space.breixopd.atn.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class SpeechChunksTest {

    @Test
    fun shortTextStaysWhole() {
        val chunks = splitForSpeech("Buck has opinions. The Standards Department has a headache.")
        assertEquals(1, chunks.size)
    }

    @Test
    fun longTextSplitsOnSentences() {
        val sentence = "The city council spent four million dollars to discover that traffic is bad. "
        val chunks = splitForSpeech(sentence.repeat(12), maxChars = 240)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 240 })
    }

    @Test
    fun hardSplitKeepsChunksBounded() {
        val chunks = splitForSpeech("word ".repeat(300), maxChars = 120)
        assertTrue(chunks.isNotEmpty())
        assertTrue(chunks.all { it.length <= 120 })
    }
}

class WavRoundTripTest {

    @Test
    fun writesAndReadsMonoPcm() {
        val file = File.createTempFile("atn-audio", ".wav")
        try {
            WavStreamWriter(file).use { writer ->
                writer.append(floatArrayOf(0f, 0.5f, -0.5f, 0.25f))
                writer.silence(100)
            }
            val audio = readWavSamples(file.readBytes())
            assertEquals(ATN_SAMPLE_RATE, audio.sampleRate)
            assertEquals(4 + ATN_SAMPLE_RATE / 10, audio.samples.size)
            assertTrue(abs(audio.samples[1] - 0.5f) < 0.01f)
            assertTrue(abs(audio.samples[2] + 0.5f) < 0.01f)
        } finally {
            file.delete()
        }
    }
}
