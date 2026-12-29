package app.streamforge.ui

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Canvas presets, in the order they appear in the Canvas panel. */
internal val cutRatios = listOf("9:16", "16:9", "1:1", "4:5", "4:3", "3:4", "21:9")

/** Canvas backgrounds shown around a clip that does not fill the frame. "Black" is the default. */
internal data class CutBackground(val id: String, val top: Int, val bottom: Int)
internal val cutBackgrounds = listOf(
    CutBackground("Black", 0xFF000000.toInt(), 0xFF000000.toInt()),
    CutBackground("White", 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()),
    CutBackground("Midnight", 0xFF0F172A.toInt(), 0xFF0F172A.toInt()),
    CutBackground("Ruby", 0xFFC62828.toInt(), 0xFFC62828.toInt()),
    CutBackground("Ocean", 0xFF1565C0.toInt(), 0xFF1565C0.toInt()),
    CutBackground("Forest", 0xFF2E7D32.toInt(), 0xFF2E7D32.toInt()),
    CutBackground("Sunset", 0xFFFF7E5F.toInt(), 0xFFFEB47B.toInt()),
    CutBackground("Candy", 0xFFFF6B9A.toInt(), 0xFF7FB2FF.toInt()),
    CutBackground("Aurora", 0xFF00C9A7.toInt(), 0xFF845EC2.toInt()),
    CutBackground("Dusk", 0xFF2C3E50.toInt(), 0xFFFD746C.toInt()),
    CutBackground("Mint", 0xFFA8EDEA.toInt(), 0xFFFED6E3.toInt()),
    CutBackground("Gold", 0xFFF7971E.toInt(), 0xFFFFD200.toInt()),
    CutBackground("Slate", 0xFF37474F.toInt(), 0xFF37474F.toInt()),
    CutBackground("Plum", 0xFF6A1B9A.toInt(), 0xFF6A1B9A.toInt()),
    CutBackground("Teal", 0xFF00796B.toInt(), 0xFF00796B.toInt()),
    CutBackground("Sand", 0xFFF5E6CA.toInt(), 0xFFF5E6CA.toInt()),
    CutBackground("Peach", 0xFFFFE0B2.toInt(), 0xFFFFAB91.toInt()),
    CutBackground("Lagoon", 0xFF43CEA2.toInt(), 0xFF185A9D.toInt()),
    CutBackground("Berry", 0xFF8E2DE2.toInt(), 0xFFFF0080.toInt()),
    CutBackground("Fire", 0xFFF12711.toInt(), 0xFFF5AF19.toInt()),
    CutBackground("Sky", 0xFF56CCF2.toInt(), 0xFF2F80ED.toInt()),
    CutBackground("Night", 0xFF0F2027.toInt(), 0xFF2C5364.toInt()),
    CutBackground("Rose", 0xFFFFC3A0.toInt(), 0xFFFFAFBD.toInt()),
    CutBackground("Lime", 0xFFC6FFDD.toInt(), 0xFFFBD786.toInt()),
)
internal fun cutBackground(id: String) = cutBackgrounds.firstOrNull { it.id == id } ?: cutBackgrounds.first()

internal val cutFx = listOf("None", "Soft blur", "Blur", "Heavy blur", "Glow", "Zoom in", "Zoom out", "Pulse", "Shake", "Flash", "Strobe")

internal val cutFilters = listOf(
    "None", "Vivid", "Warm", "Cool", "Film", "Mono", "Invert",
    "Sepia", "Noir", "Fade", "Matte", "Pop", "Sunset", "Golden", "Fresh", "Dreamy", "Cinema", "Teal orange", "Cyber", "Retro", "Bleach", "Moody",
)

internal val cutTextColors = listOf(0xFFFFFFFF, 0xFF000000, 0xFFFFDF62, 0xFFFF6B9A, 0xFF7FB2FF, 0xFF6EE7A8, 0xFFFF7A59, 0xFFB38BFF)
    .map { it.toInt() }

