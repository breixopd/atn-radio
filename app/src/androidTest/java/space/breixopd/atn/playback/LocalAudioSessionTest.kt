package space.breixopd.atn.playback

import android.content.ComponentName
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import space.breixopd.atn.MainActivity
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.sin

class LocalAudioSessionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val probeId = "test-local-audio-session"
    private val progressMs = 600L
    private val minimumPausedPositionMs = 250L
    private val recreationToleranceMs = 100L
    private val stablePauseSampleCount = 4

    private data class Snapshot(
        val id: String?,
        val state: Int,
        val playing: Boolean,
        val playWhenReady: Boolean,
        val position: Long,
        val duration: Long,
        val error: String?,
    )

    @Test fun localWavPlaysAndRetainsPositionAcrossActivityRecreation() {
        val audio = File.createTempFile("atn-session-test-", ".wav", context.cacheDir)
        try {
            writeTone(audio)
            ActivityScenario.launch(MainActivity::class.java).use { activity ->
                val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
                val future = MediaController.Builder(context, token)
                    .setApplicationLooper(Looper.getMainLooper())
                    .buildAsync()
                try {
                    val controller = future.get(12, TimeUnit.SECONDS)
                    instrumentation.runOnMainSync {
                        controller.setMediaItem(MediaItem.Builder()
                            .setMediaId(probeId).setUri(Uri.fromFile(audio)).build())
                        controller.prepare()
                        controller.play()
                    }
                    await(controller, "fixture media ID") { it.id == probeId }
                    val ready = awaitPlaying(controller, "renderer ready and playing")
                    assertEquals(30_000L, ready.duration)
                    awaitAdvancing(controller, "initial playback position advancing", ready)

                    instrumentation.runOnMainSync { controller.pause() }
                    val paused = awaitStablePause(controller, "stable non-zero paused position")
                    activity.recreate()
                    val recreated = awaitStablePause(controller, "same fixture stable after activity recreation")
                    assertTrue("Paused position changed: before=$paused after=$recreated",
                        abs(recreated.position - paused.position) <= recreationToleranceMs)

                    instrumentation.runOnMainSync { controller.play() }
                    val resumed = awaitPlaying(controller, "same fixture resumed")
                    awaitAdvancing(controller, "resumed playback position advancing", resumed)
                } finally {
                    instrumentation.runOnMainSync {
                        if (future.isDone && !future.isCancelled) {
                            runCatching { future.get() }.getOrNull()?.let { controller ->
                                if (controller.currentMediaItem?.mediaId == probeId) {
                                    controller.pause()
                                    controller.clearMediaItems()
                                }
                            }
                        }
                        MediaController.releaseFuture(future)
                    }
                }
            }
        } finally {
            audio.delete()
        }
    }

    private fun Snapshot.isReadyFixture(): Boolean = id == probeId && state == Player.STATE_READY

    private fun awaitPlaying(controller: MediaController, phase: String): Snapshot =
        await(controller, phase) { it.isReadyFixture() && it.playing }

    private fun awaitAdvancing(controller: MediaController, phase: String, from: Snapshot): Snapshot =
        await(controller, phase) { it.isReadyFixture() && it.playing && it.position >= from.position + progressMs }

    private fun awaitStablePause(controller: MediaController, phase: String): Snapshot {
        // Media3 1.5.0 MediaUtils.getUpdatedCurrentPositionMs extrapolates while playing
        // and returns a session-reported position once paused. Compare only settled
        // paused samples for retention, not the last running estimate.
        var position: Long? = null
        var consecutiveSamples = 0
        return await(controller, phase) { sample ->
            if (!sample.isReadyFixture() || sample.playWhenReady || sample.playing ||
                sample.position < minimumPausedPositionMs
            ) {
                position = null
                consecutiveSamples = 0
                false
            } else {
                consecutiveSamples = if (position == sample.position) consecutiveSamples + 1 else 1
                position = sample.position
                consecutiveSamples >= stablePauseSampleCount
            }
        }
    }

    private fun await(controller: MediaController, phase: String, accepts: (Snapshot) -> Boolean): Snapshot {
        val deadline = SystemClock.elapsedRealtime() + 8_000
        val samples = ArrayDeque<Snapshot>()
        do {
            lateinit var result: Snapshot
            instrumentation.runOnMainSync {
                result = Snapshot(controller.currentMediaItem?.mediaId, controller.playbackState,
                    controller.isPlaying, controller.playWhenReady, controller.currentPosition, controller.duration,
                    controller.playerError?.errorCodeName)
            }
            if (samples.size == 8) samples.removeFirst()
            samples.addLast(result)
            check(result.error == null) { "$phase: ${samples.joinToString()}" }
            if (accepts(result)) return result
            SystemClock.sleep(120)
        } while (SystemClock.elapsedRealtime() < deadline)
        error("Timed out waiting for $phase: ${samples.joinToString()}")
    }

    private fun writeTone(file: File) {
        val rate = 8_000
        val pcm = ByteBuffer.allocate(rate * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(rate) { frame -> pcm.putShort((600 * sin(2 * Math.PI * 440 * frame / rate)).toInt().toShort()) }
        val byteCount = pcm.capacity() * 30
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + byteCount).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(byteCount)
        file.outputStream().buffered().use { out ->
            out.write(header.array())
            repeat(30) { out.write(pcm.array()) }
        }
    }
}
