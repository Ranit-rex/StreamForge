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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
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
    val totalMs = if (rich) 2600L else 1500L
    var contentReady by rememberSaveable { mutableStateOf(false) }
    var finished by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!finished) {
            // The sign-in screen is composed under the splash while the reveal plays.
            delay((totalMs * .55f).toLong())
            contentReady = true
            delay(totalMs - (totalMs * .55f).toLong())
            finished = true
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (contentReady || finished) content()
        AnimatedVisibility(visible = !finished, exit = fadeOut(tween(420))) {
            CastDooSplashScene(rich = rich, totalMs = totalMs)
        }
    }
}

private fun segment(t: Float, from: Float, to: Float): Float = ((t - from) / (to - from)).coerceIn(0f, 1f)

private fun easeOutBack(x: Float): Float {
    val c1 = 1.70158f
    val c3 = c1 + 1f
    val p = x - 1f
    return 1f + c3 * p * p * p + c1 * p * p
}

/**
 * The splash sits on the same drifting grey, blue and pink glow as the sign-in screen, so when it
 * dissolves only the brand name leaves and the background keeps moving into login.
 * The name wipes in from the left with a soft pop, a live dot starts blinking, and rings spread
 * out from behind it like a broadcast signal.
 */
@Composable
private fun CastDooSplashScene(rich: Boolean, totalMs: Long) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(totalMs.toInt(), easing = LinearEasing)) }
    val t = progress.value
    val pulse = if (rich) rememberInfiniteTransition(label = "splash-pulse").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart), label = "dot"
    ).value else 1f

    CastDooBackdrop(base = CastDooPalette.LightBackground) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }, contentAlignment = Alignment.Center) {
            if (rich) {
                Canvas(Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2f, size.height * .47f)
                    for (i in 0 until 3) {
                        val local = segment(t, .12f + i * .10f, .70f + i * .10f)
                        if (local <= 0f || local >= 1f) continue
                        drawCircle(
                            color = (if (i == 1) CastDooPalette.AccentPink else CastDooPalette.Accent).copy(alpha = (1f - local) * .22f),
                            radius = size.minDimension * (.18f + .55f * local),
                            center = c,
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val reveal = segment(t, .06f, .52f)
                val pop = easeOutBack(segment(t, .06f, .60f))
                Box(
                    Modifier
                        .graphicsLayer {
                            scaleX = .86f + .14f * pop
                            scaleY = .86f + .14f * pop
                            alpha = segment(t, .0f, .12f)
                            compositingStrategy = CompositingStrategy.Offscreen
                        }
                        .drawWithContent {
                            // Wipe the name in from the left edge.
                            val edge = size.width * reveal
                            clipRect(left = 0f, top = -size.height, right = edge, bottom = size.height * 2f) {
                                this@drawWithContent.drawContent()
                            }
                        }
                ) {
                    CastDooWordmark(fontSize = 56.sp, animated = rich)
                }
                Row(
                    Modifier
                        .padding(top = 26.dp)
                        .graphicsLayer {
                            val a = segment(t, .50f, .72f)
                            alpha = a
                            translationY = (1f - a) * 14.dp.toPx()
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        Modifier
                            .size(9.dp)
                            .graphicsLayer {
                                val s = if (rich) .75f + .25f * (1f - kotlin.math.abs(pulse * 2f - 1f)) else 1f
                                scaleX = s; scaleY = s
                            }
                            .background(CastDooPalette.AccentPink, androidx.compose.foundation.shape.CircleShape)
                    )
                    Text(
                        "Stream, record, hang out",
                        color = CastDooPalette.Ink.copy(alpha = .78f),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}
