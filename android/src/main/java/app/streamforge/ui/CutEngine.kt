package app.streamforge.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.Crop
import androidx.media3.effect.GaussianBlur
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------
// Layers → bitmaps (export). The preview draws the same layers with Compose, using the same maths.
// ---------------------------------------------------------------------------------------------

/** Draws one layer on a transparent canvas the size of the output frame. */
internal fun renderLayerBitmap(context: Context, layer: CutLayer, w: Int, h: Int): Bitmap {
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val cx = layer.x * w
    val cy = layer.y * h
    canvas.save()
    canvas.rotate(layer.rotation, cx, cy)
    when (layer.kind) {
        LayerKind.IMAGE -> {
            val src = runCatching { loadEditImage(context, Uri.parse(layer.uri), 1600) }.getOrNull()
            if (src != null) {
                val dw = layer.size * w
                val dh = dw * src.height / src.width
                canvas.drawBitmap(src, null, android.graphics.RectF(cx - dw / 2, cy - dh / 2, cx + dw / 2, cy + dh / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            }
        }
        else -> {
            val value = layer.text.ifBlank { " " }
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = layer.size * h
                color = layer.color
                typeface = Typeface.create("sans-serif", if (layer.bold && layer.kind == LayerKind.TEXT) Typeface.BOLD else Typeface.NORMAL)
            }
            val maxWidth = (w * .9f).toInt()
            val natural = kotlin.math.ceil(value.lines().maxOf { paint.measureText(it) }.toDouble()).toInt().coerceIn(12, maxWidth)
            val layout = StaticLayout.Builder.obtain(value, 0, value.length, paint, natural)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(8).build()
            canvas.translate(cx - layout.width / 2f, cy - layout.height / 2f)
            if (layer.box && layer.kind == LayerKind.TEXT) {
                val pad = layer.size * h * .3f
                canvas.drawRoundRect(-pad, -pad / 2, layout.width + pad, layout.height + pad / 2, pad, pad,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3000000.toInt() })
            }
            if (layer.outline && layer.kind == LayerKind.TEXT) {
                val fill = paint.color
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = layer.size * h * .14f
                paint.color = Color.BLACK
                layout.draw(canvas)
                paint.style = Paint.Style.FILL
                paint.color = fill
            }
            layout.draw(canvas)
        }
    }
    canvas.restore()
    return out
}

@OptIn(UnstableApi::class)
private class CutLayerOverlay(private val context: Context, private val layer: CutLayer, private val w: Int, private val h: Int) : BitmapOverlay() {
    private var bitmap: Bitmap? = null
    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val existing = bitmap
        if (existing != null) return existing
        return renderLayerBitmap(context, layer, w, h).also { bitmap = it }
    }
    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val ms = presentationTimeUs / 1000
        val visible = ms >= layer.start && ms < layer.end
        return OverlaySettings.Builder().setAlphaScale(if (visible) layer.opacity.coerceIn(0f, 1f) else 0f).build()
    }
}

// ---------------------------------------------------------------------------------------------
// Composition (preview + export)
// ---------------------------------------------------------------------------------------------

@OptIn(UnstableApi::class)
private fun gainProcessor(gain: Float) = ChannelMixingAudioProcessor().apply {
    for (n in 1..8) putChannelMixingMatrix(ChannelMixingMatrix(n, n, FloatArray(n * n) { if (it / n == it % n) gain else 0f }))
}

