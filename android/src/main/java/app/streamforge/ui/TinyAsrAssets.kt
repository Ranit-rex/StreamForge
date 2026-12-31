package app.streamforge.ui

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * User-initiated TinyASR asset download. Model weights are never shipped in the APK.
 * Only files from the official public model repository can be fetched.
 */
internal object TinyAsrAssets {
    private const val ROOT = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/"
    val languagePacks = linkedMapOf(
        "Hindi / Marathi / Urdu" to "hi-mr-ur.tzf.gz",
        "Bengali" to "bn.tzf.gz",
        "English / Russian / Ukrainian" to "en-ru-uk.tzf.gz",
        "Spanish / Italian / Portuguese" to "en-es-it-pt.tzf.gz",
        "Tamil / Telugu / Kannada / Malayalam" to "ta-te-kn-ml.tzf.gz"
    )
    private const val MAX_DECOMPRESSED_BYTES = 150_000_000L

    fun folder(context: Context): File = File(context.filesDir, "tinyasr").apply { mkdirs() }
    fun installed(context: Context, filename: String): Boolean =
        File(folder(context), filename.removeSuffix(".gz")).isFile

    fun delete(context: Context, filename: String): Boolean =
        File(folder(context), filename.removeSuffix(".gz")).delete()

    suspend fun download(
        context: Context,
        filename: String,
        progress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(filename in languagePacks.values || filename == "silero_vad.onnx.gz") {
                "Unknown TinyASR asset"
            }
            val destination = File(folder(context), filename.removeSuffix(".gz"))
            val staging = File(folder(context), destination.name + ".part")
            try {
                val connection = URL(ROOT + filename).openConnection() as HttpURLConnection
                connection.connectTimeout = 15_000
                connection.readTimeout = 60_000
                connection.instanceFollowRedirects = true
                try {
                    require(connection.responseCode == 200) { "Download HTTP ${connection.responseCode}" }
                    val total = connection.contentLengthLong
                    var received = 0L
                    connection.inputStream.buffered().use { network ->
                        GZIPInputStream(network).use { compressed ->
                            staging.outputStream().buffered().use { output ->
                                val buffer = ByteArray(65536)
                                while (true) {
                                    val count = compressed.read(buffer)
                                    if (count < 0) break
                                    received += count
                                    require(received <= MAX_DECOMPRESSED_BYTES) { "Model exceeds size limit" }
                                    output.write(buffer, 0, count)
                                    if (total > 0) progress(((received * 100) / (total * 4)).toInt().coerceIn(0, 99))
                                }
                            }
                        }
                    }
                    require(staging.length() >= 1_000_000L) { "Incomplete model" }
                    if (destination.extension == "tzf") {
                        staging.inputStream().use { input ->
                            val header = ByteArray(3)
                            require(input.read(header) == 3 && header.contentEquals("TZF".toByteArray())) {
                                "Invalid TZF file"
                            }
                        }
                    }
                    java.nio.file.Files.move(staging.toPath(), destination.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                    progress(100)
                    destination
                } finally {
                    connection.disconnect()
                }
            } finally {
                staging.delete()
            }
        }
    }
}
