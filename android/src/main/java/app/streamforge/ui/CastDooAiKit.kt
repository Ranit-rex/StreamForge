package app.streamforge.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Colours shared by every CastDoo AI surface, derived from the chat's light/black theme. */
@Stable
internal class AiColors(val black: Boolean) {
    val surface = if (black) Color.Black else Color.White
    val panel = if (black) Color(0xFF181818) else Color(0xFFF3F5F9)
    val panelHigh = if (black) Color(0xFF272727) else Color(0xFFE6EAF2)
    val text = if (black) Color(0xFFF7F8FA) else Color(0xFF151C2B)
    val muted = if (black) Color(0xFFB5BBC7) else Color(0xFF576275)
    val blue = if (black) Color(0xFFA5C5FF) else Color(0xFF2352AB)
    val action = Color(0xFF2856AC)
    val accent = Color(0xFF3B82F6)
    val track = if (black) Color(0xFF2B2D33) else Color(0xFFD9DFEA)
    val danger = if (black) Color(0xFFFF8A80) else Color(0xFFB3261E)
}

/** Press feedback shared by every tappable AI row and button: a small spring scale plus a light tick. */
internal fun Modifier.aiClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .97f else 1f, spring(stiffness = Spring.StiffnessMedium), label = "press")
    val haptics = LocalHapticFeedback.current
    this.graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = null, enabled = enabled) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
}

/** A bottom sheet that slides up over the chat. Tapping outside closes it. */
@Composable
internal fun AiSheet(c: AiColors, title: String, onDismiss: () -> Unit, onBack: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    // Drawn inside the popup (not a separate window) so it sits inside the safe area: above the
    // navigation bar and the keyboard, with its buttons always reachable.
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val scrim by animateFloatAsState(if (shown) .5f else 0f, tween(220), label = "scrim")
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = scrim))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(shown, enter = slideInVertically(tween(260)) { it / 2 } + fadeIn(tween(200))) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 640.dp)
                    .clip(RoundedCornerShape(28.dp)).background(c.surface)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                    .padding(bottom = 12.dp),
            ) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp).size(36.dp, 4.dp).clip(CircleShape).background(c.panelHigh))
                Row(Modifier.fillMaxWidth().padding(start = if (onBack != null) 8.dp else 22.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (onBack != null) AiIconButton(c, Icons.Outlined.ChevronRight, "Back", rotate = 180f, onClick = onBack)
                    Text(title, color = c.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    AiIconButton(c, Icons.Outlined.Close, "Close", onClick = onDismiss)
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
            }
        }
    }
}

@Composable
internal fun AiIconButton(c: AiColors, icon: ImageVector, description: String, rotate: Float = 0f, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).aiClickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = c.text, modifier = Modifier.size(22.dp).graphicsLayer { rotationZ = rotate })
    }
}

/** A list row: icon tile, title, optional subtitle, and a chevron or check. */
@Composable
internal fun AiRow(
    c: AiColors, title: String, subtitle: String? = null, icon: ImageVector? = null,
    selected: Boolean = false, destructive: Boolean = false, chevron: Boolean = true, onClick: () -> Unit,
) {
    val tint = if (destructive) c.danger else c.text
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(if (selected) c.panelHigh else c.panel)
            .aiClickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(if (selected) c.surface else c.panelHigh), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = if (destructive) c.danger else c.blue, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = tint, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) Text(subtitle, color = c.muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (selected) Icon(Icons.Outlined.Check, "Selected", tint = c.blue, modifier = Modifier.size(22.dp))
        else if (chevron) Icon(Icons.Outlined.ChevronRight, null, tint = c.muted, modifier = Modifier.size(20.dp))
    }
}