@OptIn(UnstableApi::class)
private fun clipEffects(clip: CutClip, w: Int, h: Int, offsetMs: Long, fps: Int, export: Boolean): Effects {
    val audio = mutableListOf<AudioProcessor>()
    val video = mutableListOf<Effect>()
    if (!clip.image) {
        if (clip.volume != 1f) audio.add(gainProcessor(clip.volume.coerceIn(0f, 4f)))
        if (clip.speed != 1f) {
            val speed = clip.speed
            val linked = Effects.createExperimentalSpeedChangingEffect(object : SpeedProvider {
                override fun getSpeed(timeUs: Long) = speed
                override fun getNextSpeedChangeTimeUs(timeUs: Long) = C.TIME_UNSET
            })
            audio.add(linked.first)
            video.add(linked.second)
        }
    }
    if (clip.rotation != 0 || clip.mirror) video.add(ScaleAndRotateTransformation.Builder()
        .setRotationDegrees(clip.rotation.toFloat()).setScale(if (clip.mirror) -1f else 1f, 1f).build())
    if (clip.cropped) video.add(Crop(-1f + 2f * clip.cropL, 1f - 2f * clip.cropR, -1f + 2f * clip.cropB, 1f - 2f * clip.cropT))
    video.add(Presentation.createForWidthAndHeight(w, h,
        if (clip.fill) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT))
    when (clip.fx) {
        "Soft blur" -> video.add(GaussianBlur(2.5f))
        "Blur" -> video.add(GaussianBlur(6f))
        "Heavy blur" -> video.add(GaussianBlur(12f))
    }
    when (clip.filter) {
        "Mono" -> video.add(RgbFilter.createGrayscaleFilter())
        "Invert" -> video.add(RgbFilter.createInvertedFilter())
        "Warm" -> video.add(RgbAdjustment.Builder().setRedScale(1.18f).setBlueScale(.78f).build())
        "Cool" -> video.add(RgbAdjustment.Builder().setBlueScale(1.25f).setRedScale(.8f).build())
        "Vivid" -> video.add(HslAdjustment.Builder().adjustSaturation(35f).build())
        "Film" -> {
            video.add(Contrast(.14f))
            video.add(HslAdjustment.Builder().adjustSaturation(-20f).build())
        }
    }
    if (clip.brightness != 0f) video.add(Brightness(clip.brightness.coerceIn(-1f, 1f)))
    if (clip.contrast != 0f) video.add(Contrast(clip.contrast.coerceIn(-1f, 1f)))
    if (clip.saturation != 0f) video.add(HslAdjustment.Builder().adjustSaturation(clip.saturation.coerceIn(-100f, 100f)).build())
    if (clip.fade) {
        val length = clip.length
        video.add(object : RgbMatrix {
            override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
                val t = (presentationTimeUs / 1000L - offsetMs).coerceIn(0L, length)
                val ramp = min(400f, length / 2f)
                val a = min(t / ramp, (length - t) / ramp).coerceIn(0f, 1f)
                return floatArrayOf(a, 0f, 0f, 0f, 0f, a, 0f, 0f, 0f, 0f, a, 0f, 0f, 0f, 0f, 1f)
            }
        })
    }
    return Effects(audio, video)
}

/**
 * Builds a fresh composition. Effects hold state, so never reuse one between a player and an export.
 * Preview leaves layers and music out: the screen draws them live so they respond to touch instantly.
 */
@OptIn(UnstableApi::class)
internal suspend fun CutProject.composition(context: Context, shortEdge: Int, fps: Int, export: Boolean): Composition {
    val (w, h) = frame(shortEdge)
    var offset = 0L
    val items = clips.map { clip ->
        val media = if (clip.image) MediaItem.Builder().setUri(clip.uri).setImageDurationMs(clip.length)
            .setMimeType(context.contentResolver.getType(Uri.parse(clip.uri))).build()
        else {
            val cut = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(clip.trimStart)
            if (clip.trimEnd < clip.sourceMs) cut.setEndPositionMs(clip.trimEnd)
            MediaItem.Builder().setUri(clip.uri).setClippingConfiguration(cut.build()).build()
        }
        val effects = clipEffects(clip, w, h, offset, fps, export)
        offset += clip.length
        EditedMediaItem.Builder(media)
            .setDurationUs((if (clip.image) clip.length else clip.sourceMs) * 1000L)
            .setFrameRate(fps).setEffects(effects).build()
    }
    val sequences = mutableListOf(EditedMediaItemSequence.Builder(items).build())
    val compositionVideo = mutableListOf<Effect>()
    if (export) {
        val bed = mixCutAudio(context, this)
        if (bed != null) {
            val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(bed)))
                .setDurationUs(duration * 1000L).setRemoveVideo(true).build()
            sequences.add(EditedMediaItemSequence.Builder(item).build())
        }
        if (layers.isNotEmpty()) compositionVideo.add(OverlayEffect(layers.map { CutLayerOverlay(context, it, w, h) }))
    }
    return Composition.Builder(sequences)
        .setEffects(Effects(emptyList(), compositionVideo))
        .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
        .experimentalSetForceAudioTrack(true).build()
}