internal val cutStickers = listOf(
    "😀", "😂", "😍", "🥹", "😎", "🤩", "😭", "🔥", "💯", "❤️", "💙", "💖", "✨", "⭐", "🎉", "👏",
    "👍", "🙌", "💪", "🎬", "🎵", "🎮", "📍", "⚡", "🌈", "☀️", "🌙", "🎁", "👑", "🚀", "✅", "❗",
    "😅", "🤣", "😘", "🥰", "😜", "🤔", "😱", "😴", "🥳", "😇", "🤯", "😡", "🙏", "👀", "🤝", "✌️",
    "💥", "💫", "🌟", "💎", "🏆", "🎯", "📸", "🎤", "🎧", "🎶", "📺", "💬", "📢", "🔔", "⏰", "📌",
    "🐶", "🐱", "🦁", "🐼", "🦄", "🌸", "🌺", "🍀", "🍕", "🍔", "🍟", "🍩", "☕", "🍿", "🎂", "🥂",
    "⬆️", "⬇️", "⬅️", "➡️", "🔴", "🟡", "🟢", "🔵", "⚫", "⚪", "▶️", "⏸️", "🔁", "🔥", "💧", "❄️",
)

internal enum class LayerKind { TEXT, STICKER, IMAGE, VIDEO }

internal val cutTransitions = listOf("None", "Fade", "Zoom", "Slide", "Slide up", "Shrink", "Flash")
internal val cutAnims = listOf("None", "Fade", "Pop", "Slide up", "Slide left", "Slide down", "Slide right", "Zoom in", "Grow", "Bounce", "Drop", "Pulse", "Float", "Shake")
internal val cutFonts = listOf("Sans", "Serif", "Mono", "Script", "Condensed", "Heavy", "Light", "Casual")

/** Android system font family behind each font chip. */
internal fun cutFontName(font: String) = when (font) {
    "Serif" -> "serif"; "Mono" -> "monospace"; "Script" -> "cursive"; "Condensed" -> "sans-serif-condensed"
    "Heavy" -> "sans-serif-black"; "Light" -> "sans-serif-light"; "Casual" -> "casual"; else -> "sans-serif"
}

/** One-tap looks for text layers. */
internal data class CutTextTemplate(val name: String, val color: Int, val bold: Boolean, val outline: Boolean, val box: Boolean, val font: String, val size: Float)
internal val cutTextTemplates = listOf(
    CutTextTemplate("Classic", 0xFFFFFFFF.toInt(), true, true, false, "Sans", .08f),
    CutTextTemplate("Subtitle", 0xFFFFDF62.toInt(), true, true, false, "Condensed", .06f),
    CutTextTemplate("Label", 0xFF000000.toInt(), true, false, true, "Sans", .06f),
    CutTextTemplate("Neon pink", 0xFFFF6B9A.toInt(), true, true, false, "Heavy", .09f),
    CutTextTemplate("Elegant", 0xFFFFFFFF.toInt(), false, false, false, "Serif", .08f),
    CutTextTemplate("Handwritten", 0xFFFFDF62.toInt(), false, false, false, "Script", .10f),
    CutTextTemplate("Retro", 0xFFFF7A59.toInt(), true, true, false, "Mono", .07f),
    CutTextTemplate("News", 0xFFFFFFFF.toInt(), true, false, true, "Condensed", .06f),
    CutTextTemplate("Soft", 0xFFFFFFFF.toInt(), false, false, false, "Light", .09f),
    CutTextTemplate("Comic", 0xFFFFDF62.toInt(), true, true, false, "Casual", .10f),
    CutTextTemplate("Cool blue", 0xFF7FB2FF.toInt(), true, true, false, "Heavy", .09f),
    CutTextTemplate("Mint", 0xFF6EE7A8.toInt(), true, false, false, "Sans", .08f),
)

/** One keyframe of a layer: absolute pose at [t] ms after the layer starts. */
internal data class CutKey(val t: Long, val x: Float, val y: Float, val scale: Float, val alpha: Float)

/** Where a layer is, how big (multiplier of its base size) and how opaque, at one moment. */
internal data class CutPose(val x: Float, val y: Float, val scale: Float, val alpha: Float)

