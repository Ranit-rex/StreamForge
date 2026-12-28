package app.streamforge.ui

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

internal val cutBg = Color(0xFF1B1C20)
internal val cutPanel = Color(0xFF1B1C20)
internal val cutPanelHigh = Color(0xFF2C2E36)
internal val cutText = Color(0xFFF2F3F7)
internal val cutMuted = Color(0xFF8F93A1)
internal val cutAccent = Color(0xFF1F7CFF)
internal val cutYellow = Color(0xFFFFD21F)
private val cutRow = Color(0xFF2A2C33)
internal val cutPink = Color(0xFFFF6B9A)
internal val cutGreen = Color(0xFF3DD68C)

private object CutThumbs {
    val cache = LruCache<String, Bitmap>(120)
}

private const val RowGap = 4
private val ClipHeight = 40.dp
private val RowHeight = 22.dp
private val WaveHeight = 14.dp
private const val MaxItemPx = 60_000f   // Compose cannot lay out a node wider than ~262k px

/** Greedy lane assignment so overlapping layers/audio sit on their own rows. */
private fun <T> lanes(items: List<T>, start: (T) -> Long, end: (T) -> Long): List<List<T>> {
    val out = mutableListOf<MutableList<T>>()
    for (item in items.sortedBy(start)) {
        val lane = out.firstOrNull { l -> end(l.last()) <= start(item) } ?: mutableListOf<T>().also { out.add(it) }
        lane.add(item)
    }
    return out
}

internal class CutTimelineActions(
    val addMusic: () -> Unit, val addText: () -> Unit, val addOverlay: () -> Unit,
    val addClip: () -> Unit, val toggleMute: () -> Unit, val muted: Boolean,
)

