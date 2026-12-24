package app.streamforge.ui

import android.content.Context
import android.graphics.*
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.SingleColorLut
import kotlin.math.*

@OptIn(UnstableApi::class)
internal class CaptionLayer(private val clip:EditClip,private val offset:Long,
    private val width:Int,private val height:Int) : BitmapOverlay() {
    private val style=clip.style
    private val blank=Bitmap.createBitmap(2,2,Bitmap.Config.ARGB_8888)
    private var lastText=""
    private var label=blank
    private var age=0L
    private var length=0L

    override fun getBitmap(presentationTimeUs:Long):Bitmap {
        val t=(presentationTimeUs/1000-offset).coerceAtLeast(0)
        val caption=style.captions.firstOrNull { t >= it.start && t < it.end }
        age=t-(caption?.start ?: 0L)
        length=caption?.let { it.end-it.start } ?: clip.length
        val value=(caption?.text ?: clip.title).trim().take(500)
        if(value==lastText) return label
        lastText=value
        if(value.isBlank()) { label=blank; return blank }
        // Rasterize at one logical short edge, then scale for the target. Line wrapping stays identical.
        val paint=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize=56f*clip.titleSize.coerceIn(.4f,2f)
            letterSpacing=clip.style.spacing
            typeface=Typeface.create(when(clip.style.font) {
                "Serif" -> "serif"; "Mono" -> "monospace"; else -> "sans-serif"
            },if(clip.style.font=="Bold") Typeface.BOLD else Typeface.NORMAL)
            color=when(clip.titleColor) {
                "Gold" -> 0xFFFFDF62.toInt(); "Blue" -> 0xFF92DDFF.toInt()
                "Pink" -> 0xFFFFABCE.toInt(); else -> Color.WHITE
            }
            if(clip.style.decoration=="Shadow") setShadowLayer(8f,3f,5f,Color.BLACK)
        }
        val maxWidth=(960f*width/min(width,height)).toInt()
        val textWidth=ceil(value.lines().maxOf { paint.measureText(it) }).toInt().coerceIn(12,maxWidth)
        val layout=StaticLayout.Builder.obtain(value,0,value.length,paint,textWidth)
            .setAlignment(when(style.align) { "Left" -> Layout.Alignment.ALIGN_NORMAL
                "Right" -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_CENTER })
            .setLineSpacing(3f,1.08f).setMaxLines(8).build()
        label=Bitmap.createBitmap(layout.width+48,layout.height+24,Bitmap.Config.ARGB_8888)
        Canvas(label).apply {
            if(style.decoration in setOf("Box","Pill")){
                val radius=if(style.decoration=="Pill") 48f else 10f
                drawRoundRect(0f,0f,label.width.toFloat(),label.height.toFloat(),radius,radius,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xAA000000.toInt() })
            }
            translate(24f,12f)
            if(style.decoration=="Outline") {
                val old=paint.color
                paint.style=Paint.Style.STROKE
                paint.strokeWidth=8f
                paint.color=Color.BLACK
                layout.draw(this)
                paint.color=old
                paint.style=Paint.Style.FILL
            }
            layout.draw(this)
        }
        return label
    }
    override fun getOverlaySettings(presentationTimeUs:Long):OverlaySettings {
        val f=(min(age,length-age)/300f).coerceIn(0f,1f)
        val k=when(style.animation) {
            "Pop" -> .7f+.3f*f
            "Pulse" -> .94f+.06f*sin(age/185.0).toFloat()
            else -> 1f
        }
        val scale=minOf(min(width,height)/1080f,height*.9f/label.height,width*.95f/label.width)*k
        val xLimit=(1f-label.width*scale/width).coerceAtLeast(0f)
        val yLimit=(1f-label.height*scale/height).coerceAtLeast(0f)
        return OverlaySettings.Builder().setScale(scale,scale)
            .setAlphaScale(style.opacity*(if(style.animation=="Fade") f else 1f))
            .setBackgroundFrameAnchor((2*style.titleX-1).coerceIn(-xLimit,xLimit),
                (clip.titleY-if(style.animation=="Slide") .16f*(1f-f) else 0f).coerceIn(-yLimit,yLimit)).build()
    }
}

