package app.streamforge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.ViewQuilt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun CastDooHomePage(
    isStreaming: Boolean,
    isRecording: Boolean,
    betaTester: Boolean,
    onOpenEditor: () -> Unit,
    onNavigate: (Int) -> Unit,
    onOpenAi: () -> Unit,
    onOpenGuide: () -> Unit,
    onOpenHelp: () -> Unit,
    onStartRecording: () -> Unit,
    onGoLive: () -> Unit
) {
    val active = isStreaming || isRecording
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    when {
                        isStreaming -> "YOU ARE LIVE"
                        isRecording -> "RECORDING IN PROGRESS"
                        else -> "YOUR CREATOR SPACE"
                    },
                    color = if (active) CastDooPalette.Danger else CastDooPalette.Accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.1.sp
                )
                Text(
                    when {
                        isStreaming -> "Your stream is on air"
                        isRecording -> "Your recording is running"
                        else -> "Create. Capture. Connect."
                    },
                    color = CastDooPalette.Text,
                    fontSize = 25.sp,
                    lineHeight = 31.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    if (active) "Your current session is ready to manage in Studio."
                    else "Start a stream, capture a recording or create with PING — all in one place.",
                    color = CastDooPalette.Muted,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Button(
                        onClick = onStartRecording,
                        modifier = Modifier.weight(1f).height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.Danger, contentColor = Color.White)
                    ) {
                        Icon(Icons.Outlined.FiberManualRecord, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.size(7.dp))
                        Text(if (isRecording) "Recording" else "Record", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Button(
                        onClick = onGoLive,
                        modifier = Modifier.weight(1f).height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.Danger, contentColor = Color.White)
                    ) {
                        Icon(Icons.Outlined.Videocam, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.size(7.dp))
                        Text(if (isStreaming) "Live now" else "Go Live", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        }

        if (betaTester) {
            Text("CREATE & EDIT", color = CastDooPalette.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            HomeDestination(
                "PING AI", "Ask questions, brainstorm and get help", Icons.Outlined.AutoAwesome,
                Modifier.fillMaxWidth(), onClick = onOpenAi
            )
            HomeDestination(
                "Video Editor", "Open your projects and edit clips", Icons.Outlined.VideoLibrary,
                Modifier.fillMaxWidth(), onClick = onOpenEditor
            )
        }
        Text("YOUR WORKSPACE", color = CastDooPalette.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HomeDestination(
                "Scenes", "Design your stream", Icons.Outlined.ViewQuilt,
                Modifier.weight(1f), onClick = { onNavigate(2) }
            )
            HomeDestination(
                "Recordings", "Your saved videos", Icons.Outlined.VideoLibrary,
                Modifier.weight(1f), onClick = { onNavigate(3) }
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HomeDestination(
                "Party", "Connect with people", Icons.Outlined.Groups,
                Modifier.weight(1f), onClick = { onNavigate(9) }
            )
            HomeDestination(
                "Guide", "See how features work", Icons.Outlined.Book,
                Modifier.weight(1f), onClick = onOpenGuide
            )
        }
        Surface(
            color = CastDooPalette.BlueTint,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().castDooPress(cue = CastDooCue.Select, onClick = onOpenHelp)
        ) {
            Row(Modifier.padding(horizontal = 15.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.HelpOutline, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.size(23.dp))
                Column(Modifier.weight(1f).padding(start = 11.dp)) {
                    Text("Help & Support", color = CastDooPalette.Text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("Search guides, FAQs and feature explanations", color = CastDooPalette.Muted, fontSize = 11.sp)
                }
                Text("Open  ›", color = CastDooPalette.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun HomeDestination(
    title: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = CastDooPalette.Surface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.castDooPress(cue = CastDooCue.Select, onClick = onClick)
    ) {
        Row(
            Modifier.padding(horizontal = 13.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(color = CastDooPalette.BlueTint, shape = RoundedCornerShape(11.dp)) {
                Icon(icon, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.padding(9.dp).size(20.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(description, color = CastDooPalette.Muted, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
