package app.streamforge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.ViewQuilt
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
    unreadChats: Int,
    aiEnabled: Boolean,
    onNavigate: (Int) -> Unit,
    onOpenAi: () -> Unit
) {
    val active = isStreaming || isRecording
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                when {
                    isStreaming -> "You are live"
                    isRecording -> "Recording is active"
                    else -> "Your workspace"
                },
                color = CastDooPalette.Text,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                if (active) "Your session is running. Open Studio to manage it."
                else "Everything you use, without the extra clutter.",
                color = CastDooPalette.Muted,
                fontSize = 12.sp
            )
        }

        Surface(
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = if (isStreaming) CastDooPalette.DangerSurface else CastDooPalette.BlueTint,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        if (isStreaming) Icons.Outlined.Videocam else Icons.Outlined.FiberManualRecord,
                        contentDescription = null,
                        tint = if (isStreaming) CastDooPalette.Danger else CastDooPalette.Accent,
                        modifier = Modifier.padding(12.dp).size(24.dp)
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        if (isStreaming) "Live session"
                        else if (isRecording) "Local recording"
                        else "Ready when you are",
                        color = CastDooPalette.Text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (isStreaming) "Manage your stream and controls in Studio."
                        else if (isRecording) "Pause or finish your current recording in Studio."
                        else "Start a live stream or record your screen from Studio.",
                        color = CastDooPalette.Muted,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                }
                Text(
                    "Studio  ›",
                    color = CastDooPalette.Accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(CastDooPalette.BlueTint)
                        .castDooPress(cue = CastDooCue.Select) { onNavigate(0) }
                        .padding(horizontal = 11.dp, vertical = 9.dp)
                )
            }
        }

        Text("Your tools", color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            HomeDestination(
                "Scenes", "Build your layout", Icons.Outlined.ViewQuilt,
                Modifier.weight(1f), onClick = { onNavigate(2) }
            )
            HomeDestination(
                "Recordings", "Watch saved videos", Icons.Outlined.VideoLibrary,
                Modifier.weight(1f), onClick = { onNavigate(3) }
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            HomeDestination(
                "Party", "Talk with friends", Icons.Outlined.Groups,
                Modifier.weight(1f), onClick = { onNavigate(9) }
            )
            HomeDestination(
                if (unreadChats > 0) "Chat · $unreadChats" else "Chat",
                "Messages and calls", Icons.Outlined.ChatBubbleOutline,
                Modifier.weight(1f), onClick = { onNavigate(14) }
            )
        }
        if (aiEnabled) {
            HomeDestination(
                "CastDoo AI", "Your creator assistant", Icons.Outlined.AutoAwesome,
                Modifier.fillMaxWidth(), onClick = onOpenAi
            )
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
            Modifier.padding(horizontal = 13.dp, vertical = 15.dp),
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
