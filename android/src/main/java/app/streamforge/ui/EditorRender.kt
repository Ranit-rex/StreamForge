package app.streamforge.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.*
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects

internal fun readEditDuration(context: Context, uri: Uri, audio: Boolean = false): Long {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val key = if (audio) MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO else MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO
        require(retriever.extractMetadata(key) == "yes") { "No compatible track" }
        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
        require(duration >= 100) { "Clip is too short" }
        duration
    } finally { retriever.release() }
}

private fun loadEditImage(context: Context, uri: Uri, limit: Int): Bitmap {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    require(options.outWidth > 0 && options.outHeight > 0)
    options.inJustDecodeBounds = false
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > limit) options.inSampleSize *= 2
    return requireNotNull(context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) })
}

internal fun editThumbnail(context: Context, clip: EditClip): Bitmap? = runCatching {
    val uri = Uri.parse(clip.uri)
    if (clip.image) loadEditImage(context, uri, 256) else {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            if (android.os.Build.VERSION.SDK_INT >= 27) retriever.getScaledFrameAtTime(clip.start * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 240, 144)
            else retriever.getFrameAtTime(clip.start * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally { retriever.release() }
    }
}.getOrNull()

@OptIn(UnstableApi::class)
private fun gainProcessor(gain: Float) = ChannelMixingAudioProcessor().apply {
    // Preserve the input channel layout. Diagonal matrices only change the volume.
    for (n in 1..8) putChannelMixingMatrix(ChannelMixingMatrix(n, n,
        FloatArray(n * n) { if (it / n == it % n) gain else 0f }))
}

@OptIn(UnstableApi::class)
private fun editEffects(context: Context, clip: EditClip, width: Int, height: Int, offsetMs: Long): Effects {
    val audio = mutableListOf<AudioProcessor>()
    val video = mutableListOf<Effect>()
    if (clip.volume != 1f && !clip.image) audio.add(gainProcessor(clip.volume))
    if (clip.speed != 1f && !clip.image) {
        val linked = Effects.createExperimentalSpeedChangingEffect(object : SpeedProvider {
            override fun getSpeed(timeUs: Long) = clip.speed
            override fun getNextSpeedChangeTimeUs(timeUs: Long) = C.TIME_UNSET
        })
        audio.add(linked.first)
        video.add(linked.second)
    }
    if (clip.rotation != 0 || clip.mirror) video.add(ScaleAndRotateTransformation.Builder()
        .setRotationDegrees(clip.rotation.toFloat()).setScale(if (clip.mirror) -1f else 1f, 1f).build())
    video.add(Presentation.createForWidthAndHeight(width, height,
        if (clip.fill) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT))
    fun localMs(us: Long) = (us / 1000L - offsetMs).coerceIn(0L, clip.length)
    if (clip.zoom != 1f || clip.zoomEnd != 1f) video.add(object : MatrixTransformation {
        override fun getMatrix(presentationTimeUs: Long): Matrix {
            val fraction = localMs(presentationTimeUs).toFloat() / clip.length
            val scale = clip.zoom + (clip.zoomEnd - clip.zoom) * fraction
            return Matrix().apply { setScale(scale, scale) }
        }
    })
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
    if (clip.brightness != 0f) video.add(Brightness(clip.brightness))
    if (clip.contrast != 0f) video.add(Contrast(clip.contrast))
    if (clip.saturation != 0f) video.add(HslAdjustment.Builder().adjustSaturation(clip.saturation).build())

    val layers = mutableListOf<TextureOverlay>()
    if (clip.overlay.isNotBlank()) {
        layers.add(object : BitmapOverlay() {
            private val image by lazy { loadEditImage(context, Uri.parse(clip.overlay), 1024) }
            override fun getBitmap(presentationTimeUs: Long) = image
            override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
                val scale = minOf(width.toFloat() / image.width, height.toFloat() / image.height) * clip.overlaySize
                return OverlaySettings.Builder().setScale(scale, scale)
                    .setBackgroundFrameAnchor(clip.overlayX, clip.overlayY).build()
            }
        })
    }
    if (clip.title.isNotBlank()) {
        val color = when (clip.titleColor) {
            "Gold" -> 0xFFFFDF62.toInt()
            "Blue" -> 0xFF92DDFF.toInt()
            "Pink" -> 0xFFFFABCE.toInt()
            else -> android.graphics.Color.WHITE
        }
        val label = SpannableString(" " + clip.title.trim() + " ").apply {
            setSpan(ForegroundColorSpan(color), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(BackgroundColorSpan(0x99000000.toInt()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val measure = android.text.TextPaint().apply { textSize = 100f }
        val lineWidth = label.lines().maxOf { measure.measureText(it) }.coerceAtLeast(1f)
        val scale = minOf(minOf(width, height) * clip.titleSize / 1750f, width * .92f / lineWidth)
        layers.add(TextOverlay.createStaticTextOverlay(label, OverlaySettings.Builder()
            .setScale(scale, scale).setBackgroundFrameAnchor(0f, clip.titleY).build()))
    }
    if (layers.isNotEmpty()) video.add(OverlayEffect(layers))
    if (clip.fade) video.add(object : RgbMatrix {
        override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
            val t = localMs(presentationTimeUs)
            val ramp = minOf(400f, clip.length / 2f)
            val a = (minOf(t, clip.length - t) / ramp).coerceIn(0f, 1f)
            return floatArrayOf(a,0f,0f,0f, 0f,a,0f,0f, 0f,0f,a,0f, 0f,0f,0f,1f)
        }
    })
    return Effects(audio, video)
}

@OptIn(UnstableApi::class)
private fun clippedMedia(uri: String, start: Long, end: Long, duration: Long): MediaItem {
    val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(start)
    if (end < duration) clip.setEndPositionMs(end)
    return MediaItem.Builder().setUri(uri).setClippingConfiguration(clip.build()).build()
}

/** Build fresh effects per player or export. Stateful processors must never be shared. */
@OptIn(UnstableApi::class)
internal fun EditProject.composition(context: Context, preview: Boolean): Composition {
    val (w, h) = if (preview) copy(resolution = 480).frame() else frame()
    var offsetMs = 0L
    val items = clips.map { clip ->
        val item = if (clip.image) MediaItem.Builder().setUri(clip.uri).setImageDurationMs(clip.length)
            .setMimeType(context.contentResolver.getType(Uri.parse(clip.uri))).build()
        else clippedMedia(clip.uri, clip.start, clip.end, clip.duration)
        val effects = editEffects(context, clip, w, h, offsetMs)
        offsetMs += clip.length
        EditedMediaItem.Builder(item).setDurationUs((if (clip.image) clip.length else clip.duration) * 1000L)
            .setFrameRate(30).setEffects(effects).build()
    }
    val tracks = mutableListOf(EditedMediaItemSequence.Builder(items).build())
    audio?.let { track ->
        val bed = clippedMedia(track.uri, track.offset, track.duration, track.duration)
        val audioItem = EditedMediaItem.Builder(bed).setDurationUs(track.duration * 1000L)
            .setRemoveVideo(true).setEffects(Effects(listOf(gainProcessor(track.gain)), emptyList())).build()
        tracks.add(EditedMediaItemSequence.Builder(audioItem).setIsLooping(true).build())
    }
    return Composition.Builder(tracks)
        .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
        .experimentalSetForceAudioTrack(true).build()
}
