package app.streamforge.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.*
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.*

// Generic media helpers shared by the editor: probing, caching, PCM decode, waveform.

private val pcmMutex=Mutex()
private const val BYTES_MS=192L

// Decode with MediaCodec in bounded chunks. Store interleaved PCM16 stereo at 48 kHz.
internal suspend fun editorPcm(context:Context,source:String):File=pcmMutex.withLock {
    val target=editCache(context,"pcm",source)
    if (target.length()>0) return@withLock target
    val tmp=File(target.path+".part")
    val extractor=MediaExtractor()
    var decoder:MediaCodec?=null
    try {
        extractor.setDataSource(context,Uri.parse(source),null)
        val index=(0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true
        } ?: error("No audio in this clip")
        extractor.selectTrack(index)
        val info=MediaCodec.BufferInfo()
        val format=extractor.getTrackFormat(index)
        val codec=MediaCodec.createDecoderByType(checkNotNull(format.getString(MediaFormat.KEY_MIME)))
        decoder=codec
        codec.configure(format,null,null,0)
        codec.start()
        var rate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var phase=0
        var eos=false
        var idle=0
        var floating=false
        tmp.outputStream().buffered(65536).use { stream ->
            while(true) {
                currentCoroutineContext().ensureActive()
                if(!eos) {
                    val i=codec.dequeueInputBuffer(10000)
                    if(i>=0) {
                        val buf=checkNotNull(codec.getInputBuffer(i))
                        val size=extractor.readSampleData(buf,0)
                        if(size<0) { codec.queueInputBuffer(i,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM); eos=true }
                        else { codec.queueInputBuffer(i,0,size,extractor.sampleTime,0); extractor.advance() }
                    }
                }
                val i=codec.dequeueOutputBuffer(info,10000)
                if(i==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val out=codec.outputFormat
                    rate=out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels=out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    floating=out.containsKey(MediaFormat.KEY_PCM_ENCODING) && out.getInteger(MediaFormat.KEY_PCM_ENCODING)==AudioFormat.ENCODING_PCM_FLOAT
                    require(rate>0 && channels>0)
                } else if(i>=0) {
                    idle=0
                    val buf=checkNotNull(codec.getOutputBuffer(i)).order(ByteOrder.LITTLE_ENDIAN)
                    buf.position(info.offset)
                    buf.limit(info.offset+info.size)
                    val bytes=if(floating) 4 else 2
                    fun next()=if(floating) (buf.float.coerceIn(-1f,1f)*32767).toInt() else buf.short.toInt()
                    val data=ByteBuffer.allocate((info.size/(bytes*channels)*48000L/rate+4).toInt()*4).order(ByteOrder.LITTLE_ENDIAN)
                    while(buf.remaining()>=bytes*channels) {
                        val l=next()
                        val r=if(channels==1) l else next()
                        if(channels>2) buf.position(buf.position()+(channels-2)*bytes)
                        phase+=48000
                        while(phase>=rate) {
                            data.putShort(l.toShort()).putShort(r.toShort())
                            phase-=rate
                        }
                    }
                    stream.write(data.array(),0,data.position())
                    codec.releaseOutputBuffer(i,false)
                    if(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0) break
                } else if(++idle>1000) error("Audio decoder timed out")
            }
        }
        require(tmp.length()>0 && tmp.renameTo(target)) { "Unable to cache audio" }
        target
    } finally {
        decoder?.release()
        extractor.release()
        tmp.delete()
    }
}
internal suspend fun waveform(context:Context,uri:String,start:Long,end:Long,count:Int=96):List<Float> {
    val file=editorPcm(context,uri)
    val samples=ByteArray(4096)
    return RandomAccessFile(file,"r").use { input ->
        List(count) { i ->
            input.seek((start+(end-start)*i/count)*BYTES_MS)
            val len=input.read(samples)
            var peak=0f
            for(j in 1 until len step 2) peak=max(peak,abs(samples[j].toInt())/128f)
            peak
        }
    }
}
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

/** One frame of a video (or the image itself) at [atMs], used for timeline thumbnails. */
internal fun cutFrame(context: Context, uri: String, image: Boolean, atMs: Long, width: Int = 240, height: Int = 144): Bitmap? = runCatching {
    val u = Uri.parse(uri)
    if (image) loadEditImage(context, u, 256) else {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, u)
            if (android.os.Build.VERSION.SDK_INT >= 27) retriever.getScaledFrameAtTime(atMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, width, height)
            else retriever.getFrameAtTime(atMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally { retriever.release() }
    }
}.getOrNull()
