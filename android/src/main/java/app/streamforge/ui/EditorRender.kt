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

internal fun loadEditImage(context: Context, uri: Uri, limit: Int): Bitmap {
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
private fun editEffects(context: Context, clip: EditClip, width: Int, height: Int, offsetMs: Long, options:EditOptions, preview:Boolean, previous:String): Effects {
    val audio = mutableListOf<AudioProcessor>()
    val video = mutableListOf<Effect>()
    val style=clip.style
    val volume=if ("main" in options.muted || style.reverse || style.freezeAt>=0) 0f else clip.volume
    if (volume != 1f && !clip.image) audio.add(gainProcessor(volume))
    if ((clip.speed != 1f || style.rates.isNotEmpty()) && !clip.image) {
        val linked = Effects.createExperimentalSpeedChangingEffect(object : SpeedProvider {
            override fun getSpeed(timeUs: Long) = style.rates.lastOrNull { it.sourceMs*1000<=timeUs }?.speed ?: clip.speed
            override fun getNextSpeedChangeTimeUs(timeUs: Long) =
                style.rates.firstOrNull { it.sourceMs*1000>timeUs }?.let { it.sourceMs*1000 } ?: C.TIME_UNSET
        })
        audio.add(linked.first)
        video.add(linked.second)
    }
    if (!clip.image) {
        val pitch=when(style.voice) {
            "Deep" -> .75f
            "High" -> 1.4f
            else -> if (!style.pitchLock) clip.speed.coerceIn(.5f,2f) else 1f
        }
        audio.add(androidx.media3.common.audio.SonicAudioProcessor().apply { setPitch(pitch); setOutputSampleRateHz(48000) })
        if (style.gate || style.fadeAudio || style.voice=="Radio")
            audio.add(StudioPcm(clip.length,style.fadeAudio,style.gate,style.voice=="Radio"))
    }
    if (style.reverse || style.freezeAt>=0) video.add(OverlayEffect(listOf(
        FootageLayer(context,clip.uri,offsetMs,clip,width,height,true))))
    if (clip.rotation != 0 || clip.mirror) video.add(ScaleAndRotateTransformation.Builder()
        .setRotationDegrees(clip.rotation.toFloat()).setScale(if (clip.mirror) -1f else 1f, 1f).build())
    if(style.cropX>0 || style.cropY>0) video.add(Crop(style.cropX-1,1-style.cropX,style.cropY-1,1-style.cropY))
    if (style.effect=="Blur") video.add(GaussianBlur(6f))
    if (options.background!="Black" || style.mask!="None" || style.effect!="None" || style.transition=="Flash" || style.cutout)
        video.add(EditorCompositor(clip,options,width,height,offsetMs))
    else video.add(Presentation.createForWidthAndHeight(width, height,
        if (clip.fill) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT))
    fun localMs(us: Long) = (us / 1000L - offsetMs).coerceIn(0L, clip.length)
    if (clip.zoom != 1f || clip.zoomEnd != 1f || style.keys.isNotEmpty() ||
        style.transition in listOf("Zoom","Slide") || previous=="Slide") video.add(object : MatrixTransformation {
        override fun getMatrix(presentationTimeUs: Long): Matrix {
            val t=localMs(presentationTimeUs)
            val key=style.at(t)
            val entrance=if(previous=="Slide") (1f-t/300f).coerceIn(0f,1f) else 0f
            val out=(1f-(clip.length-t)/300f).coerceIn(0f,1f)
            val exit=if(style.transition=="Slide") out else 0f
            val z=if(style.transition=="Zoom") 1f+out*out*.65f else 1f
            val scale=(clip.zoom + (clip.zoomEnd - clip.zoom) * (t.toFloat()/clip.length))*key.scale*z
            val ratio=width.toFloat()/height
            return Matrix().apply {
                setScale(scale*ratio,scale)
                postRotate(key.rotation)
                postScale(1f/ratio,1f)
                postTranslate(2f*(key.x-.5f+entrance-exit),1f-2f*key.y)
            }
        }
    })
    if (style.lut.isNotBlank()) video.add(SingleColorLut.createFromCube(readCube(context,Uri.parse(style.lut))))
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
    if (clip.overlay.isNotBlank() && "overlay" !in options.muted)
        layers.add(FootageLayer(context,clip.overlay,offsetMs,clip,width,height))
    if ((clip.title.isNotBlank() || style.captions.isNotEmpty()) && "text" !in options.muted)
        layers.add(CaptionLayer(clip,offsetMs,width,height))
    if (layers.isNotEmpty()) video.add(OverlayEffect(layers))
    if (clip.fade || style.transition=="Fade" || previous=="Fade") video.add(object : RgbMatrix {
        override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
            val t = localMs(presentationTimeUs)
            val ramp = minOf(400f, clip.length / 2f)
            val intro = if (clip.fade || previous=="Fade") t/ramp else 1f
            val outro = if (clip.fade || style.transition=="Fade") (clip.length-t)/ramp else 1f
            val a = minOf(intro,outro).coerceIn(0f,1f)
            return floatArrayOf(a,0f,0f,0f, 0f,a,0f,0f, 0f,0f,a,0f, 0f,0f,0f,1f)
        }
    })
    if(!preview && !clip.image) video.add(FrameDropEffect.createDefaultFrameDropEffect(options.fps.toFloat()))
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
internal suspend fun EditProject.composition(context: Context, preview: Boolean): Composition {
    val (w, h) = if (preview) copy(resolution = 480).frame() else frame()
    var offsetMs = 0L
    val items = clips.mapIndexed { i, clip ->
        val item = if (clip.image) MediaItem.Builder().setUri(clip.uri).setImageDurationMs(clip.length)
            .setMimeType(context.contentResolver.getType(Uri.parse(clip.uri))).build()
        else clippedMedia(if(preview) previewSource(context,clip.uri) else clip.uri, clip.start, clip.end, clip.duration)
        val effects = editEffects(context, clip, w, h, offsetMs, options, preview, clips.getOrNull(i-1)?.style?.transition.orEmpty())
        offsetMs += clip.length
        EditedMediaItem.Builder(item).setDurationUs((if (clip.image) clip.length else clip.duration) * 1000L)
            .setFrameRate(if(preview) minOf(options.fps,30) else options.fps).setEffects(effects).build()
    }
    val tracks = mutableListOf(EditedMediaItemSequence.Builder(items).build())
    val bed=mixEditorAudio(context,this)
    if (bed!=null) {
        val item=EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(bed)))
            .setDurationUs(duration*1000).setRemoveVideo(true).build()
        tracks.add(EditedMediaItemSequence.Builder(item).build())
    }
    return Composition.Builder(tracks)
        .setEffects(Effects(listOf(StudioPcm(duration, false, false, false, true)),emptyList()))
        .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
        .experimentalSetForceAudioTrack(true).build()
}
