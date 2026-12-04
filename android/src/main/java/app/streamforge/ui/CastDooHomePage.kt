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

private class HomeService(val label: String, val icon: ImageVector, val tab: Int, val from: Color, val to: Color)

/**
 * Home: compact and colourful. A slim status strip, a 4 x 3 grid of coloured tiles for every
 * area of the app, a friends strip with story rings, rotating shortcuts and recent chats.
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
                .take(3)
        }
    }
    val pulseT = rememberInfiniteTransition(label = "home-pulse")
    val pulse by pulseT.animateFloat(.35f, 1f, infiniteRepeatable(tween(1000), RepeatMode.Reverse), label = "pulse")
    val drift by pulseT.animateFloat(0f, 1f, infiniteRepeatable(tween(6000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "drift")

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Brand bar
        Row(Modifier.fillMaxWidth().castDooEntrance(0), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                CastDooWordmark(fontSize = 28.sp, animated = true, modifier = Modifier.padding(start = 2.dp, bottom = 3.dp))
                Text("Hi, $name", color = CastDooPalette.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 2.dp, top = 2.dp))
            }
            HomeIconButton(Icons.Outlined.Notifications, "Notifications", 0) { onNavigate(12) }
            HomeIconButton(Icons.Outlined.ChatBubbleOutline, "Chats", unreadChats) { onNavigate(14) }
            Box(Modifier.castDooPress(cue = CastDooCue.Tap) { onNavigate(13) }) { HomeAvatar(name, 40, 0) }
        }

        // Status strip with the two main actions
        Surface(shape = RoundedCornerShape(20.dp), color = CastDooPalette.Ink, modifier = Modifier.fillMaxWidth().castDooEntrance(1)) {
            Row(
                Modifier.drawBehind {
                    drawRect(CastDooPalette.Ink)
                    drawCircle(CastDooPalette.GlowBlue.copy(alpha = .5f), radius = size.height * 1.3f, center = Offset(size.width * (.1f + .3f * drift), size.height * .1f))
                    drawCircle(CastDooPalette.GlowPink.copy(alpha = .45f), radius = size.height * 1.1f, center = Offset(size.width * (.95f - .25f * drift), size.height))
                }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(Modifier.size(9.dp).graphicsLayer { alpha = if (isStreaming || isRecording) pulse else 1f }.clip(CircleShape)
                    .background(if (isStreaming) Color(0xFFFF6B7F) else if (isRecording) Color(0xFFFFB86B) else Color(0xFF6BE3B0)))
                Column(Modifier.weight(1f)) {
                    Text(if (isStreaming) "You are live" else if (isRecording) "Recording" else "Studio ready", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("Stream or record your screen", color = Color.White.copy(alpha = .75f), fontSize = 11.sp)
                }
                HeroButton(if (isStreaming) "Live" else "Go live", filled = true, modifier = Modifier.width(78.dp)) { onNavigate(0) }
                HeroButton(if (isRecording) "Open" else "Record", filled = false, modifier = Modifier.width(78.dp)) { onNavigate(0) }
            }
        }

        // Tiles
        val tiles = buildList {
            add(HomeService("Studio", Icons.Outlined.Videocam, 0, Color(0xFF246FE5), Color(0xFF5B9BFF)))
            add(HomeService("Scene", Icons.Outlined.ViewQuilt, 2, Color(0xFF7C5CE0), Color(0xFFAE90F7)))
            add(HomeService("Party", Icons.Outlined.Groups, 9, Color(0xFF1F9D74), Color(0xFF58D0A3)))
            add(HomeService("Chat", Icons.Outlined.ChatBubbleOutline, 14, Color(0xFFD96A9D), Color(0xFFF5A0C4)))
            add(HomeService("Recordings", Icons.Outlined.VideoLibrary, 3, Color(0xFFE8892F), Color(0xFFF8BB66)))
            add(HomeService("Video editor", Icons.Outlined.MovieCreation, 11, Color(0xFF1C9BB0), Color(0xFF58CDDC)))
            add(HomeService("Photo editor", Icons.Outlined.Image, 15, Color(0xFFE5557A), Color(0xFFFA8FA9)))
            add(HomeService(if (aiEnabled) "CastDoo AI" else "Destinations", if (aiEnabled) Icons.Outlined.AutoAwesome else Icons.Outlined.Public, if (aiEnabled) 5 else 7, Color(0xFF5B4BD6), Color(0xFF8F80F2)))
            if (aiEnabled) add(HomeService("Destinations", Icons.Outlined.Public, 7, Color(0xFF2F80ED), Color(0xFF72B5FF)))
            add(HomeService("Live chat", Icons.Outlined.Forum, 6, Color(0xFF6FA824), Color(0xFFA8D95C)))
            add(HomeService("Alerts", Icons.Outlined.Notifications, 12, Color(0xFFD9534F), Color(0xFFF48A84)))
            add(HomeService("Settings", Icons.Outlined.Settings, 4, Color(0xFF5E6578), Color(0xFF959CB0)))
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            tiles.chunked(4).forEachIndexed { row, rowItems ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowItems.forEachIndexed { col, item ->
                        ServiceTile(item, Modifier.weight(1f).castDooEntrance(2 + row * 4 + col)) { if (item.tab == 5) onOpenAi() else onNavigate(item.tab) }
                    }
                    repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        // Shortcuts that rotate
        val banners = listOf(
            Triple("Talk with friends" to "Voice rooms for up to 8", 9, listOf(Color(0xFF1F9D74), Color(0xFF58D0A3))),
            Triple("Build your scenes" to "Camera, overlays, chroma key", 2, listOf(Color(0xFF7C5CE0), Color(0xFFAE90F7))),
            Triple("Invite friends" to "Add them from your profile", 13, listOf(Color(0xFFD96A9D), Color(0xFFF5A0C4)))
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
        LazyRow(state = bannerState, modifier = Modifier.fillMaxWidth().castDooEntrance(8), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(banners.size) { i ->
                val (text, tab, colors) = banners[i]
                Banner(text.first, text.second, colors) { onNavigate(tab) }
            }
        }

        // Friends with story rings
        val friends = CastDooChatBridge.friends
        SectionTitle("Friends")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(56.dp).castDooEntrance(0).castDooPress(cue = CastDooCue.Tap) { onNavigate(13) }) {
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
                        Modifier.size(50.dp).clip(CircleShape).background(Brush.sweepGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink, CastDooPalette.Accent))).padding(2.5.dp),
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
        modifier = modifier.height(36.dp).castDooPress(cue = CastDooCue.Select, onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, color = if (filled) CastDooPalette.Ink else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ServiceTile(item: HomeService, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).castDooPress(cue = CastDooCue.Select, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(item.from, item.to))),
            contentAlignment = Alignment.Center
        ) {
            Icon(item.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Text(item.label, color = CastDooPalette.Text, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 5.dp))
    }
}

@Composable
private fun Banner(title: String, text: String, colors: List<Color>, onClick: () -> Unit) {
    Box(
        Modifier.width(240.dp).clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(colors)).castDooPress(cue = CastDooCue.Select, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(text, color = Color.White.copy(alpha = .9f), fontSize = 12.sp)
        }
    }
}
