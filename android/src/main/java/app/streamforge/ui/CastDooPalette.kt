package app.streamforge.ui

import androidx.compose.ui.graphics.Color

/**
 * CastDoo mobile design tokens.
 * Soft graphite-grey canvas with blue and pink undertones, lilac actions.
 * Text roles are deliberately dark: never put Color.White text on a light surface —
 * use [Text] / [Muted]. White is only for text drawn over video or on saturated fills.
 * Keep feature screens on these shared roles rather than introducing local colours.
 */
object CastDooPalette {
    // Core dark ink and shared surfaces
    val Ink = Color(0xFF23242C)
    val Surface = Color(0xFFF0F5FC)
    val SurfaceRaised = Color(0xFFDCE9F8)
    val SurfaceHighest = Color(0xFFCFDFF2)
    val Accent = Color(0xFF246FE5)
    val AccentAlt = Color(0xFF1763C6)
    val AccentPink = Color(0xFFD96A9D)
    val Text = Color(0xFF1E1F27)
    val Muted = Color(0xFF53566A)
    val Rule = Color(0xFFBDCEE3)

    // Semantic states
    val Success = Color(0xFF1F7157)
    val SuccessSurface = Color(0xFFDDEFE6)
    val Warning = Color(0xFF93551F)
    val WarningSurface = Color(0xFFF8E9D8)
    val Danger = Color(0xFFB0384A)
    val DangerSurface = Color(0xFFF7E3E8)
    val Focus = Color(0xFF1D65D8)

    // Light mode: graphite-grey canvas with a soft blue/pink cast
    val LightBackground = Color(0xFFE0EAF7)
    val LightSurface = Color(0xFFF0F5FC)
    val LightSurfaceRaised = Color(0xFFDCE9F8)
    val LightText = Color(0xFF1E1F27)
    val LightMuted = Color(0xFF53566A)
    val LightRule = Color(0xFFBDCEE3)

    // Supporting tints used on grouped content
    val LavenderTint = Color(0xFFE6E1F7)
    val MintTint = Color(0xFFDCEEE6)
    val PeachTint = Color(0xFFF8EADF)
    val BlueTint = Color(0xFFD0E3FC)
    val PinkTint = Color(0xFFF6E4ED)

    // Backdrop glow colours (drawn translucent behind content)
    val GlowBlue = Color(0xFF438FEF)
    val GlowPink = Color(0xFFE88CB4)
    val GlowLilac = Color(0xFF8DAEF0)
}