@Composable
private fun RowAdd(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, plus: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.padding(horizontal = 4.dp).height(20.dp).width(if (plus) 42.dp else 26.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xF2FFFFFF)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            androidx.compose.material3.Icon(icon, label, tint = Color.Black, modifier = Modifier.size(14.dp))
            if (plus) androidx.compose.material3.Icon(Icons.Outlined.Add, null, tint = Color.Black, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
private fun Placeholder(text: String, originX: Float, width: Int, onClick: () -> Unit) {
    val density = LocalDensity.current
    val w = (width - originX + 400f).coerceIn(0f, 4000f)
    Box(
        Modifier.offset { IntOffset(originX.roundToInt() + 6, 0) }.wrapContentWidth(unbounded = true, align = Alignment.Start).requiredWidth(with(density) { w.toDp() }).fillMaxHeight()
            .clip(RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)).background(cutRow).clickable(onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) { Text(text, color = Color(0xFF8C909C), fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp), maxLines = 1) }
}

@Composable
internal fun CutTimeline(session: CutSession, actions: CutTimelineActions, modifier: Modifier = Modifier) {
    val project = session.project
    var pxPerMs by remember { mutableFloatStateOf(0.09f) }
    var width by remember { mutableIntStateOf(0) }
    val slop = LocalViewConfiguration.current.touchSlop
    val density = LocalDensity.current
    val total = max(project.duration, 1000L)
    val scope = rememberCoroutineScope()
    var fling by remember { mutableStateOf<Job?>(null) }
    fun release(velocityX: Float) {
        // Finger velocity (px/s) -> timeline speed (ms/s), then let it coast and slow down like a list.
        val msPerSecond = -velocityX / pxPerMs
        if (abs(msPerSecond) < 200f) { session.settle(); return }
        fling = scope.launch {
            AnimationState(initialValue = session.position.toFloat(), initialVelocity = msPerSecond)
                .animateDecay(exponentialDecay(frictionMultiplier = 1.4f)) {
                    session.scrub(value.toLong())
                    if (value <= 0f || value >= session.project.duration - 1f) cancelAnimation()
                }
            session.settle()
        }
    }

    Box(
        modifier.fillMaxWidth().onSizeChanged { width = it.width }
            .pointerInput(Unit) { detectTapGestures { session.select(CutSel.NONE) } }
            .pointerInput(Unit) {
                // Two fingers anywhere on the timeline zoom it (watched first, so rows and blocks never swallow the pinch).
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        if (ev.changes.count { it.pressed } >= 2) {
                            fling?.cancel()
                            val z = ev.calculateZoom()
                            if (z != 1f) pxPerMs = (pxPerMs * z).coerceIn(0.012f, 0.6f)
                            ev.changes.forEach { it.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fling?.cancel()
                    val tracker = VelocityTracker()
                    tracker.addPointerInputChange(down)
                    var passed = false
                    var pinching = false
                    var acc = Offset.Zero
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) break
                        val count = event.changes.count { it.pressed }
                        if (count >= 2) {
                            pinching = true
                            event.changes.forEach { it.consume() }
                        } else if (!pinching) {
                            if (event.changes.any { it.isConsumed }) break
                            val pan = event.calculatePan()
                            acc += pan
                            if (!passed) {
                                if (abs(acc.x) > slop && abs(acc.x) > abs(acc.y)) passed = true
                                else if (abs(acc.y) > slop) break
                            }
                            if (passed) {
                                event.changes.forEach { tracker.addPointerInputChange(it) }
                                session.scrub(session.position - (pan.x / pxPerMs).toLong())
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                    if (passed && !pinching) release(tracker.calculateVelocity().x) else session.settle()
                }
            },
    ) {
        val centre = width / 2f
        fun xOf(ms: Long) = centre + (ms - session.position) * pxPerMs
        // The add button sits right after the last item of its row and scrolls with it; it only sticks at the right edge while the end is off screen.
        val addPx = with(density) { 54.dp.toPx() }
        fun endX(endMs: Long?): Int = (if (endMs == null) xOf(0) else xOf(endMs)).roundToInt().coerceAtMost((width - addPx.toInt()).coerceAtLeast(0)) + 4
        fun wOf(ms: Long) = with(density) { (ms * pxPerMs).coerceIn(2f, MaxItemPx).toDp() }
        fun visible(startMs: Long, lengthMs: Long): Boolean {
            val x = xOf(startMs)
            return x < width + 80 && x + lengthMs * pxPerMs > -80
        }

        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(RowGap.dp),
            ) {
                // Music
                val musicLanes = lanes(project.audios, { it.start }, { it.end })
                (if (musicLanes.isEmpty()) listOf(emptyList<CutAudio>()) else musicLanes).forEachIndexed { i, lane ->
                    Box(Modifier.fillMaxWidth().height(RowHeight)) {
                        if (musicLanes.isEmpty()) Placeholder("Tap to add music", xOf(0) + addPx, width, actions.addMusic)
                        lane.forEach { a -> if (visible(a.start, a.length)) AudioBlock(session, a, pxPerMs, xOf(a.start), wOf(a.length)) }
                        if (i == 0) RowAdd(Icons.Outlined.MusicNote, "Add music", Modifier.offset { IntOffset(endX(lane.maxOfOrNull { it.end }), 0) }, onClick = actions.addMusic)
                    }
                }
                // Text / subtitles
                val textLanes = lanes(project.layers.filter { it.kind == LayerKind.TEXT }, { it.start }, { it.end })
                (if (textLanes.isEmpty()) listOf(emptyList<CutLayer>()) else textLanes).forEachIndexed { i, lane ->
                    Box(Modifier.fillMaxWidth().height(RowHeight)) {
                        if (textLanes.isEmpty()) Placeholder("Tap to add subtitle", xOf(0) + addPx, width, actions.addText)
                        lane.forEach { l -> if (visible(l.start, l.length)) LayerBlock(session, l, pxPerMs, xOf(l.start), wOf(l.length)) }
                        if (i == 0) RowAdd(Icons.Outlined.TextFields, "Add text", Modifier.offset { IntOffset(endX(lane.maxOfOrNull { it.end }), 0) }, onClick = actions.addText)
                    }
                }
                // Stickers and photo overlays
                val allOverlayLanes = lanes(project.layers.filter { it.kind != LayerKind.TEXT }, { it.start }, { it.end })
                // Many overlays would fill the screen with rows; fold them into one row until the user expands them.
                val folded = allOverlayLanes.size > 2 && !session.overlaysExpanded
                val overlayLanes = if (folded) listOf(allOverlayLanes.flatten()) else allOverlayLanes
                if (allOverlayLanes.size > 2) Box(Modifier.fillMaxWidth().height(22.dp)) {
                    val count = allOverlayLanes.sumOf { it.size }
                    Text(if (folded) "▸ ${count} overlays · tap to expand" else "▾ Collapse overlays", color = cutAccent, fontSize = 12.sp,
                        modifier = Modifier.offset { IntOffset(xOf(0).roundToInt() + addPx.roundToInt(), 0) }
                            .clip(RoundedCornerShape(8.dp)).clickable { session.overlaysExpanded = !session.overlaysExpanded }.padding(horizontal = 8.dp, vertical = 3.dp))
                }
                (if (overlayLanes.isEmpty()) listOf(emptyList<CutLayer>()) else overlayLanes).forEachIndexed { i, lane ->
                    Box(Modifier.fillMaxWidth().height(RowHeight)) {
                        if (overlayLanes.isEmpty()) Placeholder("Tap to add sticker, video or photo", xOf(0) + addPx, width, actions.addOverlay)
                        lane.forEach { l -> if (visible(l.start, l.length)) LayerBlock(session, l, pxPerMs, xOf(l.start), wOf(l.length)) }
                        if (i == 0) RowAdd(Icons.Outlined.Layers, "Add sticker or overlay", Modifier.offset { IntOffset(endX(lane.maxOfOrNull { it.end }), 0) }, onClick = actions.addOverlay)
                    }
                }
                // Main video track
                Box(Modifier.fillMaxWidth().height(ClipHeight)) {
                    var start = 0L
                    project.clips.forEachIndexed { i, clip ->
                        val begin = start
                        start += clip.length
                        if (visible(begin, clip.length)) ClipBlock(session, clip, i, pxPerMs, xOf(begin), wOf(clip.length), begin)
                    }
                    if (project.clips.isNotEmpty()) {
                        Box(Modifier.offset { IntOffset(xOf(total).roundToInt() + 8, 0) }.size(width = 3.dp, height = ClipHeight)
                            .background(cutPanelHigh, RoundedCornerShape(2.dp)))
                    }
                    RowAdd(Icons.Outlined.Videocam, "Add clip", Modifier.offset { IntOffset(endX(total) + 6, 0) }, onClick = actions.addClip)
                }
                // Sound of the video track
                Box(Modifier.fillMaxWidth().height(WaveHeight)) {
                    var start = 0L
                    project.clips.forEach { clip ->
                        val begin = start
                        start += clip.length
                        if (!clip.image && visible(begin, clip.length)) ClipWave(clip, xOf(begin), wOf(clip.length))
                    }
                    RowAdd(if (actions.muted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp, "Mute video sound", Modifier.align(Alignment.CenterStart), plus = false, onClick = actions.toggleMute)
                }
            }
            Ruler(session, pxPerMs, centre)
        }
        // Fixed playhead.
        Box(Modifier.align(Alignment.TopCenter).fillMaxHeight().width(2.dp).background(Color.White))
    }
}

@Composable
private fun ClipWave(clip: CutClip, x: Float, width: androidx.compose.ui.unit.Dp) {
    val context = LocalContext.current
    val wave by produceState(emptyList<Float>(), clip.uri, clip.trimStart, clip.trimEnd) {
        value = withContext(Dispatchers.IO) { runCatching { waveform(context, clip.uri, clip.trimStart, clip.trimEnd, 90) }.getOrDefault(emptyList()) }
    }
    Canvas(Modifier.offset { IntOffset(x.roundToInt(), 0) }.wrapContentWidth(unbounded = true, align = Alignment.Start).requiredWidth(width).fillMaxHeight().padding(horizontal = 1.dp)) {
        val gold = Color(0xFFB8962E)
        drawRect(gold.copy(alpha = .18f))
        if (wave.isEmpty() || clip.volume == 0f) return@Canvas
        val bar = size.width / wave.size
        wave.forEachIndexed { i, v ->
            val h = (v * clip.volume.coerceAtMost(1.5f)).coerceIn(0.06f, 1f) * size.height
            drawRect(gold, Offset(i * bar, size.height - h), Size(max(1f, bar * .7f), h))
        }
    }
}

@Composable
private fun Ruler(session: CutSession, pxPerMs: Float, centre: Float) {
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9EA2AF.toInt() } }
    Canvas(Modifier.fillMaxWidth().height(20.dp)) {
        val steps = longArrayOf(100, 200, 500, 1000, 2000, 5000, 10000, 30000, 60000, 120000)
        val step = steps.firstOrNull { it * pxPerMs >= 64.dp.toPx() } ?: steps.last()
        paint.textSize = 12.dp.toPx()
        val firstMs = max(0L, session.position - (centre / pxPerMs).toLong() - step)
        var t = (firstMs / step) * step
        val lastMs = session.position + ((size.width - centre) / pxPerMs).toLong() + step
        val baseline = size.height - 4.dp.toPx()
        while (t <= lastMs) {
            val x = centre + (t - session.position) * pxPerMs
            val label = if (step >= 1000) cutClock(t) else String.format(java.util.Locale.US, "%d.%ds", t / 1000, t / 100 % 10)
            // Native canvas text: no layout constraints, so labels at the screen edge can never throw.
            if (x > -60f && x < size.width + 60f) {
                paint.textAlign = android.graphics.Paint.Align.CENTER
                drawContext.canvas.nativeCanvas.drawText(label, x, baseline, paint)
            }
            drawCircle(cutMuted.copy(alpha = .7f), 1.5.dp.toPx(), Offset(x + step * pxPerMs / 2, baseline - 4.dp.toPx()))
            t += step
        }
        session.project.markers.forEach { m ->
            val x = centre + (m - session.position) * pxPerMs
            if (x > -10f && x < size.width + 10f) {
                val r = 4.dp.toPx()
                val diamond = androidx.compose.ui.graphics.Path().apply {
                    moveTo(x, 1.dp.toPx()); lineTo(x + r, 1.dp.toPx() + r); lineTo(x, 1.dp.toPx() + 2 * r); lineTo(x - r, 1.dp.toPx() + r); close()
                }
                drawPath(diamond, cutYellow)
            }
        }
    }
}

