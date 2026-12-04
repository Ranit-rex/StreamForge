package app.streamforge.ui

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * Pure scene model + operations. This file deliberately has NO android.* or compose imports so it can be
 * unit-tested on the JVM. SceneStudio.kt is the UI/glue layer on top of it.
 *
 * Z-order convention: the LAST layer in a list is drawn on top.
 * JSON compatibility: the "scenes" preference is read by StreamService as a plain JSON array of scenes,
 * so the wire format only ever gains optional keys; it is never wrapped or renamed.
 */

internal const val SCENE_SCHEMA_VERSION = 4
internal const val MAX_SCENES = 24
internal const val MAX_LAYERS = 40
internal const val MAX_NAME_LENGTH = 40
internal const val MIN_LAYER_WIDTH = .06f
internal const val MIN_LAYER_HEIGHT = .05f
internal const val NO_SELECTION = -1L

internal const val SCALE_STRETCH = "stretch"
internal const val SCALE_FIT = "fit"
internal const val SCALE_FILL = "fill"
internal val SCALE_MODES = listOf(SCALE_STRETCH, SCALE_FIT, SCALE_FILL)

internal const val TRANSITION_CUT = "cut"
internal const val TRANSITION_FADE = "fade"
internal const val TRANSITION_SLIDE = "slide"
internal val TRANSITION_KINDS = listOf(TRANSITION_CUT, TRANSITION_FADE, TRANSITION_SLIDE)

internal data class SceneLayer(
    val id: Long, val name: String, val kind: String, val text: String = "",
    val x: Float = .08f, val y: Float = .08f, val width: Float = .52f, val height: Float = .22f, val opacity: Float = 1f,
    val visible: Boolean = true, val locked: Boolean = false,
    val rotation: Float = 0f, val cropLeft: Float = 0f, val cropTop: Float = 0f, val cropRight: Float = 1f, val cropBottom: Float = 1f,
    val textColor: String = "#FFFFFFFF", val fontFamily: String = "sans-serif", val fontSizeScale: Float = 1f,
    val loop: Boolean = true, val fps: Int = 5, val soundVolume: Float = 1f, val soundMuted: Boolean = false,
    val autoPlay: Boolean = true,
    val cameraFacing: String = "front",
    val flipH: Boolean = false, val flipV: Boolean = false, val scaleMode: String = SCALE_STRETCH,
    val chromaKeyEnabled: Boolean = false, val chromaKeyColor: String = "#00FF00", val chromaKeyThreshold: Float = .22f
)

internal data class SceneModel(val id: Long, val name: String, val layers: List<SceneLayer>)

/** Everything an undo step needs to restore. */
internal data class SceneSnapshot(val scenes: List<SceneModel>, val active: Int, val editing: Int)

internal data class SceneTransition(val kind: String = TRANSITION_FADE, val durationMs: Int = 300) {
    /** Cut is instantaneous whatever duration the user last chose. */
    val effectiveMs: Int get() = if (kind == TRANSITION_CUT) 0 else durationMs
}

internal data class IndexedScenes(val scenes: List<SceneModel>, val index: Int)

// ---------------------------------------------------------------------------------------------
// ids
// ---------------------------------------------------------------------------------------------

/** Strictly increasing, process-unique ids for scenes and layers. */
internal object SceneIds {
    private var last = 0L

    @Synchronized
    fun next(): Long {
        val now = System.currentTimeMillis() * 1000L
        last = if (now > last) now else last + 1L
        return last
    }
}

/** Deterministic id source for tests. */
internal fun sequentialIds(start: Long = 1000L): () -> Long {
    var n = start
    return { n++ }
}

/** Returns an id that is non-zero and not in [seen], and records it in [seen]. Never loops forever. */
internal fun freshId(seen: MutableSet<Long>, gen: () -> Long): Long {
    var id = gen()
    var tries = 0
    while (id == 0L || id in seen) {
        id = if (++tries > 1000) maxOf(seen.maxOrNull() ?: 0L, 0L) + 1L else gen()
    }
    seen.add(id)
    return id
}

// ---------------------------------------------------------------------------------------------
// numbers, names, sanitising
// ---------------------------------------------------------------------------------------------

internal fun Float.finiteOr(default: Float): Float = if (this.isNaN() || this.isInfinite()) default else this

/** Wraps any angle into (-180, 180]. */
internal fun normalizeAngle(degrees: Float): Float {
    var a = degrees.finiteOr(0f) % 360f
    if (a > 180f) a -= 360f
    if (a <= -180f) a += 360f
    return a
}

/** Nearest quarter turn: 0, 90, 180 or -90. */
internal fun snapRotation(degrees: Float): Float =
    normalizeAngle(((degrees.finiteOr(0f) / 90f).roundToInt() * 90).toFloat())

/** Soft magnet toward multiples of 45 degrees while rotating by hand. */
internal fun snapAngleSoft(degrees: Float, threshold: Float = 4f): Float {
    val a = normalizeAngle(degrees)
    val nearest = (a / 45f).roundToInt() * 45f
    return if (abs(a - nearest) <= threshold) normalizeAngle(nearest) else a
}

