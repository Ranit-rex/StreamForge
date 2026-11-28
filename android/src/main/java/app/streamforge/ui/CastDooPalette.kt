package app.streamforge.ui

import androidx.compose.ui.graphics.Color

/**
 * CastDoo mobile design tokens.
 * Cool grey canvas, restrained lilac actions, and quiet blue/pink surface undertones.
 * Keep feature screens on these shared roles rather than introducing local colours.
 */
object CastDooPalette {
    // Core dark ink and shared surfaces
    val Ink = Color(0xFF292A32)
    val Surface = Color(0xFFF8F7FA)
    val SurfaceRaised = Color(0xFFEEF0F5)
    val SurfaceHighest = Color(0xFFE5E8F0)
    val Accent = Color(0xFF7865C9)
    val AccentAlt = Color(0xFF587FA8)
    val Text = Color(0xFF292A32)
    val Muted = Color(0xFF696B76)
    val Rule = Color(0xFFDADCE4)

    // Semantic states
    val Success = Color(0xFF28765D)
    val SuccessSurface = Color(0xFFE1F0E9)
    val Warning = Color(0xFF9A5C2E)
    val WarningSurface = Color(0xFFF8EBDD)
    val Danger = Color(0xFFB34E5A)
    val DangerSurface = Color(0xFFF7E8EB)
    val Focus = Color(0xFF6752B8)

    // Light mode: cool grey canvas with a soft blue cast
    val LightBackground = Color(0xFFF0F2F6)
    val LightSurface = Color(0xFFF8F7FA)
    val LightSurfaceRaised = Color(0xFFEAEDF4)
    val LightText = Color(0xFF292A32)
    val LightMuted = Color(0xFF696B76)
    val LightRule = Color(0xFFDADCE4)

    // Supporting tints used sparingly on grouped content
    val LavenderTint = Color(0xFFECE8F8)
    val MintTint = Color(0xFFE4F1EB)
    val PeachTint = Color(0xFFF8EDE3)
    val BlueTint = Color(0xFFE8EEF7)
    val PinkTint = Color(0xFFF4EBF1)
}