@Composable
private fun Handle(modifier: Modifier, color: Color, onDelta: (Float) -> Unit, onEnd: () -> Unit) {
    Box(
        modifier.width(16.dp).fillMaxHeight().pointerInput(Unit) {
            detectHorizontalDragGestures(onDragEnd = onEnd, onDragCancel = onEnd) { change, dx ->
                change.consume()
                onDelta(dx)
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight(.55f).background(color, RoundedCornerShape(2.dp)))
    }
}

@Composable
private fun ClipBlock(session: CutSession, clip: CutClip, index: Int, pxPerMs: Float, x: Float, width: androidx.compose.ui.unit.Dp, startMs: Long) {
    val context = LocalContext.current
    val selected = session.selKind == CutSel.CLIP && session.selId == clip.id
    var dragDx by remember { mutableFloatStateOf(0f) }
    var lifted by remember { mutableStateOf(false) }
    val frames = 6
    val thumbs by produceState(List<Bitmap?>(frames) { null }, clip.uri, clip.trimStart, clip.trimEnd) {
        val list = withContext(Dispatchers.IO) {
            List(frames) { i ->
                val at = clip.trimStart + (clip.trimEnd - clip.trimStart) * i / frames
                val key = "${clip.uri}@${at / 250}"
                CutThumbs.cache.get(key) ?: cutFrame(context, clip.uri, clip.image, at)?.also { CutThumbs.cache.put(key, it) }
            }
        }
        value = list
    }
    Box(
        Modifier.offset { IntOffset((x + dragDx).roundToInt(), 0) }.wrapContentWidth(unbounded = true, align = Alignment.Start).requiredWidth(width).fillMaxHeight()
            .graphicsLayer { alpha = if (lifted) .85f else 1f; scaleY = if (lifted) 1.06f else 1f }
            .padding(horizontal = 1.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(cutPanelHigh)
            .then(if (selected) Modifier.border(2.dp, cutYellow, RoundedCornerShape(7.dp)) else Modifier)
            .pointerInput(clip.id) {
                detectTapGestures {
                    session.select(CutSel.CLIP, clip.id)
                }
            }
            .pointerInput(clip.id, index, startMs, clip.length, pxPerMs) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { lifted = true; session.select(CutSel.CLIP, clip.id) },
                    onDragEnd = {
                        val centreMs = startMs + clip.length / 2 + (dragDx / pxPerMs).toLong()
                        var acc = 0L
                        var target = session.project.clips.lastIndex
                        for ((i, c) in session.project.clips.withIndex()) {
                            acc += c.length
                            if (centreMs < acc) { target = i; break }
                        }
                        dragDx = 0f; lifted = false
                        session.reorder(clip.id, target)
                    },
                    onDragCancel = { dragDx = 0f; lifted = false },
                ) { change, drag -> change.consume(); dragDx += drag.x }
            },
    ) {
        Row(Modifier.fillMaxSize()) {
            thumbs.forEach { bmp ->
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .18f)))
        Text(
            cutSeconds(clip.length) + (if (clip.speed != 1f) "  ${trimFloat(clip.speed)}x" else "") + (if (clip.transition != "None") "  ⇄ ${clip.transition}" else ""),
            color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 3.dp),
        )
        if (selected) {
            Handle(Modifier.align(Alignment.CenterStart), Color.White,
                { session.trimClip(clip.id, true, (it / pxPerMs).toLong()) }, { session.commit() })
            Handle(Modifier.align(Alignment.CenterEnd), Color.White,
                { session.trimClip(clip.id, false, (it / pxPerMs).toLong()) }, { session.commit() })
        }
    }
}

