package app.streamforge.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.ViewQuilt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun CastDooGuideCenter(
    onBack: () -> Unit,
    onOpenStudio: () -> Unit,
    onOpenScenes: () -> Unit
) {
    val motion = rememberInfiniteTransition(label = "guide-preview")
    val pulse by motion.animateFloat(
        initialValue = 0.72f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "live-pulse"
    )
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Creator guide", color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Back") }
        }
        Text("Learn the tools by seeing how they work.", color = CastDooPalette.Muted, fontSize = 12.sp)
        Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("LIVE SCENE PREVIEW", color = CastDooPalette.Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = .8.sp, modifier = Modifier.weight(1f))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(CastDooPalette.Danger.copy(alpha = pulse)))
                        Text("DEMO", color = CastDooPalette.Danger, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
                Box(
                    Modifier.fillMaxWidth().height(184.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF101722)).padding(12.dp)
                ) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.weight(1f).height(22.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF27384D)))
                            Box(Modifier.width(42.dp).height(22.dp).clip(RoundedCornerShape(5.dp)).background(CastDooPalette.Danger.copy(alpha = pulse)))
                        }
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Box(Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Color(0xFF24364A)), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Icon(Icons.Outlined.Movie, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                                    Text("GAME CAPTURE", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Box(Modifier.width(74.dp).fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Color(0xFF40566C)), contentAlignment = Alignment.Center) {
                                Text("CAM", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            repeat(4) { index ->
                                Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(if (index == 1) CastDooPalette.Accent.copy(alpha = pulse) else Color(0xFF425267)))
                            }
                        }
                    }
                }
                Text("This is a live animated prototype. Your actual Scene preview uses your selected sources and layout.", color = CastDooPalette.Muted, fontSize = 11.sp, lineHeight = 16.sp)
            }
        }
        GuideStep("01", "Start in Studio", "Choose your stream destination, video quality and audio. Record locally or configure your RTMP stream.", Icons.Outlined.LiveTv, onOpenStudio)
        GuideStep("02", "Build a Scene", "Add screen capture, camera, text, images and video layers. Arrange and resize each layer in the preview.", Icons.Outlined.ViewQuilt, onOpenScenes)
        GuideStep("03", "Manage recordings", "Open your library to play, rename, export or remove saved recordings.", Icons.Outlined.Movie, onOpenStudio)
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun GuideStep(
    number: String,
    title: String,
    detail: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(color = CastDooPalette.BlueTint, shape = RoundedCornerShape(12.dp)) {
                Icon(icon, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.padding(11.dp).size(22.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("$number  $title", color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(detail, color = CastDooPalette.Muted, fontSize = 11.sp, lineHeight = 16.sp)
            }
            TextButton(onClick = onClick) { Icon(Icons.Outlined.PlayArrow, contentDescription = "Open", tint = CastDooPalette.Accent) }
        }
    }
}
