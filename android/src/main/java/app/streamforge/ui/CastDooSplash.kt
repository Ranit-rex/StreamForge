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
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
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
 * Opens the app with an animated splash. The real content is composed underneath a little before
 * the splash ends, so the sign-in check starts in the background and the login screen is ready the
 * moment the splash fades out. Phones that are not strong enough get a shorter, calmer splash.
 */
@Composable
fun CastDooSplashGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val rich = remember { CastDooPerformance.animationsEnabled(context) }
    val totalMs = if (rich) 2900L else 1500L
    var contentReady by rememberSaveable { mutableStateOf(false) }
    var finished by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!finished) {
            delay(totalMs - 700L)
            contentReady = true
            delay(700L)
            finished = true
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (contentReady || finished) content()
        AnimatedVisibility(visible = !finished, exit = fadeOut(tween(450))) {
            CastDooSplashScene(rich = rich, totalMs = totalMs)
        }
    }
}

private fun segment(t: Float, from: Float, to: Float): Float = ((t - from) / (to - from)).coerceIn(0f, 1f)

@Composable
private fun CastDooSplashScene(rich: Boolean, totalMs: Long) {
    val timeline = remember { Animatable(0f) }
    LaunchedEffect(Unit) { timeline.animateTo(1f, tween(totalMs.toInt(), easing = LinearEasing)) }
    val t = timeline.value
    val waves = rememberInfiniteTransition(label = "splash-waves")
    val wave by waves.animateFloat(0f, 1f, infiniteRepeatable(tween(1900, easing = LinearEasing), RepeatMode.Restart), label = "wave")
    val markIn = segment(t, 0f, .28f)
    // Overshoot on the mark: grows past full size and settles.
    val markScale = .4f + .6f * markIn
    val overshoot = 1f + .12f * kotlin.math.sin(segment(t, .2f, .42f) * Math.PI.toFloat())
    val wordmarkIn = segment(t, .3f, .52f)
    val taglineIn = segment(t, .5f, .7f)

    Box(
        Modifier.fillMaxSize().background(Color(0xFFF0F2F6)).pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center
    ) {
        // Soft light behind the mark
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height * .40f
            drawCircle(Brush.radialGradient(listOf(CastDooPalette.GlowBlue.copy(alpha = .28f * markIn), Color.Transparent), Offset(cx - 80f, cy), size.width * .6f), size.width * .6f, Offset(cx - 80f, cy))
            drawCircle(Brush.radialGradient(listOf(CastDooPalette.GlowPink.copy(alpha = .26f * markIn), Color.Transparent), Offset(cx + 90f, cy + 60f), size.width * .55f), size.width * .55f, Offset(cx + 90f, cy + 60f))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(260.dp).graphicsLayer { scaleX = markScale * overshoot; scaleY = markScale * overshoot; alpha = markIn }, contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val base = 48.dp.toPx()
                    val waveCount = if (rich) 3 else 1
                    for (i in 0 until waveCount) {
                        val p = if (rich) ((wave + i / 3f) % 1f) else .55f
                        drawCircle(
                            (if (i % 2 == 0) CastDooPalette.GlowBlue else CastDooPalette.GlowPink).copy(alpha = (1f - p) * .55f),
                            radius = base + p * 80.dp.toPx(), center = center, style = Stroke(width = 2.dp.toPx())
                        )
                    }
                    drawCircle(Brush.linearGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink), Offset(center.x - base, center.y - base), Offset(center.x + base, center.y + base)), base, center)
                    // Play triangle, nudged right so it looks centred
                    val tri = Path().apply {
                        moveTo(center.x - 11.dp.toPx() + 4.dp.toPx(), center.y - 18.dp.toPx())
                        lineTo(center.x + 19.dp.toPx() + 4.dp.toPx(), center.y)
                        lineTo(center.x - 11.dp.toPx() + 4.dp.toPx(), center.y + 18.dp.toPx())
                        close()
                    }
                    drawPath(tri, Color.White)
                }
            }
            Box(Modifier.graphicsLayer { alpha = wordmarkIn; translationY = (1f - wordmarkIn) * 28.dp.toPx() }) {
                CastDooWordmark(fontSize = 46.sp, animated = rich)
            }
            Text(
                "Stream, record, hang out",
                color = CastDooPalette.Muted, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(top = 10.dp).graphicsLayer { alpha = taglineIn; translationY = (1f - taglineIn) * 14.dp.toPx() }
            )
        }
        // Progress line: shows the app is getting ready
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp).fillMaxWidth(.34f).height(4.dp).background(CastDooPalette.Rule.copy(alpha = .6f), androidx.compose.foundation.shape.RoundedCornerShape(2.dp))) {
            Box(Modifier.fillMaxWidth(t).height(4.dp).background(Brush.horizontalGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink)), androidx.compose.foundation.shape.RoundedCornerShape(2.dp)))
        }
    }
}