internal fun normalizeName(raw: String?, fallback: String): String {
    val cleaned = (raw ?: "").trim().replace(Regex("\\s+"), " ").take(MAX_NAME_LENGTH).trim()
    return cleaned.ifBlank { fallback }
}

/** Non-blank, trimmed name that does not collide (case-insensitively) with [existing]; adds " 2", " 3"... */
internal fun uniqueName(raw: String?, fallback: String, existing: Collection<String>): String {
    val base = normalizeName(raw, fallback)
    val taken = existing.map { it.trim().lowercase() }.toSet()
    if (base.lowercase() !in taken) return base
    var n = 2
    while (true) {
        val suffix = " $n"
        val candidate = base.take(MAX_NAME_LENGTH - suffix.length).trimEnd() + suffix
        if (candidate.lowercase() !in taken) return candidate
        n++
    }
}

/** "Intro" -> "Intro copy" -> "Intro copy 2" ... duplicating a copy never stacks "copy copy". */
internal fun copyName(name: String, existing: Collection<String>): String {
    val stripped = name.trim().replace(Regex(" copy( \\d+)?$", RegexOption.IGNORE_CASE), "")
    return uniqueName("$stripped copy", "Copy", existing)
}

internal fun defaultLayerName(kind: String): String = when (kind) {
    "screen" -> "Display Capture"
    "camera" -> "Camera"
    "text" -> "Text"
    "timer" -> "Timer"
    "image" -> "Image"
    "gif" -> "GIF"
    "video" -> "Video"
    "website" -> "Website"
    "background" -> "Background"
    "frame" -> "Frame"
    else -> "Layer"
}

internal data class Bounds(val x: Float, val y: Float, val w: Float, val h: Float)

/** Default position/size when a layer of this kind is added or its transform is reset. */
internal fun defaultBounds(kind: String): Bounds = when (kind) {
    "screen", "background" -> Bounds(0f, 0f, 1f, 1f)
    "frame" -> Bounds(.025f, .04f, .95f, .92f)
    "text" -> Bounds(.08f, .08f, .42f, .16f)
    "camera" -> Bounds(.08f, .08f, .30f, .24f)
    "website" -> Bounds(.08f, .08f, .82f, .46f)
    "timer" -> Bounds(.08f, .08f, .22f, .12f)
    "video" -> Bounds(.12f, .12f, .42f, .32f)
    "image", "gif" -> Bounds(.12f, .12f, .34f, .34f)
    else -> Bounds(.08f, .08f, .52f, .22f)
}

/** Clamps every numeric field to a sane range and repairs names/enums. Idempotent. */
internal fun sanitizeLayer(l: SceneLayer): SceneLayer {
    val w = l.width.finiteOr(.52f).coerceIn(MIN_LAYER_WIDTH, 1f)
    val h = l.height.finiteOr(.22f).coerceIn(MIN_LAYER_HEIGHT, 1f)
    val cropL = l.cropLeft.finiteOr(0f).coerceIn(0f, .95f)
    val cropT = l.cropTop.finiteOr(0f).coerceIn(0f, .95f)
    val cropR = l.cropRight.finiteOr(1f).coerceIn(cropL + .02f, 1f)
    val cropB = l.cropBottom.finiteOr(1f).coerceIn(cropT + .02f, 1f)
    return l.copy(
        name = normalizeName(l.name, defaultLayerName(l.kind)),
        x = l.x.finiteOr(.08f).coerceIn(0f, 1f - w),
        y = l.y.finiteOr(.08f).coerceIn(0f, 1f - h),
        width = w,
        height = h,
        opacity = l.opacity.finiteOr(1f).coerceIn(0f, 1f),
        rotation = normalizeAngle(l.rotation),
        cropLeft = cropL, cropTop = cropT, cropRight = cropR, cropBottom = cropB,
        fontSizeScale = l.fontSizeScale.finiteOr(1f).coerceIn(.5f, 2f),
        fps = l.fps.coerceIn(0, 60),
        soundVolume = l.soundVolume.finiteOr(1f).coerceIn(0f, 1f),
        scaleMode = if (l.scaleMode in SCALE_MODES) l.scaleMode else SCALE_STRETCH,
        cameraFacing = if (l.cameraFacing == "back") "back" else "front",
        chromaKeyColor = if (l.chromaKeyColor.matches(Regex("#[0-9A-Fa-f]{6}"))) l.chromaKeyColor.uppercase() else "#00FF00",
        chromaKeyThreshold = l.chromaKeyThreshold.finiteOr(.22f).coerceIn(.05f, .65f)
    )
}

internal fun defaultScenes(): List<SceneModel> = listOf(
    SceneModel(1L, "Default", listOf(SceneLayer(11L, "Display Capture", "screen", x = 0f, y = 0f, width = 1f, height = 1f, locked = true)))
)

