package space.breixopd.atn.show

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import space.breixopd.atn.data.AtnSettings
import space.breixopd.atn.data.LocalArea
import space.breixopd.atn.data.GeneratedScript
import space.breixopd.atn.data.ScriptSegment
import space.breixopd.atn.data.ShowBrief
import space.breixopd.atn.data.TtsEngine
import space.breixopd.atn.data.VoiceModelRepository
import space.breixopd.atn.data.SettingsRepository
import space.breixopd.atn.data.currentLocalArea
import space.breixopd.atn.data.deviceLocationAvailable
import space.breixopd.atn.net.NewsClient
import space.breixopd.atn.net.OpenAiScriptClient
import space.breixopd.atn.net.SportsClient
import space.breixopd.atn.net.WeatherClient
import space.breixopd.atn.tts.AzureVoiceEngine
import space.breixopd.atn.tts.DeviceVoiceEngine
import space.breixopd.atn.tts.VoiceEngine
import space.breixopd.atn.tts.VoiceRole
import space.breixopd.atn.tts.WavStreamWriter
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale

data class GenerationProgress(
    val active: Boolean = false,
    val stage: String = "",
    val detail: String = "",
    val percent: Float = 0f,
    val error: String? = null,
)

internal class GenerationSetupException(message: String) : IOException(message)

class ShowGenerator(private val context: Context) {

    private val showStore = ShowStore(context)

    suspend fun generate(
        settings: AtnSettings,
        refreshLocation: Boolean = false,
        onProgress: (GenerationProgress) -> Unit,
    ): GeneratedShow = generationLock.withLock {
        validateVoice(settings)
        val script = writeScript(settings, refreshLocation, onProgress = onProgress)
        renderShow(script, createVoice(settings), onProgress = onProgress)
    }

    suspend fun generateDaily(
        settings: AtnSettings,
        beforeScriptRequest: () -> Unit = {},
    ): GeneratedShow? = generationLock.withLock {
        val today = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (withContext(Dispatchers.IO) { showStore.hasGeneratedSince(today) }) {
            return@withLock null
        }
        validateVoice(settings)
        val script = writeScript(settings, scheduled = true, beforeScriptRequest = beforeScriptRequest) { }
        renderShow(script, createVoice(settings)) { }
    }

    internal suspend fun renderPreview(settings: AtnSettings, script: GeneratedScript): GeneratedShow =
        generationLock.withLock {
            validateVoice(settings)
            renderShow(script, createVoice(settings), preview = true) { }
        }

    internal suspend fun renderPreview(script: GeneratedScript, engine: VoiceEngine): GeneratedShow =
        generationLock.withLock { renderShow(script, engine, preview = true) { } }

    private suspend fun validateVoice(settings: AtnSettings) = withContext(Dispatchers.IO) {
        if (settings.ttsEngine == TtsEngine.AZURE && !settings.hasAzure) {
            throw GenerationSetupException("Azure is selected but the Speech key or region is missing.")
        }
        if (settings.ttsEngine == TtsEngine.DEVICE && !VoiceModelRepository(context).isInstalled() &&
            "model_quantized.onnx" !in context.assets.list("kokoro").orEmpty()
        ) {
            throw GenerationSetupException("Download the on-device voice model in Settings before generating a show.")
        }
    }

    private fun createVoice(settings: AtnSettings): VoiceEngine = when (settings.ttsEngine) {
        TtsEngine.AZURE -> AzureVoiceEngine(settings.azureKey, settings.azureRegion)
        TtsEngine.DEVICE -> DeviceVoiceEngine(context)
    }

    private suspend fun renderShow(
        script: GeneratedScript,
        engine: VoiceEngine,
        preview: Boolean = false,
        onProgress: (GenerationProgress) -> Unit,
    ): GeneratedShow = withContext(Dispatchers.IO) {
        onProgress(
            GenerationProgress(
                active = true,
                stage = "Casting voices",
                detail = "${script.segments.size} segments · ${engine.label}",
                percent = 0.26f,
            ),
        )

        val temp = File.createTempFile("atn-render-", ".wav", context.cacheDir)
        try {
            render(script, engine, temp) { index, segment, total ->
                onProgress(
                    GenerationProgress(
                        active = true,
                        stage = "Voicing segment ${index + 1} of $total",
                        detail = "${segment.speaker}: ${segment.text.take(90)}",
                        percent = 0.26f + 0.70f * (index.toFloat() / total.toFloat()),
                    ),
                )
            }

            onProgress(
                GenerationProgress(
                    active = true,
                    stage = "Mastering the episode",
                    detail = engine.label,
                    percent = 0.98f,
                ),
            )

            ensureActive()
            val show = showStore.save(script, temp, engine.label, preview)
            onProgress(
                GenerationProgress(
                    active = false,
                    stage = "Ready",
                    detail = show.meta.title,
                    percent = 1f,
                ),
            )
            show
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            onProgress(
                GenerationProgress(
                    active = false,
                    stage = "Generation failed",
                    error = error.message ?: error::class.simpleName,
                ),
            )
            throw error
        } finally {
            temp.delete()
            engine.close()
        }
    }

