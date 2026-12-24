package app.streamforge.ui

import android.content.Context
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
import kotlin.math.*

@OptIn(UnstableApi::class)
internal class StudioPcm(private val duration:Long,private val fade:Boolean,private val gate:Boolean,
    private val radio:Boolean,private val limit:Boolean=false): BaseAudioProcessor() {
    private var sample=0L
    private var energy=0f
    private val low=FloatArray(32)
    private val high=FloatArray(32)
    override fun onConfigure(input:AudioProcessor.AudioFormat):AudioProcessor.AudioFormat =
        if(input.encoding==C.ENCODING_PCM_16BIT) input else AudioProcessor.AudioFormat.NOT_SET
    override fun onFlush() { sample=0; energy=0f; low.fill(0f); high.fill(0f) }
    override fun queueInput(inputBuffer:ByteBuffer) {
        val out=replaceOutputBuffer(inputBuffer.remaining())
        val count=inputAudioFormat.channelCount.coerceAtLeast(1)
        while(inputBuffer.remaining()>=2) {
            val t=(sample/count)*1000L/inputAudioFormat.sampleRate
            val channel=(sample%count).toInt().coerceAtMost(31)
            var x=inputBuffer.short/32768f
            if (fade) x*=(min(t,duration-t)/450f).coerceIn(0f,1f)
            if (gate) {
                energy=max(abs(x),energy*.9996f)
                x*=(energy/.027f).coerceIn(.08f,1f)
            }
            if (radio) {
                low[channel]+=.045f*(x-low[channel])
                high[channel]+=.44f*(x-high[channel])
                x=(high[channel]-low[channel])*1.3f
            }
            if (limit && abs(x)>.85f) x=sign(x)*(.85f+.15f*tanh((abs(x)-.85f)/.15f))
            out.putShort((x*32767f).roundToInt().coerceIn(-32768,32767).toShort())
            sample++
        }
        out.flip()
    }
}

private val pcmMutex=Mutex()
private val mixMutex=Mutex()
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

private class Lane(val item:EditTrack,val file:RandomAccessFile,val repeat:Boolean) {
    private val buf=ByteBuffer.allocate(65536).order(ByteOrder.LITTLE_ENDIAN)
    private var base=-65536L
    private var limit=0
    private val stop=min(file.length()/4,item.trimEnd*48)
    private val start=item.offset*48
    fun sample(frame:Long,channel:Int):Float {
        if(frame<item.place*48 || start>=stop) return 0f
        val t=((frame-item.place*48)*item.speed.toDouble()).toLong()
        if(!repeat && t>=stop-start) return 0f
        val src=start+t%(stop-start)
        val b=src*4+channel*2
        if(b<base || b+2>base+limit) {
            base=b
            file.seek(b)
            limit=file.read(buf.array())
        }
        if(limit<2) return 0f
        val fade=if(item.fade) (min(src-start,stop-src)/14400f).coerceIn(0f,1f) else 1f
        return buf.getShort((b-base).toInt())*item.gain*fade
    }
}

internal suspend fun mixEditorAudio(context:Context,p:EditProject):File?=mixMutex.withLock {
    val o=p.options
    val tracks=mapOf("audio" to p.audio,"voice" to o.voice,"sfx" to o.sfx).filter { it.value!=null && it.key !in o.muted }
    if (tracks.isEmpty()) return@withLock null
    val f=editCache(context,"wav","$tracks;${p.duration};${o.duck}")
    if (f.length()>44) return@withLock f
    val tmp=File(f.path+".part")
    val lanes=mutableMapOf<String,Lane>()
    try {
        for ((key,v) in tracks) {
            val item=checkNotNull(v)
            lanes[key]=Lane(item,RandomAccessFile(editorPcm(context,item.uri),"r"),key=="audio")
        }
        val bytes=p.duration*BYTES_MS
        require(bytes in 4..Int.MAX_VALUE.toLong() && f.parentFile!!.usableSpace>bytes+16_000_000L) { "Free more space for audio" }
        tmp.outputStream().buffered().use { output ->
            val head=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            head.put("RIFF".toByteArray()).putInt(bytes.toInt()+36).put("WAVEfmt ".toByteArray()).putInt(16)
                .putShort(1).putShort(2).putInt(48000).putInt(192000).putShort(4).putShort(16)
                .put("data".toByteArray()).putInt(bytes.toInt())
            output.write(head.array())
            val buf=ByteBuffer.allocate(32768).order(ByteOrder.LITTLE_ENDIAN)
            var envelope=0f
            val voice=lanes["voice"];val music=lanes["audio"];val effects=lanes["sfx"]
            for(frame in 0L until p.duration*48) {
                if(buf.remaining()==0) {
                    currentCoroutineContext().ensureActive()
                    output.write(buf.array());buf.clear()
                }
                for(c in 0..1) {
                    val v=voice?.sample(frame,c) ?: 0f
                    envelope=max(abs(v),envelope*.99992f)
                    val factor=if(o.duck) 1f-.72f*(envelope/2400f).coerceIn(0f,1f) else 1f
                    val sum=v+(music?.sample(frame,c) ?: 0f)*factor+(effects?.sample(frame,c) ?: 0f)
                    buf.putShort(sum.roundToInt().coerceIn(-32768,32767).toShort())
                }
            }
            output.write(buf.array(),0,buf.position())
        }
        check(tmp.renameTo(f))
        f
    } finally { lanes.values.forEach { it.file.close() };tmp.delete() }
}
