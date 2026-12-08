package app.streamforge.stream

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface

/**
 * CastDoo wordmark drawn exactly like the app header: "Cast" in ink, "Doo" in the blue, lilac and
 * pink gradient, bold italic, with the swoosh underneath. A light halo keeps it readable on dark
 * and bright games alike. Used by Studio preview and the encoded scene compositor.
 */
object CastDooBrandmarkRenderer {
    private const val INK = 0xFF23242C.toInt()
    private val GRADIENT = intArrayOf(0xFF1763C6.toInt(), 0xFF246FE5.toInt(), 0xFFD96A9D.toInt())

    @Suppress("UNUSED_PARAMETER")
    fun draw(canvas: Canvas, width: Float, height: Float, phase: Float) {
        if (width <= 0f || height <= 0f) return
        val size = (width * .040f).coerceIn(24f, 56f)
        val margin = (width * .026f).coerceIn(14f, 44f)
        val face = Typeface.create(Typeface.DEFAULT_BOLD, Typeface.BOLD_ITALIC)
        fun textPaint() = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = face; textSize = size; letterSpacing = -0.04f; isFakeBoldText = true
        }
        val cast = textPaint()
        val doo = textPaint()
        val castW = cast.measureText("Cast")
        val total = castW + doo.measureText("Doo")
        val left = (width - margin - total).coerceAtLeast(margin)
        val baseline = height - margin - size * .34f
        doo.shader = LinearGradient(left + castW, baseline - size, left + total, baseline, GRADIENT, null, Shader.TileMode.CLAMP)
        cast.color = INK
        val halo = textPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = size * .16f
            color = 0xAAFFFFFF.toInt(); strokeJoin = Paint.Join.ROUND
        }
        canvas.drawText("Cast", left, baseline, halo)
        canvas.drawText("Doo", left + castW, baseline, halo)
        canvas.drawText("Cast", left, baseline, cast)
        canvas.drawText("Doo", left + castW, baseline, doo)

        val y = baseline + size * .16f
        val swoosh = Path().apply {
            moveTo(left + total * .02f, y)
            quadTo(left + total * .5f, y + size * .16f, left + total * .98f, y - size * .07f)
        }
        val under = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        }
        canvas.drawPath(swoosh, under.apply { shader = null; color = 0x96FFFFFF.toInt(); strokeWidth = size * .17f })
        canvas.drawPath(swoosh, under.apply {
            strokeWidth = size * .09f
            shader = LinearGradient(left, 0f, left + total, 0f, GRADIENT, null, Shader.TileMode.CLAMP)
        })
    }
}