// ---------------------------------------------------------------------------------------------
// Music / voice bed for export
// ---------------------------------------------------------------------------------------------

private val cutMixMutex = Mutex()

private class CutLane(val item: CutAudio, val file: RandomAccessFile, val total: Long) {
    private val buf = ByteBuffer.allocate(65536).order(ByteOrder.LITTLE_ENDIAN)
    private var base = -65536L
    private var limit = 0
    private val first = item.trimStart * 48
    private val stop = min(file.length() / 4, item.trimEnd * 48)
    private val begin = item.start * 48
    private val fade = min(48000L, (stop - first) / 2)
    fun sample(frame: Long, channel: Int): Float {
        if (frame < begin) return 0f
        val src = first + (frame - begin)
        if (src >= stop) return 0f
        val b = src * 4 + channel * 2
        if (b < base || b + 2 > base + limit) {
            base = b
            file.seek(b)
            limit = file.read(buf.array())
        }
        if (limit < 2) return 0f
        var g = item.volume
        if (item.fadeIn && fade > 0) g *= ((src - first) / fade.toFloat()).coerceIn(0f, 1f)
        if (item.fadeOut && fade > 0) g *= ((stop - src) / fade.toFloat()).coerceIn(0f, 1f)
        return buf.getShort((b - base).toInt()) * g
    }
}

/** Mixes every music/voice item into one stereo WAV the length of the project. Null when there is none. */
internal suspend fun mixCutAudio(context: Context, p: CutProject): File? = cutMixMutex.withLock {
    if (p.audios.isEmpty() || p.duration < 100) return@withLock null
    val f = editCache(context, "wav", "cut;" + p.audios.joinToString { "${it.uri}|${it.start}|${it.trimStart}|${it.trimEnd}|${it.volume}|${it.fadeIn}|${it.fadeOut}" } + ";${p.duration}")
    if (f.length() > 44) return@withLock f
    val tmp = File(f.path + ".part")
    val lanes = mutableListOf<CutLane>()
    try {
        for (a in p.audios) lanes.add(CutLane(a, RandomAccessFile(editorPcm(context, a.uri), "r"), p.duration))
        val bytes = p.duration * 192L
        require(bytes in 4..Int.MAX_VALUE.toLong() && f.parentFile!!.usableSpace > bytes + 16_000_000L) { "Free more space for audio" }
        tmp.outputStream().buffered().use { output ->
            val head = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            head.put("RIFF".toByteArray()).putInt(bytes.toInt() + 36).put("WAVEfmt ".toByteArray()).putInt(16)
                .putShort(1).putShort(2).putInt(48000).putInt(192000).putShort(4).putShort(16)
                .put("data".toByteArray()).putInt(bytes.toInt())
            output.write(head.array())
            val buf = ByteBuffer.allocate(32768).order(ByteOrder.LITTLE_ENDIAN)
            for (frame in 0L until p.duration * 48) {
                if (buf.remaining() == 0) {
                    currentCoroutineContext().ensureActive()
                    output.write(buf.array()); buf.clear()
                }
                for (c in 0..1) {
                    var sum = 0f
                    for (lane in lanes) sum += lane.sample(frame, c)
                    buf.putShort(sum.roundToInt().coerceIn(-32768, 32767).toShort())
                }
            }
            output.write(buf.array(), 0, buf.position())
        }
        check(tmp.renameTo(f))
        f
    } finally { lanes.forEach { it.file.close() }; tmp.delete() }
}

