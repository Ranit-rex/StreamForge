package app.streamforge.stream

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface

/**
 * Shared CastDoo wordmark used by Studio preview and the encoded scene compositor.
 * Static text wordmark in CastDoo brand colours, with a compact product descriptor.
 */
object CastDooBrandmarkRenderer {
    fun draw(canvas: Canvas, width: Float, height: Float, phase: Float) {
        if (width <= 0f || height <= 0f) return

        val textSize = (width * .052f).coerceIn(28f, 68f)
        val margin = (width * .032f).coerceIn(16f, 44f)
        val typeface = Typeface.create("sans-serif", Typeface.BOLD)
        val castPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.textSize = textSize
            this.typeface = typeface
            setShadowLayer(textSize * .10f, 0f, textSize * .035f, 0xB8000000.toInt())
        }
        val castWidth = castPaint.measureText("Cast")
        val dooWidth = castPaint.measureText("Doo")
        val totalWidth = castWidth + dooWidth
        val left = (width - margin - totalWidth).coerceAtLeast(margin)
        val taglineSize = (textSize * .205f).coerceIn(6f, 14f)
        val taglinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(224, 233, 248)
            this.textSize = taglineSize
            this.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setShadowLayer(taglineSize * .16f, 0f, 1f, 0xA0000000.toInt())
        }
        val tagline = "Streaming software and community app"
        val baseline = height - margin - taglineSize * 1.55f - castPaint.descent()

        canvas.drawText("Cast", left, baseline, castPaint)

        val sweep = 0.5f // Fixed brand colours; no animation.
        val shaderMatrix = Matrix().apply {
            setTranslate((sweep * 2f - 1f) * totalWidth, 0f)
        }
        val wordGradient = LinearGradient(
            left - totalWidth, 0f, left + totalWidth * 2f, 0f,
            intArrayOf(
                Color.rgb(31, 105, 238),
                Color.rgb(35, 170, 255),
                Color.rgb(132, 91, 255),
                Color.rgb(244, 91, 169)
            ),
            floatArrayOf(0f, .38f, .72f, 1f),
            Shader.TileMode.CLAMP
        ).apply { setLocalMatrix(shaderMatrix) }
        val dooPaint = Paint(castPaint).apply { shader = wordGradient }
        canvas.drawText("Doo", left + castWidth, baseline, dooPaint)

        val underlineY = baseline + castPaint.descent() * .42f
        val underlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = (textSize * .075f).coerceIn(2f, 5f)
            shader = LinearGradient(
                left, underlineY, left + totalWidth, underlineY,
                intArrayOf(
                    Color.rgb(245, 83, 157),
                    Color.rgb(151, 83, 255),
                    Color.rgb(34, 132, 255)
                ),
                null,
                Shader.TileMode.CLAMP
            )
            setShadowLayer(textSize * .04f, 0f, 1f, 0x90000000.toInt())
        }
        val underlineShift = 0f
        canvas.drawLine(
            left + underlineShift,
            underlineY,
            left + totalWidth + underlineShift,
            underlineY,
            underlinePaint
        )
        canvas.drawText(tagline, left, underlineY + taglineSize * 1.45f, taglinePaint)
    }
}
