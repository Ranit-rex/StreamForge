package app.streamforge.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * CastDoo's blue and white Classic appearance is the branded default.
 * Explicit Black and White selections remain respected, while the old
 * Device/System default is migrated to CastDoo instead of following Android.
 */
internal fun resolveCastDooThemePreference(context: android.content.Context, systemDark: Boolean): String {
    val prefs = context.getSharedPreferences("streamforge_studio", android.content.Context.MODE_PRIVATE)
    val stored = prefs.getString("ui_theme_mode", null)
    val resolved = when (stored) {
        "black", "dark" -> "black"
        "white", "light" -> "white"
        "classic" -> "classic"
        // "system" was the previous device-following default.
        null, "system" -> "classic"
        else -> "classic"
    }
    if (stored != resolved || !prefs.getBoolean("ui_theme_device_default_migrated", false)) {
        prefs.edit()
            .putString("ui_theme_mode", resolved)
            .putBoolean("ui_theme_device_default_migrated", true)
            .apply()
    }
    return resolved
}

/**
 * Opens the app with an animated splash. The real content is composed underneath a little before
 * the splash ends, so the sign-in check starts in the background and the login screen is ready the
 * moment the splash fades out. Phones that are not strong enough get a shorter, calmer splash.
 */
@Composable
fun CastDooSplashGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val savedTheme = remember(context, systemDark) { resolveCastDooThemePreference(context, systemDark) }
    val splashTheme = when (savedTheme) {
        "black", "dark" -> "black"
        "white", "light" -> "white"
        "classic" -> "classic"
        else -> if (systemDark) "black" else "white"
    }
    val rich = remember { CastDooPerformance.animationsEnabled(context) }
    // Compose the real app immediately behind the splash, then keep the branded reveal
    // only long enough for the first content frame to be ready. Faster devices get a short reveal;
    // low-memory or animation-limited devices get an even shorter, lighter one.
    val totalMs = if (rich) 900L else 520L
    var contentReady by rememberSaveable { mutableStateOf(false) }
    var finished by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!finished) {
            val started = android.os.SystemClock.elapsedRealtime()
            contentReady = true
            withFrameNanos { }
            val remaining = totalMs - (android.os.SystemClock.elapsedRealtime() - started)
            if (remaining > 0L) delay(remaining)
            finished = true
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (contentReady || finished) content()
        AnimatedVisibility(visible = !finished, exit = fadeOut(tween(120))) {
            CastDooSplashScene(rich = rich, totalMs = totalMs, theme = splashTheme)
        }
    }
}

private fun segment(t: Float, from: Float, to: Float): Float = ((t - from) / (to - from)).coerceIn(0f, 1f)

/** Ease with a small overshoot, so things pop past their size and settle like a bouncing logo. */
private fun easeOutBack(x: Float): Float {
    val c1 = 1.70158f
    val c3 = c1 + 1f
    val p = x - 1f
    return 1f + c3 * p * p * p + c1 * p * p
}

/**
 * Brand splash in one bold colour: the mark pops in, the letters of the name bounce in one by one,
 * then the colour opens from the centre like an iris and the sign-in screen is already there.
 */
@Composable
private fun CastDooSplashScene(rich: Boolean, totalMs: Long, theme: String) {
    val dark = theme == "black"
    val splashBackground = if (dark) Color.Black else Color.White
    val foreground = if (dark) Color.White else Color(0xFF111111)
    val markAccent = if (theme == "classic") Color(0xFF1763C6) else Color(0xFF8065D8)
    val timeline = remember { Animatable(0f) }
    LaunchedEffect(Unit) { timeline.animateTo(1f, tween(totalMs.toInt(), easing = LinearEasing)) }
    val t = timeline.value
    val waves = rememberInfiniteTransition(label = "splash-waves")
    val wave by waves.animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart), label = "wave")
    val markIn = easeOutBack(segment(t, 0f, .26f))
    val tagIn = segment(t, .5f, .64f)
    val reveal = segment(t, .70f, 1f)
    val revealEased = reveal * reveal * (3f - 2f * reveal)
    val letters = "CastDoo"

    Box(
        Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawBehind {
                drawRect(splashBackground)
                if (revealEased > 0f) {
                    val maxRadius = kotlin.math.hypot(size.width, size.height)
                    drawCircle(splashBackground, radius = revealEased * maxRadius, center = Offset(size.width / 2f, size.height * .45f), blendMode = BlendMode.Clear)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.graphicsLayer { alpha = 1f - segment(reveal, 0f, .55f); scaleX = 1f + reveal * .25f; scaleY = 1f + reveal * .25f }
        ) {
            Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val base = 46.dp.toPx() * markIn.coerceAtLeast(0f)
                    if (rich) for (i in 0 until 3) {
                        val p = (wave + i / 3f) % 1f
                        drawCircle(Color.White.copy(alpha = (1f - p) * .5f * segment(t, .12f, .3f)), radius = base + p * 70.dp.toPx(), center = center, style = Stroke(width = 2.dp.toPx()))
                    } else drawCircle(foreground.copy(alpha = .28f), radius = base + 16.dp.toPx(), center = center, style = Stroke(width = 2.dp.toPx()))
                    drawCircle(foreground, base, center)
                    val k = markIn.coerceAtLeast(0f)
                    val tri = Path().apply {
                        moveTo(center.x - 10.dp.toPx() * k + 4.dp.toPx() * k, center.y - 17.dp.toPx() * k)
                        lineTo(center.x + 18.dp.toPx() * k + 4.dp.toPx() * k, center.y)
                        lineTo(center.x - 10.dp.toPx() * k + 4.dp.toPx() * k, center.y + 17.dp.toPx() * k)
                        close()
                    }
                    drawPath(tri, markAccent)
                }
            }
            Row(horizontalArrangement = Arrangement.Center) {
                letters.forEachIndexed { i, ch ->
                    val p = easeOutBack(segment(t, .16f + i * .05f, .38f + i * .05f))
                    Text(
                        ch.toString(), color = foreground, fontSize = 48.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.graphicsLayer {
                            alpha = segment(t, .16f + i * .05f, .26f + i * .05f)
                            translationY = (1f - p) * 46.dp.toPx()
                        }
                    )
                }
            }
            Text(
                "Stream, record, hang out",
                color = foreground.copy(alpha = .82f), fontSize = 15.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(top = 8.dp).graphicsLayer { alpha = tagIn; translationY = (1f - tagIn) * 12.dp.toPx() }
            )
        }
    }
}
