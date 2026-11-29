package space.breixopd.atn.tts

import android.content.Context
import android.util.Log
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.jokobee.tts.core.DefaultStyleResolver
import com.jokobee.tts.free.Frontend
import com.jokobee.tts.free.KokoroSynth
import com.jokobee.tts.free.KokoroTokenizer
import com.jokobee.tts.free.Tts
import com.jokobee.tts.free.VoiceCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import space.breixopd.atn.data.VoiceModelRepository
import space.breixopd.atn.data.Delivery
import space.breixopd.atn.net.atnHttp
import java.io.File
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import kotlin.math.roundToInt

enum class VoiceRole(
    val key: String,
    val deviceVoice: String,
    val azureVoice: String,
) {
    BUCK("buck", "am_michael", "en-US-DavisNeural"),
    PRODUCER("producer", "af_nicole", "en-US-AvaMultilingualNeural"),
    CALLER_MALE("caller_male", "am_puck", "en-US-BrianNeural"),
    CALLER_FEMALE("caller_female", "af_sarah", "en-US-JennyNeural"),
    STANDARDS("standards", "af_jessica", "en-US-EmmaMultilingualNeural"),
    ANNOUNCER("announcer", "am_onyx", "en-US-AriaNeural"),
    AD("ad_voice", "am_santa", "en-US-GuyNeural"),
    ;

    companion object {
        fun fromKey(key: String): VoiceRole =
            entries.firstOrNull { it.key == key } ?: BUCK
    }
}

interface VoiceEngine {
    val label: String

    suspend fun synthesize(
        text: String,
        role: VoiceRole,
        speed: Float,
        delivery: Delivery = Delivery.NEUTRAL,
    ): FloatArray

    fun close()
}

/**
 * Kokoro-82M through JokobeeTTS. Fully offline, 24 kHz mono float output.
 *
 * The quantized model is 92 MB. Jokobee's default `Tts.create(context)` reads that asset
 * into a Java byte array, which overflows a normal Android heap. We copy it to a file once
 * and let ONNX Runtime load the weights natively from the file.
 * The engine is kept warm for the life of the process; there is no close API on `Tts`.
 */
class DeviceVoiceEngine(private val context: Context) : VoiceEngine {

    override val label: String = "On-device Kokoro"

    private val appContext = context.applicationContext

    override suspend fun synthesize(text: String, role: VoiceRole, speed: Float, delivery: Delivery): FloatArray {
        val tts = KokoroHolder.get(appContext)
        val catalog = tts.voices ?: error("Kokoro voice catalog is unavailable.")
        val voice = (
            when {
                catalog.contains(role.deviceVoice) -> catalog.get(role.deviceVoice)
                catalog.contains("am_michael") -> catalog.get("am_michael")
                else -> catalog.list().firstOrNull { it.lang.startsWith("en") }
            }
            ) ?: error("No English Kokoro voice is installed.")

        val chunks = splitForSpeech(text)
        val directedSpeed = delivery.speed(speed)
        val output = if (chunks.size > 1) FloatSamples(chunks.size * ATN_SAMPLE_RATE) else null
        chunks.forEachIndexed { index, chunk ->
            val started = System.currentTimeMillis()
            val samples = withContext(Dispatchers.Default) {
                tts.synthesize(chunk, voice.lang, voice, directedSpeed)
            }
            Log.i(
                TAG,
                "chunk ${index + 1}/${chunks.size} ${chunk.length} chars -> " +
                    "${samples.size} samples in ${System.currentTimeMillis() - started} ms",
            )
            if (output == null) return normalizeSpeechInPlace(samples)
            output.append(samples)
            if (index != chunks.lastIndex) output.silence(ATN_SAMPLE_RATE * 140 / 1000)
        }
        return normalizeSpeechInPlace(output?.toFloatArray() ?: FloatArray(0))
    }

    override fun close() = Unit

    private companion object {
        const val TAG = "ATN_TTS"
    }
}

/**
 * Process-wide holder so a second show does not pay the 92 MB load again.
 */
private object KokoroHolder {

    private val mutex = Mutex()
    private var engine: Tts? = null

    suspend fun get(context: Context): Tts = mutex.withLock {
        engine ?: withContext(Dispatchers.Default) {
            val started = System.currentTimeMillis()
            val model = ensureModelFile(context)
            Log.i(TAG, "Loading Kokoro from ${model.absolutePath} (${model.length()} bytes)")
            val tts = createLowMemoryTts(context, model)
            Log.i(
                TAG,
                "Kokoro ready in ${System.currentTimeMillis() - started} ms " +
                    "with ${tts.voices?.size ?: 0} voices",
            )
            tts
        }.also { engine = it }
    }

