package app.streamforge.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Native lightweight animated PING character. Inspired by PING's generated
 * periwinkle/violet jelly identity, with a floating coral notification bead.
 * Uses Compose Canvas instead of decoding an animated image every frame.
 */
@Composable
internal fun PingMascot(size: Dp = 82.dp, working: Boolean = false, speaking: Boolean = false, celebrating: Boolean = false) {
    val transition = rememberInfiniteTransition(label = "ping-motion")
    val bob by transition.animateFloat(
        initialValue = 0f, targetValue = -0.055f,
        animationSpec = infiniteRepeatable(tween(1050, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "ping-bob"
    )
    val pulse by transition.animateFloat(
        initialValue = 1f, targetValue = 1.035f,
        animationSpec = infiniteRepeatable(tween(if (working) 450 else if (speaking) 600 else if (celebrating) 500 else 1300), RepeatMode.Reverse),
        label = "ping-breathe"
    )
    val bead by transition.animateFloat(
        initialValue = 0f, targetValue = -0.07f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "ping-bead"
    )
    val sway by transition.animateFloat(initialValue = -2f, targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(if (speaking) 280 else 1100), RepeatMode.Reverse), label = "ping-sway")
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        drawContext.transform.translate(0f, bob * h)
        drawContext.transform.scale(pulse, pulse, Offset(.5f * w, .5f * h))
        val body = Path().apply {
            moveTo(.12f*w, .51f*h)
            cubicTo(.12f*w, .22f*h, .38f*w, .18f*h, .65f*w, .23f*h)
            cubicTo(.79f*w, .25f*h, .86f*w, .19f*h, .88f*w, .12f*h)
            cubicTo(.96f*w, .30f*h, .89f*w, .37f*h, .94f*w, .55f*h)
            cubicTo(.99f*w, .88f*h, .73f*w, .93f*h, .49f*w, .93f*h)
            cubicTo(.22f*w, .93f*h, .08f*w, .81f*h, .12f*w, .51f*h)
            close()
        }
        val center = Offset(.51f*w, (.53f+bob)*h)
        rotate(if (speaking) sway * 2f else if (celebrating) sway * 3f else sway, center) {
            drawPath(body, Brush.linearGradient(listOf(Color(0xFF6AEFFF),Color(0xFF7A9CFF),Color(0xFFB65BFF),Color(0xFF6426DB)),
                start = Offset(.12f*w,.22f*h), end = Offset(.75f*w,.96f*h)))
            drawOval(Brush.radialGradient(listOf(Color(0xFFDFD7FF).copy(alpha=.65f), Color.Transparent),
                center=Offset(.50f*w,.52f*h),radius=.43f*w),
                topLeft=Offset(.18f*w,.26f*h),size=Size(.69f*w,.58f*h))
            drawOval(Color.White.copy(alpha=.38f), topLeft=Offset(.23f*w,.28f*h), size=Size(.36f*w,.09f*h))
            val eye = Color(0xFF1C135A)
            drawRoundRect(eye, topLeft=Offset(.35f*w,.49f*h),size=Size(.09f*w,.19f*h),
                cornerRadius=androidx.compose.ui.geometry.CornerRadius(.05f*w))
            drawRoundRect(eye, topLeft=Offset(.65f*w,.49f*h),size=Size(.09f*w,.19f*h),
                cornerRadius=androidx.compose.ui.geometry.CornerRadius(.05f*w))
            drawCircle(Color.White,radius=.018f*w,center=Offset(.38f*w,.525f*h))
            drawCircle(Color.White,radius=.018f*w,center=Offset(.68f*w,.525f*h))
            val smile=Path().apply {
                moveTo(.49f*w,.71f*h)
                quadraticTo(.54f*w,(if (speaking) .83f else .79f)*h,.61f*w,.71f*h)
            }
            drawPath(smile,eye,style=Stroke(width=.028f*w,cap=androidx.compose.ui.graphics.StrokeCap.Round))
        }
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFFD1C2),Color(0xFFFF4757),Color(0xFFCB163F))),
            radius=.068f*w,center=Offset(.89f*w,(.10f+bead)*h))
        drawCircle(Color.White.copy(alpha=.7f),radius=.017f*w,center=Offset(.87f*w,(.075f+bead)*h))
        if (celebrating) {
            drawCircle(Color(0xFFFFB3E5),radius=.018f*w,center=Offset(.12f*w,.17f*h))
            drawCircle(Color(0xFF8EEBFF),radius=.022f*w,center=Offset(.84f*w,.36f*h))
        }
    }
}
