package space.breixopd.atn.tts

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

const val ATN_SAMPLE_RATE = 24_000

/**
 * Primitive growable float buffer. A boxed `ArrayList<Float>` costs ~16 bytes per sample,
 * which is tens of megabytes for a single long voice segment. This grows geometrically
 * and never boxes.
 */
class FloatSamples(initialCapacity: Int = 16_384) {

    private var data = FloatArray(initialCapacity.coerceAtLeast(16))
    var size: Int = 0
        private set

    fun append(samples: FloatArray) {
        ensure(size + samples.size)
        samples.copyInto(data, size)
        size += samples.size
    }

    fun silence(sampleCount: Int) {
        if (sampleCount <= 0) return
        ensure(size + sampleCount)
        size += sampleCount
    }

    fun toFloatArray(): FloatArray = data.copyOf(size)

    private fun ensure(required: Int) {
        if (required <= data.size) return
        var capacity = data.size
        while (capacity < required) capacity = capacity shl 1
        data = data.copyOf(capacity)
    }
}

/**
 * Streams 16-bit mono PCM into a WAV file without holding the whole episode in memory.
 */
class WavStreamWriter(
    file: File,
    private val sampleRate: Int = ATN_SAMPLE_RATE,
) : Closeable {

    private val out: RandomAccessFile
    private val pcmBuffer = ByteArray(32_768)
    private val zeros = ByteArray(4096)
    private var dataBytes = 0L
    private var closed = false

    init {
        file.parentFile?.mkdirs()
        out = RandomAccessFile(file, "rw")
        out.setLength(0)
        writeHeader(0)
    }

    fun append(samples: FloatArray) {
        if (samples.isEmpty()) return
        var offset = 0
        while (offset < samples.size) {
            val count = minOf(samples.size - offset, pcmBuffer.size / 2)
            var index = 0
            for (i in 0 until count) {
                val value = (samples[offset + i].coerceIn(-1f, 1f) * 32767f).roundToInt()
                pcmBuffer[index++] = (value and 0xFF).toByte()
                pcmBuffer[index++] = ((value shr 8) and 0xFF).toByte()
            }
            out.write(pcmBuffer, 0, count * 2)
            dataBytes += count * 2L
            offset += count
        }
    }

    fun silence(milliseconds: Int) {
        if (milliseconds <= 0) return
        var remaining = (sampleRate.toLong() * milliseconds / 1000L).toInt()
        while (remaining > 0) {
            val count = minOf(remaining, zeros.size / 2)
            out.write(zeros, 0, count * 2)
            dataBytes += count * 2L
            remaining -= count
        }
    }

    fun finish() {
        if (closed) return
        closed = true
        out.seek(0)
        writeHeader(dataBytes)
        out.close()
    }

    override fun close() {
        finish()
    }

    private fun writeHeader(dataSize: Long) {
        val byteRate = sampleRate * 2
        val header = ByteArray(44)
        fun putAscii(offset: Int, text: String) {
            text.toByteArray(Charsets.US_ASCII).copyInto(header, offset)
        }
        fun putInt(offset: Int, value: Int) {
            header[offset] = (value and 0xFF).toByte()
            header[offset + 1] = ((value shr 8) and 0xFF).toByte()
            header[offset + 2] = ((value shr 16) and 0xFF).toByte()
            header[offset + 3] = ((value shr 24) and 0xFF).toByte()
        }
        fun putShort(offset: Int, value: Int) {
            header[offset] = (value and 0xFF).toByte()
            header[offset + 1] = ((value shr 8) and 0xFF).toByte()
        }

        putAscii(0, "RIFF")
        putInt(4, (36L + dataSize).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        putAscii(8, "WAVE")
        putAscii(12, "fmt ")
        putInt(16, 16)
        putShort(20, 1)
        putShort(22, 1)
        putInt(24, sampleRate)
        putInt(28, byteRate)
        putShort(32, 2)
        putShort(34, 16)
        putAscii(36, "data")
        putInt(40, dataSize.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        out.write(header)
    }
}

data class PcmAudio(
    val samples: FloatArray,
    val sampleRate: Int,
)

fun readWavSamples(bytes: ByteArray): PcmAudio {
    require(bytes.size >= 44) { "WAV is too short" }
    require(String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF") { "Not a RIFF file" }
    require(String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE") { "Not a WAVE file" }

    var sampleRate = ATN_SAMPLE_RATE
    var channels = 1
    var bits = 16
    var dataOffset = -1
    var dataSize = 0

    var offset = 12
    while (offset + 8 <= bytes.size) {
        val id = String(bytes, offset, 4, Charsets.US_ASCII)
        val size = littleEndianInt(bytes, offset + 4)
        val body = offset + 8
        when (id) {
            "fmt " -> {
                if (body + 16 <= bytes.size) {
                    channels = littleEndianShort(bytes, body + 2)
                    sampleRate = littleEndianInt(bytes, body + 4)
                    bits = littleEndianShort(bytes, body + 14)
                }
            }
            "data" -> {
                dataOffset = body
                dataSize = size.coerceAtMost(bytes.size - body)
            }
        }
        offset = body + size + (size and 1)
    }

    require(dataOffset >= 0) { "WAV has no data chunk" }
    require(bits == 16) { "Only 16-bit PCM is supported (got $bits-bit)" }

    val frameBytes = 2 * channels
    val frames = dataSize / frameBytes
    val samples = FloatArray(frames)
    for (frame in 0 until frames) {
        var mixed = 0f
        for (channel in 0 until channels) {
            val index = dataOffset + frame * frameBytes + channel * 2
            val raw = littleEndianShort(bytes, index)
            val signed = if (raw >= 0x8000) raw - 0x10000 else raw
            mixed += signed / 32768f
        }
        samples[frame] = mixed / channels
    }
    return PcmAudio(samples, sampleRate)
}

/** Takes ownership of the rendered PCM and normalizes it in place. */
internal fun normalizeSpeechInPlace(samples: FloatArray, targetPeak: Float = 0.86f): FloatArray {
    if (samples.isEmpty()) return samples
    var peak = 0f
    for (sample in samples) peak = max(peak, abs(sample))
    if (peak < 0.0005f) return samples

    val gain = (targetPeak / peak).coerceAtMost(6f)
    val fade = minOf((ATN_SAMPLE_RATE * 0.008f).toInt(), samples.size / 4)
    for (index in samples.indices) {
        var value = samples[index] * gain
        if (index < fade) value *= index.toFloat() / fade
        val tail = samples.size - 1 - index
        if (tail < fade) value *= tail.toFloat() / fade
        samples[index] = value.coerceIn(-0.98f, 0.98f)
    }
    return samples
}

private fun littleEndianInt(bytes: ByteArray, offset: Int): Int =
    (bytes[offset].toInt() and 0xFF) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
        ((bytes[offset + 3].toInt() and 0xFF) shl 24)

private fun littleEndianShort(bytes: ByteArray, offset: Int): Int =
    (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