    /** Script stage only, shared with the debug harness for fast prompt and length checks. */
    internal suspend fun writeScript(
        settings: AtnSettings,
        refreshLocation: Boolean = false,
        scheduled: Boolean = false,
        beforeScriptRequest: () -> Unit = {},
        onProgress: (GenerationProgress) -> Unit,
    ): GeneratedScript {
        if (!settings.hasOpenAiKey) {
            throw IOException("Add an OpenAI API key in Settings before generating a show.")
        }

        onProgress(GenerationProgress(active = true, stage = "Gathering live data", percent = 0.02f))

        val brief = coroutineScope {
            val area = async { resolveArea(settings, refreshLocation) }
            val weather = async {
                if (!settings.liveWeather) return@async null
                val client = WeatherClient()
                val nearby = area.await()?.let { local -> optionalFeed { client.fetch(local) } }
                nearby ?: optionalFeed { client.fetch(settings.homeCity) }
            }
            val scores = async {
                if (!settings.liveSports) emptyList()
                else optionalFeed { SportsClient().fetch() }.orEmpty()
            }
            val headlines = async {
                if (!settings.liveNews) emptyList()
                else optionalFeed { NewsClient().fetch(area.await()?.locality ?: settings.homeCity) }.orEmpty()
            }
            val weatherReport = weather.await()
            ShowBrief(
                generatedAt = SimpleDateFormat(
                    "EEEE, MMMM d, yyyy 'at' h:mm a",
                    Locale.US,
                ).format(Date()),
                place = area.await()?.locality ?: settings.homeCity,
                weather = weatherReport,
                scores = scores.await(),
                headlines = headlines.await(),
            )
        }

        onProgress(
            GenerationProgress(
                active = true,
                stage = "Writing the script",
                detail = "${brief.headlines.size} headlines · ${brief.scores.size} scores",
                percent = 0.10f,
            ),
        )

        val client = OpenAiScriptClient(settings.openAiKey, settings.openAiModel, scheduled = scheduled)
        // Mark the conservative boundary immediately before entering the script client.
        // After this we can't tell whether a failed request reached the provider.
        beforeScriptRequest()
        val script = client.writeScript(brief, settings.showMinutes, settings.explicitLanguage)

        val words = script.segments.sumOf { Regex("\\S+").findAll(it.text).count() }
        val estimatedMinutes = String.format(Locale.US, "%.1f", words / 143.0)
        onProgress(
            GenerationProgress(
                active = true,
                stage = "Script ready",
                detail = "${script.segments.size} segments · $words words · ~$estimatedMinutes min",
                percent = 0.25f,
            ),
        )
        return script
    }

    private suspend fun resolveArea(settings: AtnSettings, refresh: Boolean): LocalArea? {
        if (!settings.useDeviceArea || (!settings.liveWeather && !settings.liveNews) ||
            !deviceLocationAvailable(context)
        ) return null
        if (refresh) {
            currentLocalArea(context)?.let { fresh ->
                SettingsRepository(context).saveDeviceArea(fresh)
                return fresh
            }
        }
        return settings.deviceArea?.takeIf { it.isFresh(System.currentTimeMillis()) }
    }

    private suspend fun <T> optionalFeed(fetch: suspend () -> T): T? = try {
        fetch()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private suspend fun render(
        script: GeneratedScript,
        engine: VoiceEngine,
        output: File,
        onSegment: (Int, ScriptSegment, Int) -> Unit,
    ) = withContext(Dispatchers.IO) {
        WavStreamWriter(output).use { writer ->
            writer.silence(350)
            script.segments.forEachIndexed { index, segment ->
                ensureActive()
                onSegment(index, segment, script.segments.size)
                segment.text.trim().takeIf { it.isNotEmpty() }?.let { text ->
                    val samples = try {
                        engine.synthesize(text, VoiceRole.fromKey(segment.voice), segment.speed, segment.delivery)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        throw IOException(
                            "Voice failed on segment ${index + 1} (${segment.speaker}): ${error.message}",
                            error,
                        )
                    }
                    writer.append(samples)
                }
                val last = index == script.segments.lastIndex
                writer.silence(gapAfter(segment.kind, last))
            }
        }
    }

    private fun gapAfter(kind: String, last: Boolean): Int = when {
        last -> 900
        kind == "station_id" -> 450
        kind == "cold_open" -> 500
        kind == "ad" -> 550
        kind == "caller" -> 350
        kind == "standards" -> 450
        kind == "close" -> 900
        else -> 300
    }

    private companion object {
        val generationLock = Mutex()
    }
}
