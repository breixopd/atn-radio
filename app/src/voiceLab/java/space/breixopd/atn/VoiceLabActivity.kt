package space.breixopd.atn

import android.os.Bundle
import android.util.Log
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import space.breixopd.atn.data.GeneratedScript
import space.breixopd.atn.data.Delivery
import space.breixopd.atn.data.ScriptSegment
import space.breixopd.atn.show.ShowGenerator
import space.breixopd.atn.tts.ATN_SAMPLE_RATE
import space.breixopd.atn.tts.VoiceEngine
import space.breixopd.atn.tts.VoiceRole
import space.breixopd.atn.tts.normalizeSpeechInPlace
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class VoiceLabActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = TextView(this).apply { setText("Rendering the offline voice audition…") }
        setContentView(text)
        lifecycleScope.launch {
            try {
                val engine = SupertonicAudition(File(filesDir, "supertonic"))
                val preview = ShowGenerator(applicationContext).renderPreview(AUDITION, engine)
                val result = "PREVIEW DONE ${preview.audioFile.absolutePath}"
                Log.i("ATN_TEST", result)
                text.text = result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e("ATN_TEST", "PREVIEW FAILED", error)
                text.text = error.message
            }
        }
    }

    private companion object {
        val AUDITION = GeneratedScript(
            title = "ATN Supertonic audition",
            segments = listOf(
                ScriptSegment("station_id", "Announcer", "You're listening to an AI-generated voice audition for the American Truth Network.", "announcer"),
                ScriptSegment("monologue", "Buck Cannon", "The meeting is at four. <sigh> They moved it again. I cleared my whole afternoon for this.", "buck"),
                ScriptSegment("caller", "Marcy", "<laugh> Buck, they put me on hold long enough for the pothole to qualify for historic preservation.", "caller_female"),
                ScriptSegment("standards", "Standards Department", "For the record, the pothole did not receive landmark status. It did get its own zip code.", "standards"),
            ),
        )
    }
}

private class SupertonicAudition(private val modelDir: File) : VoiceEngine {
    override val label = "Supertonic INT8 audition"
    private var runtime: OfflineTts? = null

    override suspend fun synthesize(text: String, role: VoiceRole, speed: Float, delivery: Delivery): FloatArray =
        withContext(Dispatchers.Default) {
            val engine = runtime ?: createRuntime().also { runtime = it }
            val speaker = when (role) {
                VoiceRole.BUCK -> 0
                VoiceRole.CALLER_FEMALE -> 5
                VoiceRole.STANDARDS -> 6
                else -> 1
            }
            val audio = engine.generateWithConfig(
                text, GenerationConfig(sid = speaker, speed = delivery.speed(speed), numSteps = 4, extra = mapOf("lang" to "en")),
            )
            check(audio.sampleRate == 44_100 && audio.samples.isNotEmpty()) { "No usable Supertonic audio." }
            normalizeSpeechInPlace(resampleForAtn(audio.samples))
        }

    private fun createRuntime(): OfflineTts {
        fun model(name: String): String = File(modelDir, name).also {
            check(it.isFile) { "Missing audition model file: $name" }
        }.absolutePath
        return OfflineTts(
            config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    supertonic = OfflineTtsSupertonicModelConfig(
                        durationPredictor = model("duration_predictor.int8.onnx"),
                        textEncoder = model("text_encoder.int8.onnx"),
                        vectorEstimator = model("vector_estimator.int8.onnx"),
                        vocoder = model("vocoder.int8.onnx"),
                        ttsJson = model("tts.json"),
                        unicodeIndexer = model("unicode_indexer.bin"),
                        voiceStyle = model("voice.bin"),
                    ),
                    numThreads = 2,
                ),
            ),
        )
    }

    override fun close() {
        runtime?.release()
        runtime = null
    }
}

// 44.1 kHz → 24 kHz is a rational 80:147 conversion. Apply a windowed low-pass
// before decimation so high frequencies don't fold into the speech band.
private val phases = Array(80) { phase ->
    val cutoff = 0.5 * ATN_SAMPLE_RATE / 44_100 * 0.9
    val coefficients = FloatArray(48) { tap ->
        val x = tap - 23 - phase / 80.0
        val sinc = if (x == 0.0) 2 * cutoff else sin(2 * PI * cutoff * x) / (PI * x)
        (sinc * (0.5 + 0.5 * cos(PI * x / 24))).toFloat()
    }
    val sum = coefficients.sum()
    FloatArray(coefficients.size) { coefficients[it] / sum }
}

private fun resampleForAtn(input: FloatArray) = FloatArray((input.size.toLong() * 80 / 147).toInt()) { index ->
    val position = index.toLong() * 147
    val first = (position / 80).toInt() - 23
    val kernel = phases[(position % 80).toInt()]
    var value = 0f
    for (tap in kernel.indices) value += input[(first + tap).coerceIn(input.indices)] * kernel[tap]
    value
}
