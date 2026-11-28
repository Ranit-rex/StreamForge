package app.streamforge.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * CastDoo reusable motion system.
 * Applied to screen roots so transitions and ambient colour movement are visible
 * during real navigation, not just isolated demo components.
 */
@Composable
fun Modifier.castDooScreenEntrance(): Modifier {
    val progress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(620, easing = FastOutSlowInEasing),
        label = "castdoo-screen-enter"
    )
    return this.graphicsLayer {
        alpha = progress
        val lift = (1f - progress)
        translationY = lift * 28.dp.toPx()
        scaleX = 0.975f + (0.025f * progress)
        scaleY = 0.975f + (0.025f * progress)
    }
}

/** Soft moving blue/pink light pools behind Studio and Scene content. */
@Composable
fun Modifier.castDooAmbientMotion(): Modifier {
    val transition = rememberInfiniteTransition(label = "castdoo-ambient")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(5200, easing = FastOutSlowInEasing)),
        label = "castdoo-ambient-drift"
    )
    val blueX = 0.18f + (0.64f * drift)
    val pinkX = 0.82f - (0.52f * drift)
    return this.drawBehind {
        val blueCenter = Offset(size.width * blueX, size.height * 0.12f)
        val pinkCenter = Offset(size.width * pinkX, size.height * 0.88f)
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(CastDooPalette.AmbientBlue.copy(alpha = 0.42f), CastDooPalette.AmbientBlue.copy(alpha = 0.13f), androidx.compose.ui.graphics.Color.Transparent),
                center = blueCenter,
                radius = size.maxDimension * 0.82f
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(CastDooPalette.AmbientPink.copy(alpha = 0.30f), CastDooPalette.AmbientPink.copy(alpha = 0.10f), androidx.compose.ui.graphics.Color.Transparent),
                center = pinkCenter,
                radius = size.maxDimension * 0.72f
            )
        )
    }
}