internal fun trimFloat(v: Float): String = if (v == v.toInt().toFloat()) v.toInt().toString() else String.format(java.util.Locale.US, "%.1f", v)

@Composable
private fun LayerBlock(session: CutSession, layer: CutLayer, pxPerMs: Float, x: Float, width: androidx.compose.ui.unit.Dp) {
    val selected = session.selKind == CutSel.LAYER && session.selId == layer.id
    val tint = when (layer.kind) { LayerKind.TEXT -> cutPink; LayerKind.STICKER -> Color(0xFFFFC857); LayerKind.IMAGE -> cutAccent; LayerKind.VIDEO -> Color(0xFFB38BFF) }
    Box(
        Modifier.offset { IntOffset(x.roundToInt(), 0) }.wrapContentWidth(unbounded = true, align = Alignment.Start).requiredWidth(width).fillMaxHeight().padding(horizontal = 1.dp)
            .clip(RoundedCornerShape(6.dp)).background(tint.copy(alpha = .30f))
            .border(if (selected) 2.dp else 1.dp, if (selected) Color.White else tint.copy(alpha = .7f), RoundedCornerShape(6.dp))
            .pointerInput(layer.id) { detectTapGestures { session.select(CutSel.LAYER, layer.id) } }
            .pointerInput(layer.id) {
                // Long-press then drag moves the layer in time; a plain swipe still scrubs the timeline.
                detectDragGesturesAfterLongPress(
                    onDragStart = { session.select(CutSel.LAYER, layer.id) },
                    onDragEnd = { session.commit() }, onDragCancel = { session.commit() },
                ) { change, drag -> change.consume(); session.moveLayer(layer.id, (drag.x / pxPerMs).toLong()) }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        if (width < 64.dp) Icon(
            when (layer.kind) { LayerKind.IMAGE -> Icons.Outlined.Image; LayerKind.VIDEO -> Icons.Outlined.Videocam; LayerKind.TEXT -> Icons.Outlined.TextFields; else -> Icons.Outlined.Layers },
            null, tint = Color.White, modifier = Modifier.padding(start = 5.dp).size(15.dp),
        ) else Text(
            when (layer.kind) { LayerKind.IMAGE -> "Photo"; LayerKind.VIDEO -> "Video"; else -> layer.text.ifBlank { "Text" } },
            color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
        if (layer.keys.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
            layer.keys.forEach { k ->
                val cx = k.t * pxPerMs
                val r = 4.dp.toPx()
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(cx, size.height / 2 - r); lineTo(cx + r, size.height / 2); lineTo(cx, size.height / 2 + r); lineTo(cx - r, size.height / 2); close()
                }
                drawPath(path, Color.White)
            }
        }
        if (selected) {
            Handle(Modifier.align(Alignment.CenterStart), Color.White, { session.trimLayer(layer.id, true, (it / pxPerMs).toLong()) }, { session.commit() })
            Handle(Modifier.align(Alignment.CenterEnd), Color.White, { session.trimLayer(layer.id, false, (it / pxPerMs).toLong()) }, { session.commit() })
        }
    }
}

@Composable
private fun AudioBlock(session: CutSession, a: CutAudio, pxPerMs: Float, x: Float, width: androidx.compose.ui.unit.Dp) {
    val context = LocalContext.current
    val selected = session.selKind == CutSel.AUDIO && session.selId == a.id
    val wave by produceState(emptyList<Float>(), a.uri, a.trimStart, a.trimEnd) {
        value = withContext(Dispatchers.IO) { runCatching { waveform(context, a.uri, a.trimStart, a.trimEnd, 80) }.getOrDefault(emptyList()) }
    }
    Box(
        Modifier.offset { IntOffset(x.roundToInt(), 0) }.wrapContentWidth(unbounded = true, align = Alignment.Start).requiredWidth(width).fillMaxHeight().padding(horizontal = 1.dp)
            .clip(RoundedCornerShape(6.dp)).background(cutGreen.copy(alpha = .22f))
            .border(if (selected) 2.dp else 1.dp, if (selected) Color.White else cutGreen.copy(alpha = .6f), RoundedCornerShape(6.dp))
            .pointerInput(a.id) { detectTapGestures { session.select(CutSel.AUDIO, a.id) } }
            .pointerInput(a.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { session.select(CutSel.AUDIO, a.id) },
                    onDragEnd = { session.commit() }, onDragCancel = { session.commit() },
                ) { change, drag -> change.consume(); session.moveAudio(a.id, (drag.x / pxPerMs).toLong()) }
            },
    ) {
        Canvas(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 4.dp)) {
            if (wave.isEmpty()) return@Canvas
            val bar = size.width / wave.size
            wave.forEachIndexed { i, v ->
                val h = (v.coerceIn(0.05f, 1f)) * size.height
                drawRect(cutGreen.copy(alpha = .8f), Offset(i * bar, (size.height - h) / 2), Size(max(1f, bar * .6f), h))
            }
        }
        Text(a.name, color = Color.White, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Clip,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = 1.dp))
        if (selected) {
            Handle(Modifier.align(Alignment.CenterStart), Color.White, { session.trimAudio(a.id, true, (it / pxPerMs).toLong()) }, { session.commit() })
            Handle(Modifier.align(Alignment.CenterEnd), Color.White, { session.trimAudio(a.id, false, (it / pxPerMs).toLong()) }, { session.commit() })
        }
    }
}
