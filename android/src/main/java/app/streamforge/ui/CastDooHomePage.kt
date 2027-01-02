package app.streamforge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Movie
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
import androidx.compose.ui.graphics.vector.ImageVector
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
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("CASTDOO  /  YOUR STUDIO", color = CastDooPalette.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)

        Text(
            when {
                isStreaming -> "Your stream is on air"
                isRecording -> "Your recording is running"
                else -> "Create something great"
            },
            color = if (isStreaming || isRecording) CastDooPalette.Danger else CastDooPalette.Text,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HomeAction(
                if (isStreaming) "Live now" else "Go Live", Icons.Outlined.Videocam,
                CastDooPalette.Danger, Modifier.weight(1f), onGoLive
            )
            HomeAction(
                if (isRecording) "Recording" else "Record", Icons.Outlined.FiberManualRecord,
                CastDooPalette.Accent, Modifier.weight(1f), onStartRecording
            )
        }

        if (betaTester) {
            HomeTiles(
                HomeItem("Video editor", "Edit your clips", Icons.Outlined.Movie, Color(0xFF7B61FF), onOpenEditor),
                HomeItem("PING AI", "Ask and create", Icons.Outlined.AutoAwesome, Color(0xFF0E9F8A), onOpenAi)
            )
        }
        HomeTiles(
            HomeItem("Scenes", "Stream layout", Icons.Outlined.ViewQuilt, Color(0xFF2F6FED)) { onNavigate(2) },
            HomeItem("Recordings", "Saved videos", Icons.Outlined.VideoLibrary, Color(0xFFE8871E)) { onNavigate(3) }
        )
        HomeTiles(
            HomeItem("Party", "Play together", Icons.Outlined.Groups, Color(0xFFD94B8A)) { onNavigate(9) },
            HomeItem("Guide", "How it works", Icons.Outlined.Book, Color(0xFF3D9A50), onOpenGuide)
        )
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CastDooPalette.Surface)
                .castDooPress(cue = CastDooCue.Select, onClick = onOpenHelp).padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.HelpOutline, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.size(22.dp))
            Text("Help and support", color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 12.dp))
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = CastDooPalette.Muted, modifier = Modifier.size(20.dp))
        }
    }
}

private class HomeItem(val title: String, val note: String, val icon: ImageVector, val tint: Color, val onClick: () -> Unit)

@Composable
private fun HomeTiles(first: HomeItem, second: HomeItem) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(first, second).forEach { item ->
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(CastDooPalette.Surface)
                    .castDooPress(cue = CastDooCue.Select, onClick = item.onClick).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(item.tint), contentAlignment = Alignment.Center) {
                    Icon(item.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
                Column {
                    Text(item.title, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.note, color = CastDooPalette.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun HomeAction(title: String, icon: ImageVector, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(58.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(8.dp))
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
