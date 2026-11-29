package app.streamforge.ui

import androidx.compose.ui.graphics.Color

/**
 * CastDoo colour tokens: cool graphite surfaces with a stronger blue/pink
 * identity and readable contrast in both light and dark themes.
 */
object CastDooPalette {
    val Ink = Color(0xFF202633)
    // Dark surfaces are used by dark theme and the compact Scene editor.
    val Surface = Color(0xFF343D4D)
    val SurfaceRaised = Color(0xFF414D60)
    val SurfaceHighest = Color(0xFF505E73)
    val Accent = Color(0xFF7865C9)
    val AccentAlt = Color(0xFF3D91E0)
    val AccentPink = Color(0xFFD96FA6)
    val Text = Color(0xFFF1F3F8)
    val Muted = Color(0xFFB0B8C7)
    val Rule = Color(0xFF596579)

    val Success = Color(0xFF58B995)
    val SuccessSurface = Color(0xFF263F3A)
    val Warning = Color(0xFFE5A66B)
    val WarningSurface = Color(0xFF4B3A2D)
    val Danger = Color(0xFFE47785)
    val DangerSurface = Color(0xFF4A303B)
    val Focus = Color(0xFF9B8AE8)

    // Light theme is deliberately grey, not paper white.
    val LightBackground = Color(0xFFE1E5ED)
    val LightSurface = Color(0xFFE8EAF1)
    val LightSurfaceRaised = Color(0xFFDDE2EC)
    val LightText = Color(0xFF292F3B)
    val LightMuted = Color(0xFF687283)
    val LightRule = Color(0xFFCBD2DE)

    val LavenderTint = Color(0xFFE8E3F7)
    val MintTint = Color(0xFFDCEDE7)
    val PeachTint = Color(0xFFF2E5D9)
    val BlueTint = Color(0xFFC5DDF8)
    val PinkTint = Color(0xFFF1D8E6)
    val AmbientBlue = Color(0xFF6FA9E8)
    val AmbientPink = Color(0xFFE78FB8)
    // Compatibility tokens used by the legacy atmospheric motion layer.
    val GlowBlue = AmbientBlue
    val GlowPink = AmbientPink
    val GlowLilac = LavenderTint
}