/** Guarantees non-zero ids that are unique across scenes, and unique across layers within each scene. */
internal fun ensureUniqueIds(scenes: List<SceneModel>, idGen: () -> Long = SceneIds::next): List<SceneModel> {
    val seenScenes = HashSet<Long>()
    return scenes.map { scene ->
        val sceneId = if (scene.id != 0L && seenScenes.add(scene.id)) scene.id else freshId(seenScenes, idGen)
        val seenLayers = HashSet<Long>()
        scene.copy(
            id = sceneId,
            layers = scene.layers.map { layer ->
                val layerId = if (layer.id != 0L && seenLayers.add(layer.id)) layer.id else freshId(seenLayers, idGen)
                layer.copy(id = layerId)
            }
        )
    }
}

/**
 * Makes any scene list safe to render/edit: at least one scene, bounded sizes, unique ids,
 * unique non-blank names, clamped layer values. Idempotent.
 */
internal fun sanitizeScenes(scenes: List<SceneModel>, idGen: () -> Long = SceneIds::next): List<SceneModel> {
    val source = scenes.take(MAX_SCENES).ifEmpty { defaultScenes() }
    val sceneNames = ArrayList<String>()
    val cleaned = source.mapIndexed { i, scene ->
        val name = uniqueName(scene.name, "Scene ${i + 1}", sceneNames)
        sceneNames.add(name)
        val layerNames = ArrayList<String>()
        val layers = scene.layers.take(MAX_LAYERS).map { raw ->
            val layer = sanitizeLayer(raw)
            val unique = uniqueName(layer.name, defaultLayerName(layer.kind), layerNames)
            layerNames.add(unique)
            layer.copy(name = unique)
        }
        scene.copy(name = name, layers = layers)
    }
    return ensureUniqueIds(cleaned, idGen)
}

// ---------------------------------------------------------------------------------------------
// JSON persistence
// ---------------------------------------------------------------------------------------------

internal fun encodeScenes(items: List<SceneModel>): String {
    val all = JSONArray()
    items.forEach { scene ->
        val layers = JSONArray()
        scene.layers.forEach { layer ->
            layers.put(JSONObject().apply {
                put("id", layer.id); put("name", layer.name); put("kind", layer.kind)
                put("text", layer.text); put("x", layer.x.toDouble()); put("y", layer.y.toDouble())
                put("width", layer.width.toDouble()); put("height", layer.height.toDouble())
                put("opacity", layer.opacity.toDouble()); put("visible", layer.visible); put("locked", layer.locked)
                put("rotation", layer.rotation.toDouble())
                put("cropLeft", layer.cropLeft.toDouble()); put("cropTop", layer.cropTop.toDouble())
                put("cropRight", layer.cropRight.toDouble()); put("cropBottom", layer.cropBottom.toDouble())
                put("textColor", layer.textColor); put("fontFamily", layer.fontFamily)
                put("fontSizeScale", layer.fontSizeScale.toDouble()); put("loop", layer.loop); put("fps", layer.fps)
                put("soundVolume", layer.soundVolume.toDouble()); put("soundMuted", layer.soundMuted)
                put("autoPlay", layer.autoPlay); put("cameraFacing", layer.cameraFacing)
                put("flipH", layer.flipH); put("flipV", layer.flipV); put("scaleMode", layer.scaleMode)
                put("chromaKeyEnabled", layer.chromaKeyEnabled); put("chromaKeyColor", layer.chromaKeyColor)
                put("chromaKeyThreshold", layer.chromaKeyThreshold.toDouble())
            })
        }
        all.put(JSONObject().apply { put("id", scene.id); put("name", scene.name); put("layers", layers) })
    }
    return all.toString()
}

internal data class DecodeResult(
    val scenes: List<SceneModel>,
    /** True when data was present but unreadable or partly unreadable. */
    val damaged: Boolean,
    /** True when nothing at all could be parsed and defaults were substituted. */
    val failed: Boolean,
    val skippedItems: Int
)

private fun decodeLayer(item: JSONObject): SceneLayer {
    val kind = item.optString("kind", "")
    return SceneLayer(
        id = item.optLong("id", 0L),
        name = item.optString("name", ""),
        kind = kind,
        text = item.optString("text", ""),
        x = item.optDouble("x", .08).toFloat(),
        y = item.optDouble("y", .08).toFloat(),
        width = item.optDouble("width", .52).toFloat(),
        height = item.optDouble("height", .22).toFloat(),
        opacity = item.optDouble("opacity", 1.0).toFloat(),
        visible = item.optBoolean("visible", true),
        locked = item.optBoolean("locked", false),
        rotation = item.optDouble("rotation", 0.0).toFloat(),
        cropLeft = item.optDouble("cropLeft", 0.0).toFloat(),
        cropTop = item.optDouble("cropTop", 0.0).toFloat(),
        cropRight = item.optDouble("cropRight", 1.0).toFloat(),
        cropBottom = item.optDouble("cropBottom", 1.0).toFloat(),
        textColor = item.optString("textColor", "#FFFFFFFF"),
        fontFamily = item.optString("fontFamily", "sans-serif"),
        fontSizeScale = item.optDouble("fontSizeScale", 1.0).toFloat(),
        loop = item.optBoolean("loop", true),
        fps = item.optInt("fps", if (kind == "video") 0 else 5),
        soundVolume = item.optDouble("soundVolume", 1.0).toFloat(),
        soundMuted = item.optBoolean("soundMuted", false),
        autoPlay = item.optBoolean("autoPlay", true),
        cameraFacing = item.optString("cameraFacing", "front"),
        flipH = item.optBoolean("flipH", false),
        flipV = item.optBoolean("flipV", false),
        scaleMode = item.optString("scaleMode", SCALE_STRETCH),
        chromaKeyEnabled = item.optBoolean("chromaKeyEnabled", false),
        chromaKeyColor = item.optString("chromaKeyColor", "#00FF00"),
        chromaKeyThreshold = item.optDouble("chromaKeyThreshold", .22).toFloat()
    )
}