// ---------------------------------------------------------------------------------------------
// Export
// ---------------------------------------------------------------------------------------------

internal data class CutExportSettings(val shortEdge: Int = 1080, val fps: Int = 30, val hevc: Boolean = false)

@OptIn(UnstableApi::class)
internal class CutExporter(private val context: Context, private val scope: CoroutineScope) {
    var running by mutableStateOf(false)
        private set
    var progress by mutableIntStateOf(0)
        private set
    var info by mutableStateOf("")
        private set
    var message by mutableStateOf("")
    var completed by mutableStateOf<Uri?>(null)
    private var worker: Transformer? = null
    private var temp: File? = null
    private var preparing: Job? = null
    private var poller: Job? = null

    private fun finish() {
        poller?.cancel()
        temp?.delete(); temp = null
        worker = null
        running = false
    }

    fun cancel() {
        if (!running) return
        preparing?.cancel()
        runCatching { worker?.cancel() }
        finish()
        message = "Export cancelled. Your project is safe."
    }

    fun start(project: CutProject, settings: CutExportSettings) {
        if (running || project.clips.isEmpty()) return
        completed = null; message = ""; running = true; progress = 0
        info = "Preparing…"
        val file = File(context.cacheDir, "castdoo_cut_${System.nanoTime()}.mp4")
        temp = file
        preparing = scope.launch {
            try {
                val (w, h) = project.frame(settings.shortEdge)
                val usable = context.cacheDir.usableSpace
                val need = project.duration * (settings.shortEdge * 12L) + 64_000_000L
                require(usable > need) { "Free at least ${need / 1_000_000} MB of space." }
                val composition = withContext(Dispatchers.IO) { project.composition(context, settings.shortEdge, settings.fps, export = true) }
                val bitrate = (w.toLong() * h * settings.fps / 7).toInt().coerceIn(2_000_000, 40_000_000)
                val encoder = DefaultEncoderFactory.Builder(context).setEnableFallback(true)
                    .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build()).build()
                val mime = if (settings.hevc) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264
                val t = Transformer.Builder(context).setEncoderFactory(encoder)
                    .setVideoMimeType(mime).setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (temp != file) return
                            poller?.cancel()
                            info = "Saving…"
                            scope.launch {
                                try {
                                    completed = withContext(Dispatchers.IO + NonCancellable) { publish(file) }
                                    message = "Saved in Movies/CastDoo"
                                } catch (e: Exception) {
                                    message = "Save failed. ${e.message.orEmpty()}"
                                } finally { finish() }
                            }
                        }
                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            if (temp != file) return
                            message = "Export failed. Try 720p or remove the last effect. ${exportException.errorCodeName}"
                            finish()
                        }
                    }).build()
                worker = t
                t.start(composition, file.absolutePath)
                info = "Rendering…"
                poller = scope.launch {
                    val holder = ProgressHolder()
                    while (running) {
                        if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress = holder.progress
                        delay(350)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                runCatching { worker?.cancel() }
                finish()
                message = "Could not export. ${e.message ?: "Check source files"}"
            }
        }
    }

    private fun publish(file: File): Uri {
        check(file.length() > 0L)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "CastDoo_Cut_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CastDoo")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val target = checkNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values))
        return try {
            checkNotNull(resolver.openOutputStream(target, "w")).use { out -> file.inputStream().use { it.copyTo(out) } }
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                check(resolver.update(target, values, null, null) == 1)
            }
            target
        } catch (e: Exception) {
            resolver.delete(target, null, null)
            throw e
        }
    }
}
