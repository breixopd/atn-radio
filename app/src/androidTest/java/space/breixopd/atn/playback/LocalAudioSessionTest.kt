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

    private data class Snapshot(
        val id: String?,
        val state: Int,
        val playing: Boolean,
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
                    val identity = await(controller, "fixture media ID") { it.id == probeId }
                    val ready = await(controller, "renderer ready and playing") {
                        it.id == probeId && it.state == Player.STATE_READY && it.playing
                    }
                    assertEquals(30_000L, ready.duration)
                    val advanced = await(controller, "position advancing") {
                        it.id == probeId && it.playing && it.position >= maxOf(identity.position, ready.position) + 600
                    }
                    instrumentation.runOnMainSync { controller.pause() }
                    val paused = await(controller, "paused with progress retained") {
                        it.id == probeId && it.state == Player.STATE_READY && !it.playing && it.position >= advanced.position
                    }
                    activity.recreate()
                    val recreated = await(controller, "same fixture after activity recreation") {
                        it.id == probeId && it.state == Player.STATE_READY && !it.playing
                    }
                    assertTrue("Paused position changed: before=$paused after=$recreated",
                        abs(recreated.position - paused.position) <= 100)
                    instrumentation.runOnMainSync { controller.play() }
                    await(controller, "same track resumes past pause") {
                        it.id == probeId && it.playing && it.position >= paused.position + 600
                    }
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

    private fun await(controller: MediaController, phase: String, accepts: (Snapshot) -> Boolean): Snapshot {
        val deadline = SystemClock.elapsedRealtime() + 8_000
        val samples = ArrayDeque<Snapshot>()
        do {
            lateinit var result: Snapshot
            instrumentation.runOnMainSync {
                result = Snapshot(controller.currentMediaItem?.mediaId, controller.playbackState,
                    controller.isPlaying, controller.currentPosition, controller.duration,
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