/**
 * Never throws. A bad scene or layer is skipped instead of losing the whole project; a payload that
 * cannot be parsed at all yields the default project with failed = true. Blank input is a fresh install
 * (defaults, not damaged). Accepts either a bare array or {"scenes":[...]}.
 */
internal fun decodeScenes(raw: String?, idGen: () -> Long = SceneIds::next): DecodeResult {
    val text = (raw ?: "").trim()
    if (text.isEmpty()) return DecodeResult(sanitizeScenes(emptyList(), idGen), damaged = false, failed = false, skippedItems = 0)
    val array: JSONArray = try {
        if (text.startsWith("{")) JSONObject(text).getJSONArray("scenes") else JSONArray(text)
    } catch (e: Exception) {
        return DecodeResult(sanitizeScenes(emptyList(), idGen), damaged = true, failed = true, skippedItems = 0)
    }
    var skipped = 0
    val scenes = ArrayList<SceneModel>()
    for (i in 0 until array.length()) {
        val sceneJson = array.optJSONObject(i)
        if (sceneJson == null) { skipped++; continue }
        val layersJson = sceneJson.optJSONArray("layers") ?: JSONArray()
        val layers = ArrayList<SceneLayer>()
        for (j in 0 until layersJson.length()) {
            val item = layersJson.optJSONObject(j)
            if (item == null) { skipped++; continue }
            try {
                layers.add(decodeLayer(item))
            } catch (e: Exception) {
                skipped++
            }
        }
        scenes.add(SceneModel(sceneJson.optLong("id", i + 1L), sceneJson.optString("name", ""), layers))
    }
    return DecodeResult(sanitizeScenes(scenes, idGen), damaged = skipped > 0, failed = false, skippedItems = skipped)
}

/**
 * Upgrades older saves. [fromVersion] is the stored schema version (or the legacy layout version for
 * saves from before schema versions existed). Always ends with [sanitizeScenes].
 */
internal fun migrateScenes(
    scenes: List<SceneModel>,
    fromVersion: Int,
    migrateVideoFps: Boolean,
    idGen: () -> Long = SceneIds::next
): List<SceneModel> {
    var result = scenes
    if (fromVersion < 2 || migrateVideoFps) {
        result = result.map { scene ->
            scene.copy(layers = scene.layers.map { layer ->
                when {
                    layer.kind == "video" && migrateVideoFps -> layer.copy(fps = 0)
                    fromVersion < 2 && layer.kind == "screen" -> layer.copy(x = 0f, y = 0f, width = 1f, height = 1f)
                    fromVersion < 2 && layer.kind == "text" -> layer.copy(width = .42f, height = .16f)
                    fromVersion < 2 && layer.kind == "camera" -> layer.copy(width = .30f, height = .24f)
                    fromVersion < 2 && layer.kind == "image" -> layer.copy(width = .34f, height = .34f)
                    else -> layer
                }
            })
        }
    }
    if (fromVersion < 3 && result.map { it.name } == listOf("Starting Soon", "Gameplay", "BRB", "Ending")) {
        result = defaultScenes()
    }
    return sanitizeScenes(result, idGen)
}

// ---------------------------------------------------------------------------------------------
// scene list operations
// ---------------------------------------------------------------------------------------------

internal fun safeIndex(i: Int, size: Int): Int = if (size <= 0) 0 else i.coerceIn(0, size - 1)

internal fun canAddScene(scenes: List<SceneModel>): Boolean = scenes.size < MAX_SCENES

/** Appends [scene] with a unique name. Returns the list unchanged when at the scene limit. */
internal fun appendScene(scenes: List<SceneModel>, scene: SceneModel): List<SceneModel> {
    if (!canAddScene(scenes)) return scenes
    val name = uniqueName(scene.name, "Scene ${scenes.size + 1}", scenes.map { it.name })
    return scenes + scene.copy(name = name)
}

