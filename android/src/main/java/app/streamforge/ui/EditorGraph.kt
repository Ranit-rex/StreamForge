package app.streamforge.ui

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToLong

internal data class FrameKey(val ms: Long, val x: Float, val y: Float, val scale: Float, val rotation: Float, val ease: Boolean = true) {
    fun json() = JSONObject().put("tMs",ms).put("xNorm",x).put("yNorm",y).put("scale",scale)
        .put("rotationDeg",rotation).put("easing",if (ease) "ease_out_cubic" else "linear")
    fun between(next: FrameKey, t: Long): FrameKey {
        val f = ((t-ms).toFloat() / (next.ms-ms).coerceAtLeast(1)).coerceIn(0f,1f)
        val p = if (ease) 1f - (1f-f)*(1f-f)*(1f-f) else f
        fun mix(a:Float,b:Float) = a+(b-a)*p
        return FrameKey(t,mix(x,next.x),mix(y,next.y),mix(scale,next.scale),mix(rotation,next.rotation),ease)
    }
}

internal data class Caption(val start: Long, val end: Long, val text: String) {
    init { require(start >= 0 && end > start) }
    fun json() = JSONObject().put("startMs",start).put("endMs",end).put("text",text)
}

internal data class RatePoint(val sourceMs:Long, val speed:Float)

internal data class ClipStyle(
    val keys: List<FrameKey> = emptyList(), val captions: List<Caption> = emptyList(),
    val font: String = "Sans", val decoration:String = "Box", val animation:String = "Still",
    val opacity:Float = 1f, val spacing:Float = 0f, val align:String = "Center",
    val transition:String = "Cut", val effect:String = "None", val mask:String = "None",
    val feather:Float = .04f, val invert:Boolean = false, val reverse:Boolean = false,
    val rates:List<RatePoint> = emptyList(), val pitchLock:Boolean = true,
    val pipVideo:Boolean = false, val pipLength:Long = 0L, val lut:String = "",
    val gate:Boolean = false, val fadeAudio:Boolean = false, val voice:String = "Natural",
    val cutout:Boolean = false, val titleX:Float = .5f, val freezeAt:Long = -1L, val cropX:Float=0f,val cropY:Float=0f
) {
    fun at(ms:Long): FrameKey {
        if (keys.isEmpty()) return FrameKey(ms,.5f,.5f,1f,0f)
        val i=keys.indexOfFirst { it.ms >= ms }
        return when {
            i<0 -> keys.last().copy(ms=ms)
            i==0 || keys[i].ms==ms -> keys[i].copy(ms=ms)
            else -> keys[i-1].between(keys[i],ms)
        }
    }
    fun portion(from:Long, until:Long): ClipStyle {
        val k = if (keys.isEmpty()) keys else (listOf(at(from)) + keys.filter { it.ms>from && it.ms<until } + at(until))
            .map { it.copy(ms=it.ms-from) }
        val cc = captions.mapNotNull {
            val s=maxOf(from,it.start); val e=minOf(until,it.end)
            if (e>s) Caption(s-from,e-from,it.text) else null
        }
        return copy(keys=k,captions=cc)
    }
    fun json() = JSONObject().put("keyframes",JSONArray(keys.map { it.json() }))
        .put("captions",JSONArray(captions.map { it.json() })).put("font",font)
        .put("decoration",decoration).put("animation",animation).put("opacity",opacity).put("spacing",spacing)
        .put("align",align).put("transition",transition).put("effect",effect).put("mask",mask)
        .put("feather",feather).put("invert",invert).put("reverse",reverse)
        .put("rates",JSONArray(rates.map { JSONArray().put(it.sourceMs).put(it.speed) }))
        .put("pitchLock",pitchLock).put("pipVideo",pipVideo).put("pipLength",pipLength).put("lut",lut)
        .put("gate",gate).put("fadeAudio",fadeAudio).put("voice",voice).put("cutout",cutout)
        .put("titleX",titleX).put("freezeAt",freezeAt).put("cropX",cropX).put("cropY",cropY)

    companion object {
        fun read(o:JSONObject):ClipStyle = with(o) {
            val k=getJSONArray("keyframes"); val c=getJSONArray("captions"); val r=getJSONArray("rates")
            require(k.length() <= 4096 && c.length() <= 10000 && r.length()<=256)
            ClipStyle(List(k.length()) { i -> with(k.getJSONObject(i)) {
                FrameKey(getLong("tMs"),float("xNorm"),float("yNorm"),float("scale").coerceIn(.1f,8f),
                    float("rotationDeg"), getString("easing")!="linear")
            }}.sortedBy { it.ms }, List(c.length()) { i -> with(c.getJSONObject(i)) {
                Caption(getLong("startMs"),getLong("endMs"),getString("text"))
            }},getString("font"),getString("decoration"),getString("animation"),float("opacity"),float("spacing"),
                getString("align"),getString("transition"),getString("effect"),getString("mask"),
                float("feather"),getBoolean("invert"),getBoolean("reverse"),
                List(r.length()) { i -> with(r.getJSONArray(i)) { RatePoint(getLong(0),getDouble(1).toFloat().coerceIn(.1f,100f)) } },
                getBoolean("pitchLock"),getBoolean("pipVideo"),getLong("pipLength"),getString("lut"),
                getBoolean("gate"),getBoolean("fadeAudio"),getString("voice"),getBoolean("cutout"),float("titleX"),getLong("freezeAt"),optDouble("cropX",0.0).toFloat(),optDouble("cropY",0.0).toFloat())
        }
    }
}
internal fun JSONObject.float(key:String) = getDouble(key).toFloat()