@OptIn(UnstableApi::class)
internal class FootageLayer(private val context:Context,private val uri:String,private val offset:Long,
    private val clip:EditClip,private val frameWidth:Int,private val frameHeight:Int,
    private val replace:Boolean=false):BitmapOverlay() {
    private var reader:MediaMetadataRetriever?=null
    private var picture:Bitmap?=null
    private var mark=-1L
    private var inputW=frameWidth
    private var inputH=frameHeight
    override fun configure(videoSize:Size) { inputW=videoSize.width; inputH=videoSize.height }
    override fun getBitmap(presentationTimeUs:Long):Bitmap {
        val t=(presentationTimeUs/1000-offset).coerceIn(0L,clip.length)
        if(!replace && !clip.style.pipVideo) return picture ?: loadEditImage(context,Uri.parse(uri),1024).also { picture=it }
        val source=when {
            !replace -> t % clip.style.pipLength.coerceAtLeast(1)
            clip.style.freezeAt>=0 -> clip.style.freezeAt
            else -> (clip.end-1-clip.timeMap(t,true)).coerceAtLeast(clip.start)
        }
        if(mark==source) picture?.let { return it }
        val data=reader ?: MediaMetadataRetriever().also { reader=it; it.setDataSource(context,Uri.parse(uri)) }
        val size=if(replace) max(frameWidth,frameHeight) else 960
        val frame=if(android.os.Build.VERSION.SDK_INT>=27)
            data.getScaledFrameAtTime(source*1000, MediaMetadataRetriever.OPTION_CLOSEST,size,size)
        else data.getFrameAtTime(source*1000,MediaMetadataRetriever.OPTION_CLOSEST)
        if(frame!=null) {
            picture?.recycle()
            picture=frame
            mark=source
        }
        return checkNotNull(picture) { "Frame unavailable" }
    }
    override fun getOverlaySettings(presentationTimeUs:Long):OverlaySettings {
        val b=picture ?: return OverlaySettings.Builder().build()
        if(replace) return OverlaySettings.Builder().setScale(inputW.toFloat()/b.width,inputH.toFloat()/b.height).build()
        val scale=minOf(frameWidth.toFloat()/b.width,frameHeight.toFloat()/b.height)*clip.overlaySize
        val dx=(1f-b.width*scale/frameWidth).coerceAtLeast(0f)
        val dy=(1f-b.height*scale/frameHeight).coerceAtLeast(0f)
        return OverlaySettings.Builder().setScale(scale,scale).setBackgroundFrameAnchor(
            clip.overlayX.coerceIn(-dx,dx),clip.overlayY.coerceIn(-dy,dy)).build()
    }
    override fun release() {
        try { reader?.release(); picture?.recycle() } finally { super.release() }
    }
}

internal fun readCube(context:Context,uri:Uri):Array<Array<IntArray>> {
    var size=0
    val colors=mutableListOf<Int>()
    checkNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().useLines { lines ->
        for (line in lines) {
            val tokens=line.substringBefore('#').trim().split(Regex("\\s+"))
            when(tokens.first()) {
                "", "TITLE","DOMAIN_MIN","DOMAIN_MAX" -> continue
                "LUT_3D_SIZE" -> { size=tokens[1].toInt(); require(size in 2..65) }
                else -> {
                    require(tokens.size==3 && colors.size<65*65*65)
                    fun channel(i:Int)=(tokens[i].toFloat()*255).roundToInt().coerceIn(0,255)
                    colors.add(Color.rgb(channel(0),channel(1),channel(2)))
                }
            }
        }
    }
    require(size in 2..65 && colors.size==size*size*size) { "Use a 3D .cube LUT" }
    return Array(size) { r -> Array(size) { g -> IntArray(size) { b -> colors[r+g*size+b*size*size] } } }
}
