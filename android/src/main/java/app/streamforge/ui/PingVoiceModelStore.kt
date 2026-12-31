package app.streamforge.ui

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Optional on-device speech model storage. No model weights ship in the APK.
 *
 * Users explicitly download a language pack and select it using Android's
 * document picker. The caller must obtain the expected SHA-256 from a trusted,
 * versioned model manifest before import. Never trust a filename or URL alone.
 */
internal object PingVoiceModelStore {
    private const val MAX_PACK_BYTES = 128L * 1024L * 1024L
    private val validIds = Regex("[a-z0-9][a-z0-9_-]{0,47}")

    fun installedModel(context: Context, packId: String): File? {
        if (!validIds.matches(packId)) return null
        val file = File(context.filesDir, "ping-voice-models/$packId/model.bin")
        return file.takeIf { it.isFile && it.length() in 1..MAX_PACK_BYTES }
    }

    suspend fun importDownloadedPack(
        context: Context,
        uri: Uri,
        packId: String,
        expectedSha256: String
    ): File = withContext(Dispatchers.IO) {
        require(validIds.matches(packId)) { "Invalid language pack ID" }
        require(expectedSha256.matches(Regex("[a-fA-F0-9]{64}"))) {
            "A trusted SHA-256 checksum is required"
        }
        val directory = File(context.filesDir, "ping-voice-models/$packId")
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create model storage" }
        val pending = File(directory, "model.pending")
        val destination = File(directory, "model.bin")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = context.contentResolver.openInputStream(uri)
                ?: error("Cannot read selected model")
            input.use { source ->
                FileOutputStream(pending).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_PACK_BYTES) { "Model exceeds storage limit" }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                    require(total > 0L) { "Empty model" }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            require(actual.equals(expectedSha256, ignoreCase = true)) {
                "Model checksum mismatch"
            }
            check(pending.renameTo(destination)) { "Unable to install model" }
            destination
        } finally {
            if (pending.exists()) pending.delete()
        }
    }

    fun removePack(context: Context, packId: String): Boolean {
        if (!validIds.matches(packId)) return false
        val directory = File(context.filesDir, "ping-voice-models/$packId")
        return !directory.exists() || directory.deleteRecursively()
    }
}