/** Inserts a deep copy right after [index] and returns the list with the copy's index. */
internal fun duplicateScene(scenes: List<SceneModel>, index: Int, idGen: () -> Long = SceneIds::next): IndexedScenes {
    if (scenes.isEmpty() || index !in scenes.indices || !canAddScene(scenes)) {
        return IndexedScenes(scenes, safeIndex(index, scenes.size))
    }
    val source = scenes[index]
    val usedSceneIds = scenes.map { it.id }.toMutableSet()
    val newSceneId = freshId(usedSceneIds, idGen)
    val usedLayerIds = HashSet<Long>()
    val layers = source.layers.map { it.copy(id = freshId(usedLayerIds, idGen)) }
    val copy = SceneModel(newSceneId, copyName(source.name, scenes.map { it.name }), layers)
    val out = scenes.toMutableList()
    out.add(index + 1, copy)
    return IndexedScenes(out, index + 1)
}

/** Removes a scene. The last remaining scene can never be deleted. */
internal fun deleteScene(scenes: List<SceneModel>, index: Int): List<SceneModel> =
    if (scenes.size <= 1 || index !in scenes.indices) scenes else scenes.filterIndexed { i, _ -> i != index }

/** Where a pointer (active/editing index) should land after scene [deleted] was removed. */
internal fun indexAfterDelete(current: Int, deleted: Int, newSize: Int): Int {
    if (newSize <= 0) return 0
    val next = when {
        current > deleted -> current - 1
        current == deleted -> deleted - 1
        else -> current
    }
    return next.coerceIn(0, newSize - 1)
}

internal fun <T> moveItem(list: List<T>, from: Int, to: Int): List<T> {
    if (from !in list.indices) return list
    val target = to.coerceIn(0, list.lastIndex)
    if (target == from) return list
    val out = list.toMutableList()
    val item = out.removeAt(from)
    out.add(target, item)
    return out
}

/** Where a pointer should land after the item at [from] moved to [to] (already clamped). */
internal fun indexAfterMove(current: Int, from: Int, to: Int): Int = when {
    current == from -> to
    from < to && current in (from + 1)..to -> current - 1
    from > to && current in to until from -> current + 1
    else -> current
}

/** Moves a scene and fixes up the pointer [current] so it keeps following the same scene. */
internal fun moveScene(scenes: List<SceneModel>, from: Int, to: Int, current: Int): IndexedScenes {
    if (from !in scenes.indices) return IndexedScenes(scenes, safeIndex(current, scenes.size))
    val target = to.coerceIn(0, scenes.lastIndex)
    return IndexedScenes(moveItem(scenes, from, target), safeIndex(indexAfterMove(current, from, target), scenes.size))
}

/** Renames with a unique, non-blank name. A blank or colliding input never produces a duplicate. */
internal fun renameScene(scenes: List<SceneModel>, index: Int, raw: String): List<SceneModel> {
    if (index !in scenes.indices) return scenes
    val others = scenes.filterIndexed { i, _ -> i != index }.map { it.name }
    val name = uniqueName(raw, scenes[index].name, others)
    return scenes.mapIndexed { i, s -> if (i == index) s.copy(name = name) else s }
}

internal fun sceneVideoUris(scene: SceneModel?): Set<String> =
    scene?.layers?.filter { it.kind == "video" && it.text.isNotBlank() }?.map { it.text }?.toSet().orEmpty()

internal fun allVideoUris(scenes: List<SceneModel>): Set<String> = scenes.flatMap { sceneVideoUris(it) }.toSet()

// ---------------------------------------------------------------------------------------------
// layer operations
// ---------------------------------------------------------------------------------------------

internal enum class LayerOrder { Forward, Backward, Front, Back }

/** Forward = toward the top of the stack (end of the list). */
internal fun reorderLayer(layers: List<SceneLayer>, id: Long, order: LayerOrder): List<SceneLayer> {
    val from = layers.indexOfFirst { it.id == id }
    if (from < 0) return layers
    val to = when (order) {
        LayerOrder.Forward -> from + 1
        LayerOrder.Backward -> from - 1
        LayerOrder.Front -> layers.lastIndex
        LayerOrder.Back -> 0
    }
    return moveItem(layers, from, to)
}

internal fun deleteLayer(layers: List<SceneLayer>, id: Long): List<SceneLayer> = layers.filterNot { it.id == id }

/** Keeps the selection only if that layer still exists. */
internal fun fixSelection(layers: List<SceneLayer>, selectedId: Long): Long =
    if (layers.any { it.id == selectedId }) selectedId else NO_SELECTION

internal fun canAddLayer(layers: List<SceneLayer>): Boolean = layers.size < MAX_LAYERS

/** Appends a layer with a unique name and id. Returns the list unchanged at the layer limit. */
internal fun appendLayer(layers: List<SceneLayer>, layer: SceneLayer, idGen: () -> Long = SceneIds::next): List<SceneLayer> {
    if (!canAddLayer(layers)) return layers
    val seen = layers.map { it.id }.toMutableSet()
    val id = if (layer.id != 0L && layer.id !in seen) layer.id else freshId(seen, idGen)
    val name = uniqueName(layer.name, defaultLayerName(layer.kind), layers.map { it.name })
    return layers + sanitizeLayer(layer.copy(id = id, name = name))
}

