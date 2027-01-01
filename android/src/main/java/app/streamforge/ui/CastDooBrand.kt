package app.streamforge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text

/** Shared text-only CastDoo identity for the studio, sign-in and release screens. */
@Composable
fun CastDooWordmark(
    fontSize: TextUnit = 22.sp,
    textColor: Color = CastDooPalette.LightText
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Cast", color = textColor, fontSize = fontSize, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)
        Text("Doo", color = CastDooPalette.Accent, fontSize = fontSize, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp)
        Box(
            Modifier.padding(start = 6.dp).size((fontSize.value * 0.22f).dp)
                .background(CastDooPalette.AccentPink, CircleShape)
        )
    }
}
