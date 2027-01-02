package app.streamforge.ui

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.util.Locale

/** Speaking styles applied on top of whichever device voice is chosen. */
internal enum class CastDooVoiceStyle(val label: String, val pitch: Float, val rate: Float) {
    Natural("Natural", 1f, 1f),
    Deep("Deep", .78f, .95f),
    Bright("Bright", 1.25f, 1.05f),
    Calm("Calm", .95f, .85f),
    Quick("Quick", 1f, 1.25f)
}

/** Applies the saved voice and style to the engine for the given language. */
internal fun applyCastDooVoice(tts: TextToSpeech, locale: Locale, voiceName: String, styleName: String) {
    val style = CastDooVoiceStyle.entries.firstOrNull { it.name == styleName } ?: CastDooVoiceStyle.Natural
    tts.language = locale
    runCatching {
        tts.voices?.firstOrNull { it.name == voiceName && it.locale.language == locale.language }?.let { tts.voice = it }
    }
    tts.setPitch(style.pitch)
    tts.setSpeechRate(style.rate)
}

private enum class VoicePhase { Idle, Listening, Thinking, Speaking }

@Composable
internal fun CastDooVoiceRoom(
    assistantName: String,
    tts: TextToSpeech,
    locale: Locale,
    listening: Boolean,
    thinking: Boolean,
    heard: String,
    reply: String,
    error: String?,
    voiceName: String,
    styleName: String,
    onVoice: (String) -> Unit,
    onStyle: (String) -> Unit,
    onMic: () -> Unit,
    onEnd: () -> Unit
) {
    var speaking by remember { mutableStateOf(false) }
    LaunchedEffect(tts) {
        while (true) {
            speaking = tts.isSpeaking
            kotlinx.coroutines.delay(150)
        }
    }
    var choosing by remember { mutableStateOf(false) }
    val phase = when {
        listening -> VoicePhase.Listening
        thinking -> VoicePhase.Thinking
        speaking -> VoicePhase.Speaking
        else -> VoicePhase.Idle
    }
    Dialog(onDismissRequest = onEnd, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF0B1020), Color(0xFF111B36))))
                .systemBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(assistantName, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text("LIVE VOICE  •  PRIVATE SESSION", color = Color(0xFFAFC4F4), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
                Surface(color = Color.White.copy(alpha = .10f), shape = RoundedCornerShape(50), onClick = { choosing = !choosing }) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.GraphicEq, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Text(if (choosing) "Done" else "Voice", color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
            if (choosing) {
                VoiceChooser(tts, locale, voiceName, styleName, onVoice, onStyle, Modifier.weight(1f).padding(top = 16.dp))
            } else {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { VoiceOrb(phase) }
                Text(
                    when (phase) {
                        VoicePhase.Listening -> "Listening to you…"
                        VoicePhase.Thinking -> "$assistantName is thinking"
                        VoicePhase.Speaking -> "$assistantName is speaking"
                        VoicePhase.Idle -> "Ready when you are"
                    },
                    color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium
                )
                // Live captions: what you said, then the answer.
                Column(
                    Modifier.fillMaxWidth().height(140.dp).padding(top = 12.dp).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (error != null) Text(error, color = Color(0xFFFFB4AB), fontSize = 14.sp, textAlign = TextAlign.Center)
                    if (heard.isNotBlank()) Text(heard, color = Color(0xFF9FC0FF), fontSize = 14.sp, textAlign = TextAlign.Center)
                    if (reply.isNotBlank() && phase != VoicePhase.Listening) Text(reply, color = Color.White.copy(alpha = .82f), fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                val (icon, label) = when (phase) {
                    VoicePhase.Listening -> Icons.Outlined.Send to "Send now"
                    VoicePhase.Speaking -> Icons.Outlined.Stop to "Interrupt and talk"
                    else -> Icons.Outlined.Mic to "Talk"
                }
                Box(Modifier.size(76.dp).clip(CircleShape).background(Color.White).clickable(enabled = phase != VoicePhase.Thinking, onClick = onMic), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = label, tint = Color(0xFF17223F).copy(alpha = if (phase == VoicePhase.Thinking) .35f else 1f), modifier = Modifier.size(32.dp))
                }
                Box(Modifier.size(60.dp).clip(CircleShape).background(Color(0xFFE5484D)).clickable(onClick = onEnd), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Close, contentDescription = "End voice chat", tint = Color.White, modifier = Modifier.size(26.dp))
                }
            }
        }
    }
}

