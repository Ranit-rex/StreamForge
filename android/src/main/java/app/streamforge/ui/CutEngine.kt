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
import androidx.media3.effect.MatrixTransformation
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

/** Drawing helpers shared with the preview: font name -> Android typeface family. */
internal fun cutTypeface(layer: CutLayer): Typeface = Typeface.create(
    cutFontName(layer.font),
    if (layer.bold && layer.kind == LayerKind.TEXT) Typeface.BOLD else Typeface.NORMAL,
)

/**
 * Draws one text/sticker/photo layer as a tight, already-rotated bitmap at output pixel size.
 * Position, size and opacity are applied later through the overlay settings so they can be animated.
 */
internal fun renderLayerBitmap(context: Context, layer: CutLayer, w: Int, h: Int): Bitmap {
    // 1) draw the content upright
    val content: Bitmap = when (layer.kind) {
        LayerKind.IMAGE, LayerKind.VIDEO -> {
            val src = runCatching { loadEditImage(context, Uri.parse(layer.uri), 1600) }.getOrNull()
                ?: return Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
            val dw = max(2, (layer.size * w).roundToInt())
            val dh = max(2, (dw.toFloat() * src.height / src.width).roundToInt())
            Bitmap.createScaledBitmap(src, dw, dh, true)
        }
        else -> {
            val value = layer.text.ifBlank { " " }
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = layer.size * h
                color = layer.color
                typeface = cutTypeface(layer)
            }
            val maxWidth = (w * .9f).toInt()
            val natural = kotlin.math.ceil(value.lines().maxOf { paint.measureText(it) }.toDouble()).toInt().coerceIn(12, maxWidth)
            val layout = StaticLayout.Builder.obtain(value, 0, value.length, paint, natural)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(8).build()
            val pad = (layer.size * h * .3f).roundToInt()
            val bmp = Bitmap.createBitmap(layout.width + pad * 2, layout.height + pad, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            if (layer.box && layer.kind == LayerKind.TEXT) {
                c.drawRoundRect(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat(), pad.toFloat(), pad.toFloat(),
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3000000.toInt() })
            }
            c.translate(pad.toFloat(), pad / 2f)
            if (layer.outline && layer.kind == LayerKind.TEXT) {
                val fill = paint.color
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = layer.size * h * .14f
                paint.color = Color.BLACK
                layout.draw(c)
                paint.style = Paint.Style.FILL
                paint.color = fill
            }
            layout.draw(c)
            bmp
        }
    }
    if (kotlin.math.abs(layer.rotation) < 0.5f) return content
    // 2) rotate into a bitmap just big enough for the turned content
    val rad = Math.toRadians(layer.rotation.toDouble())
    val cw = content.width; val ch = content.height
    val rw = kotlin.math.ceil(kotlin.math.abs(cw * kotlin.math.cos(rad)) + kotlin.math.abs(ch * kotlin.math.sin(rad))).toInt()
    val rh = kotlin.math.ceil(kotlin.math.abs(cw * kotlin.math.sin(rad)) + kotlin.math.abs(ch * kotlin.math.cos(rad))).toInt()
    val out = Bitmap.createBitmap(max(2, rw), max(2, rh), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.rotate(layer.rotation, out.width / 2f, out.height / 2f)
    canvas.drawBitmap(content, (out.width - cw) / 2f, (out.height - ch) / 2f, Paint(Paint.FILTER_BITMAP_FLAG))
    return out
}

private fun layerSettings(layer: CutLayer, presentationTimeUs: Long, scale: Float): OverlaySettings {
    val ms = presentationTimeUs / 1000
    if (ms < layer.start || ms >= layer.end) return OverlaySettings.Builder().setAlphaScale(0f).build()
    val pose = layer.poseAt(ms)
    return OverlaySettings.Builder().setScale(scale * pose.scale, scale * pose.scale).setAlphaScale(pose.alpha)
        .setBackgroundFrameAnchor(2f * pose.x - 1f, 1f - 2f * pose.y).build()
}

@OptIn(UnstableApi::class)
private class CutLayerOverlay(private val context: Context, private val layer: CutLayer, private val w: Int, private val h: Int) : BitmapOverlay() {
    private var bitmap: Bitmap? = null
    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val existing = bitmap
        if (existing != null) return existing
        return renderLayerBitmap(context, layer, w, h).also { bitmap = it }
    }
    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = layerSettings(layer, presentationTimeUs, 1f)
}

