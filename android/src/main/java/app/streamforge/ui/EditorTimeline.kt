package app.streamforge.ui

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal data class EditClip(
    val uri: String, val duration: Long, val start: Long = 0, val end: Long = duration,
    val image: Boolean = false, val speed: Float = 1f, val volume: Float = 1f,
    val rotation: Int = 0, val mirror: Boolean = false, val fill: Boolean = false,
    val filter: String = "Original", val brightness: Float = 0f, val contrast: Float = 0f,
    val saturation: Float = 0f, val title: String = "", val titleY: Float = -0.7f,
    val titleSize: Float = 1f, val titleColor: String = "White", val fade: Boolean = false,
    val zoom: Float = 1f, val zoomEnd: Float = 1f, val overlay: String = "",
    val overlayX: Float = .6f, val overlayY: Float = .6f, val overlaySize: Float = .24f
) {
    init {
        require(uri.isNotBlank() && start >= 0 && end > start && end <= duration)
        require(speed in .25f..4f && volume in 0f..2f)
    }
    val length get() = ((end - start) / speed.toDouble()).roundToLong().coerceAtLeast(1)

    fun split(at: Long): List<EditClip>? {
        val offset = (at * speed.toDouble()).roundToLong()
        if (offset < 100 || end - start - offset < 100) return null
        val midZoom = zoom + (zoomEnd - zoom) * offset / (end - start)
        return listOf(copy(end = start + offset, zoomEnd = midZoom),
            copy(start = start + offset, zoom = midZoom))
    }

    fun json() = JSONObject().put("uri", uri).put("duration", duration).put("start", start).put("end", end)
        .put("image", image).put("speed", speed).put("volume", volume).put("rotation", rotation)
        .put("mirror", mirror).put("fill", fill).put("filter", filter).put("brightness", brightness)
        .put("contrast", contrast).put("saturation", saturation).put("title", title).put("titleY", titleY)
        .put("titleSize", titleSize).put("titleColor", titleColor).put("fade", fade).put("zoom", zoom)
        .put("zoomEnd", zoomEnd).put("overlay", overlay).put("overlayX", overlayX)
        .put("overlayY", overlayY).put("overlaySize", overlaySize)

    companion object {
        fun read(o: JSONObject) = with(o) {
            EditClip(getString("uri"), getLong("duration"), getLong("start"), getLong("end"),
                getBoolean("image"), getDouble("speed").toFloat(), getDouble("volume").toFloat(),
                getInt("rotation"), getBoolean("mirror"), getBoolean("fill"), getString("filter"),
                getDouble("brightness").toFloat(), getDouble("contrast").toFloat(), getDouble("saturation").toFloat(),
                getString("title"), getDouble("titleY").toFloat(), getDouble("titleSize").toFloat(), getString("titleColor"),
                getBoolean("fade"), getDouble("zoom").toFloat(), getDouble("zoomEnd").toFloat(), getString("overlay"),
                getDouble("overlayX").toFloat(), getDouble("overlayY").toFloat(), getDouble("overlaySize").toFloat())
        }
    }
}

internal data class EditTrack(val uri: String, val duration: Long, val offset: Long = 0, val gain: Float = .4f) {
    init { require(duration > 0 && offset in 0 until duration && gain in 0f..2f) }
}

internal data class EditProject(
    val clips: List<EditClip> = emptyList(), val ratio: String = "16:9",
    val resolution: Int = 720, val audio: EditTrack? = null
) {
    init {
        require(ratio in ratios && resolution in sizes)
    }
    val duration get() = clips.sumOf { it.length }
    fun startOf(index: Int) = clips.take(index).sumOf { it.length }
    fun at(ms: Long): Int {
        var t = 0L
        clips.forEachIndexed { i, clip ->
            t += clip.length
            if (ms < t) return i
        }
        return clips.lastIndex
    }
    fun frame(): Pair<Int, Int> {
        val (w, h) = ratio.split(':').map(String::toInt)
        val scale = resolution.toDouble() / minOf(w, h)
        return (w * scale / 2).roundToInt() * 2 to (h * scale / 2).roundToInt() * 2
    }

    fun replace(index: Int, vararg items: EditClip): EditProject {
        val updated = clips.toMutableList()
        updated.removeAt(index)
        updated.addAll(index, items.toList())
        return copy(clips = updated, audio = if (updated.isEmpty()) null else audio)
    }
    fun move(index: Int, to: Int): EditProject {
        if (to !in clips.indices || index !in clips.indices) return this
        return copy(clips = clips.toMutableList().apply { add(to, removeAt(index)) })
    }

    fun encode(): String = JSONObject().apply {
        put("clips", JSONArray().also { array -> clips.forEach { array.put(it.json()) } })
        put("ratio", ratio)
        put("resolution", resolution)
        audio?.let { put("audio", JSONObject().put("uri", it.uri).put("duration", it.duration)
            .put("offset", it.offset).put("gain", it.gain)) }
    }.toString()

    companion object {
        val ratios = listOf("9:16", "16:9", "1:1", "4:5", "4:3", "21:9")
        val sizes = listOf(480, 720, 1080, 1440, 2160)
        fun decode(text: String): EditProject {
            val obj = JSONObject(text)
            val array = obj.getJSONArray("clips")
            return EditProject(List(array.length()) { EditClip.read(array.getJSONObject(it)) },
                obj.getString("ratio"), obj.getInt("resolution"), obj.optJSONObject("audio")?.let {
                    EditTrack(it.getString("uri"), it.getLong("duration"), it.getLong("offset"), it.getDouble("gain").toFloat())
                })
        }
    }
}
