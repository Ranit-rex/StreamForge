package app.streamforge.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * CastDoo screen motion system.
 * Provides a visible spring-like screen entrance and slowly drifting blue/pink
 * ambient light pools. Keep transitions short enough to feel responsive.
 */
@Composable
fun Modifier.castDooScreenEntrance(): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(durationMillis = 720, easing = FastOutSlowInEasing))
    }
    val value = progress.value
    return this.graphicsLayer {
        alpha = value
        translationY = (1f - value) * 30.dp.toPx()
        scaleX = 0.965f + (0.035f * value)
        scaleY = 0.965f + (0.035f * value)
    }
}

/** Moving ambient colour wash; base grey is drawn here so the lights remain visible. */
@Composable
fun Modifier.castDooAmbientMotion(): Modifier {
    val drift = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            drift.animateTo(1f, tween(5600, easing = FastOutSlowInEasing))
            drift.animateTo(0f, tween(5600, easing = FastOutSlowInEasing))
        }
    }
    val phase = drift.value
    return this.drawBehind {
        drawRect(Color(0xFFE3E6EE))
        drawRect(
            Brush.radialGradient(
                colors = listOf(Color(0xFF8DB8EA).copy(alpha = 0.58f), Color(0xFFB7D2F1).copy(alpha = 0.26f), Color.Transparent),
                center = Offset(size.width * (0.12f + 0.72f * phase), size.height * 0.18f),
                radius = size.maxDimension * 0.88f
            )
        )
        drawRect(
            Brush.radialGradient(
                colors = listOf(Color(0xFFE7AFCB).copy(alpha = 0.36f), Color(0xFFF0D4E2).copy(alpha = 0.16f), Color.Transparent),
                center = Offset(size.width * (0.88f - 0.55f * phase), size.height * 0.86f),
                radius = size.maxDimension * 0.78f
            )
        )
    }
}

/** Consistent CastDoo touch target used by cards and accordion rows. */
fun Modifier.castDooClickable(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)
