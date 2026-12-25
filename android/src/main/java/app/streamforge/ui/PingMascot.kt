package app.streamforge.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * PING uses the original glossy 3D PNG supplied by the creator.
 * The same original artwork is animated with lightweight Compose transforms.
 */
@Composable
internal fun PingMascot(
    size: Dp = 82.dp,
    working: Boolean = false,
    speaking: Boolean = false,
    celebrating: Boolean = false
) {
    val context = LocalContext.current
    val image = remember(context) {
        runCatching {
            context.assets.open("ping/ping.png").use { stream ->
                BitmapFactory.decodeStream(stream)?.asImageBitmap()
            }
        }.getOrNull()
    }
    val transition = rememberInfiniteTransition(label = "ping-3d-motion")
    val bob by transition.animateFloat(
        initialValue = 0f, targetValue = if (working) -9f else -5f,
        animationSpec = infiniteRepeatable(tween(if (working) 520 else 1250, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "ping-float"
    )
    val breathe by transition.animateFloat(
        initialValue = 0.98f,
        targetValue = if (working) 1.075f else if (speaking) 1.06f else if (celebrating) 1.11f else 1.025f,
        animationSpec = infiniteRepeatable(tween(if (working) 440 else if (speaking) 300 else 1150), RepeatMode.Reverse),
        label = "ping-breathe"
    )
    val tilt by transition.animateFloat(
        initialValue = if (celebrating) -8f else -2f,
        targetValue = if (celebrating) 8f else if (speaking) 5f else 2f,
        animationSpec = infiniteRepeatable(tween(if (speaking) 300 else if (celebrating) 430 else 1600), RepeatMode.Reverse),
        label = "ping-tilt"
    )
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = "PING glossy 3D assistant",
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(size).graphicsLayer {
                translationY = bob * density
                scaleX = breathe
                scaleY = breathe
                rotationZ = tilt
            }
        )
    }
}
