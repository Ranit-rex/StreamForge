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
import android.media.MediaCodecList
import android.os.PowerManager
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.VideoEncoderSettings

/** Render into cache. Publish a new file only on success. A cancelled edit never overwrites an input. */
@OptIn(UnstableApi::class)
internal class EditorOutput(private val context: Context, private val scope: CoroutineScope) {
    private val backlog = mutableStateListOf<EditProject>()
    val count get() = backlog.size
    fun queue(p: EditProject) { if(p.clips.isNotEmpty() && !running) backlog.add(p) }
    fun remove(index:Int) { if(index in backlog.indices) backlog.removeAt(index) }
    fun list() = backlog.map { it.options.title + "  ·  " + it.resolution + "p" }
    fun runQueue() { if(!running && backlog.isNotEmpty()) start(backlog.removeAt(0)) }
    private var preparing: Job? = null
    private var pausedInput: Pair<EditProject,Uri?>? = null
    private var old: File? = null
    var paused by mutableStateOf(false)
        private set
    var pausable by mutableStateOf(false)
        private set
    var batch by mutableStateOf(false)
    var info by mutableStateOf("")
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
        old?.delete()
        old=null
        paused=false
        pausable=false
        pausedInput=null
        temp?.delete()
        temp = null
        transformer = null
        running = false
        saving = false
    }

    fun cancel() {
        if (!running || saving) return
        preparing?.cancel()
        batch=false
        runCatching { transformer?.cancel() }
        finish()
        message = "Export cancelled. Your draft is safe."
    }

    fun togglePause() {
        if (!pausable || saving) return
        if (paused) {
            val (p,d) = pausedInput ?: return
            running=false
            paused=false
            start(p,d,true)
        } else {
            poller?.cancel()
            transformer?.cancel()
            transformer=null
            old=temp
            temp=null
            paused=true
        }
    }

    private fun checkExport(p: EditProject):String {
        require(p.missing(context).isEmpty()) { "Relink missing media first." }
        val (w,h)=p.frame()
        val bytes=p.duration*(p.options.mbps*125L+28L)*2+64_000_000L
        require(context.cacheDir.usableSpace > bytes) { "Free at least ${bytes/1_000_000} MB of space." }
        if (android.os.Build.VERSION.SDK_INT>=29 && context.getSystemService(PowerManager::class.java)!!.currentThermalStatus>=PowerManager.THERMAL_STATUS_SEVERE)
            error("Phone is hot. Let it cool before exporting.")
        val mime=if(p.options.codec=="HEVC") MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264
        val supported=MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { encoder ->
            encoder.isEncoder && runCatching {
                val video=encoder.getCapabilitiesForType(mime).videoCapabilities ?: return@runCatching false
                video.areSizeAndRateSupported(maxOf(w,h),minOf(w,h),p.options.fps.toDouble()) ||
                    video.areSizeAndRateSupported(w,h,p.options.fps.toDouble())
            }.getOrDefault(false)
        }
        require(supported) { "Encoder cannot handle this preset. Try 720p at 30 fps with H264." }
        return mime
    }

    fun start(project: EditProject, destination: Uri? = null, resume:Boolean=false) {
        if (running || project.clips.isEmpty()) return
        if (destination != null && destination.toString() in project.sources()) {
            message = "Choose a new file for the export."
            return
        }
        completed = null
        message = ""
        running = true
        progress = 0
        val file = File(context.cacheDir, "castdoo_edit_${System.nanoTime()}.mp4")
        temp = file
        pausable=false
        info="Checking files and encoder…"
        preparing = scope.launch {
          try {
            val mime=withContext(Dispatchers.IO) { checkExport(project) }
            info="Preparing audio and effects…"
            val inputs=withContext(Dispatchers.IO) { project.composition(context, preview=false) }
            val encoder=DefaultEncoderFactory.Builder(context).setEnableFallback(true)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(project.options.mbps*1000000).build()).build()
            val worker = Transformer.Builder(context).setEncoderFactory(encoder)
                .setVideoMimeType(mime).setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (temp != file) return
                        saving = true
                        poller?.cancel()
                        scope.launch {
                            try {
                                val result = withContext(Dispatchers.IO + NonCancellable) { publish(file, destination) }
                                if (!batch || backlog.isEmpty()) completed=result
                                message = if (destination == null) "Saved in Movies/CastDoo" else "MP4 saved"
                            } catch (e: Exception) {
                                batch=false
                                message = "Save failed. ${e.message.orEmpty()}"
                            } finally {
                                finish()
                                if (batch && backlog.isNotEmpty() && isActive) runQueue() else batch=false
                            }
                        }
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        if (temp != file) return
                        batch=false
                        message = "Export failed. Check the source files or try 720p. ${exportException.errorCodeName}"
                        finish()
                    }
                }).build()
            transformer = worker
            if(resume) worker.resume(inputs,file.absolutePath,checkNotNull(old).absolutePath)
            else worker.start(inputs,file.absolutePath)
            info="Rendering…"
            pausedInput=project to destination
            pausable=!resume && inputs.sequences.size==1
            poller = scope.launch {
                val holder = ProgressHolder()
                while (running && !saving) {
                    if (worker.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress = holder.progress
                    delay(350)
                }
            }
          } catch (error: CancellationException) {
              throw error
          } catch (error: Exception) {
              batch=false
              runCatching { transformer?.cancel() }
              finish()
              message = "Could not export. ${error.message ?: "Check source files"}"
          }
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