@Composable
private fun VoiceOrb(phase: VoicePhase) {
    val transition = rememberInfiniteTransition(label = "voice-orb")
    val wave by transition.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(if (phase == VoicePhase.Idle) 3200 else 1300, easing = LinearEasing), RepeatMode.Restart),
        label = "wave"
    )
    val color = when (phase) {
        VoicePhase.Listening -> Color(0xFF4CC9A6)
        VoicePhase.Thinking -> Color(0xFF9B8CFF)
        VoicePhase.Speaking -> Color(0xFF5A9CFF)
        VoicePhase.Idle -> Color(0xFF6B7EAD)
    }
    Canvas(Modifier.size(260.dp)) {
        val core = size.minDimension * .24f
        val pulse = kotlin.math.sin(wave * 2f * Math.PI.toFloat())
        if (phase != VoicePhase.Idle) for (ring in 0..2) {
            val t = (wave + ring / 3f) % 1f
            drawCircle(color.copy(alpha = (1f - t) * .35f), radius = core + t * size.minDimension * .26f)
        }
        val radius = core * (1f + pulse * if (phase == VoicePhase.Speaking) .14f else .05f)
        drawCircle(Brush.radialGradient(listOf(Color.White, color), center = Offset(center.x - radius * .3f, center.y - radius * .35f), radius = radius * 1.5f), radius = radius)
    }
}

@Composable
private fun VoiceChooser(
    tts: TextToSpeech, locale: Locale, voiceName: String, styleName: String,
    onVoice: (String) -> Unit, onStyle: (String) -> Unit, modifier: Modifier
) {
    val voices: List<Voice> = remember(locale) {
        runCatching {
            tts.voices.orEmpty()
                .filter { it.locale.language == locale.language && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
                .sortedWith(compareBy<Voice> { it.isNetworkConnectionRequired }.thenBy { it.name })
        }.getOrDefault(emptyList())
    }
    fun preview(voice: String, style: String) {
        applyCastDooVoice(tts, locale, voice, style)
        val sample = if (locale.language == "hi") "नमस्ते, मैं ऐसी सुनाई दूँगी।" else "Hi, this is how I will sound."
        tts.speak(sample, TextToSpeech.QUEUE_FLUSH, null, "voice-preview")
    }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Style", color = Color.White.copy(alpha = .6f), fontSize = 13.sp)
        CastDooVoiceStyle.entries.forEach { style ->
            VoiceRow(style.label, styleName == style.name) { onStyle(style.name); preview(voiceName, style.name) }
        }
        Text("Voices on this phone, ${locale.displayLanguage}", color = Color.White.copy(alpha = .6f), fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        if (voices.isEmpty()) Text("No extra voices found. Add them in Android's text-to-speech settings.", color = Color.White, fontSize = 14.sp)
        voices.forEachIndexed { i, voice ->
            val kind = if (voice.isNetworkConnectionRequired) "online" else "offline"
            VoiceRow("Voice ${i + 1} (${voice.locale.displayCountry.ifBlank { voice.locale.language }}, $kind)", voiceName == voice.name) {
                onVoice(voice.name); preview(voice.name, styleName)
            }
        }
    }
}

@Composable
private fun VoiceRow(title: String, selected: Boolean, onClick: () -> Unit) {
    Surface(color = Color.White.copy(alpha = if (selected) .18f else .07f), shape = RoundedCornerShape(14.dp), onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (selected) Icon(Icons.Outlined.Check, contentDescription = "Selected", tint = Color(0xFF8AB5FF), modifier = Modifier.size(20.dp))
        }
    }
}