/** A clip on the main video track. Crop values are the fraction removed from each edge (0..0.9). */
internal data class CutClip(
    val id: String = UUID.randomUUID().toString(),
    val uri: String,
    val image: Boolean,
    val sourceMs: Long,
    val trimStart: Long = 0,
    val trimEnd: Long = sourceMs,
    val speed: Float = 1f,
    val volume: Float = 1f,
    val cropL: Float = 0f, val cropT: Float = 0f, val cropR: Float = 0f, val cropB: Float = 0f,
    val rotation: Int = 0,
    val mirror: Boolean = false,
    val fill: Boolean = false,
    val filter: String = "None",
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val fade: Boolean = false,
    val fx: String = "None",
    val transition: String = "None",
    val tx: Float = 0f, val ty: Float = 0f, val zoom: Float = 1f,
    /** Displayed width/height of the source before crop and turning; 0 when unknown. */
    val aspect: Float = 0f,
    val hue: Float = 0f, val temp: Float = 0f, val tint: Float = 0f, val vignette: Float = 0f,
    val flipV: Boolean = false,
    val filterAmount: Float = 1f,
) {
    val moved get() = zoom != 1f || tx != 0f || ty != 0f

    /** Aspect of what is shown after turning and cropping (0 when unknown). */
    val shownAspect: Float get() {
        if (aspect <= 0f) return 0f
        val base = if (rotation % 180 != 0) 1f / aspect else aspect
        return base * (1f - cropL - cropR) / (1f - cropT - cropB)
    }
    /** Length on the timeline, after speed. */
    val length: Long get() = max(100L, ((trimEnd - trimStart) / speed).toLong())
    val cropped get() = cropL > 0f || cropT > 0f || cropR > 0f || cropB > 0f
}

/** Text, sticker or image placed on top of the video. x/y are the centre in canvas fractions; size is a fraction of canvas height. */
internal data class CutLayer(
    val id: String = UUID.randomUUID().toString(),
    val kind: LayerKind,
    val text: String = "",
    val uri: String = "",
    val start: Long,
    val length: Long = 3000,
    val x: Float = .5f, val y: Float = .5f,
    val size: Float = .08f,
    val rotation: Float = 0f,
    val color: Int = 0xFFFFFFFF.toInt(),
    val opacity: Float = 1f,
    val bold: Boolean = true,
    val outline: Boolean = false,
    val box: Boolean = false,
    val font: String = "Sans",
    val animIn: String = "None",
    val animOut: String = "None",
    val keys: List<CutKey> = emptyList(),
    val srcStart: Long = 0,
    val sourceMs: Long = 0,
    val aspect: Float = 1.7778f,
) {
    val end get() = start + length

    /** Pose at an absolute project time: keyframes (or the base pose) then the in/out animation. */
    fun poseAt(ms: Long): CutPose {
        val t = (ms - start).coerceIn(0L, length)
        var px = x; var py = y; var ps = 1f; var pa = opacity
        if (keys.isNotEmpty()) {
            val sorted = keys.sortedBy { it.t }
            val before = sorted.lastOrNull { it.t <= t }
            val after = sorted.firstOrNull { it.t >= t }
            val a = before ?: after!!
            val b = after ?: before!!
            val f = if (b.t == a.t) 0f else ((t - a.t).toFloat() / (b.t - a.t)).coerceIn(0f, 1f)
            val e = f * f * (3 - 2 * f)
            px = a.x + (b.x - a.x) * e; py = a.y + (b.y - a.y) * e
            ps = a.scale + (b.scale - a.scale) * e; pa = a.alpha + (b.alpha - a.alpha) * e
        }
        fun apply(type: String, p: Float) {
            val q = p.coerceIn(0f, 1f)
            when (type) {
                "Fade" -> pa *= q
                "Pop" -> { ps *= .6f + .4f * q; pa *= q }
                "Slide up" -> { py += (1f - q) * .12f; pa *= q }
                "Slide left" -> { px += (1f - q) * .15f; pa *= q }
                "Slide down" -> { py -= (1f - q) * .12f; pa *= q }
                "Slide right" -> { px -= (1f - q) * .15f; pa *= q }
                "Zoom in" -> { ps *= 1.6f - .6f * q; pa *= q }
                "Grow" -> { ps *= q.coerceAtLeast(.05f) }
                "Bounce" -> { ps *= (.5f + .5f * q) + .18f * kotlin.math.sin(q * Math.PI.toFloat()); pa *= q.coerceAtLeast(.2f) }
                "Drop" -> { py -= (1f - q) * (1f - q) * .18f; pa *= q }
            }
        }
        apply(animIn, t / 400f)
        apply(animOut, (length - t) / 400f)
        // Looping motion runs for the whole time the layer is on screen.
        if (animIn == "Pulse" || animOut == "Pulse") ps *= 1f + .07f * kotlin.math.sin(t / 220f)
        if (animIn == "Float" || animOut == "Float") py += .012f * kotlin.math.sin(t / 380f)
        if (animIn == "Shake" || animOut == "Shake") px += .008f * kotlin.math.sin(t / 45f)
        return CutPose(px, py, ps, pa.coerceIn(0f, 1f))
    }
}

