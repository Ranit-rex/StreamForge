package app.streamforge.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import java.util.Locale

// Call screens are dark on purpose: a call is a different room from the light chat list.
private val CallInk = Color(0xFF1B1C23)
private val CallInkRaised = Color(0xFF2A2C37)
private val OnCall = Color(0xFFF0F5FC)
private val OnCallSoft = Color(0xFFC3C9DA)

private fun mmss(total: Int): String = String.format(Locale.US, "%02d:%02d", total / 60, total % 60)

/** The one bold element: rings that spread from the avatar. Pink while ringing, blue once audio flows. */
@Composable
private fun CallAvatar(name: String, ringing: Boolean, diameter: Int = 132) {
    val transition = rememberInfiniteTransition(label = "call-rings")
    val periodMs = if (ringing) 2200 else 3600
    val phase by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(periodMs, easing = LinearEasing), RepeatMode.Restart), label = "ring-phase"
    )
    val tone = if (ringing) CastDooPalette.GlowPink else CastDooPalette.GlowBlue
    Box(Modifier.size((diameter * 2.1f).dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val inner = diameter.dp.toPx() / 2f
            val outer = this.size.minDimension / 2f
            repeat(3) { i ->
                val p = (phase + i / 3f) % 1f
                val eased = FastOutSlowInEasing.transform(p)
                drawCircle(tone.copy(alpha = (1f - p) * 0.34f), radius = inner + (outer - inner) * eased, center = center)
            }
        }
        Box(
            Modifier.size(diameter.dp).clip(CircleShape).background(Brush.linearGradient(listOf(CastDooPalette.GlowBlue, CastDooPalette.GlowPink))),
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size((diameter - 8).dp).clip(CircleShape).background(CallInkRaised), contentAlignment = Alignment.Center) {
                Text(name.trim().firstOrNull()?.uppercase() ?: "C", color = OnCall, fontSize = (diameter * 0.42f).sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun CallBackdrop(content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(CallInkRaised, CallInk, CallInk))),
        content = content
    )
}

@Composable
private fun RoundAction(icon: ImageVector, label: String, description: String, fill: Color, tint: Color, size: Int = 64, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.size(size.dp).clip(CircleShape).background(fill).semantics { contentDescription = description }
                .castDooPress(cue = CastDooCue.Tap, onClick = onClick),
            contentAlignment = Alignment.Center
        ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size((size * 0.42f).dp)) }
        Text(label, color = OnCallSoft, fontSize = 13.sp)
    }
}

@Composable
private fun FullScreenDialog(dismissible: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnBackPress = dismissible, dismissOnClickOutside = false)
    ) { content() }
}

/** Someone is calling. Same callbacks as the old dialog: answer, or decline (back also declines). */
@Composable
internal fun CastDooIncomingCallScreen(name: String, busy: Boolean, subtitle: String = "CastDoo voice call", onAnswer: () -> Unit, onDecline: () -> Unit) {
    FullScreenDialog(dismissible = true, onDismiss = { if (!busy) onDecline() }) {
        CallBackdrop {
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(36.dp))
                Text("Incoming call", color = OnCallSoft, fontSize = 15.sp)
                Spacer(Modifier.weight(1f))
                CallAvatar(name, ringing = true)
                Spacer(Modifier.height(8.dp))
                Text(name, color = OnCall, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Text(subtitle, color = OnCallSoft, fontSize = 15.sp)
                Spacer(Modifier.weight(1f))
                val pulse by rememberInfiniteTransition(label = "answer").animateFloat(
                    initialValue = 1f, targetValue = 1.07f, animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "answer-pulse"
                )
                Row(Modifier.fillMaxWidth().padding(bottom = 48.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    RoundAction(Icons.Outlined.CallEnd, "Decline", "Decline call from $name", CastDooPalette.Danger, OnCall, 72) { if (!busy) onDecline() }
                    Box(Modifier.scale(if (busy) 1f else pulse)) {
                        RoundAction(Icons.Outlined.Call, if (busy) "Connecting…" else "Answer", "Answer call from $name", Color(0xFF2E9E76), OnCall, 72) { if (!busy) onAnswer() }
                    }
                }
            }
        }
    }
}

/**
 * The in-call screen: avatar with rings, a live timer once audio connects, and three controls.
 * [onMinimize] is only passed where the old dialog could be dismissed without leaving (group voice).
 */
