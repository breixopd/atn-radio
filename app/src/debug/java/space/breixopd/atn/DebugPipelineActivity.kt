package space.breixopd.atn

import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import space.breixopd.atn.data.AtnSettings
import space.breixopd.atn.data.GeneratedScript
import space.breixopd.atn.data.ScriptSegment
import space.breixopd.atn.data.SettingsRepository
import space.breixopd.atn.data.TtsEngine
import space.breixopd.atn.data.VoiceModelRepository
import space.breixopd.atn.show.GenerationProgress
import space.breixopd.atn.show.ShowGenerator
import space.breixopd.atn.tts.DeviceVoiceEngine
import space.breixopd.atn.tts.VoiceRole
import java.util.Locale

/**
 * Debug-only harness for emulator and device verification. It is not part of the release APK.
 *
 * adb shell am start -n space.breixopd.atn/.DebugPipelineActivity \
 *   --ei minutes 4 --es engine device
 */
class DebugPipelineActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val output = TextView(this).apply {
            textSize = 13f
            setPadding(32, 48, 32, 48)
            gravity = Gravity.START
            setTextIsSelectable(true)
        }
        setContentView(ScrollView(this).apply { addView(output) })

        val intentKey = intent.getStringExtra("key").orEmpty()
        val minutes = intent.getIntExtra("minutes", 4).coerceIn(1, 30)
        val engineName = intent.getStringExtra("engine") ?: "device"
        val city = intent.getStringExtra("city") ?: "Washington, DC"
        val explicit = intent.getBooleanExtra("explicit", true)
        val azureKey = intent.getStringExtra("azureKey").orEmpty()
        val azureRegion = intent.getStringExtra("azureRegion").orEmpty()
        val ttsBench = intent.getBooleanExtra("ttsBench", false)
        val modelDownload = intent.getBooleanExtra("modelDownload", false)
        val scriptOnly = intent.getBooleanExtra("scriptOnly", false)
        val rounds = intent.getIntExtra("rounds", 3).coerceIn(1, 20)
        val engine = if (engineName.equals("azure", ignoreCase = true)) {
            TtsEngine.AZURE
        } else {
            TtsEngine.DEVICE
        }

        if (intent.getBooleanExtra("voicePreview", false)) {
            lifecycleScope.launch {
                try {
                    val settings = SettingsRepository(this@DebugPipelineActivity).snapshot()
                    val show = ShowGenerator(this@DebugPipelineActivity)
                        .renderPreview(settings.copy(ttsEngine = engine), voicePreview)
                    val result = "PREVIEW DONE ${show.audioFile.absolutePath}"
                    output.text = result
                    Log.i(TAG, result)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    val result = "PREVIEW FAILED ${error.message}"
                    output.text = result
                    Log.e(TAG, result)
                }
            }
            return
        }

        if (ttsBench) {
            lifecycleScope.launch {
                runTtsBench(rounds, output)
            }
            return
        }

        if (modelDownload) {
            lifecycleScope.launch {
                runModelDownload(output)
            }
            return
        }

        lifecycleScope.launch {
            val repository = SettingsRepository(this@DebugPipelineActivity)
            val saved = repository.snapshot()
            val openAiKey = intentKey.ifBlank { saved.openAiKey }
            if (openAiKey.isBlank()) {
                output.text = "No OpenAI key supplied and none saved."
                Log.e(TAG, "No OpenAI key supplied and none saved.")
                return@launch
            }

            if (intentKey.isNotBlank()) {
                repository.saveOpenAi(intentKey, saved.openAiModel)
            }
            if (azureKey.isNotBlank()) {
                repository.saveAzure(azureKey, azureRegion)
            }

            val settings = AtnSettings(
                openAiKey = openAiKey,
                openAiModel = saved.openAiModel,
                azureKey = azureKey.ifBlank { saved.azureKey },
                azureRegion = azureRegion.ifBlank { saved.azureRegion },
                ttsEngine = engine,
                homeCity = city,
                explicitLanguage = explicit,
                showMinutes = minutes,
                liveNews = true,
                liveWeather = true,
                liveSports = true,
            )

            Log.i(
                TAG,
                "START engine=$engine minutes=$minutes city=$city explicit=$explicit " +
                    "model=${settings.openAiModel}",
            )
            val generator = ShowGenerator(this@DebugPipelineActivity)
            if (scriptOnly) {
                val started = System.currentTimeMillis()
                try {
                    val script = generator.writeScript(settings) { progress ->
                        logProgress(progress)
                        lifecycleScope.launch(Dispatchers.Main) {
                            output.text = format(progress)
                        }
                    }
                    val words = script.segments.sumOf { Regex("\\S+").findAll(it.text).count() }
                    val summary = String.format(
                        Locale.US,
                        "SCRIPT DONE in %.1fs\n%s\n%d segments · %d words · ~%.1f min at 143 wpm",
                        (System.currentTimeMillis() - started) / 1000.0,
                        script.title,
                        script.segments.size,
                        words,
                        words / 143.0,
                    )
                    Log.i(TAG, summary.replace('\n', ' '))
                    withContext(Dispatchers.Main) { output.text = summary }
                } catch (error: Exception) {
                    Log.e(TAG, "SCRIPT FAILED after ${System.currentTimeMillis() - started}ms", error)
                    withContext(Dispatchers.Main) {
                        output.text = "SCRIPT FAILED\n${error::class.java.simpleName}: ${error.message}"
                    }
                }
                return@launch
            }

            val started = System.currentTimeMillis()
            try {
                val show = generator.generate(settings) { progress ->
                    logProgress(progress)
                    lifecycleScope.launch(Dispatchers.Main) {
                        output.text = format(progress)
                    }
                }
                val elapsedMs = System.currentTimeMillis() - started
                val seconds = show.meta.durationMs / 1000.0
                val ratio = if (seconds > 0) elapsedMs / 1000.0 / seconds else 0.0
                val summary = String.format(
                    Locale.US,
                    "DONE in %.1fs\n%s\n%d segments · %.1fs audio · %.1fx realtime\n%s\n%s",
                    elapsedMs / 1000.0,
                    show.meta.title,
                    show.meta.segmentCount,
                    seconds,
                    ratio,
                    show.meta.engine,
                    show.audioFile.absolutePath,
                )
                Log.i(TAG, summary.replace('\n', ' '))
                Log.i(TAG, "SCRIPT " + show.script.segments.take(3).joinToString(" | ") {
                    "${it.speaker}: ${it.text.take(80)}"
                })
                withContext(Dispatchers.Main) {
                    output.text = summary
                }
            } catch (error: Exception) {
                Log.e(TAG, "FAILED after ${System.currentTimeMillis() - started}ms", error)
                withContext(Dispatchers.Main) {
                    output.text = "FAILED\n${error::class.java.simpleName}: ${error.message}"
                }
            }
        }
    }

    private val voicePreview = GeneratedScript(
        title = "ATN Studio Voice Check",
        segments = listOf(
            ScriptSegment("station_id", "Announcer", "This is ATN, the American Truth Network. All the truth that's fit to shout.", "announcer"),
            ScriptSegment("monologue", "Buck Cannon", "My town bought a smart parking meter. It charged me nine bucks, asked for a tip, then sent a fucking survey.", "buck"),
            ScriptSegment("caller", "Marcy", "Buck, I paid with quarters. The meter said it needed two-factor authentication.", "caller_female"),
            ScriptSegment("ad", "Announcer", "Try Budget O'Clock. It tells you what time you ran out of money.", "ad_voice"),
            ScriptSegment("standards", "Standards Department", "For the record: the meter did not ask for a tip. That was the machine that prints your damn receipt.", "standards"),
        ),
    )

    private suspend fun runTtsBench(rounds: Int, output: TextView) = withContext(Dispatchers.Default) {
        val engine = DeviceVoiceEngine(this@DebugPipelineActivity)
        val text = "Buck Cannon here, and I have had it with the airport, the parade, and the " +
            "zoning board. The weather is doing whatever it wants, the turkey is dry, and " +
            "nobody in this country can merge. We will get to the news, the scores, and one " +
            "caller who thinks his homeowners association is a federal agency. Stay with us."
        val started = System.currentTimeMillis()
        var samples = 0L
        repeat(rounds) { round ->
            val roundStarted = System.currentTimeMillis()
            val audio = engine.synthesize(text, VoiceRole.BUCK, 1.0f)
            samples += audio.size
            Log.i(
                TAG,
                "BENCH round ${round + 1}/$rounds ${audio.size} samples in " +
                    "${System.currentTimeMillis() - roundStarted} ms",
            )
        }
        val elapsed = (System.currentTimeMillis() - started) / 1000.0
        val audioSeconds = samples / 24_000.0
        val summary = String.format(
            Locale.US,
            "BENCH DONE %.1fs for %.1fs audio (%.2fx realtime)\n%d rounds",
            elapsed,
            audioSeconds,
            if (audioSeconds > 0) elapsed / audioSeconds else 0.0,
            rounds,
        )
        Log.i(TAG, summary.replace('\n', ' '))
        withContext(Dispatchers.Main) { output.text = summary }
    }

    private suspend fun runModelDownload(output: TextView) = withContext(Dispatchers.IO) {
        val repository = VoiceModelRepository(this@DebugPipelineActivity)
        repository.delete()
        Log.i(TAG, "MODEL download start installed=${repository.isInstalled()}")
        val started = System.currentTimeMillis()
        var lastBucket = -1
        try {
            val file = repository.download { progress ->
                val bucket = (progress * 10).toInt()
                if (bucket != lastBucket) {
                    lastBucket = bucket
                    Log.i(TAG, "MODEL ${(progress * 100).toInt()}%")
                }
            }
            val elapsed = (System.currentTimeMillis() - started) / 1000.0
            val summary = String.format(
                Locale.US,
                "MODEL DONE %.1fs %d bytes installed=%s\n%s",
                elapsed,
                file.length(),
                repository.isInstalled(),
                file.absolutePath,
            )
            Log.i(TAG, summary.replace('\n', ' '))
            withContext(Dispatchers.Main) { output.text = summary }
        } catch (error: Exception) {
            Log.e(TAG, "MODEL FAILED after ${System.currentTimeMillis() - started}ms", error)
            withContext(Dispatchers.Main) {
                output.text = "MODEL FAILED\n${error::class.java.simpleName}: ${error.message}"
            }
        }
    }

    private fun logProgress(progress: GenerationProgress) {
        Log.i(
            TAG,
            "PROGRESS ${(progress.percent * 100).toInt()}% ${progress.stage} ${progress.detail}",
        )
    }

    private fun format(progress: GenerationProgress): String = buildString {
        appendLine("ATN pipeline test")
        appendLine()
        appendLine("${(progress.percent * 100).toInt()}%  ${progress.stage}")
        appendLine(progress.detail)
        if (progress.error != null) {
            appendLine()
            appendLine("ERROR: ${progress.error}")
        }
    }

    private companion object {
        const val TAG = "ATN_TEST"
    }
}
