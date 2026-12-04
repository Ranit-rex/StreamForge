package app.streamforge.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.ViewQuilt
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

private val HomeTints = listOf(
    CastDooPalette.BlueTint, CastDooPalette.PinkTint, CastDooPalette.LavenderTint,
    CastDooPalette.MintTint, CastDooPalette.PeachTint
)

private class HomeService(val label: String, val icon: ImageVector, val tab: Int, val tint: Color)

/**
 * Home: a service-grid launcher (quick actions, all tools) with a community strip
 * (friends, recent chats) below. Tabs are opened through [onNavigate].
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
    val name = CastDooChatBridge.myDisplayName.trim().ifBlank { "there" }
    val chats by produceState(initialValue = emptyList<ChatConvo>(), CastDooChatBridge.refreshChats, CastDooChatBridge.unread) {
        value = withContext(Dispatchers.IO) {
            runCatching { CastDooChatStore.load(context) }.getOrDefault(emptyList())
                .filter { !it.archived && it.messages.isNotEmpty() }
                .sortedByDescending { it.messages.lastOrNull()?.at ?: 0L }
                .take(4)
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Brand bar
        Row(Modifier.fillMaxWidth().castDooEntrance(0), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CastDooWordmark(fontSize = 30.sp, animated = true, modifier = Modifier.padding(start = 2.dp, bottom = 4.dp))
            Spacer(Modifier.weight(1f))
            HomeIconButton(Icons.Outlined.Notifications, "Notifications", 0) { onNavigate(12) }
            HomeIconButton(Icons.Outlined.ChatBubbleOutline, "Chats", unreadChats) { onNavigate(14) }
            Box(Modifier.castDooPress(cue = CastDooCue.Tap) { onNavigate(13) }) { HomeAvatar(name, 40, 0) }
        }
        Column(Modifier.fillMaxWidth().castDooEntrance(1), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Hi, $name", color = CastDooPalette.Text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (isStreaming) "You are live right now" else if (isRecording) "Recording in progress" else "What are we streaming today?",
                color = if (isStreaming) CastDooPalette.Danger else CastDooPalette.Muted, fontSize = 14.sp
            )
        }

        // Hero card
        val glow = rememberInfiniteTransition(label = "home-hero")
        val drift by glow.animateFloat(0f, 1f, infiniteRepeatable(tween(7000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "drift")
        val pulse by glow.animateFloat(.35f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "pulse")
        Surface(shape = RoundedCornerShape(26.dp), color = CastDooPalette.Ink, modifier = Modifier.fillMaxWidth().castDooEntrance(2)) {
            Box(Modifier.drawBehind {
                // Only the draw phase reads the animation, so the card never recomposes per frame.
                drawRect(CastDooPalette.Ink)
                drawCircle(CastDooPalette.GlowBlue.copy(alpha = .55f), radius = size.height * .85f, center = Offset(size.width * (.15f + .35f * drift), size.height * .2f))
                drawCircle(CastDooPalette.GlowPink.copy(alpha = .5f), radius = size.height * .7f, center = Offset(size.width * (.95f - .3f * drift), size.height * (.95f - .25f * drift)))
            }) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(9.dp).graphicsLayer { alpha = if (isStreaming || isRecording) pulse else 1f }.clip(CircleShape).background(if (isStreaming) Color(0xFFFF6B7F) else if (isRecording) Color(0xFFFFB86B) else Color(0xFF6BE3B0)))
                        Text(if (isStreaming) "Live" else if (isRecording) "Recording" else "Studio ready", color = Color.White.copy(alpha = .9f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                    Text("Stream or record your screen", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp)
                    Text("Scenes, overlays and party voice, all in one place.", color = Color.White.copy(alpha = .78f), fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HeroButton(if (isStreaming) "Open live" else "Go live", filled = true, modifier = Modifier.weight(1f)) { onNavigate(0) }
                        HeroButton(if (isRecording) "Open recording" else "Record", filled = false, modifier = Modifier.weight(1f)) { onNavigate(0) }
                    }
                }
            }
        }

        // Quick actions
        val quick = listOf(
            HomeService("Studio", Icons.Outlined.Videocam, 0, HomeTints[0]),
            HomeService("Scene", Icons.Outlined.ViewQuilt, 2, HomeTints[2]),
            HomeService("Party", Icons.Outlined.Groups, 9, HomeTints[3]),
            HomeService("Chat", Icons.Outlined.ChatBubbleOutline, 14, HomeTints[1])
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            quick.forEachIndexed { i, item -> ServiceTile(item, big = true, Modifier.weight(1f).castDooEntrance(3 + i)) { onNavigate(item.tab) } }
        }

        // All services
        val services = buildList {
            add(HomeService("Recordings", Icons.Outlined.VideoLibrary, 3, HomeTints[4]))
            if (aiEnabled) add(HomeService("CastDoo AI", Icons.Outlined.AutoAwesome, 5, HomeTints[0]))
            add(HomeService("Settings", Icons.Outlined.Settings, 4, HomeTints[2]))
        }
        SectionTitle("Tools")
        Surface(color = CastDooPalette.LightSurface, shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, CastDooPalette.Rule.copy(alpha = .6f)), modifier = Modifier.fillMaxWidth().castDooEntrance(7)) {
            Column(Modifier.padding(horizontal = 8.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                services.chunked(3).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth()) {
                        rowItems.forEach { item ->
                            ServiceTile(item, big = false, Modifier.weight(1f)) { if (item.tab == 5) onOpenAi() else onNavigate(item.tab) }
                        }
                        repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }

        // Banners
        val banners = listOf(
            Triple("Talk with friends", "Voice rooms for up to 8 people while you play." to "Open party", 9),
            Triple("Build your scenes", "Add camera, overlays and a chroma key background." to "Open scene", 2),
            Triple("Invite friends", "Add friends from your profile to chat and call." to "Open profile", 13)
        )
        val bannerState = rememberLazyListState()
        LaunchedEffect(Unit) {
            var next = 0
            while (true) {
                delay(4200L)
                if (!bannerState.isScrollInProgress) {
                    next = (next + 1) % banners.size
                    bannerState.animateScrollToItem(next)
                }
            }
        }
        LazyRow(state = bannerState, modifier = Modifier.fillMaxWidth().castDooEntrance(8), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(banners.size) { i ->
                val (title, detail, tab) = banners[i]
                Banner(title, detail.first, detail.second, HomeTints[listOf(3, 2, 1)[i]]) { onNavigate(tab) }
            }
        }

        // Community: friends
        SectionTitle("Friends")
        val friends = CastDooChatBridge.friends
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp).castDooEntrance(0).castDooPress(cue = CastDooCue.Tap) { onNavigate(13) }) {
                Box(Modifier.size(54.dp).clip(CircleShape).background(CastDooPalette.Surface).padding(1.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Add, contentDescription = "Add a friend", tint = CastDooPalette.Accent)
                }
                Text("Add", color = CastDooPalette.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
            }
            friends.take(12).forEachIndexed { i, friend ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp).castDooEntrance(i + 1).castDooPress(cue = CastDooCue.Tap) {
                    CastDooChatBridge.openWith = friend
                    onNavigate(14)
                }) {
                    HomeAvatar(friend.name, 54, i)
                    Text(friend.name, color = CastDooPalette.Text, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 5.dp))
                }
            }
        }
        if (friends.isEmpty()) Text("Your friends will show up here once you add them.", color = CastDooPalette.Muted, fontSize = 12.sp)

        // Community: recent chats
        SectionTitle("Recent chats")
        Surface(color = CastDooPalette.LightSurface, shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, CastDooPalette.Rule.copy(alpha = .6f)), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 6.dp)) {
                if (chats.isEmpty()) {
                    Text("No conversations yet. Start one from a friend's profile.", color = CastDooPalette.Muted, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
                }
                chats.forEachIndexed { i, convo ->
                    Row(
                        Modifier.fillMaxWidth().castDooEntrance(i).castDooPress(cue = CastDooCue.Select) {
                            if (!convo.isGroup) CastDooChatBridge.openWith = ChatContact(convo.id, convo.name)
                            onNavigate(14)
                        }.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HomeAvatar(convo.name, 44, i + 1)
                        Column(Modifier.weight(1f)) {
                            Text(convo.name, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(convo.messages.lastOrNull()?.let { it.text.ifEmpty { "Photo" } } ?: "", color = CastDooPalette.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (convo.unread > 0) Surface(color = CastDooPalette.AccentPink, shape = CircleShape) {
                            Text("${convo.unread}", color = CastDooPalette.Ink, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = CastDooPalette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 2.dp))
}

@Composable
private fun HomeAvatar(name: String, size: Int, seed: Int) {
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Box(Modifier.size(size.dp).clip(CircleShape).background(HomeTints[(name.hashCode().let { if (it < 0) -it else it } + seed) % HomeTints.size]), contentAlignment = Alignment.Center) {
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

@Composable
private fun HeroButton(label: String, filled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        color = if (filled) Color.White else Color.White.copy(alpha = .16f),
        shape = RoundedCornerShape(50),
        border = if (filled) null else BorderStroke(1.dp, Color.White.copy(alpha = .5f)),
        modifier = modifier.height(46.dp).castDooPress(cue = CastDooCue.Select, onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, color = if (filled) CastDooPalette.Ink else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ServiceTile(item: HomeService, big: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).castDooPress(cue = CastDooCue.Select, onClick = onClick).padding(vertical = if (big) 4.dp else 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(if (big) 62.dp else 52.dp).clip(RoundedCornerShape(if (big) 20.dp else 16.dp)).background(item.tint),
            contentAlignment = Alignment.Center
        ) {
            Icon(item.icon, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.size(if (big) 28.dp else 24.dp))
        }
        Text(item.label, color = CastDooPalette.Text, fontSize = 12.sp, maxLines = 2, textAlign = TextAlign.Center, lineHeight = 15.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun Banner(title: String, text: String, action: String, tint: Color, onClick: () -> Unit) {
    Surface(color = tint, shape = RoundedCornerShape(22.dp), modifier = Modifier.width(270.dp).castDooPress(cue = CastDooCue.Select, onClick = onClick)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = CastDooPalette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(text, color = CastDooPalette.Muted, fontSize = 13.sp, lineHeight = 18.sp)
            Text(action, color = CastDooPalette.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