@Composable
internal fun CastDooActiveCallScreen(
    title: String, status: String, connected: Boolean, micOn: Boolean, speakerOn: Boolean,
    onMic: () -> Unit, onSpeaker: () -> Unit, onEnd: () -> Unit,
    endLabel: String = "End call", note: String = "", onMinimize: (() -> Unit)? = null,
    onAddPeople: (() -> Unit)? = null
) {
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(connected) {
        if (connected) while (true) { delay(1000); seconds++ }
    }
    FullScreenDialog(dismissible = onMinimize != null, onDismiss = { onMinimize?.invoke() }) {
        CallBackdrop {
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (onMinimize != null) Box(
                        Modifier.size(40.dp).clip(CircleShape).background(Color(0x1FFFFFFF)).semantics { contentDescription = "Minimize call" }.clickable(onClick = onMinimize),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = OnCall) }
                    Spacer(Modifier.weight(1f))
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).background(Color(0x1FFFFFFF)).padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (connected) Color(0xFF4CC38A) else CastDooPalette.GlowPink))
                        Text(if (connected) "Audio connected" else "Connecting audio…", color = OnCall, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.weight(1f))
                CallAvatar(title, ringing = !connected)
                Spacer(Modifier.height(8.dp))
                Text(title, color = OnCall, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Text(if (connected) mmss(seconds) else status.ifBlank { "Calling…" }, color = OnCallSoft, fontSize = 17.sp)
                if (connected && status.isNotBlank()) Text(status, color = OnCallSoft, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp), textAlign = TextAlign.Center)
                if (note.isNotBlank()) Text(note, color = OnCallSoft, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp), textAlign = TextAlign.Center)
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 40.dp).clip(RoundedCornerShape(36.dp)).background(Color(0x14FFFFFF)).padding(horizontal = 20.dp, vertical = 18.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top
                ) {
                    RoundAction(
                        if (micOn) Icons.Outlined.Mic else Icons.Outlined.MicOff, if (micOn) "Mute" else "Unmute",
                        if (micOn) "Mute microphone" else "Unmute microphone",
                        if (micOn) Color(0x26FFFFFF) else OnCall, if (micOn) OnCall else CallInk, onClick = onMic
                    )
                    RoundAction(
                        if (speakerOn) Icons.Outlined.VolumeUp else Icons.Outlined.VolumeOff, if (speakerOn) "Speaker on" else "Speaker off",
                        if (speakerOn) "Turn speaker off" else "Turn speaker on",
                        if (speakerOn) OnCall else Color(0x26FFFFFF), if (speakerOn) CallInk else OnCall, onClick = onSpeaker
                    )
                    if (onAddPeople != null) RoundAction(Icons.Outlined.PersonAdd, "Add people", "Invite friends to this call", Color(0x26FFFFFF), OnCall, onClick = onAddPeople)
                    RoundAction(Icons.Outlined.CallEnd, endLabel, endLabel, CastDooPalette.Danger, OnCall, onClick = onEnd)
                }
            }
        }
    }
}

/** Compact call control shown while the person navigates to another CastDoo section. */
@Composable
internal fun CastDooMiniCallBanner(title: String, status: String, onResume: () -> Unit, onEnd: () -> Unit) {
    Popup(
        alignment = Alignment.TopCenter, offset = IntOffset(0, 88),
        onDismissRequest = {}, properties = PopupProperties(focusable = true, dismissOnClickOutside = false)
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CallInkRaised)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f).clickable(onClick = onResume)) {
                Text(title, color = OnCall, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(status.ifBlank { "Call in progress · tap to return" }, color = OnCallSoft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("Return", color = CastDooPalette.GlowBlue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onResume).padding(horizontal = 8.dp, vertical = 8.dp))
            Text("End", color = CastDooPalette.Danger, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onEnd).padding(horizontal = 8.dp, vertical = 8.dp))
        }
    }
}

/** A message that arrives while the person is outside Chat. Slides in at the top and fades after a few seconds. */
@Composable
internal fun CastDooMessageBanner(sender: String, message: String, onDismiss: () -> Unit, onOpenChat: () -> Unit = onDismiss) {
    Popup(
        alignment = Alignment.TopCenter, offset = IntOffset(0, 96),
        onDismissRequest = onDismiss, properties = PopupProperties(focusable = false, dismissOnClickOutside = false)
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CallInk)
                .clickable(onClick = onOpenChat).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Brush.linearGradient(listOf(CastDooPalette.GlowBlue, CastDooPalette.GlowPink))), contentAlignment = Alignment.Center) {
                Text(sender.trim().firstOrNull()?.uppercase() ?: "C", color = OnCall, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f)) {
                Text(sender, color = OnCall, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(message, color = OnCallSoft, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
