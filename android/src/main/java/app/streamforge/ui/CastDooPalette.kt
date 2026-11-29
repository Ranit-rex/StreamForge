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
    val Surface = Color(0xFFF6F6F9)
    val SurfaceRaised = Color(0xFFE6E7EE)
    val SurfaceHighest = Color(0xFFDCDEE8)
    val Accent = Color(0xFF7060C8)
    val AccentAlt = Color(0xFF4B84C4)
    val AccentPink = Color(0xFFD4558F)
    val Text = Color(0xFF1E1F27)
    val Muted = Color(0xFF53566A)
    val Rule = Color(0xFFCFD2DE)

    // Semantic states
    val Success = Color(0xFF1F7157)
    val SuccessSurface = Color(0xFFDDEFE6)
    val Warning = Color(0xFF93551F)
    val WarningSurface = Color(0xFFF8E9D8)
    val Danger = Color(0xFFB0384A)
    val DangerSurface = Color(0xFFF7E3E8)
    val Focus = Color(0xFF5C48B0)

    // Light mode: graphite-grey canvas with a soft blue/pink cast
    val LightBackground = Color(0xFFE8E9EF)
    val LightSurface = Color(0xFFF6F6F9)
    val LightSurfaceRaised = Color(0xFFE4E5ED)
    val LightText = Color(0xFF1E1F27)
    val LightMuted = Color(0xFF53566A)
    val LightRule = Color(0xFFCFD2DE)

    // Supporting tints used on grouped content
    val LavenderTint = Color(0xFFE6E1F7)
    val MintTint = Color(0xFFDCEEE6)
    val PeachTint = Color(0xFFF8EADF)
    val BlueTint = Color(0xFFDDE8F7)
    val PinkTint = Color(0xFFF7E0EB)

    // Backdrop glow colours (drawn translucent behind content)
    val GlowBlue = Color(0xFF6FA2E6)
    val GlowPink = Color(0xFFEE8DB6)
    val GlowLilac = Color(0xFFA796F0)
}
