package app.streamforge.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Composable
internal fun ToolRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
internal fun ToolButton(text: String, active: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    FilterChip(selected = active, onClick = onClick, label = { Text(text, fontSize = 14.sp) },
        shape = RoundedCornerShape(12.dp), enabled = enabled)
}

@Composable
private fun Adjust(label: String, value: Float, range: ClosedFloatingPointRange<Float>, session: EditorSession,
                   onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 12.sp, modifier = Modifier.width(112.dp))
        Slider(value.coerceIn(range), onValueChange = onChange, valueRange = range,
            onValueChangeFinished = session::commit, modifier = Modifier.weight(1f))
    }
}

private fun seconds(ms: Long): String = String.format(Locale.US, "%.2f s", ms / 1000.0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditorTools(session: EditorSession, tool: String, pick: (String) -> Unit) {
    val p = session.project
    val clip = session.current ?: return
    val index = session.index
    val first = p.startOf(index)
    val track = p.audio
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        Text("$tool   ·   Clip ${index + 1} of ${p.clips.size}", fontSize = 14.sp,
            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        key(tool) {
            when (tool) {
                "Edit" -> {
                    ToolRow {
                        ToolButton("Split") { session.split() }
                        ToolButton("Duplicate") { session.change(p.replace(index, clip, clip), first + clip.length) }
                        ToolButton("Delete") { session.change(p.replace(index), first) }
                        ToolButton("Move left", enabled = index > 0) { session.move(-1) }
                        ToolButton("Move right", enabled = index < p.clips.lastIndex) { session.move(1) }
                    }
                    if (clip.image) {
                        Adjust("${seconds(clip.end - clip.start)} still", (clip.end - clip.start).toFloat(), 100f..30000f, session) {
                            session.edit(clip.copy(duration = it.roundToLong(), start = 0L, end = it.roundToLong()), true)
                        }
                    } else {
                        Text("Trim   ${seconds(clip.start)}  –  ${seconds(clip.end)}", fontSize = 12.sp)
                        RangeSlider(
                            value = clip.start.toFloat()..clip.end.toFloat(),
                            onValueChange = { range ->
                                val start = range.start.roundToLong().coerceIn(0L, clip.end - 100)
                                val end = range.endInclusive.roundToLong().coerceIn(start + 100, clip.duration)
                                session.edit(clip.copy(start = start, end = end), continuous = true, resetHead = true)
                            },
                            onValueChangeFinished = session::commit, valueRange = 0f..clip.duration.toFloat()
                        )
                        val cursor = clip.start + ((session.position - first) * clip.speed).roundToLong()
                        ToolRow {
                            ToolButton("Set start", enabled = cursor <= clip.end - 100) { session.edit(clip.copy(start = cursor), resetHead = true) }
                            ToolButton("Set end", enabled = cursor >= clip.start + 100) { session.edit(clip.copy(end = cursor)) }
                            ToolButton("Full clip") { session.edit(clip.copy(start = 0L, end = clip.duration), resetHead = true) }
                        }
                    }
                }
                "Canvas" -> {
                    ToolRow {
                        EditProject.ratios.forEach { ratio ->
                            ToolButton(ratio, p.ratio == ratio) { session.change(p.copy(ratio = ratio)) }
                        }
                    }
                    ToolRow {
                        ToolButton("Fit", !clip.fill) { session.edit(clip.copy(fill = false)) }
                        ToolButton("Crop to fill", clip.fill) { session.edit(clip.copy(fill = true)) }
                        ToolButton("Rotate 90°") { session.edit(clip.copy(rotation = (clip.rotation + 90) % 360)) }
                        ToolButton("Mirror", clip.mirror) { session.edit(clip.copy(mirror = !clip.mirror)) }
                    }
                }
                "Audio" -> {
                    if (!clip.image) {
                        Adjust("Clip ${(clip.volume * 100).roundToInt()}%", clip.volume, 0f..2f, session) {
                            session.edit(clip.copy(volume = it), true)
                        }
                    }
                    ToolRow {
                        if (!clip.image) ToolButton(if (clip.volume == 0f) "Unmute" else "Mute", clip.volume == 0f) {
                            session.edit(clip.copy(volume = if (clip.volume == 0f) 1f else 0f))
                        }
                        ToolButton(if (track == null) "Add audio" else "Replace audio") { pick("audio") }
                        ToolButton("Extract from video") { pick("extract") }
                        if (track != null) ToolButton("Remove audio") { session.change(p.copy(audio = null)) }
                    }
                    if (track != null) {
                        Text("Audio repeats to fit the timeline.", fontSize = 12.sp)
                        Adjust("Mix ${(track.gain * 100).roundToInt()}%", track.gain, 0f..2f, session) {
                            session.change(p.copy(audio = track.copy(gain = it)), continuous = true)
                        }
                        if (track.duration > 2000) Adjust("Start ${seconds(track.offset)}", track.offset.toFloat(),
                            0f..(track.duration - 1000).toFloat(), session) {
                            session.change(p.copy(audio = track.copy(offset = it.roundToLong())), continuous = true)
                        }
                    }
                }
                "Text" -> {
                    var label by remember(index, clip.title) { mutableStateOf(clip.title) }
                    OutlinedTextField(label, { label = it.take(120) }, Modifier.fillMaxWidth(),
                        placeholder = { Text("Caption or emoji") }, maxLines = 3)
                    ToolRow {
                        ToolButton("Apply text") { session.edit(clip.copy(title = label.trim())) }
                        ToolButton("Clear") { label = ""; session.edit(clip.copy(title = "")) }
                        listOf("White", "Gold", "Blue", "Pink").forEach { color ->
                            ToolButton(color, clip.titleColor == color) { session.edit(clip.copy(titleColor = color)) }
                        }
                    }
                    Adjust("Position", clip.titleY, -.85f..0.85f, session) { session.edit(clip.copy(titleY = it), true) }
                    Adjust("Size", clip.titleSize, .5f..2f, session) { session.edit(clip.copy(titleSize = it), true) }
                }
                "Overlay" -> {
                    ToolRow {
                        ToolButton(if (clip.overlay.isEmpty()) "Add image or sticker" else "Replace image") { pick("overlay") }
                        if (clip.overlay.isNotEmpty()) ToolButton("Remove") { session.edit(clip.copy(overlay = "")) }
                    }
                    if (clip.overlay.isNotEmpty()) {
                        Adjust("Horizontal", clip.overlayX, -.95f..0.95f, session) { session.edit(clip.copy(overlayX = it), true) }
                        Adjust("Vertical", clip.overlayY, -.95f..0.95f, session) { session.edit(clip.copy(overlayY = it), true) }
                        Adjust("Size", clip.overlaySize, .05f..1f, session) { session.edit(clip.copy(overlaySize = it), true) }
                    }
                }
                "Speed" -> {
                    Text("Output length · ${seconds(clip.length)}", fontSize = 12.sp)
                    ToolRow {
                        listOf(.25f, .5f, .75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f).forEach { speed ->
                            ToolButton("${speed}×", clip.speed == speed) {
                                session.edit(clip.copy(speed = speed), resetHead = true)
                            }
                        }
                    }
                }
                "Filters" -> {
                    ToolRow {
                        listOf("Original", "Mono", "Warm", "Cool", "Film", "Vivid", "Invert").forEach { filter ->
                            ToolButton(filter, clip.filter == filter) { session.edit(clip.copy(filter = filter)) }
                        }
                    }
                    ToolButton("Apply to all clips") {
                        session.change(p.copy(clips = p.clips.map { it.copy(filter = clip.filter) }))
                    }
                }
                "Adjust" -> {
                    Adjust("Brightness", clip.brightness, -.5f..0.5f, session) { session.edit(clip.copy(brightness = it), true) }
                    Adjust("Contrast", clip.contrast, -.8f..0.8f, session) { session.edit(clip.copy(contrast = it), true) }
                    Adjust("Saturation", clip.saturation, -100f..100f, session) { session.edit(clip.copy(saturation = it), true) }
                    ToolButton("Reset adjustments") {
                        session.edit(clip.copy(brightness = 0f, contrast = 0f, saturation = 0f))
                    }
                }
                "Motion" -> {
                    ToolRow {
                        ToolButton("Fade in and out", clip.fade) { session.edit(clip.copy(fade = !clip.fade)) }
                        ToolButton("Reset motion") { session.edit(clip.copy(zoom = 1f, zoomEnd = 1f, fade = false)) }
                    }
                    Adjust("Start zoom", clip.zoom, 1f..3f, session) { session.edit(clip.copy(zoom = it), true) }
                    Adjust("End zoom", clip.zoomEnd, 1f..3f, session) { session.edit(clip.copy(zoomEnd = it), true) }
                }
            }
        }
    }
}