/** Inserts a copy just above the original, nudged so it is visibly a copy. Returns the new layer's id. */
internal fun duplicateLayer(layers: List<SceneLayer>, id: Long, idGen: () -> Long = SceneIds::next): Pair<List<SceneLayer>, Long?> {
    val index = layers.indexOfFirst { it.id == id }
    if (index < 0 || !canAddLayer(layers)) return layers to null
    val source = layers[index]
    val seen = layers.map { it.id }.toMutableSet()
    val newId = freshId(seen, idGen)
    val copy = sanitizeLayer(
        source.copy(
            id = newId,
            name = copyName(source.name, layers.map { it.name }),
            x = source.x + .03f,
            y = source.y + .03f,
            locked = false
        )
    )
    val out = layers.toMutableList()
    out.add(index + 1, copy)
    return out to newId
}

internal fun renameLayer(layers: List<SceneLayer>, id: Long, raw: String): List<SceneLayer> {
    val target = layers.firstOrNull { it.id == id } ?: return layers
    val others = layers.filter { it.id != id }.map { it.name }
    val name = uniqueName(raw, target.name, others)
    return layers.map { if (it.id == id) it.copy(name = name) else it }
}

internal fun flipLayer(layer: SceneLayer, horizontal: Boolean): SceneLayer =
    if (horizontal) layer.copy(flipH = !layer.flipH) else layer.copy(flipV = !layer.flipV)

internal fun rotateLayer90(layer: SceneLayer, clockwise: Boolean = true): SceneLayer =
    layer.copy(rotation = normalizeAngle(snapRotation(layer.rotation) + if (clockwise) 90f else -90f))

internal fun nudgeLayer(layer: SceneLayer, dx: Float, dy: Float): SceneLayer =
    sanitizeLayer(layer.copy(x = layer.x + dx, y = layer.y + dy))

internal enum class Align { Left, CenterH, Right, Top, CenterV, Bottom }

internal fun alignLayer(layer: SceneLayer, align: Align): SceneLayer = when (align) {
    Align.Left -> layer.copy(x = 0f)
    Align.CenterH -> layer.copy(x = (1f - layer.width) / 2f)
    Align.Right -> layer.copy(x = 1f - layer.width)
    Align.Top -> layer.copy(y = 0f)
    Align.CenterV -> layer.copy(y = (1f - layer.height) / 2f)
    Align.Bottom -> layer.copy(y = 1f - layer.height)
}

internal fun centerLayer(layer: SceneLayer): SceneLayer = alignLayer(alignLayer(layer, Align.CenterH), Align.CenterV)

internal fun resetTransform(layer: SceneLayer): SceneLayer {
    val d = defaultBounds(layer.kind)
    return layer.copy(
        x = d.x, y = d.y, width = d.w, height = d.h,
        rotation = 0f, flipH = false, flipV = false, opacity = 1f,
        cropLeft = 0f, cropTop = 0f, cropRight = 1f, cropBottom = 1f, scaleMode = SCALE_STRETCH
    )
}

/** Resize a graphic around its centre while keeping it inside the scene canvas. */
internal fun scaleLayer(layer: SceneLayer, factor: Float): SceneLayer {
    val safeFactor = factor.finiteOr(1f).coerceIn(.5f, 1.5f)
    val width = (layer.width * safeFactor).coerceIn(MIN_LAYER_WIDTH, 1f)
    val height = (layer.height * safeFactor).coerceIn(MIN_LAYER_HEIGHT, 1f)
    val centerX = layer.x + layer.width / 2f
    val centerY = layer.y + layer.height / 2f
    return layer.copy(
        x = (centerX - width / 2f).coerceIn(0f, 1f - width),
        y = (centerY - height / 2f).coerceIn(0f, 1f - height),
        width = width,
        height = height,
        fontSizeScale = if (layer.kind == "text" || layer.kind == "timer")
            (layer.fontSizeScale * safeFactor).coerceIn(.5f, 2f) else layer.fontSizeScale
    )
}

/** Restore every editable graphic property while preserving the user's text and media source. */
internal fun resetGraphicSettings(layer: SceneLayer): SceneLayer = resetTransform(layer).copy(
    locked = layer.kind == "screen",
    visible = true,
    textColor = "#FFFFFFFF",
    fontFamily = "sans-serif",
    fontSizeScale = 1f,
    loop = true,
    fps = if (layer.kind == "video") 0 else 5,
    soundVolume = 1f,
    soundMuted = false,
    autoPlay = true,
    cameraFacing = "front",
    chromaKeyEnabled = false,
    chromaKeyColor = "#00FF00",
    chromaKeyThreshold = .22f
)

/** Topmost visible, unlocked layer containing the normalised point (0..1). */
internal fun hitTest(layers: List<SceneLayer>, nx: Float, ny: Float): SceneLayer? =
    layers.asReversed().firstOrNull {
        !it.locked && it.visible && nx >= it.x && nx <= it.x + it.width && ny >= it.y && ny <= it.y + it.height
    }