/** Full-width button. [primary] is the single main action of a sheet. */
@Composable
internal fun AiButton(c: AiColors, label: String, primary: Boolean = true, destructive: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val fill = when {
        !enabled -> c.panelHigh
        destructive -> c.danger
        primary -> c.action
        else -> c.panelHigh
    }
    val ink = when {
        !enabled -> c.muted
        destructive -> if (c.black) Color.Black else Color.White
        primary -> Color.White
        else -> c.text
    }
    Box(
        Modifier.fillMaxWidth().height(50.dp).clip(CircleShape).background(fill).aiClickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
internal fun AiField(c: AiColors, value: String, onChange: (String) -> Unit, hint: String, minHeight: Int = 52) {
    Box(Modifier.fillMaxWidth().heightIn(min = minHeight.dp).clip(RoundedCornerShape(18.dp)).background(c.panel).padding(horizontal = 16.dp, vertical = 14.dp)) {
        if (value.isEmpty()) Text(hint, color = c.muted, fontSize = 16.sp)
        BasicTextField(value, onChange, Modifier.fillMaxWidth(), textStyle = TextStyle(color = c.text, fontSize = 16.sp, lineHeight = 22.sp), cursorBrush = SolidColor(c.blue))
    }
}

@Composable
internal fun AiNote(c: AiColors, text: String) {
    Text(text, color = c.muted, fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.padding(horizontal = 4.dp))
}

@Composable
internal fun AiCard(c: AiColors, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.panel).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
internal fun AiChip(c: AiColors, label: String, selected: Boolean = false, onClick: () -> Unit) {
    Text(
        label, color = if (selected) Color.White else c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(CircleShape).background(if (selected) c.action else c.panelHigh).aiClickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiChips(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
internal fun AiStat(c: AiColors, value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(c.panel).padding(14.dp)) {
        Text(value, color = c.text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = c.muted, fontSize = 13.sp)
    }
}

/** Set by the host app so AI screens can send the user to the subscription page. */
internal var castDooOpenSubscription: (() -> Unit)? = null

internal val AiUltra = Color(0xFF8B5CF6)
internal val AiEffortLevels = listOf("low", "medium", "high", "ultra")
internal val AiEffortNames = listOf("Fast", "Medium", "High", "Ultra")
private val AiEffortHints = listOf(
    "Quickest replies for simple questions",
    "Balanced speed and depth",
    "More careful step-by-step thinking",
    "Deepest thinking, takes the longest",
)

/** Pill track with a sliding thumb. Dragging follows the finger; letting go springs to the nearest step. */
@Composable
internal fun AiEffortSlider(c: AiColors, index: Int, onIndex: (Int) -> Unit) {
    val fill by androidx.compose.animation.animateColorAsState(if (index == AiEffortLevels.lastIndex) AiUltra else c.accent, tween(300), label = "fill")
    val count = AiEffortLevels.size
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val currentIndex by androidx.compose.runtime.rememberUpdatedState(index)
    val currentOnIndex by androidx.compose.runtime.rememberUpdatedState(onIndex)
    val anim = remember { androidx.compose.animation.core.Animatable(index.toFloat() / (count - 1)) }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf(0f) }
    LaunchedEffect(index) {
        if (!dragging) anim.animateTo(index.toFloat() / (count - 1), spring(dampingRatio = .75f, stiffness = Spring.StiffnessMediumLow))
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(56.dp)) {
        val trackPx = with(density) { maxWidth.toPx() }
        val thumbPx = with(density) { 44.dp.toPx() }
        val padPx = with(density) { 6.dp.toPx() }
        val travel = (trackPx - thumbPx - 2 * padPx).coerceAtLeast(1f)
        val shown = if (dragging) dragFraction else anim.value
        fun fractionAt(x: Float) = ((x - padPx - thumbPx / 2f) / travel).coerceIn(0f, 1f)
        fun step(f: Float) = (f * (count - 1)).roundToInt().coerceIn(0, count - 1)
        fun pick(f: Float) {
            val i = step(f)
            if (i != currentIndex) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); currentOnIndex(i) }
        }
        Box(
            Modifier.fillMaxSize().clip(CircleShape).background(c.track)
                .pointerInput(count) { detectTapGestures { o -> pick(fractionAt(o.x)) } }
                .pointerInput(count) {
                    detectHorizontalDragGestures(
                        onDragStart = { o -> dragFraction = fractionAt(o.x); dragging = true; pick(dragFraction) },
                        onDragEnd = {
                            val f = dragFraction
                            scope.launch { anim.snapTo(f); dragging = false; anim.animateTo(currentIndex.toFloat() / (count - 1), spring(dampingRatio = .75f, stiffness = Spring.StiffnessMediumLow)) }
                        },
                        onDragCancel = { dragging = false },
                    ) { change, _ ->
                        change.consume()
                        dragFraction = fractionAt(change.position.x)
                        pick(dragFraction)
                    }
                },
        ) {
            // Filled part runs from the left edge to the far side of the thumb.
            Box(Modifier.height(56.dp).width(with(density) { (padPx + shown * travel + thumbPx + padPx).toDp() }).clip(CircleShape).background(fill))
            repeat(count) { i ->
                val x = padPx + thumbPx / 2f + travel * i / (count - 1)
                val covered = x < padPx + shown * travel + thumbPx
                Box(
                    Modifier.offset { IntOffset((x - 3.dp.toPx()).roundToInt(), (28.dp.toPx() - 3.dp.toPx()).roundToInt()) }
                        .size(6.dp).clip(CircleShape).background(if (covered) Color(0x99FFFFFF) else c.muted),
                )
            }
            Box(
                Modifier.offset { IntOffset((padPx + shown * travel).roundToInt(), 6.dp.roundToPx()) }
                    .size(44.dp).shadow(4.dp, CircleShape).clip(CircleShape).background(Color.White),
            )
        }
    }
}

/**
 * The panel above the chat bar: a model label that opens the model list, a reset button,
 * and the effort slider with a one-line explanation of the chosen step.
 */
@Composable
internal fun AiEffortPanel(c: AiColors, open: Boolean, effort: String, onEffort: (String) -> Unit, onOpenModels: () -> Unit, onClose: () -> Unit) {
    var touches by remember { mutableStateOf(0) }
    // Closes itself after 10 seconds without any touch or change.
    LaunchedEffect(open, effort, touches) {
        if (open) { kotlinx.coroutines.delay(10_000); onClose() }
    }
    AnimatedVisibility(open, enter = expandVertically(tween(240)) + fadeIn(tween(200)), exit = shrinkVertically(tween(200)) + fadeOut(tween(120))) {
        val index = AiEffortLevels.indexOf(effort).coerceAtLeast(0)
        val tint = if (index == AiEffortLevels.lastIndex) AiUltra else c.accent
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                .pointerInput(Unit) {
                    awaitPointerEventScope { while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); touches++ } }
                },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(width = 64.dp, height = 28.dp).clip(CircleShape).aiClickable(onClick = onClose), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.ExpandMore, "Close effort panel", tint = c.muted, modifier = Modifier.size(26.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Bolt, null, tint = if (index >= 2) tint else c.muted, modifier = Modifier.size(22.dp))
                Row(
                    Modifier.weight(1f).clip(CircleShape).aiClickable(onClick = onOpenModels).padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Elora 2.5 ", color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(AiEffortNames[index], color = if (index == AiEffortLevels.lastIndex) AiUltra else c.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Icon(Icons.Outlined.ChevronRight, null, tint = c.muted, modifier = Modifier.size(20.dp))
                }
                Box(Modifier.size(40.dp).clip(CircleShape).aiClickable { onEffort("medium") }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Refresh, "Reset effort", tint = c.text, modifier = Modifier.size(22.dp))
                }
                Box(Modifier.size(40.dp).clip(CircleShape).aiClickable(onClick = onClose), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Close, "Cancel", tint = c.text, modifier = Modifier.size(22.dp))
                }
            }
            AiEffortSlider(c, index) { onEffort(AiEffortLevels[it]) }
            Text(AiEffortHints[index], color = c.muted, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

/** "Select model": Default, the current model, and a collapsible older-models group, closed with Done. */
@Composable
internal fun AiModelSheet(c: AiColors, onDismiss: () -> Unit) {
    var older by remember { mutableStateOf(false) }
    AiSheet(c, "Select model", onDismiss) {
        AiRow(c, "Default", "Elora 2.5 with your usual effort", selected = false, chevron = false, onClick = onDismiss)
        AiRow(c, "Elora 2.5", "Latest. Complex work, coding, images and writing", selected = true, onClick = onDismiss)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).aiClickable { older = !older }.padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Older models", color = c.muted, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Icon(if (older) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = c.muted)
        }
        AnimatedVisibility(older) {
            AiNote(c, "Older models are used automatically for the Fast effort level. You can't pick them by hand.")
        }
        AiButton(c, "Done", primary = false, onClick = onDismiss)
    }
}


/** The floating CastDoo AI mark: a deep gradient orb with a bright four-point spark. */
@Composable
internal fun CastDooAiOrb(modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val r = size.minDimension / 2f
        drawCircle(Color.Black.copy(alpha = .18f), r, center.copy(y = center.y + r * .08f))
        drawCircle(
            androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF3B82F6), Color(0xFF7C3AED), Color(0xFFEC4899))),
            r * .94f,
        )
        drawCircle(Color.White.copy(alpha = .35f), r * .94f, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
        fun spark(cx: Float, cy: Float, h: Float) {
            val w = h * .3f
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(cx, cy - h); quadraticBezierTo(cx + w * .2f, cy - w * .2f, cx + h, cy)
                quadraticBezierTo(cx + w * .2f, cy + w * .2f, cx, cy + h)
                quadraticBezierTo(cx - w * .2f, cy + w * .2f, cx - h, cy)
                quadraticBezierTo(cx - w * .2f, cy - w * .2f, cx, cy - h); close()
            }
            drawPath(path, Color.White)
        }
        spark(center.x - r * .06f, center.y + r * .06f, r * .46f)
        spark(center.x + r * .38f, center.y - r * .38f, r * .18f)
    }
}
