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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

internal val cutBg = Color(0xFF0B0B0D)
internal val cutPanel = Color(0xFF17181C)
internal val cutPanelHigh = Color(0xFF24262C)
internal val cutText = Color(0xFFF2F3F7)
internal val cutMuted = Color(0xFF8F93A1)
internal val cutAccent = Color(0xFF7FB2FF)
internal val cutPink = Color(0xFFFF6B9A)
internal val cutGreen = Color(0xFF3DD68C)

private object CutThumbs {
    val cache = LruCache<String, Bitmap>(120)
}

private const val RowGap = 6
private val ClipHeight = 56.dp
private val LayerHeight = 28.dp
private val AudioHeight = 30.dp

/** Greedy lane assignment so overlapping layers/audio sit on their own rows. */
private fun <T> lanes(items: List<T>, start: (T) -> Long, end: (T) -> Long): List<List<T>> {
    val out = mutableListOf<MutableList<T>>()
    for (item in items.sortedBy(start)) {
        val lane = out.firstOrNull { l -> end(l.last()) <= start(item) } ?: mutableListOf<T>().also { out.add(it) }
        lane.add(item)
    }
    return out
}

@Composable
internal fun CutTimeline(session: CutSession, modifier: Modifier = Modifier) {
    val project = session.project
    var pxPerMs by remember { mutableFloatStateOf(0.09f) }
    var width by remember { mutableIntStateOf(0) }
    val slop = LocalViewConfiguration.current.touchSlop
    val density = LocalDensity.current
    val total = max(project.duration, 1000L)

    Box(
        modifier.fillMaxWidth().onSizeChanged { width = it.width }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    var passed = false
                    var pinching = false
                    var acc = Offset.Zero
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) break
                        val count = event.changes.count { it.pressed }
                        if (count >= 2) {
                            pinching = true
                            val z = event.calculateZoom()
                            if (z != 1f) pxPerMs = (pxPerMs * z).coerceIn(0.012f, 0.6f)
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
                                session.seek(session.position - (pan.x / pxPerMs).toLong())
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
            },
    ) {
        val centre = width / 2f
        fun xOf(ms: Long) = centre + (ms - session.position) * pxPerMs
        fun wOf(ms: Long) = with(density) { (ms * pxPerMs).toDp() }

        Column(Modifier.fillMaxSize().padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(RowGap.dp)) {
            Ruler(session, pxPerMs, centre)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(RowGap.dp)) {
                // Text / sticker / photo layers sit above the video, like CapCut.
                lanes(project.layers, { it.start }, { it.end }).forEach { lane ->
                    Box(Modifier.fillMaxWidth().height(LayerHeight)) {
                        lane.forEach { layer ->
                            val x = xOf(layer.start)
                            if (x < width + 80 && x + layer.length * pxPerMs > -80) LayerBlock(session, layer, pxPerMs, x, wOf(layer.length))
                        }
                    }
                }
                // Main video track.
                Box(Modifier.fillMaxWidth().height(ClipHeight)) {
                    var start = 0L
                    project.clips.forEachIndexed { i, clip ->
                        val x = xOf(start)
                        val begin = start
                        start += clip.length
                        if (x < width + 80 && x + clip.length * pxPerMs > -80) ClipBlock(session, clip, i, pxPerMs, x, wOf(clip.length), begin)
                    }
                    if (project.clips.isNotEmpty()) {
                        // End cap marks the end of the video.
                        Box(Modifier.offset { IntOffset(xOf(total).roundToInt() + 6, 0) }.size(width = 3.dp, height = ClipHeight)
                            .background(cutPanelHigh, RoundedCornerShape(2.dp)))
                    }
                }
                // Music, voice and extracted audio.
                lanes(project.audios, { it.start }, { it.end }).forEach { lane ->
                    Box(Modifier.fillMaxWidth().height(AudioHeight)) {
                        lane.forEach { a ->
                            val x = xOf(a.start)
                            if (x < width + 80 && x + a.length * pxPerMs > -80) AudioBlock(session, a, pxPerMs, x, wOf(a.length))
                        }
                    }
                }
            }
        }
        // Fixed playhead.
        Box(Modifier.align(Alignment.TopCenter).fillMaxHeight().width(2.dp).background(Color.White))
    }
}

