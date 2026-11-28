package space.breixopd.atn.tts

import android.content.Context
import android.util.Log
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.jokobee.tts.core.StyleResolver
import com.jokobee.tts.free.Frontend
import com.jokobee.tts.free.KokoroSynth
import com.jokobee.tts.free.KokoroTokenizer
import com.jokobee.tts.free.Tts
import com.jokobee.tts.free.Voice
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
import space.breixopd.atn.net.atnHttp
import java.io.Closeable
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

enum class VoiceRole(
    val key: String,
    val deviceVoice: String,
    val azureVoice: String,
) {
    BUCK("buck", "am_michael", "en-US-AndrewMultilingualNeural"),
    PRODUCER("producer", "af_nicole", "en-US-AvaMultilingualNeural"),
    CALLER_MALE("caller_male", "am_puck", "en-US-BrianNeural"),
    CALLER_FEMALE("caller_female", "af_sarah", "en-US-JennyNeural"),
    STANDARDS("standards", "af_jessica", "en-US-EmmaMultilingualNeural"),
    ANNOUNCER("announcer", "am_onyx", "en-US-AriaNeural"),
    AD("ad_voice", "am_santa", "en-US-DavisNeural"),
    ;

    companion object {
        fun fromKey(key: String): VoiceRole =
            entries.firstOrNull { it.key == key } ?: BUCK
    }
}

interface VoiceEngine {
    val label: String

    suspend fun synthesize(text: String, role: VoiceRole, speed: Float): FloatArray

    fun close()
}

/**
 * Kokoro-82M through JokobeeTTS. Fully offline, 24 kHz mono float output.
 *
 * The quantized model is 92 MB. Jokobee's default `Tts.create(context)` reads that asset
 * into a Java byte array, which overflows a normal Android heap. We copy it to a file once
 * and use `Tts.create(context, env, path)`, letting ONNX Runtime load the weights natively.
 * The engine is kept warm for the life of the process; there is no close API on `Tts`.
 */
class DeviceVoiceEngine(private val context: Context) : VoiceEngine {

    override val label: String = "On-device Kokoro"

    private val appContext = context.applicationContext

    override suspend fun synthesize(text: String, role: VoiceRole, speed: Float): FloatArray {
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
        val output = FloatSamples(chunks.size * 24_000)
        chunks.forEachIndexed { index, chunk ->
            val started = System.currentTimeMillis()
            val samples = withContext(Dispatchers.Default) {
                tts.synthesize(chunk, voice.lang, voice, speed)
            }
            Log.i(
                TAG,
                "chunk ${index + 1}/${chunks.size} ${chunk.length} chars -> " +
                    "${samples.size} samples in ${System.currentTimeMillis() - started} ms",
            )
            output.append(samples)
            if (index != chunks.lastIndex) output.silence(ATN_SAMPLE_RATE * 140 / 1000)
        }
        return normalizeForSpeech(output.toFloatArray())
    }

    override fun close() = Unit

    private companion object {
        const val TAG = "ATN_TTS"
        const val MODEL_ASSET = "kokoro/model_quantized.onnx"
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
     * retain several hundred megabytes of native memory. Rebuild the same Tts around a
     * session with the arena disabled. If the library's private shape ever changes, fall
     * back to the stock object instead of failing generation.
     */
    private fun createLowMemoryTts(context: Context, model: File): Tts {
        val env = OrtEnvironment.getEnvironment()
        val stock = Tts.create(context, env, model.absolutePath)
        return runCatching {
            val frontend = readField<Frontend>(stock, "frontend")
            val resolver = readField<StyleResolver<Voice>>(stock, "styleResolver")
            val tokenizer = KokoroTokenizer.fromAsset(context)
            val options = OrtSession.SessionOptions().apply {
                setCPUArenaAllocator(false)
            }
            val synth = KokoroSynth.fromModelFile(env, model.absolutePath, tokenizer, options)
            val replacement = Tts(
                frontend,
                synth,
                resolver,
                VoiceCatalog.official(context),
            )
            (readField<Any?>(stock, "synth") as? Closeable)?.close()
            Log.i(TAG, "Kokoro session: CPU arena disabled")
            replacement
        }.getOrElse { error ->
            Log.w(TAG, "Low-memory Kokoro session unavailable; using defaults", error)
            stock
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <V> readField(target: Tts, name: String): V {
        val declared = target.javaClass.getDeclaredField(name)
        declared.isAccessible = true
        return declared.get(target) as V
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

    override suspend fun synthesize(text: String, role: VoiceRole, speed: Float): FloatArray =
        withContext(Dispatchers.IO) {
            if (key.isBlank() || region.isBlank()) {
                throw IOException("Azure Speech key and region are required.")
            }
            if (!REGION_ID.matches(speechRegion)) {
                throw IOException("Use the Azure region identifier (such as eastus), not an endpoint URL.")
            }
            val chunks = splitForSpeech(text, maxChars = 1_600)
            val output = FloatSamples(chunks.size * 24_000)
            chunks.forEachIndexed { index, chunk ->
                ensureActive()
                output.append(requestChunk(chunk, role, speed))
                if (index != chunks.lastIndex) output.silence(ATN_SAMPLE_RATE * 140 / 1000)
            }
            normalizeForSpeech(output.toFloatArray())
        }

    private fun requestChunk(text: String, role: VoiceRole, speed: Float): FloatArray {
        val percent = ((speed - 1f) * 100f).roundToInt()
        val rate = if (percent >= 0) "+$percent%" else "$percent%"
        val ssml = """
            <speak version="1.0" xmlns="http://www.w3.org/2001/10/synthesis" xml:lang="en-US">
              <voice name="${role.azureVoice}">
                <prosody rate="$rate">${escapeXml(text)}</prosody>
              </voice>
            </speak>
        """.trimIndent()

        val request = Request.Builder()
            .url("https://$speechRegion.tts.speech.microsoft.com/cognitiveservices/v1")
            .header("Ocp-Apim-Subscription-Key", key)
            .header("Content-Type", "application/ssml+xml")
            .header("X-Microsoft-OutputFormat", "riff-24khz-16bit-mono-pcm")
            .header("User-Agent", "ATNRadio")
            .post(ssml.toRequestBody(SSML_MEDIA))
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

        fun escapeXml(text: String): String = text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }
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