// ---------------------------------------------------------------------------------------------
// snapping
// ---------------------------------------------------------------------------------------------

internal data class SnapResult(val x: Float, val y: Float, val guideX: Float?, val guideY: Float?)

private fun snapAxis(start: Float, size: Float, targets: List<Float>, threshold: Float): Pair<Float, Float?> {
    var bestDelta = 0f
    var bestTarget: Float? = null
    var bestAbs = Float.MAX_VALUE
    val anchors = floatArrayOf(start, start + size / 2f, start + size)
    for (target in targets) {
        for (anchor in anchors) {
            val delta = target - anchor
            val distance = abs(delta)
            if (distance <= threshold && distance < bestAbs) {
                bestAbs = distance
                bestDelta = delta
                bestTarget = target
            }
        }
    }
    return (start + bestDelta) to bestTarget
}

/** Guide lines: canvas edges and centre, plus the edges and centres of other visible layers. */
internal fun snapTargets(others: List<SceneLayer>, horizontal: Boolean, includeCanvas: Boolean = true): List<Float> {
    val out = ArrayList<Float>()
    if (includeCanvas) { out.add(0f); out.add(.5f); out.add(1f) }
    others.filter { it.visible }.forEach {
        if (horizontal) { out.add(it.x); out.add(it.x + it.width / 2f); out.add(it.x + it.width) }
        else { out.add(it.y); out.add(it.y + it.height / 2f); out.add(it.y + it.height) }
    }
    return out
}

/**
 * Snaps a moving box (left/centre/right and top/middle/bottom anchors) to the nearest guide within
 * [threshold] (normalised units). Pass the RAW, un-snapped position each frame so dragging can escape a snap.
 */
internal fun snapMove(
    x: Float, y: Float, w: Float, h: Float,
    others: List<SceneLayer>,
    threshold: Float = .012f,
    includeCanvas: Boolean = true
): SnapResult {
    val (sx, gx) = snapAxis(x, w, snapTargets(others, true, includeCanvas), threshold)
    val (sy, gy) = snapAxis(y, h, snapTargets(others, false, includeCanvas), threshold)
    return SnapResult(sx.coerceIn(0f, (1f - w).coerceAtLeast(0f)), sy.coerceIn(0f, (1f - h).coerceAtLeast(0f)), gx, gy)
}

/** Snaps a single edge value (used while resizing) to the nearest target within [threshold]. */
internal fun snapValue(value: Float, targets: List<Float>, threshold: Float = .012f): Float {
    var best = value
    var bestAbs = Float.MAX_VALUE
    for (t in targets) {
        val d = abs(t - value)
        if (d <= threshold && d < bestAbs) { bestAbs = d; best = t }
    }
    return best
}

// ---------------------------------------------------------------------------------------------
// scale modes (fit / fill / stretch)
// ---------------------------------------------------------------------------------------------

internal data class ScaleResult(
    val srcL: Float, val srcT: Float, val srcR: Float, val srcB: Float,
    val dstL: Float, val dstT: Float, val dstR: Float, val dstB: Float
)

/**
 * Source coordinates are relative to the (already cropped) source of size [srcW] x [srcH].
 * fit = whole image visible, letterboxed; fill = destination fully covered, source cropped; stretch = distort.
 */
internal fun computeScale(
    srcW: Float, srcH: Float,
    dstL: Float, dstT: Float, dstR: Float, dstB: Float,
    mode: String
): ScaleResult {
    val dw = dstR - dstL
    val dh = dstB - dstT
    val plain = ScaleResult(0f, 0f, srcW, srcH, dstL, dstT, dstR, dstB)
    if (srcW <= 0f || srcH <= 0f || dw <= 0f || dh <= 0f) return plain
    return when (mode) {
        SCALE_FIT -> {
            val s = minOf(dw / srcW, dh / srcH)
            val w = srcW * s
            val h = srcH * s
            val l = dstL + (dw - w) / 2f
            val t = dstT + (dh - h) / 2f
            ScaleResult(0f, 0f, srcW, srcH, l, t, l + w, t + h)
        }
        SCALE_FILL -> {
            val s = maxOf(dw / srcW, dh / srcH)
            val visibleW = dw / s
            val visibleH = dh / s
            val l = (srcW - visibleW) / 2f
            val t = (srcH - visibleH) / 2f
            ScaleResult(l, t, l + visibleW, t + visibleH, dstL, dstT, dstR, dstB)
        }
        else -> plain
    }
}

// ---------------------------------------------------------------------------------------------
// transitions
// ---------------------------------------------------------------------------------------------

internal fun normalizeTransition(kind: String?, durationMs: Int): SceneTransition =
    SceneTransition(if (kind != null && kind in TRANSITION_KINDS) kind else TRANSITION_FADE, durationMs.coerceIn(100, 2000))

