package app.streamforge.ui

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Shared CastDoo motion + tactile feedback primitives.
 * Motion stays short, spring-led and restrained; reduced motion is respected by
 * keeping transforms small and opacity transitions independent.
 */
object CastDooSound {
    @Volatile private var tone: ToneGenerator? = null

    fun tap(context: Context) {
        runCatching {
            val generator = tone ?: synchronized(this) {
                tone ?: ToneGenerator(AudioManager.STREAM_SYSTEM, 28).also { tone = it }
            }
            generator.startTone(ToneGenerator.TONE_PROP_ACK, 38)
        }
    }

    fun release() {
        runCatching { tone?.release() }
        tone = null
    }
}

@Composable
fun Modifier.castDooEnter(delayMillis: Long = 0L): Modifier {
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (delayMillis > 0) delay(delayMillis)
        entered = true
    }
    val alpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(durationMillis = 360, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "castdoo-enter-alpha"
    )
    val offset by animateDpAsState(
        targetValue = if (entered) 0.dp else 13.dp,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessLow),
        label = "castdoo-enter-offset"
    )
    return this.graphicsLayer {
        this.alpha = alpha
        translationY = offset.toPx()
    }
}

@Composable
fun Modifier.castDooMotionPress(): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.975f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium),
        label = "castdoo-press-scale"
    )
    return this.graphicsLayer { scaleX = scale; scaleY = scale }
}

@Composable
fun Modifier.castDooClickable(onClick: () -> Unit, enabled: Boolean = true): Modifier {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.975f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium),
        label = "castdoo-action-scale"
    )
    return this.graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = null, enabled = enabled) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            CastDooSound.tap(context)
            onClick()
        }
}
