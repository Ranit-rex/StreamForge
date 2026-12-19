package app.streamforge.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * CastDoo semantic palette. All shared roles are observable so every screen
 * follows the selected appearance without rebuilding individual features.
 */
object CastDooPalette {
    var Ink by mutableStateOf(Color(0xFF23242C))
    var Surface by mutableStateOf(Color(0xFFF0F5FC))
    var ChatBackground by mutableStateOf(Color(0xFFFFFFFF))
    var SurfaceRaised by mutableStateOf(Color(0xFFDCE9F8))
    var SurfaceHighest by mutableStateOf(Color(0xFFCFDFF2))
    var Accent by mutableStateOf(Color(0xFF246FE5))
    var AccentAlt by mutableStateOf(Color(0xFF1763C6))
    var AccentPink by mutableStateOf(Color(0xFFD96A9D))
    var Text by mutableStateOf(Color(0xFF1E1F27))
    var Muted by mutableStateOf(Color(0xFF53566A))
    var Rule by mutableStateOf(Color(0xFFBDCEE3))

    var Success by mutableStateOf(Color(0xFF1F7157))
    var SuccessSurface by mutableStateOf(Color(0xFFDDEFE6))
    var Warning by mutableStateOf(Color(0xFF93551F))
    var WarningSurface by mutableStateOf(Color(0xFFF8E9D8))
    var Danger by mutableStateOf(Color(0xFFB0384A))
    var DangerSurface by mutableStateOf(Color(0xFFF7E3E8))
    var Focus by mutableStateOf(Color(0xFF1D65D8))

    // Legacy Light* names remain available to existing screens and map to the
    // active semantic theme, avoiding mixed light/dark feature surfaces.
    var LightBackground by mutableStateOf(Color(0xFFE0EAF7))
    var LightSurface by mutableStateOf(Color(0xFFF0F5FC))
    var LightSurfaceRaised by mutableStateOf(Color(0xFFDCE9F8))
    var LightText by mutableStateOf(Color(0xFF1E1F27))
    var LightMuted by mutableStateOf(Color(0xFF53566A))
    var LightRule by mutableStateOf(Color(0xFFBDCEE3))

    var LavenderTint by mutableStateOf(Color(0xFFE6E1F7))
    var MintTint by mutableStateOf(Color(0xFFDCEEE6))
    var PeachTint by mutableStateOf(Color(0xFFF8EADF))
    var BlueTint by mutableStateOf(Color(0xFFD0E3FC))
    var PinkTint by mutableStateOf(Color(0xFFF6E4ED))

    var GlowBlue by mutableStateOf(Color(0xFF438FEF))
    var GlowPink by mutableStateOf(Color(0xFFE88CB4))
    var GlowLilac by mutableStateOf(Color(0xFF8DAEF0))

    init {
        applyTheme("black")
        Accent = Color(0xFF246FE5)
    }

    fun applyTheme(mode: String) {
        when (mode) {
            "black" -> {
                Ink = Color(0xFF000000); Surface = Color(0xFF000000)
                SurfaceRaised = Color(0xFF000000); SurfaceHighest = Color(0xFF000000)
                ChatBackground = Color(0xFF000000)
                Text = Color(0xFFFFFFFF); Muted = Color(0xFFB8B8B8); Rule = Color(0x66FFFFFF)
                LightBackground = Color(0xFF000000); LightSurface = Surface
                LightSurfaceRaised = SurfaceRaised; LightText = Text; LightMuted = Muted; LightRule = Rule
                SuccessSurface = Color(0xFF15372B); WarningSurface = Color(0xFF382B18); DangerSurface = Color(0xFF351B22)
                LavenderTint = Color(0xFF292333); MintTint = Color(0xFF182B24); PeachTint = Color(0xFF30231B)
                BlueTint = Color(0xFF17263A); PinkTint = Color(0xFF301E29)
                GlowBlue = Color(0xFF263F68); GlowPink = Color(0xFF4A2A3A); GlowLilac = Color(0xFF342C55)
            }
            "white" -> {
                Ink = Color(0xFFFFFFFF); Surface = Color(0xFFFFFFFF)
                SurfaceRaised = Color(0xFFF5F5F5); SurfaceHighest = Color(0xFFEEEEEE)
                ChatBackground = Color(0xFFFFFFFF)
                Text = Color(0xFF111111); Muted = Color(0xFF666666); Rule = Color(0x33111111)
                LightBackground = Color(0xFFFFFFFF); LightSurface = Surface
                LightSurfaceRaised = SurfaceRaised; LightText = Text; LightMuted = Muted; LightRule = Rule
                SuccessSurface = Color(0xFFE4F4EA); WarningSurface = Color(0xFFFFF1DA); DangerSurface = Color(0xFFFBE8EB)
                LavenderTint = Color(0xFFF0EDFA); MintTint = Color(0xFFE8F5EE); PeachTint = Color(0xFFFFF0E4)
                BlueTint = Color(0xFFEAF2FF); PinkTint = Color(0xFFFBEAF1)
                GlowBlue = Color(0xFFDCEAFF); GlowPink = Color(0xFFF8E0EB); GlowLilac = Color(0xFFE8E3FA)
            }
            else -> { // Classic blue + white theme retained for existing users.
                Ink = Color(0xFF23242C); Surface = Color(0xFFF0F5FC)
                SurfaceRaised = Color(0xFFDCE9F8); SurfaceHighest = Color(0xFFCFDFF2)
                ChatBackground = Color(0xFFE0EAF7)
                Text = Color(0xFF1E1F27); Muted = Color(0xFF53566A); Rule = Color(0xFFBDCEE3)
                LightBackground = Color(0xFFE0EAF7); LightSurface = Surface
                LightSurfaceRaised = SurfaceRaised; LightText = Text; LightMuted = Muted; LightRule = Rule
                SuccessSurface = Color(0xFFDDEFE6); WarningSurface = Color(0xFFF8E9D8); DangerSurface = Color(0xFFF7E3E8)
                LavenderTint = Color(0xFFE6E1F7); MintTint = Color(0xFFDCEEE6); PeachTint = Color(0xFFF8EADF)
                BlueTint = Color(0xFFD0E3FC); PinkTint = Color(0xFFF6E4ED)
                GlowBlue = Color(0xFF438FEF); GlowPink = Color(0xFFE88CB4); GlowLilac = Color(0xFF8DAEF0)
            }
        }
    }
}