/** Smoothstep progress 0..1. A zero/negative duration completes immediately. */
internal fun transitionProgress(elapsedMs: Long, durationMs: Int): Float {
    if (durationMs <= 0) return 1f
    val t = (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

// ---------------------------------------------------------------------------------------------
// templates
// ---------------------------------------------------------------------------------------------

internal enum class SceneTemplate(val label: String, val hint: String) {
    GameplayFacecam("Gameplay + facecam", "Game capture with your camera in the corner"),
    JustChatting("Just chatting", "Big camera with a title"),
    StartingSoon("Starting soon", "Countdown-style title screen"),
    BeRightBack("Be right back", "Break screen"),
    FullScreen("Full screen game", "Game capture only")
}

internal fun buildOverlayScene(
    sceneName: String, title: String, subtitle: String, withBackground: Boolean,
    existing: List<SceneModel>, idGen: () -> Long = SceneIds::next
): SceneModel {
    val seen = HashSet<Long>()
    val layers = listOfNotNull(
        if (withBackground) SceneLayer(freshId(seen, idGen), "Gradient background", "background", sceneName, 0f, 0f, 1f, 1f, locked = true) else null,
        SceneLayer(freshId(seen, idGen), "Neon frame", "frame", "", .025f, .04f, .95f, .92f),
        SceneLayer(freshId(seen, idGen), "Main title", "text", title, .10f, .40f, .80f, .16f),
        SceneLayer(freshId(seen, idGen), "Subtitle", "text", subtitle, .14f, .57f, .72f, .10f)
    )
    val usedSceneIds = existing.map { it.id }.toMutableSet()
    return SceneModel(freshId(usedSceneIds, idGen), uniqueName(sceneName, "Scene", existing.map { it.name }), layers)
}

internal fun buildTemplate(template: SceneTemplate, existing: List<SceneModel>, idGen: () -> Long = SceneIds::next): SceneModel {
    val seen = HashSet<Long>()
    val sceneName = uniqueName(template.label, "Scene", existing.map { it.name })
    val usedSceneIds = existing.map { it.id }.toMutableSet()
    val sceneId = freshId(usedSceneIds, idGen)
    val layers: List<SceneLayer> = when (template) {
        SceneTemplate.GameplayFacecam -> listOf(
            SceneLayer(freshId(seen, idGen), "Display Capture", "screen", "", 0f, 0f, 1f, 1f, locked = true),
            SceneLayer(freshId(seen, idGen), "Facecam", "camera", "", .70f, .64f, .27f, .32f)
        )
        SceneTemplate.JustChatting -> listOf(
            SceneLayer(freshId(seen, idGen), "Gradient background", "background", sceneName, 0f, 0f, 1f, 1f, locked = true),
            SceneLayer(freshId(seen, idGen), "Camera", "camera", "", .04f, .12f, .56f, .76f),
            SceneLayer(freshId(seen, idGen), "Title", "text", "JUST CHATTING", .64f, .30f, .32f, .16f),
            SceneLayer(freshId(seen, idGen), "Subtitle", "text", "Say hi in chat", .64f, .48f, .32f, .10f)
        )
        SceneTemplate.StartingSoon ->
            return buildOverlayScene(template.label, "STREAM STARTING SOON", "Thanks for waiting · We will be live shortly", true, existing, idGen)
        SceneTemplate.BeRightBack ->
            return buildOverlayScene(template.label, "BE RIGHT BACK", "Taking a short break · Stay tuned", true, existing, idGen)
        SceneTemplate.FullScreen -> listOf(
            SceneLayer(freshId(seen, idGen), "Display Capture", "screen", "", 0f, 0f, 1f, 1f, locked = true)
        )
    }
    return SceneModel(sceneId, sceneName, layers)
}

// ---------------------------------------------------------------------------------------------
// undo / redo
// ---------------------------------------------------------------------------------------------

/** Bounded undo/redo history of immutable snapshots. */
internal class UndoStack<T>(private val limit: Int = 50) {
    private val undoList = ArrayList<T>()
    private val redoList = ArrayList<T>()

    fun canUndo(): Boolean = undoList.isNotEmpty()
    fun canRedo(): Boolean = redoList.isNotEmpty()
    val undoSize: Int get() = undoList.size
    val redoSize: Int get() = redoList.size

    /** Records an edit. No-ops (before == after) are ignored; a real edit clears the redo branch. */
    fun commit(before: T, after: T) {
        if (before == after) return
        undoList.add(before)
        while (undoList.size > limit) undoList.removeAt(0)
        redoList.clear()
    }

    /** Returns the state to restore, or null if there is nothing to undo. [current] becomes redoable. */
    fun undo(current: T): T? {
        if (undoList.isEmpty()) return null
        val previous = undoList.removeAt(undoList.size - 1)
        redoList.add(current)
        while (redoList.size > limit) redoList.removeAt(0)
        return previous
    }

    fun redo(current: T): T? {
        if (redoList.isEmpty()) return null
        val next = redoList.removeAt(redoList.size - 1)
        undoList.add(current)
        while (undoList.size > limit) undoList.removeAt(0)
        return next
    }

    fun clear() {
        undoList.clear()
        redoList.clear()
    }
}
