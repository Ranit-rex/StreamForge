package app.streamforge.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.*
import kotlinx.coroutines.*
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class SourceProbe(val width:Int,val height:Int,val rotation:Int,val fps:Int,
    val codec:String,val channels:Int,val duration:Long) {
    val portrait get() = if(rotation%180==0) height>width else width>height
}

internal fun inspectSource(context:Context,uri:Uri):SourceProbe {
    val e=MediaExtractor()
    fun MediaFormat.number(k:String)=runCatching { getInteger(k) }.getOrDefault(0)
    try {
        e.setDataSource(context,uri,null)
        val tracks=List(e.trackCount){e.getTrackFormat(it)}
        val v=tracks.first { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/")==true }
        val a=tracks.firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true }
        return SourceProbe(v.number(MediaFormat.KEY_WIDTH), v.number(MediaFormat.KEY_HEIGHT),
            v.number(MediaFormat.KEY_ROTATION),v.number(MediaFormat.KEY_FRAME_RATE),
            v.getString(MediaFormat.KEY_MIME).orEmpty(),a?.number(MediaFormat.KEY_CHANNEL_COUNT) ?: 0,
            v.getLong(MediaFormat.KEY_DURATION)/1000)
    } finally { e.release() }
}

internal fun assetHash(bytes:ByteArray):String=MessageDigest.getInstance("SHA-256").digest(bytes)
    .joinToString("") { "%02x".format(it) }

internal fun editCache(context:Context,ext:String,identity:String):File {
    val dir=File(context.cacheDir,"edit_v2").apply { mkdirs() }
    val file=File(dir,assetHash(identity.toByteArray())+"."+ext)
    if (file.exists()) file.setLastModified(System.currentTimeMillis())
    return file
}
internal fun pruneEditorCache(context:Context) {
    var total=0L
    val now=System.currentTimeMillis()
    File(context.cacheDir,"edit_v2").listFiles()?.sortedByDescending { it.lastModified() }?.forEach {
        total+=it.length()
        if ((total>512L*1024*1024 && now-it.lastModified()>60000) || now-it.lastModified()>7L*86_400_000) it.delete()
    }
}
internal fun previewSource(context:Context,source:String):String =
    editCache(context,"mp4",source).takeIf { it.length()>0 }?.let { Uri.fromFile(it).toString() } ?: source

internal fun cachedFrame(context:Context,clip:EditClip):Bitmap? {
    val file=editCache(context,"jpg","${clip.uri}#${clip.start/250}#240")
    BitmapFactory.decodeFile(file.path)?.let { return it }
    val frame=editThumbnail(context,clip) ?: return null
    runCatching { file.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG,82,it) } }
    return frame
}

internal fun EditProject.sources():List<String> = buildList {
    for(c in clips) { add(c.uri);add(c.overlay);add(c.style.lut) }
    add(options.backgroundUri)
    listOfNotNull(audio,options.voice,options.sfx).forEach { add(it.uri) }
}.filter { it.isNotBlank() }.distinct()

internal fun EditProject.missing(context:Context): List<String> = sources().filter { source ->
    val uri=Uri.parse(source)
    when(uri.scheme) {
        "content" -> !runCatching { context.contentResolver.openAssetFileDescriptor(uri,"r")?.use { true } ?: false }.getOrDefault(false)
        "file" -> !File(uri.path.orEmpty()).let { it.isFile && it.canonicalPath.startsWith(File(context.filesDir,"voiceovers").canonicalPath+"/") }
        else -> true
    }
}

internal fun EditProject.remap(swap:(String)->String):EditProject {
    fun replace(path:String)=if(path.isBlank()) path else swap(path)
    fun EditTrack.relinked()=copy(uri=replace(uri))
    return copy(clips=clips.map { it.copy(uri=replace(it.uri),overlay=replace(it.overlay),style=it.style.copy(lut=replace(it.style.lut))) },
        audio=audio?.relinked(),options=options.copy(voice=options.voice?.relinked(),sfx=options.sfx?.relinked(),
            backgroundUri=replace(options.backgroundUri)))
}
internal fun EditProject.skip(source:String):EditProject {
    val keep=clips.filterNot { it.uri==source }.map { clip ->
        clip.copy(overlay=clip.overlay.takeUnless { it==source }.orEmpty(),
            style=clip.style.copy(lut=clip.style.lut.takeUnless { it==source }.orEmpty()))
    }
    return if (keep.isEmpty()) EditProject() else copy(clips=keep,audio=audio?.takeUnless { it.uri==source },
        options=options.copy(voice=options.voice?.takeUnless { it.uri==source },sfx=options.sfx?.takeUnless { it.uri==source },
            background=if(options.backgroundUri==source) "Black" else options.background,
            backgroundUri=options.backgroundUri.takeUnless { it==source }.orEmpty()))
}

@OptIn(UnstableApi::class)
internal suspend fun createProxy(context:Context,source:String)=suspendCancellableCoroutine<Unit> { cont ->
    val file=editCache(context,"mp4",source)
    val temp=File(file.path+".part.mp4")
    temp.delete()
    val transformer=Transformer.Builder(context).setVideoMimeType(MimeTypes.VIDEO_H264)
        .addListener(object:Transformer.Listener {
            override fun onCompleted(composition:Composition,exportResult:ExportResult) {
                if (temp.renameTo(file)) cont.resume(Unit) else cont.resumeWithException(IllegalStateException("Proxy save failed"))
            }
            override fun onError(composition:Composition,exportResult:ExportResult,exportException:ExportException) {
                temp.delete();cont.resumeWithException(exportException)
            }
        }).build()
    cont.invokeOnCancellation {
        android.os.Handler(android.os.Looper.getMainLooper()).post { transformer.cancel(); temp.delete() }
    }
    transformer.start(EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(source)))
        .setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(720),
            FrameDropEffect.createDefaultFrameDropEffect(30f)))).build(),temp.path)
}