/** A video placed over the main video (picture in picture). Frames are read one by one while exporting. */
@OptIn(UnstableApi::class)
private class CutVideoOverlay(private val context: Context, private val layer: CutLayer, private val w: Int, private val h: Int) : BitmapOverlay() {
    private var reader: android.media.MediaMetadataRetriever? = null
    private var picture: Bitmap? = null
    private var mark = Long.MIN_VALUE
    private val blank = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
    private fun speed() = 1f
    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val ms = presentationTimeUs / 1000
        if (ms < layer.start || ms >= layer.end) return picture ?: blank
        val source = (layer.srcStart + (ms - layer.start)).coerceIn(0L, max(0L, layer.sourceMs - 1))
        if (kotlin.math.abs(source - mark) < 20 && picture != null) return picture!!
        val data = reader ?: android.media.MediaMetadataRetriever().also { reader = it; it.setDataSource(context, Uri.parse(layer.uri)) }
        val edge = (layer.size * w * 1.5f).toInt().coerceIn(240, 1440)
        val frame = if (android.os.Build.VERSION.SDK_INT >= 27)
            data.getScaledFrameAtTime(source * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST, edge, edge)
        else data.getFrameAtTime(source * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST)
        if (frame != null) { picture = frame; mark = source }
        return picture ?: blank
    }
    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val b = picture ?: return OverlaySettings.Builder().setAlphaScale(0f).build()
        return layerSettings(layer, presentationTimeUs, (layer.size * w) / b.width)
    }
    override fun release() {
        try { reader?.release() } finally { super.release() }
    }
}

/** Frame-sized bitmap that paints the canvas background everywhere except the clip's own rectangle. */
internal fun renderBackgroundBitmap(bg: CutBackground, w: Int, h: Int, shownAspect: Float): Bitmap {
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(), bg.top, bg.bottom, android.graphics.Shader.TileMode.CLAMP)
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
    val frame = w.toFloat() / h
    val vw: Float; val vh: Float
    if (shownAspect > frame) { vw = w.toFloat(); vh = w / shownAspect } else { vh = h.toFloat(); vw = h * shownAspect }
    val clear = Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR) }
    canvas.drawRect((w - vw) / 2f, (h - vh) / 2f, (w + vw) / 2f, (h + vh) / 2f, clear)
    return out
}

/** A soft dark edge around the frame, drawn once at a small size and stretched over the whole picture. */
@OptIn(UnstableApi::class)
private class CutVignetteOverlay(private val strength: Float, private val w: Int, private val h: Int) : BitmapOverlay() {
    private val bitmap: Bitmap by lazy {
        val bw = max(8, w / 4); val bh = max(8, h / 4)
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val radius = kotlin.math.hypot(bw.toFloat(), bh.toFloat()) / 2f
        val paint = Paint().apply {
            shader = android.graphics.RadialGradient(bw / 2f, bh / 2f, radius,
                intArrayOf(0x00000000, 0x00000000, ((strength * 215f).toInt() shl 24)), floatArrayOf(0f, .4f, 1f), android.graphics.Shader.TileMode.CLAMP)
        }
        Canvas(bmp).drawRect(0f, 0f, bw.toFloat(), bh.toFloat(), paint)
        bmp
    }
    override fun getBitmap(presentationTimeUs: Long): Bitmap = bitmap
    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
        OverlaySettings.Builder().setScale(w.toFloat() / bitmap.width, h.toFloat() / bitmap.height).build()
}