/** Music, voice or sound effect. [start] is where it begins on the timeline. */
internal data class CutAudio(
    val id: String = UUID.randomUUID().toString(),
    val uri: String,
    val name: String,
    val sourceMs: Long,
    val start: Long = 0,
    val trimStart: Long = 0,
    val trimEnd: Long = sourceMs,
    val volume: Float = 1f,
    val fadeIn: Boolean = false,
    val fadeOut: Boolean = false,
) {
    val length get() = trimEnd - trimStart
    val end get() = start + length
}

internal data class CutProject(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "Untitled",
    val ratio: String = "9:16",
    val clips: List<CutClip> = emptyList(),
    val layers: List<CutLayer> = emptyList(),
    val audios: List<CutAudio> = emptyList(),
    val updated: Long = System.currentTimeMillis(),
    val ratioAuto: Boolean = true,
    val bg: String = "Black",
    val markers: List<Long> = emptyList(),
) {
    val duration: Long get() = clips.sumOf { it.length }
    fun startOf(index: Int) = clips.take(index).sumOf { it.length }
    fun clipAt(ms: Long): Int {
        var t = 0L
        clips.forEachIndexed { i, c ->
            t += c.length
            if (ms < t) return i
        }
        return clips.lastIndex
    }

    /** Canvas size for a given short edge. */
    fun frame(shortEdge: Int): Pair<Int, Int> {
        val (a, b) = ratio.split(':').map(String::toInt)
        val scale = shortEdge.toDouble() / min(a, b)
        return (a * scale / 2).roundToInt() * 2 to (b * scale / 2).roundToInt() * 2
    }

    val ratioValue: Float get() = ratio.split(':').let { it[0].toFloat() / it[1].toFloat() }

    fun encode(): String = JSONObject().apply {
        put("v", 1); put("id", id); put("title", title); put("ratio", ratio); put("updated", updated); put("ratioAuto", ratioAuto); put("bg", bg)
        put("markers", JSONArray().also { m -> markers.forEach { m.put(it) } })
        put("clips", JSONArray().also { arr -> clips.forEach { c -> arr.put(JSONObject().apply {
            put("id", c.id); put("uri", c.uri); put("image", c.image); put("sourceMs", c.sourceMs)
            put("trimStart", c.trimStart); put("trimEnd", c.trimEnd); put("speed", c.speed.toDouble()); put("volume", c.volume.toDouble())
            put("cropL", c.cropL.toDouble()); put("cropT", c.cropT.toDouble()); put("cropR", c.cropR.toDouble()); put("cropB", c.cropB.toDouble())
            put("rotation", c.rotation); put("mirror", c.mirror); put("fill", c.fill); put("filter", c.filter)
            put("brightness", c.brightness.toDouble()); put("contrast", c.contrast.toDouble()); put("saturation", c.saturation.toDouble())
            put("filterAmount", c.filterAmount.toDouble()); put("fade", c.fade); put("fx", c.fx); put("transition", c.transition)
            put("tx", c.tx.toDouble()); put("ty", c.ty.toDouble()); put("zoom", c.zoom.toDouble()); put("aspect", c.aspect.toDouble())
            put("hue", c.hue.toDouble()); put("temp", c.temp.toDouble()); put("tint", c.tint.toDouble()); put("vignette", c.vignette.toDouble()); put("flipV", c.flipV)
        }) } })
        put("layers", JSONArray().also { arr -> layers.forEach { l -> arr.put(JSONObject().apply {
            put("id", l.id); put("kind", l.kind.name); put("text", l.text); put("uri", l.uri)
            put("start", l.start); put("length", l.length); put("x", l.x.toDouble()); put("y", l.y.toDouble())
            put("size", l.size.toDouble()); put("rotation", l.rotation.toDouble()); put("color", l.color)
            put("opacity", l.opacity.toDouble()); put("bold", l.bold); put("outline", l.outline); put("box", l.box)
            put("font", l.font); put("animIn", l.animIn); put("animOut", l.animOut)
            put("srcStart", l.srcStart); put("sourceMs", l.sourceMs); put("aspect", l.aspect.toDouble())
            put("keys", JSONArray().also { ka -> l.keys.forEach { k -> ka.put(JSONObject().apply {
                put("t", k.t); put("x", k.x.toDouble()); put("y", k.y.toDouble()); put("s", k.scale.toDouble()); put("a", k.alpha.toDouble())
            }) } })
        }) } })
        put("audios", JSONArray().also { arr -> audios.forEach { a -> arr.put(JSONObject().apply {
            put("id", a.id); put("uri", a.uri); put("name", a.name); put("sourceMs", a.sourceMs)
            put("start", a.start); put("trimStart", a.trimStart); put("trimEnd", a.trimEnd)
            put("volume", a.volume.toDouble()); put("fadeIn", a.fadeIn); put("fadeOut", a.fadeOut)
        }) } })
    }.toString()

    companion object {
        fun decode(text: String): CutProject {
            val o = JSONObject(text)
            fun JSONObject.f(k: String, d: Float) = optDouble(k, d.toDouble()).toFloat()
            val clips = o.optJSONArray("clips")?.let { a -> List(a.length()) { i ->
                val c = a.getJSONObject(i)
                val src = c.getLong("sourceMs")
                CutClip(c.getString("id"), c.getString("uri"), c.optBoolean("image"), src,
                    c.optLong("trimStart", 0), c.optLong("trimEnd", src), c.f("speed", 1f), c.f("volume", 1f),
                    c.f("cropL", 0f), c.f("cropT", 0f), c.f("cropR", 0f), c.f("cropB", 0f),
                    c.optInt("rotation"), c.optBoolean("mirror"), c.optBoolean("fill"), c.optString("filter", "None"),
                    c.f("brightness", 0f), c.f("contrast", 0f), c.f("saturation", 0f), c.optBoolean("fade"), c.optString("fx", "None"), c.optString("transition", "None"),
                    c.f("tx", 0f), c.f("ty", 0f), c.f("zoom", 1f), c.f("aspect", 0f),
                    c.f("hue", 0f), c.f("temp", 0f), c.f("tint", 0f), c.f("vignette", 0f), c.optBoolean("flipV"), c.f("filterAmount", 1f))
            } }.orEmpty()
            val layers = o.optJSONArray("layers")?.let { a -> List(a.length()) { i ->
                val l = a.getJSONObject(i)
                CutLayer(l.getString("id"), runCatching { LayerKind.valueOf(l.getString("kind")) }.getOrDefault(LayerKind.TEXT),
                    l.optString("text"), l.optString("uri"), l.getLong("start"), l.optLong("length", 3000),
                    l.f("x", .5f), l.f("y", .5f), l.f("size", .08f), l.f("rotation", 0f), l.optInt("color", -1),
                    l.f("opacity", 1f), l.optBoolean("bold", true), l.optBoolean("outline"), l.optBoolean("box"),
                    l.optString("font", "Sans"), l.optString("animIn", "None"), l.optString("animOut", "None"),
                    l.optJSONArray("keys")?.let { ka -> List(ka.length()) { j -> ka.getJSONObject(j).let { k -> CutKey(k.getLong("t"), k.f("x", .5f), k.f("y", .5f), k.f("s", 1f), k.f("a", 1f)) } } }.orEmpty(),
                    l.optLong("srcStart", 0), l.optLong("sourceMs", 0), l.f("aspect", 1.7778f))
            } }.orEmpty()
            val audios = o.optJSONArray("audios")?.let { a -> List(a.length()) { i ->
                val x = a.getJSONObject(i)
                val src = x.getLong("sourceMs")
                CutAudio(x.getString("id"), x.getString("uri"), x.optString("name", "Audio"), src,
                    x.optLong("start"), x.optLong("trimStart"), x.optLong("trimEnd", src), x.f("volume", 1f),
                    x.optBoolean("fadeIn"), x.optBoolean("fadeOut"))
            } }.orEmpty()
            return CutProject(o.getString("id"), o.optString("title", "Untitled"), o.optString("ratio", "9:16").takeIf { it in cutRatios } ?: "9:16",
                clips, layers, audios, o.optLong("updated", System.currentTimeMillis()), o.optBoolean("ratioAuto", true), o.optString("bg", "Black"),
                o.optJSONArray("markers")?.let { m -> List(m.length()) { m.getLong(it) } }.orEmpty())
        }
    }
}

internal fun cutClock(ms: Long): String {
    val s = ms / 1000
    return String.format(java.util.Locale.US, "%02d:%02d", s / 60, s % 60)
}
internal fun cutClockFine(ms: Long): String = String.format(java.util.Locale.US, "%02d:%02d.%d", ms / 60000, ms / 1000 % 60, ms / 100 % 10)

internal fun cutSeconds(ms: Long): String = String.format(java.util.Locale.US, "%.2f", ms / 1000f)
