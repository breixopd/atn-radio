package space.breixopd.atn.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import space.breixopd.atn.net.atnHttp
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class VoiceModelState(
    val installed: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val error: String? = null,
)

/**
 * The Kokoro-82M weights are 92 MB. The debug build carries them as an asset; the release
 * APK stays under the 100 MB hosting limit and downloads them once from the public Gitea
 * package registry. The file is verified by length and SHA-256 before it is used.
 */
class VoiceModelRepository(context: Context) {

    private val appContext = context.applicationContext
    val file: File = File(appContext.filesDir, "kokoro/model_quantized.onnx")

    // 92 MB on hotel Wi-Fi is slower than any API call, so this gets its own timeouts.
    private val downloadHttp = atnHttp.newBuilder()
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.MINUTES)
        .build()

    fun isInstalled(): Boolean = file.length() == MODEL_BYTES

    fun state(): VoiceModelState = VoiceModelState(installed = isInstalled())

    suspend fun download(onProgress: (Float) -> Unit): File = downloadLock.withLock {
        withContext(Dispatchers.IO) {
            if (!isInstalled()) {
                downloadModel(onProgress)
            }
            onProgress(1f)
            file
        }
    }

    fun delete() {
        file.delete()
    }

    private suspend fun downloadModel(onProgress: (Float) -> Unit) {
        val coroutine = currentCoroutineContext()
        val directory = file.parentFile ?: throw IOException("No model directory.")
        directory.mkdirs()
        val temp = File.createTempFile("kokoro-", ".download", directory)
        val digest = MessageDigest.getInstance("SHA-256")
        val request = Request.Builder()
            .url(DOWNLOAD_URL)
            .header("Accept", "application/octet-stream")
            .build()
        try {
            downloadHttp.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Voice model download failed: HTTP ${response.code}.")
                }
                val body = response.body ?: throw IOException("Voice model download was empty.")
                val total = body.contentLength()
                if (total >= 0 && total != MODEL_BYTES) {
                    throw IOException("Voice model server returned an unexpected download size.")
                }
                body.byteStream().use { input ->
                    temp.outputStream().use { output ->
                        val buffer = ByteArray(256 * 1024)
                        var copied = 0L
                        while (true) {
                            coroutine.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            copied += read
                            if (copied > MODEL_BYTES) throw IOException("Voice model download is too large.")
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            onProgress((copied.toFloat() / MODEL_BYTES).coerceAtMost(0.99f))
                        }
                        if (copied != MODEL_BYTES) {
                            throw IOException("Voice model download was incomplete. Try again on Wi-Fi.")
                        }
                    }
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != MODEL_SHA256) {
                throw IOException("Voice model checksum did not match. Try again.")
            }
            coroutine.ensureActive()
            if (!temp.renameTo(file)) throw IOException("Could not install the verified voice model.")
        } finally {
            temp.delete()
        }
    }

    companion object {
        private val downloadLock = Mutex()
        const val MODEL_BYTES = 92_361_116L
        const val MODEL_SHA256 =
            "fbae9257e1e05ffc727e951ef9b9c98418e6d79f1c9b6b13bd59f5c9028a1478"
        const val DOWNLOAD_URL =
            "https://git.breixopd.space/api/packages/brei-bcb22a9e/generic/atn-radio-model/1.1.0/model_quantized.onnx"
    }
}