@Composable
private fun Ruler(session: CutSession, pxPerMs: Float, centre: Float) {
    val measurer = rememberTextMeasurer()
    val style = remember { TextStyle(color = cutMuted, fontSize = 9.sp) }
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
        val steps = longArrayOf(100, 200, 500, 1000, 2000, 5000, 10000, 30000, 60000, 120000)
        val step = steps.firstOrNull { it * pxPerMs >= 64f } ?: steps.last()
        val firstMs = max(0L, session.position - (centre / pxPerMs).toLong() - step)
        var t = (firstMs / step) * step
        val lastMs = session.position + ((size.width - centre) / pxPerMs).toLong() + step
        while (t <= lastMs) {
            val x = centre + (t - session.position) * pxPerMs
            drawLine(cutMuted.copy(alpha = .6f), Offset(x, size.height - 6.dp.toPx()), Offset(x, size.height), 1.dp.toPx())
            val label = if (step >= 1000) cutClock(t) else String.format(java.util.Locale.US, "%d.%ds", t / 1000, t / 100 % 10)
            drawText(measurer, label, Offset(x + 3.dp.toPx(), 0f), style)
            // minor tick halfway
            val xm = x + step * pxPerMs / 2
            drawLine(cutMuted.copy(alpha = .3f), Offset(xm, size.height - 3.dp.toPx()), Offset(xm, size.height), 1.dp.toPx())
            t += step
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
        Modifier.offset { IntOffset((x + dragDx).roundToInt(), 0) }.width(width).fillMaxHeight()
            .graphicsLayer { alpha = if (lifted) .85f else 1f; scaleY = if (lifted) 1.06f else 1f }
            .padding(horizontal = 1.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(cutPanelHigh)
            .then(if (selected) Modifier.border(2.dp, Color.White, RoundedCornerShape(7.dp)) else Modifier)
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
            cutClockFine(clip.length).substring(3) + if (clip.speed != 1f) "  ${trimFloat(clip.speed)}x" else "",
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
    val tint = when (layer.kind) { LayerKind.TEXT -> cutPink; LayerKind.STICKER -> Color(0xFFFFC857); LayerKind.IMAGE -> cutAccent }
    Box(
        Modifier.offset { IntOffset(x.roundToInt(), 0) }.width(width).fillMaxHeight().padding(horizontal = 1.dp)
            .clip(RoundedCornerShape(6.dp)).background(tint.copy(alpha = .30f))
            .border(if (selected) 2.dp else 1.dp, if (selected) Color.White else tint.copy(alpha = .7f), RoundedCornerShape(6.dp))
            .pointerInput(layer.id) { detectTapGestures { session.select(CutSel.LAYER, layer.id) } }
            .then(if (selected) Modifier.pointerInput(layer.id) {
                detectHorizontalDragGestures(onDragEnd = { session.commit() }, onDragCancel = { session.commit() }) { change, dx ->
                    change.consume(); session.moveLayer(layer.id, (dx / pxPerMs).toLong())
                }
            } else Modifier),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            when (layer.kind) { LayerKind.IMAGE -> "Photo"; else -> layer.text.ifBlank { "Text" } },
            color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Clip,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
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
        Modifier.offset { IntOffset(x.roundToInt(), 0) }.width(width).fillMaxHeight().padding(horizontal = 1.dp)
            .clip(RoundedCornerShape(6.dp)).background(cutGreen.copy(alpha = .22f))
            .border(if (selected) 2.dp else 1.dp, if (selected) Color.White else cutGreen.copy(alpha = .6f), RoundedCornerShape(6.dp))
            .pointerInput(a.id) { detectTapGestures { session.select(CutSel.AUDIO, a.id) } }
            .then(if (selected) Modifier.pointerInput(a.id) {
                detectHorizontalDragGestures(onDragEnd = { session.commit() }, onDragCancel = { session.commit() }) { change, dx ->
                    change.consume(); session.moveAudio(a.id, (dx / pxPerMs).toLong())
                }
            } else Modifier),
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
