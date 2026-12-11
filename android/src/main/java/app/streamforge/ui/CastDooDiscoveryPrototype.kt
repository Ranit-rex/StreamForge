package app.streamforge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class DiscoveryDemoServer(val name: String, val members: String, val channels: List<String>)

@Composable
fun CastDooDiscoveryPrototype() {
    val servers = remember {
        listOf(
            DiscoveryDemoServer("CastDoo Creators", "2.4k members", listOf("announcements", "creator-chat", "showcase")),
            DiscoveryDemoServer("Gaming Lounge", "1.8k members", listOf("general", "looking-for-party", "clips")),
            DiscoveryDemoServer("Community Hub", "860 members", listOf("welcome", "feedback", "support"))
        )
    }
    var selectedServer by remember { mutableIntStateOf(0) }
    var selectedChannel by remember { mutableStateOf("announcements") }
    var showCreate by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(CastDooPalette.LightBackground).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Discovery", color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Community servers prototype", color = CastDooPalette.Muted, fontSize = 12.sp)
            }
            IconButton(onClick = { showCreate = true }) { Icon(Icons.Outlined.Add, contentDescription = "Create test server", tint = CastDooPalette.Accent) }
        }
        Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Text("ADMIN PREVIEW · Test data only · No server connection or real messages", Modifier.padding(11.dp), color = CastDooPalette.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.width(66.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                servers.forEachIndexed { index, server ->
                    Box(Modifier.size(54.dp).clip(RoundedCornerShape(if (selectedServer == index) 16.dp else 27.dp))
                        .background(if (selectedServer == index) CastDooPalette.Accent else CastDooPalette.SurfaceRaised)
                        .clickable { selectedServer = index; selectedChannel = server.channels.first() }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Groups, contentDescription = server.name, tint = if (selectedServer == index) Color.White else CastDooPalette.Text)
                    }
                }
                Box(Modifier.size(54.dp).clip(CircleShape).background(CastDooPalette.MintTint).clickable { showCreate = true }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Add, contentDescription = "Add server", tint = CastDooPalette.Success)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(servers[selectedServer].name, color = CastDooPalette.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(servers[selectedServer].members, color = CastDooPalette.Muted, fontSize = 11.sp)
                    }
                }
                Text("TEXT CHANNELS", color = CastDooPalette.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                servers[selectedServer].channels.forEach { channel ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(if (selectedChannel == channel) CastDooPalette.LavenderTint else Color.Transparent)
                        .clickable { selectedChannel = channel }.padding(horizontal = 10.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Tag, contentDescription = null, tint = if (selectedChannel == channel) CastDooPalette.Accent else CastDooPalette.Muted, modifier = Modifier.size(17.dp))
                        Text(channel, color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = if (selectedChannel == channel) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
                Spacer(Modifier.weight(1f))
                Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Icon(Icons.Outlined.Forum, contentDescription = null, tint = CastDooPalette.Accent)
                        Text("# $selectedChannel", color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("Channel preview will appear here when community servers are connected.", color = CastDooPalette.Muted, fontSize = 12.sp)
                        Text("Connection: disabled in prototype", color = CastDooPalette.Warning, fontSize = 10.sp)
                    }
                }
            }
        }
    }
    if (showCreate) AlertDialog(
        onDismissRequest = { showCreate = false },
        title = { Text("Server creation preview") },
        text = { Text("Server creation and invitations are mock UI only. No server or channel will be created yet.") },
        confirmButton = { TextButton(onClick = { showCreate = false }) { Text("Got it") } }
    )
}
