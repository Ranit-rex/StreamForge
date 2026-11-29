package app.streamforge.ui

import android.app.ActivityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * CastDoo motion language:
 * - screen content rises and fades once
 * - blue and pink ambient lights orbit slowly behind the interface
 * - cards rise, while compact controls pop into place
 *
 * Motion is transform/alpha/draw-only. Low-RAM devices keep a static ambient
 * canvas to avoid spending frames on decorative movement.
 */
@Composable
fun Modifier.castDooScreenEntrance(triggerKey: Any? = Unit): Modifier {
    val progress = remember(triggerKey) { Animatable(0f) }
    LaunchedEffect(triggerKey) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(durationMillis = 520, easing = FastOutSlowInEasing))
    }
    return this.graphicsLayer {
        val value = progress.value
        alpha = value
        translationY = (1f - value) * 24.dp.toPx()
        scaleX = 0.975f + (0.025f * value)
        scaleY = 0.975f + (0.025f * value)
    }
}

/** Card entrance: short rise and settle, intended for distinct content panels. */
@Composable
fun Modifier.castDooCardEntrance(delayMillis: Long = 0L): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (delayMillis > 0L) delay(delayMillis)
        progress.animateTo(1f, tween(durationMillis = 480, easing = FastOutSlowInEasing))
    }
    return this.graphicsLayer {
        val value = progress.value
        alpha = value
        translationY = (1f - value) * 15.dp.toPx()
        scaleX = 0.985f + 0.015f * value
        scaleY = 0.985f + 0.015f * value
    }
}

/** Compact controls use a gentle scale-pop instead of the card's vertical rise. */
@Composable
fun Modifier.castDooPopEntrance(delayMillis: Long = 0L): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (delayMillis > 0L) delay(delayMillis)
        progress.animateTo(1f, tween(durationMillis = 360, easing = FastOutSlowInEasing))
    }
    return this.graphicsLayer {
        val value = progress.value
        alpha = value
        scaleX = 0.92f + 0.08f * value
        scaleY = 0.92f + 0.08f * value
    }
}

/** Small status pulse for live/recording indicators. */
@Composable
fun Modifier.castDooStatusPulse(periodMillis: Int = 1_900): Modifier {
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse.animateTo(1f, tween(periodMillis / 2, easing = FastOutSlowInEasing))
            pulse.animateTo(0f, tween(periodMillis / 2, easing = FastOutSlowInEasing))
        }
    }
    return this.graphicsLayer {
        val value = pulse.value
        scaleX = 1f + value * 0.22f
        scaleY = 1f + value * 0.22f
        alpha = 1f - value * 0.10f
    }
}

/**
 * Rotating ambient colour wash. Snapshot state is read inside drawBehind so
 * frames invalidate drawing, not the entire Compose tree.
 */
@Composable
fun Modifier.castDooAmbientMotion(baseColor: Color = Color(0xFFE1E5ED)): Modifier {
    val context = LocalContext.current
    val lowRam = remember(context) {
        context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    }
    val orbit = remember { Animatable(0f) }
    LaunchedEffect(lowRam) {
        if (!lowRam) {
            while (true) {
                orbit.animateTo(360f, tween(durationMillis = 28_000, easing = LinearEasing))
                orbit.snapTo(0f)
            }
        }
    }
    return this.drawBehind {
        drawRect(baseColor)
        val radians = orbit.value * (PI.toFloat() / 180f)
        val blueX = 0.5f + 0.43f * cos(radians)
        val blueY = 0.5f + 0.34f * sin(radians)
        val pinkAngle = radians + 2.35f
        val pinkX = 0.5f + 0.42f * cos(pinkAngle)
        val pinkY = 0.5f + 0.34f * sin(pinkAngle)

        // Broad, translucent colour clouds create a soft mist rather than hard light spots.
        drawRect(
            Brush.radialGradient(
                colors = listOf(
                    Color(0xFF78B6F4).copy(alpha = 0.25f),
                    Color(0xFF9CCAF3).copy(alpha = 0.13f),
                    Color.Transparent
                ),
                center = Offset(size.width * blueX, size.height * blueY),
                radius = size.maxDimension * 0.88f
            )
        )
        drawRect(
            Brush.radialGradient(
                colors = listOf(
                    Color(0xFF8FC1F2).copy(alpha = 0.13f),
                    Color.Transparent
                ),
                center = Offset(size.width * (blueX * 0.72f + 0.14f), size.height * (blueY * 0.72f + 0.12f)),
                radius = size.maxDimension * 0.48f
            )
        )
        drawRect(
            Brush.radialGradient(
                colors = listOf(
                    Color(0xFFEE91BD).copy(alpha = 0.22f),
                    Color(0xFFF2B8D2).copy(alpha = 0.12f),
                    Color.Transparent
                ),
                center = Offset(size.width * pinkX, size.height * pinkY),
                radius = size.maxDimension * 0.84f
            )
        )
        drawRect(
            Brush.radialGradient(
                colors = listOf(
                    Color(0xFFF0A9CA).copy(alpha = 0.12f),
                    Color.Transparent
                ),
                center = Offset(size.width * (pinkX * 0.76f + 0.10f), size.height * (pinkY * 0.76f + 0.12f)),
                radius = size.maxDimension * 0.46f
            )
        )
    }
}

/** Consistent touch target used by cards and accordion rows. */
fun Modifier.castDooClickable(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)