    /**
     * Jokobee's stock factory builds an ORT session with the CPU arena enabled. The arena
     * keeps one allocation plan per distinct token length; across a full episode that can
     * retain several hundred megabytes of native memory. Reuse Jokobee 1.1.0's frontend
     * without constructing a stock acoustic session first.
     */
    private fun createLowMemoryTts(context: Context, model: File): Tts {
        val env = OrtEnvironment.getEnvironment()
        val catalog = VoiceCatalog.official(context)
        val frontend = try {
            Tts.Companion.javaClass.getDeclaredMethod(
                "buildFrontend",
                Context::class.java,
                OrtEnvironment::class.java,
            ).apply { isAccessible = true }.invoke(Tts.Companion, context, env) as Frontend
        } catch (error: InvocationTargetException) {
            throw error.targetException
        } catch (error: ReflectiveOperationException) {
            Log.w(TAG, "Jokobee frontend factory changed; using the standard session", error)
            return Tts.create(context, env, model.absolutePath).apply { voices = catalog }
        }

        val tokenizer = KokoroTokenizer.fromAsset(context)
        val synth = OrtSession.SessionOptions().use { options ->
            options.setCPUArenaAllocator(false)
            KokoroSynth.fromModelFile(env, model.absolutePath, tokenizer, options)
        }
        Log.i(TAG, "Kokoro session: single acoustic load, CPU arena disabled")
        return Tts(frontend, synth, DefaultStyleResolver(), catalog)
    }