// Sample a cubic speed ramp in source time. Both the renderer and timeline use these same boundaries.
internal fun rateCurve(duration:Long, speeds:List<Float>):List<RatePoint> = List(32) { i ->
    val t=i/31f; val u=1f-t
    RatePoint(duration*i/32, (u*u*u*speeds[0]+3*u*u*t*speeds[1]+3*u*t*t*speeds[2]+t*t*t*speeds[3]).coerceIn(.1f,100f))
}

internal fun EditClip.timeMap(inMs:Long, toSource:Boolean):Long {
    val points=style.rates
    if (points.isEmpty()) return if (toSource) (inMs*speed.toDouble()).roundToLong() else (inMs/speed.toDouble()).roundToLong()
    var remaining=inMs*1000L
    var out=0L
    for ((i,p) in points.withIndex()) {
        val input=((points.getOrNull(i+1)?.sourceMs ?: (end-start)) - p.sourceMs).coerceAtLeast(0)*1000
        val output=(input/p.speed.toDouble()).roundToLong()
        val take=if(toSource) output else input
        val give=if(toSource) input else output
        if (remaining<=take) return (out+(remaining*(if(toSource) p.speed.toDouble() else 1.0/p.speed)).roundToLong()+500)/1000
        remaining-=take; out+=give
    }
    return (out+500)/1000
}

internal data class EditOptions(
    val fps:Int=30, val codec:String="H264", val mbps:Int=10, val background:String="Black",
    val markers:List<Long> = emptyList(), val locked:Set<String> = emptySet(), val muted:Set<String> = emptySet(),
    val voice:EditTrack?=null, val sfx:EditTrack?=null, val duck:Boolean=false,
    val backgroundUri:String="", val title:String="My edit"
) {
    init { require(fps in listOf(24,25,30,45,50,60) && mbps in 1..120 && codec in setOf("H264","HEVC")) }
    fun json()=JSONObject().put("fps",fps).put("codec",codec).put("mbps",mbps).put("background",background)
        .put("markers",JSONArray(markers)).put("locked",JSONArray(locked.toList())).put("muted",JSONArray(muted.toList()))
        .put("voice",voice?.json()).put("sfx",sfx?.json()).put("duck",duck).put("backgroundUri",backgroundUri).put("title",title)
    companion object {
        fun read(o:JSONObject):EditOptions = with(o) {
            fun strings(key:String)=getJSONArray(key).let { a -> List(a.length()) { a.getString(it) }.toSet() }
            EditOptions(getInt("fps"),getString("codec"),getInt("mbps"),getString("background"),
                getJSONArray("markers").let { a -> List(a.length()){ a.getLong(it) } }, strings("locked"),strings("muted"),
                optJSONObject("voice")?.let { readTrack(it) },optJSONObject("sfx")?.let { readTrack(it) },getBoolean("duck"),
                getString("backgroundUri"),getString("title"))
        }
    }
}

internal fun EditTrack.json() = JSONObject().put("uri",uri).put("duration",duration).put("offset",offset)
    .put("gain",gain).put("place",place).put("fade",fade).put("trimEnd",trimEnd).put("speed",speed)
internal fun readTrack(o:JSONObject) = with(o) {
    EditTrack(getString("uri"),getLong("duration"),getLong("offset"),float("gain"),optLong("place"),
        optBoolean("fade"),optLong("trimEnd",getLong("duration")),optDouble("speed",1.0).toFloat())
}