/** Paints the chosen background over the letterbox bars, per clip, for the length of that clip. */
@OptIn(UnstableApi::class)
private class CutBackgroundOverlay(private val project: CutProject, private val w: Int, private val h: Int) : BitmapOverlay() {
    private val bg = cutBackground(project.bg)
    private val cache = HashMap<Int, Bitmap>()
    private val blank = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
    private fun indexAt(us: Long) = project.clipAt(us / 1000)
    private fun barsFor(i: Int): Boolean {
        val c = project.clips.getOrNull(i) ?: return false
        val a = c.shownAspect
        return a > 0f && !c.fill && !c.moved && kotlin.math.abs(a - w.toFloat() / h) > 0.01f
    }
    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val i = indexAt(presentationTimeUs)
        if (!barsFor(i)) return blank
        return cache.getOrPut(i) { renderBackgroundBitmap(bg, w, h, project.clips[i].shownAspect) }
    }
    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val i = indexAt(presentationTimeUs)
        return OverlaySettings.Builder().setAlphaScale(if (barsFor(i)) 1f else 0f).build()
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
private fun clipEffects(clip: CutClip, w: Int, h: Int, offsetMs: Long, fps: Int, export: Boolean, previous: String): Effects {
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
    if (clip.rotation != 0 || clip.mirror || clip.flipV) video.add(ScaleAndRotateTransformation.Builder()
        .setRotationDegrees(clip.rotation.toFloat()).setScale(if (clip.mirror) -1f else 1f, if (clip.flipV) -1f else 1f).build())
    if (clip.cropped) video.add(Crop(-1f + 2f * clip.cropL, 1f - 2f * clip.cropR, -1f + 2f * clip.cropB, 1f - 2f * clip.cropT))
    video.add(Presentation.createForWidthAndHeight(w, h,
        if (clip.fill) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT))
    if (clip.moved && export) {   // the preview applies the same pan/zoom live on screen, so moving a clip never rebuilds it
        val z = clip.zoom; val dx = clip.tx * 2f; val dy = clip.ty * 2f
        video.add(object : MatrixTransformation {
            override fun getMatrix(presentationTimeUs: Long) = android.graphics.Matrix().apply { setScale(z, z); postTranslate(dx, dy) }
        })
    }
    val moving = setOf("Zoom", "Slide", "Slide up", "Shrink")
    if (clip.transition in moving || previous in moving) {
        val length = clip.length
        val out = clip.transition
        val into = previous
        video.add(object : MatrixTransformation {
            override fun getMatrix(presentationTimeUs: Long): android.graphics.Matrix {
                val t = (presentationTimeUs / 1000L - offsetMs).coerceIn(0L, length)
                val leaving = (1f - (length - t) / 300f).coerceIn(0f, 1f)
                val entering = (1f - t / 300f).coerceIn(0f, 1f)
                var scale = 1f
                var sx = 0f
                var sy = 0f
                when (out) {
                    "Zoom" -> scale *= 1f + leaving * leaving * .5f
                    "Slide" -> sx -= leaving
                    "Slide up" -> sy += leaving
                    "Shrink" -> scale *= 1f - leaving * .4f
                }
                when (into) {
                    "Zoom" -> scale *= 1f - entering * entering * .2f
                    "Slide" -> sx += entering
                    "Slide up" -> sy -= entering
                    "Shrink" -> scale *= 1f - entering * .4f
                }
                return android.graphics.Matrix().apply { setScale(scale, scale); postTranslate(2f * sx, 2f * sy) }
            }
        })
    }
    if (clip.transition == "Flash" || previous == "Flash") {
        val length = clip.length
        val out = clip.transition == "Flash"
        val into = previous == "Flash"
        video.add(object : RgbMatrix {
            override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
                val t = (presentationTimeUs / 1000L - offsetMs).coerceIn(0L, length)
                var k = 0f
                if (out) k = max(k, (1f - (length - t) / 260f).coerceIn(0f, 1f))
                if (into) k = max(k, (1f - t / 260f).coerceIn(0f, 1f))
                val g = 1f + 3.5f * k
                return floatArrayOf(g, 0f, 0f, 0f, 0f, g, 0f, 0f, 0f, 0f, g, 0f, 0f, 0f, 0f, 1f)
            }
        })
    }
    if (clip.transition == "Fade" || previous == "Fade") {
        val length = clip.length
        val out = clip.transition == "Fade"
        val into = previous == "Fade"
        video.add(object : RgbMatrix {
            override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
                val t = (presentationTimeUs / 1000L - offsetMs).coerceIn(0L, length)
                var a = 1f
                if (out) a = min(a, ((length - t) / 350f).coerceIn(0f, 1f))
                if (into) a = min(a, (t / 350f).coerceIn(0f, 1f))
                return floatArrayOf(a, 0f, 0f, 0f, 0f, a, 0f, 0f, 0f, 0f, a, 0f, 0f, 0f, 0f, 1f)
            }
        })
    }
    when (clip.fx) {
        "Soft blur" -> video.add(GaussianBlur(2.5f))
        "Blur" -> video.add(GaussianBlur(6f))
        "Heavy blur" -> video.add(GaussianBlur(12f))
        "Glow" -> { video.add(Brightness(.05f)); video.add(Contrast(-.08f)); video.add(GaussianBlur(1.5f)) }
        "Zoom in", "Zoom out" -> {
            val length = clip.length
            val inward = clip.fx == "Zoom in"
            video.add(object : MatrixTransformation {
                override fun getMatrix(presentationTimeUs: Long): android.graphics.Matrix {
                    val p = ((presentationTimeUs / 1000L - offsetMs).coerceIn(0L, length)).toFloat() / length
                    val z = if (inward) 1f + .15f * p else 1.15f - .15f * p
                    return android.graphics.Matrix().apply { setScale(z, z) }
                }
            })
        }
        "Pulse" -> video.add(object : MatrixTransformation {
            override fun getMatrix(presentationTimeUs: Long): android.graphics.Matrix {
                val z = 1f + .05f * kotlin.math.sin((presentationTimeUs / 1000L) * 2f * Math.PI.toFloat() / 700f)
                return android.graphics.Matrix().apply { setScale(z, z) }
            }
        })
        "Shake" -> video.add(object : MatrixTransformation {
            override fun getMatrix(presentationTimeUs: Long): android.graphics.Matrix {
                val ms = (presentationTimeUs / 1000L).toFloat()
                return android.graphics.Matrix().apply { setScale(1.05f, 1.05f); postTranslate(.012f * kotlin.math.sin(ms / 37f), .012f * kotlin.math.cos(ms / 53f)) }
            }
        })
        "Flash" -> video.add(object : RgbMatrix {
            override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
                val phase = (presentationTimeUs / 1000L) % 1000L
                val g = 1f + 2.5f * (1f - phase / 180f).coerceIn(0f, 1f)
                return floatArrayOf(g, 0f, 0f, 0f, 0f, g, 0f, 0f, 0f, 0f, g, 0f, 0f, 0f, 0f, 1f)
            }
        })
        "Strobe" -> video.add(object : RgbMatrix {
            override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
                val g = if ((presentationTimeUs / 1000L / 120L) % 2L == 0L) 1f else .5f
                return floatArrayOf(g, 0f, 0f, 0f, 0f, g, 0f, 0f, 0f, 0f, g, 0f, 0f, 0f, 0f, 1f)
            }
        })
    }
    fun rgb(r: Float, g: Float, b: Float) = RgbAdjustment.Builder().setRedScale(r).setGreenScale(g).setBlueScale(b).build()
    fun sat(v: Float) = HslAdjustment.Builder().adjustSaturation(v).build()
    // Filter strength: every look is blended toward "no change" by clip.filterAmount (1 = full).
    val k = clip.filterAmount.coerceIn(0f, 1f)
    fun rgbk(r: Float, g: Float, b: Float) = rgb(1f + (r - 1f) * k, 1f + (g - 1f) * k, 1f + (b - 1f) * k)
    if (k > 0f) when (clip.filter) {
        "Mono" -> video.add(RgbFilter.createGrayscaleFilter())
        "Invert" -> video.add(RgbFilter.createInvertedFilter())
        "Warm" -> video.add(rgbk(1.18f, 1f, .78f))
        "Cool" -> video.add(rgbk(.8f, 1f, 1.25f))
        "Vivid" -> video.add(sat(35f * k))
        "Film" -> { video.add(Contrast(.14f * k)); video.add(sat(-20f * k)) }
        "Sepia" -> { video.add(RgbFilter.createGrayscaleFilter()); video.add(rgbk(1.18f, .97f, .72f)) }
        "Noir" -> { video.add(RgbFilter.createGrayscaleFilter()); video.add(Contrast(.35f * k)) }
        "Fade" -> { video.add(Contrast(-.2f * k)); video.add(Brightness(.08f * k)) }
        "Matte" -> { video.add(Contrast(-.15f * k)); video.add(sat(-15f * k)); video.add(Brightness(.04f * k)) }
        "Pop" -> { video.add(sat(55f * k)); video.add(Contrast(.12f * k)) }
        "Sunset" -> { video.add(rgbk(1.2f, 1f, .8f)); video.add(sat(20f * k)) }
        "Golden" -> { video.add(rgbk(1.15f, 1.08f, .8f)); video.add(Brightness(.04f * k)) }
        "Fresh" -> { video.add(sat(25f * k)); video.add(Brightness(.05f * k)); video.add(rgbk(1f, 1.05f, 1f)) }
        "Dreamy" -> { video.add(Brightness(.08f * k)); video.add(Contrast(-.1f * k)); video.add(sat(10f * k)); video.add(GaussianBlur(1.2f * k)) }
        "Cinema" -> { video.add(Contrast(.2f * k)); video.add(sat(-25f * k)); video.add(rgbk(1f, 1f, 1.05f)) }
        "Teal orange" -> { video.add(rgbk(1.12f, 1f, .92f)); video.add(Contrast(.1f * k)) }
        "Cyber" -> { video.add(rgbk(1.1f, .85f, 1.3f)); video.add(sat(30f * k)) }
        "Retro" -> { video.add(rgbk(1.1f, 1f, .85f)); video.add(Contrast(-.1f * k)); video.add(sat(-20f * k)) }
        "Bleach" -> { video.add(sat(-45f * k)); video.add(Contrast(.25f * k)) }
        "Moody" -> { video.add(Brightness(-.1f * k)); video.add(Contrast(.2f * k)); video.add(sat(-10f * k)); video.add(rgbk(1f, 1f, 1.08f)) }
    }
    if (clip.hue != 0f) video.add(HslAdjustment.Builder().adjustHue(clip.hue.coerceIn(-180f, 180f)).build())
    if (clip.temp != 0f || clip.tint != 0f) video.add(rgb(1f + .3f * clip.temp, 1f - .25f * clip.tint, 1f - .3f * clip.temp))
    if (clip.brightness != 0f) video.add(Brightness(clip.brightness.coerceIn(-1f, 1f)))
    if (clip.contrast != 0f) video.add(Contrast(clip.contrast.coerceIn(-1f, 1f)))
    if (clip.saturation != 0f) video.add(HslAdjustment.Builder().adjustSaturation(clip.saturation.coerceIn(-100f, 100f)).build())
    if (clip.vignette > 0f) video.add(OverlayEffect(listOf(CutVignetteOverlay(clip.vignette.coerceIn(0f, 1f), w, h))))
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
    val items = clips.mapIndexed { index, clip ->
        val media = if (clip.image) MediaItem.Builder().setUri(clip.uri).setImageDurationMs(clip.length)
            .setMimeType(if (clip.uri.endsWith(".png")) MimeTypes.IMAGE_PNG else (context.contentResolver.getType(Uri.parse(clip.uri)) ?: MimeTypes.IMAGE_JPEG)).build()
        else {
            val cut = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(clip.trimStart)
            if (clip.trimEnd < clip.sourceMs) cut.setEndPositionMs(clip.trimEnd)
            MediaItem.Builder().setUri(clip.uri).setClippingConfiguration(cut.build()).build()
        }
        val effects = clipEffects(clip, w, h, offset, fps, export, clips.getOrNull(index - 1)?.transition ?: "None")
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
        if (bg != "Black") compositionVideo.add(OverlayEffect(listOf(CutBackgroundOverlay(this, w, h))))
        if (layers.isNotEmpty()) compositionVideo.add(OverlayEffect(layers.map { if (it.kind == LayerKind.VIDEO) CutVideoOverlay(context, it, w, h) else CutLayerOverlay(context, it, w, h) }))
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

/** [quality] is 0 = Standard, 1 = High, 2 = Max: it sets how many bits each pixel gets. */
internal data class CutExportSettings(val shortEdge: Int = 1080, val fps: Int = 30, val hevc: Boolean = false, val quality: Int = 1) {
    fun bitrate(w: Int, h: Int): Int {
        val bitsPerPixel = when (quality) { 0 -> .09; 2 -> .26; else -> .16 } * (if (hevc) .72 else 1.0)
        return (w.toLong() * h * fps * bitsPerPixel).toLong().coerceIn(3_000_000L, 90_000_000L).toInt()
    }
}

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
                val need = project.duration * (settings.shortEdge * 14L) + 64_000_000L
                require(usable > need) { "Free at least ${need / 1_000_000} MB of space." }
                val composition = withContext(Dispatchers.IO) { project.composition(context, settings.shortEdge, settings.fps, export = true) }
                val bitrate = settings.bitrate(w, h)
                val encoder = DefaultEncoderFactory.Builder(context).setEnableFallback(true)
                    .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate)
                        .setBitrateMode(android.media.MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                        .setiFrameIntervalSeconds(1f).build()).build()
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
