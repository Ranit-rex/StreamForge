package app.streamforge.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.ViewQuilt
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private val HomeTints = listOf(
    CastDooPalette.BlueTint, CastDooPalette.PinkTint, CastDooPalette.LavenderTint,
    CastDooPalette.MintTint, CastDooPalette.PeachTint
)

private class HomeChip(val label: String, val icon: ImageVector, val tab: Int, val tint: Color, val ink: Color)

private class HomePad(val label: String, val icon: ImageVector, val tab: Int, val color: Color, val onInk: Color)

private class HomeTool(val label: String, val icon: ImageVector, val tab: Int, val badge: Int = 0)

/**
 * Home, quiet version. One session panel carries the main action, then a plain grid of tools, a
 * single "today" row, friends, chats and the pre-stream checklist. Grays with one blue accent.
 */
@Composable
internal fun CastDooHomePage(
    isStreaming: Boolean,
    isRecording: Boolean,
    unreadChats: Int,
    aiEnabled: Boolean,
    onNavigate: (Int) -> Unit,
    onOpenAi: () -> Unit
) {
    val context = LocalContext.current
    val chats by produceState(initialValue = emptyList<ChatConvo>(), CastDooChatBridge.refreshChats, CastDooChatBridge.unread) {
        value = withContext(Dispatchers.IO) {
            runCatching { CastDooChatStore.load(context) }.getOrDefault(emptyList())
                .filter { !it.archived && it.messages.isNotEmpty() }
                .sortedByDescending { it.messages.lastOrNull()?.at ?: 0L }
                .take(3)
        }
    }
    val active = isStreaming || isRecording
    @Suppress("UNUSED_VARIABLE") val tick = CastDooActivity.version.intValue
    val streak = CastDooDailyStreak.streak(context)
    val xp = CastDooActivity.xp(context)
    val level = CastDooActivity.level(xp)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Session panel: the one bold element on the page is its dark primary button
        Surface(
            shape = RoundedCornerShape(22.dp), color = CastDooPalette.Surface,
            border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth().castDooEntrance(0)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(if (active) CastDooPalette.Success else CastDooPalette.Rule))
                    Text(if (isStreaming) "You are live" else if (isRecording) "Recording now" else "Ready when you are", color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    if (active) "Open the studio to control it." else "Pick a scene, check your mic, then go live or record.",
                    color = CastDooPalette.Muted, fontSize = 13.sp
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.weight(1.3f).height(48.dp).clip(RoundedCornerShape(16.dp)).background(CastDooPalette.Ink)
                            .castDooPress(cue = CastDooCue.Select) { onNavigate(0) },
                        contentAlignment = Alignment.Center
                    ) { Text(if (isStreaming) "Open live" else "Go live", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                    Box(
                        Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(16.dp)).background(CastDooPalette.SurfaceRaised)
                            .castDooPress(cue = CastDooCue.Select) { onNavigate(0) },
                        contentAlignment = Alignment.Center
                    ) { Text(if (isRecording) "Recording" else "Record", color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        }

        // Tools
        val tools = listOf(
            HomeTool("Scenes", Icons.Outlined.ViewQuilt, 2),
            HomeTool("Party", Icons.Outlined.Groups, 9),
            HomeTool("Chat", Icons.Outlined.ChatBubbleOutline, 14, unreadChats),
            HomeTool("Recordings", Icons.Outlined.VideoLibrary, 3),
            HomeTool("Video edit", Icons.Outlined.Movie, 11),
            HomeTool("Photo edit", Icons.Outlined.PhotoLibrary, 15),
            if (aiEnabled) HomeTool("CastDoo AI", Icons.Outlined.AutoAwesome, 5) else HomeTool("Help", Icons.Outlined.Forum, 19),
            HomeTool("Settings", Icons.Outlined.Settings, 4)
        )
        Column(Modifier.fillMaxWidth().castDooEntrance(1), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            tools.chunked(4).forEach { rowTools ->
                Row(Modifier.fillMaxWidth()) {
                    rowTools.forEach { tool ->
                        Column(
                            Modifier.weight(1f).castDooPress(cue = CastDooCue.Select) { if (tool.tab == 5) onOpenAi() else onNavigate(tool.tab) },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box {
                                Box(Modifier.size(54.dp).clip(RoundedCornerShape(18.dp)).background(CastDooPalette.SurfaceRaised), contentAlignment = Alignment.Center) {
                                    Icon(tool.icon, contentDescription = null, tint = CastDooPalette.Text, modifier = Modifier.size(24.dp))
                                }
                                if (tool.badge > 0) Surface(color = CastDooPalette.AccentPink, shape = CircleShape, modifier = Modifier.align(Alignment.TopEnd)) {
                                    Text("${tool.badge}", color = CastDooPalette.Ink, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                                }
                            }
                            Text(tool.label, color = CastDooPalette.Text, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    repeat(4 - rowTools.size) { Box(Modifier.weight(1f)) }
                }
            }
        }

        // Today: flame and level, opens the Activity page
        Surface(
            shape = RoundedCornerShape(18.dp), color = CastDooPalette.Surface, border = BorderStroke(1.dp, CastDooPalette.Rule),
            modifier = Modifier.fillMaxWidth().castDooEntrance(2).castDooPress(cue = CastDooCue.Select) { onNavigate(20) }
        ) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.LocalFireDepartment, contentDescription = null, tint = CastDooPalette.Text, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (streak == 0) "Start your flame" else "$streak day flame", color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Level $level · $xp xp", color = CastDooPalette.Muted, fontSize = 12.sp)
                }
                Text("Activity", color = CastDooPalette.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        HomeChecklist(Modifier.castDooEntrance(3))
        HomeNextStream(Modifier.castDooEntrance(4))

        // Friends with story rings
        val friends = CastDooChatBridge.friends
        SectionTitle("Friends")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(56.dp).castDooEntrance(0).castDooPress(cue = CastDooCue.Tap) { onNavigate(18) }) {
                Box(Modifier.size(50.dp).clip(CircleShape).background(CastDooPalette.SurfaceRaised), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Add, contentDescription = "Add a friend", tint = CastDooPalette.Accent)
                }
                Text("Add", color = CastDooPalette.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            }
            friends.take(12).forEachIndexed { i, friend ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(56.dp).castDooEntrance(i + 1).castDooPress(cue = CastDooCue.Tap) {
                    CastDooChatBridge.openWith = friend
                    onNavigate(14)
                }) {
                    Box(
                        Modifier.size(50.dp).clip(CircleShape).background(CastDooPalette.Rule).padding(2.dp),
                        contentAlignment = Alignment.Center
                    ) { Box(Modifier.clip(CircleShape).background(CastDooPalette.LightBackground).padding(2.dp)) { HomeAvatar(friend.name, 40, i) } }
                    Text(friend.name, color = CastDooPalette.Text, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        if (friends.isEmpty()) Text("Friends you add will show up here.", color = CastDooPalette.Muted, fontSize = 12.sp)

        // Recent chats
        if (chats.isNotEmpty()) {
            SectionTitle("Recent chats")
            Surface(color = CastDooPalette.LightSurface, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(vertical = 4.dp)) {
                    chats.forEachIndexed { i, convo ->
                        Row(
                            Modifier.fillMaxWidth().castDooPress(cue = CastDooCue.Select) {
                                if (!convo.isGroup) CastDooChatBridge.openWith = ChatContact(convo.id, convo.name)
                                onNavigate(14)
                            }.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HomeAvatar(convo.name, 38, i + 1)
                            Column(Modifier.weight(1f)) {
                                Text(convo.name, color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(convo.messages.lastOrNull()?.let { it.text.ifEmpty { "Photo" } } ?: "", color = CastDooPalette.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (convo.unread > 0) Surface(color = CastDooPalette.AccentPink, shape = CircleShape) {
                                Text("${convo.unread}", color = CastDooPalette.Ink, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
                            }
                        }
                    }
                }
            }
        }
        Surface(
            color = CastDooPalette.Surface, shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, CastDooPalette.Rule),
            modifier = Modifier.fillMaxWidth().castDooPress(cue = CastDooCue.Select) { onNavigate(19) }
        ) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Need a hand?", color = CastDooPalette.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text("Visit the CastDoo Help Center", color = CastDooPalette.Muted, fontSize = 12.sp)
                }
                Text("Open", color = CastDooPalette.Accent, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = CastDooPalette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 2.dp))
}

@Composable
private fun HomeAvatar(name: String, size: Int, seed: Int) {
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Box(Modifier.size(size.dp).clip(CircleShape).background(CastDooPalette.SurfaceRaised), contentAlignment = Alignment.Center) {
        Text(initial, color = CastDooPalette.Text, fontSize = (size * .4f).sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun HomeIconButton(icon: ImageVector, description: String, badge: Int, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(CastDooPalette.LightSurface).castDooPress(cue = CastDooCue.Tap, onClick = onClick), contentAlignment = Alignment.Center) {
        BadgedBox(badge = { if (badge > 0) Badge(containerColor = CastDooPalette.AccentPink, contentColor = CastDooPalette.Ink) { Text(if (badge > 9) "9+" else "$badge") } }) {
            Icon(icon, contentDescription = description, tint = CastDooPalette.Accent, modifier = Modifier.size(22.dp))
        }
    }
}

private class Promo(val title: String, val text: String, val tab: Int, val a: Color, val b: Color, val art: Int)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HomeChecklist(modifier: Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("streamforge_home", 0) }
    val items = listOf("Mic and audio checked", "Scene picked", "Notifications silenced", "Phone charging")
    val checked = remember { mutableStateListOf<Boolean>().apply { items.forEachIndexed { i, _ -> add(prefs.getBoolean("check_$i", false)) } } }
    val done = checked.count { it }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SectionTitle("Before you go live") }
            Text("$done of ${items.size} ready", color = if (done == items.size) Color(0xFF1F7A5C) else CastDooPalette.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Surface(color = CastDooPalette.LightSurface, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 4.dp)) {
                items.forEachIndexed { i, label ->
                    Row(
                        Modifier.fillMaxWidth().castDooPress(cue = CastDooCue.Select) {
                            checked[i] = !checked[i]
                            prefs.edit().putBoolean("check_$i", checked[i]).apply()
                        }.padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            Modifier.size(22.dp).clip(CircleShape).background(if (checked[i]) CastDooPalette.Accent else Color.Transparent)
                                .border(2.dp, if (checked[i]) CastDooPalette.Accent else CastDooPalette.Rule, CircleShape),
                            contentAlignment = Alignment.Center
                        ) { if (checked[i]) Icon(Icons.Outlined.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp)) }
                        Text(label, color = CastDooPalette.Text, fontSize = 14.sp, textDecoration = if (checked[i]) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeNextStream(modifier: Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("streamforge_home", 0) }
    var plan by remember { mutableStateOf(prefs.getString("next_stream", "").orEmpty()) }
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    if (editing) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("Plan your next stream") },
            text = {
                androidx.compose.material3.OutlinedTextField(draft, { draft = it.take(80) }, singleLine = true, placeholder = { Text("Title, game or time") })
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    plan = draft.trim(); prefs.edit().putString("next_stream", plan).apply(); editing = false
                }) { Text("Save plan") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { editing = false }) { Text("Cancel") } }
        )
    }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CastDooPalette.LightSurface)
            .castDooPress(cue = CastDooCue.Select) { draft = plan; editing = true }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(Icons.Outlined.Event, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.size(26.dp))
        Column(Modifier.weight(1f)) {
            Text("Next stream", color = CastDooPalette.Muted, fontSize = 12.sp)
            Text(plan.ifBlank { "Tap to plan one" }, color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Outlined.Edit, contentDescription = "Edit plan", tint = CastDooPalette.Muted, modifier = Modifier.size(20.dp))
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Ranked grind", "Chill and chat", "Viewer games", "Q and A", "Giveaway night", "Learn something new").forEach { idea ->
            Text(
                idea, color = CastDooPalette.Text, fontSize = 12.sp,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(CastDooPalette.LightSurface)
                    .castDooPress(cue = CastDooCue.Select) { plan = idea; prefs.edit().putString("next_stream", idea).apply() }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            )
        }
    }
}



@Composable
private fun HomeMembershipChip(activePlan: String, onClick: () -> Unit) {
    val label = when (activePlan.lowercase()) { "plus" -> "Plus"; "studio" -> "Studio"; else -> "Free" }
    val accent = when (activePlan.lowercase()) { "plus" -> Color(0xFF8E7CE8); "studio" -> Color(0xFFD96A9D); else -> Color(0xFF3F83D8) }
    Surface(color = accent.copy(alpha = .12f), shape = RoundedCornerShape(50.dp), border = BorderStroke(1.dp, accent.copy(alpha = .32f)), modifier = Modifier.castDooPress(cue = CastDooCue.Select, onClick = onClick)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(Icons.Outlined.WorkspacePremium, contentDescription = "Membership", tint = accent, modifier = Modifier.size(14.dp))
            Text(label, color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