    private suspend fun ensureModelFile(context: Context): File = withContext(Dispatchers.IO) {
        val repository = VoiceModelRepository(context)
        if (repository.isInstalled()) return@withContext repository.file

        val assetFiles = context.assets.list("kokoro").orEmpty()
        if ("model_quantized.onnx" !in assetFiles) {
            throw IOException(
                "The on-device voice model is not installed. " +
                    "Download it in Settings, or switch to Azure voices.",
            )
        }

        Log.i(TAG, "Copying Kokoro model out of assets")
        val model = repository.file
        val directory = model.parentFile ?: throw IOException("No model directory.")
        directory.mkdirs()
        val temp = File(directory, "model_quantized.tmp")
        context.assets.open(MODEL_ASSET).use { input ->
            temp.outputStream().use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        if (!temp.renameTo(model)) {
            temp.copyTo(model, overwrite = true)
            temp.delete()
        }
        model
    }

    private const val TAG = "ATN_TTS"
    private const val MODEL_ASSET = "kokoro/model_quantized.onnx"
}

/**
 * Azure Neural TTS over the REST API. Output is requested as 24 kHz, 16-bit, mono PCM.
 * This is the premium demo path; the F0 tier includes 0.5M neural characters per month.
 */
class AzureVoiceEngine(
    private val key: String,
    private val region: String,
) : VoiceEngine {

    override val label: String = "Azure Neural TTS"
    private val speechRegion = region.trim().lowercase(java.util.Locale.ROOT)

    override suspend fun synthesize(text: String, role: VoiceRole, speed: Float, delivery: Delivery): FloatArray =
        withContext(Dispatchers.IO) {
            if (key.isBlank() || region.isBlank()) {
                throw IOException("Azure Speech key and region are required.")
            }
            if (!REGION_ID.matches(speechRegion)) {
                throw IOException("Use the Azure region identifier (such as eastus), not an endpoint URL.")
            }
            val chunks = splitForSpeech(text, maxChars = 1_600)
            if (chunks.size == 1) {
                return@withContext normalizeSpeechInPlace(requestChunk(chunks.single(), role, speed, delivery))
            }
            val output = FloatSamples(chunks.size * 24_000)
            chunks.forEachIndexed { index, chunk ->
                ensureActive()
                output.append(requestChunk(chunk, role, speed, delivery))
                if (index != chunks.lastIndex) output.silence(ATN_SAMPLE_RATE * 140 / 1000)
            }
            normalizeSpeechInPlace(output.toFloatArray())
        }

    private fun requestChunk(text: String, role: VoiceRole, speed: Float, delivery: Delivery): FloatArray {
        val request = Request.Builder()
            .url("https://$speechRegion.tts.speech.microsoft.com/cognitiveservices/v1")
            .header("Ocp-Apim-Subscription-Key", key)
            .header("Content-Type", "application/ssml+xml")
            .header("X-Microsoft-OutputFormat", "riff-24khz-16bit-mono-pcm")
            .header("User-Agent", "ATNRadio")
            .post(azureSsml(text, role, speed, delivery).toRequestBody(SSML_MEDIA))
            .build()

        speechHttp.newCall(request).execute().use { response ->
            val body = response.body?.bytes() ?: ByteArray(0)
            if (!response.isSuccessful) {
                throw IOException(
                    "Azure TTS HTTP ${response.code}: ${body.toString(Charsets.UTF_8).take(300)}",
                )
            }
            val audio = readWavSamples(body)
            if (audio.sampleRate != ATN_SAMPLE_RATE) {
                throw IOException("Azure returned ${audio.sampleRate} Hz; expected $ATN_SAMPLE_RATE Hz.")
            }
            return audio.samples
        }
    }

    override fun close() = Unit

    private companion object {
        val REGION_ID = Regex("[a-z0-9]{1,32}")
        val speechHttp = atnHttp.newBuilder().followRedirects(false).build()
        val SSML_MEDIA = "application/ssml+xml".toMediaType()
    }
}

internal fun azureSsml(text: String, role: VoiceRole, speed: Float, delivery: Delivery): String {
    // Azure only supports express-as styles on particular voices. Keep the voice
    // fixed when a cue changes and use pacing alone for unsupported styles.
    val style = when (role) {
        VoiceRole.BUCK, VoiceRole.CALLER_FEMALE, VoiceRole.ANNOUNCER, VoiceRole.AD -> when (delivery) {
            Delivery.HEATED -> "angry"
            Delivery.HUSHED -> "whispering"
            Delivery.EXCITED -> "excited"
            else -> null
        }
        else -> null
    }
    val rate = ((delivery.speed(speed) - 1f) * 100f).roundToInt()
    val spoken = text.replace("&", "&amp;")
        .replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")
    val prosody = "<prosody rate=\"${if (rate >= 0) "+" else ""}$rate%\">$spoken</prosody>"
    val line = if (style == null) prosody else "<mstts:express-as style=\"$style\">$prosody</mstts:express-as>"
    return """
        <speak version="1.0" xmlns="http://www.w3.org/2001/10/synthesis" xmlns:mstts="https://www.w3.org/2001/mstts" xml:lang="en-US">
          <voice name="${role.azureVoice}">$line</voice>
        </speak>
    """.trimIndent()
}

fun splitForSpeech(text: String, maxChars: Int = 360): List<String> {
    val clean = text.replace(Regex("\\s+"), " ").trim()
    if (clean.isEmpty()) return emptyList()
    if (clean.length <= maxChars) return listOf(clean)

    val sentences = ArrayList<String>()
    var start = 0
    for (index in clean.indices) {
        val char = clean[index]
        if (char in ".!?" && (index + 1 == clean.length || clean[index + 1].isWhitespace())) {
            val piece = clean.substring(start, index + 1).trim()
            if (piece.isNotEmpty()) sentences += piece
            start = index + 1
        }
    }
    if (start < clean.length) {
        val piece = clean.substring(start).trim()
        if (piece.isNotEmpty()) sentences += piece
    }

    val chunks = ArrayList<String>()
    val current = StringBuilder()
    fun flush() {
        if (current.isNotEmpty()) {
            chunks += current.toString().trim()
            current.clear()
        }
    }

    for (sentence in sentences) {
        if (sentence.length > maxChars) {
            flush()
            chunks += hardSplit(sentence, maxChars)
        } else if (current.length + sentence.length + 1 > maxChars) {
            flush()
            current.append(sentence)
        } else {
            if (current.isNotEmpty()) current.append(' ')
            current.append(sentence)
        }
    }
    flush()
    return chunks
}

private fun hardSplit(text: String, maxChars: Int): List<String> {
    val chunks = ArrayList<String>()
    var remaining = text.trim()
    while (remaining.length > maxChars) {
        val window = remaining.substring(0, maxChars)
        val breakAt = window.lastIndexOfAny(charArrayOf(',', ';', ':', ' '))
            .takeIf { it > maxChars / 3 } ?: maxChars
        chunks += remaining.substring(0, breakAt).trim()
        remaining = remaining.substring(breakAt).trim()
    }
    if (remaining.isNotEmpty()) chunks += remaining
    return chunks
}
