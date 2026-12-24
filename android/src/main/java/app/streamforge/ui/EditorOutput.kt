package app.streamforge.ui

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.*
import java.io.File

/** Render into cache. Publish a new file only on success. A cancelled edit never overwrites an input. */
@OptIn(UnstableApi::class)
internal class EditorOutput(private val context: Context, private val scope: CoroutineScope) {
    private var transformer: Transformer? = null
    private var temp: File? = null
    private var poller: Job? = null
    var saving by mutableStateOf(false)
        private set
    var running by mutableStateOf(false)
        private set
    var progress by mutableIntStateOf(0)
        private set
    var completed by mutableStateOf<Uri?>(null)
    var message by mutableStateOf("")

    private fun finish() {
        poller?.cancel()
        temp?.delete()
        temp = null
        transformer = null
        running = false
        saving = false
    }

    fun cancel() {
        if (!running || saving) return
        runCatching { transformer?.cancel() }
        finish()
        message = "Export cancelled. Your draft is safe."
    }

    fun start(project: EditProject, destination: Uri? = null) {
        if (running || project.clips.isEmpty()) return
        if (destination != null && (project.clips.any { it.uri == destination.toString() || it.overlay == destination.toString() }
                    || project.audio?.uri == destination.toString())) {
            message = "Choose a new file for the export."
            return
        }
        completed = null
        message = ""
        running = true
        progress = 0
        val file = File(context.cacheDir, "castdoo_edit_${System.nanoTime()}.mp4")
        temp = file
        try {
            val worker = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (temp != file) return
                        saving = true
                        poller?.cancel()
                        scope.launch {
                            try {
                                completed = withContext(Dispatchers.IO + NonCancellable) { publish(file, destination) }
                                message = if (destination == null) "Saved in Movies/CastDoo" else "MP4 saved"
                            } catch (e: Exception) {
                                message = "Save failed. ${e.message.orEmpty()}"
                            } finally { finish() }
                        }
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        if (temp != file) return
                        message = "Export failed. Check the source files or try 720p. ${exportException.errorCodeName}"
                        finish()
                    }
                }).build()
            transformer = worker
            worker.start(project.composition(context, preview = false), file.absolutePath)
            poller = scope.launch {
                val holder = ProgressHolder()
                while (running && !saving) {
                    if (worker.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress = holder.progress
                    delay(350)
                }
            }
        } catch (error: Exception) {
            runCatching { transformer?.cancel() }
            finish()
            message = "Could not export. ${error.message ?: "Check source files"}"
        }
    }

    private fun publish(file: File, destination: Uri?): Uri {
        check(file.length() > 0L)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "CastDoo_Edit_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CastDoo")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val target = destination ?: checkNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values))
        return try {
            checkNotNull(resolver.openOutputStream(target, "w")).use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            }
            if (destination == null && android.os.Build.VERSION.SDK_INT >= 29) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                check(resolver.update(target, values, null, null) == 1)
            }
            target
        } catch (e: Exception) {
            if (destination == null) resolver.delete(target, null, null)
            throw e
        }
    }
}

@Composable
internal fun rememberEditorOutput(): EditorOutput {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val output = remember { EditorOutput(context, scope) }
    DisposableEffect(output) { onDispose { output.cancel() } }
    return output
}
