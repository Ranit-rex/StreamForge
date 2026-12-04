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

private class HomeChip(val label: String, val icon: ImageVector, val tab: Int, val tint: Color, val ink: Color)

private class HomePad(val label: String, val icon: ImageVector, val tab: Int, val color: Color, val onInk: Color)

/**
 * Home as a control deck: a dark mixer with four big pads (the one bold element), a row of
 * quick-jump chips, community cards for hanging out, then friends and recent chats.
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
    val t = rememberInfiniteTransition(label = "deck")
    val drift by t.animateFloat(0f, 1f, infiniteRepeatable(tween(7000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "drift")
    val bars = listOf(620, 840, 530, 710, 450).mapIndexed { i, ms ->
        t.animateFloat(.25f, 1f, infiniteRepeatable(tween(ms, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bar$i")
    }
    val active = isStreaming || isRecording

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().castDooEntrance(0), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                CastDooWordmark(fontSize = 28.sp, animated = true, modifier = Modifier.padding(start = 2.dp, bottom = 3.dp))
                Text("Hi, $name", color = CastDooPalette.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 2.dp, top = 2.dp))
            }
            HomeIconButton(Icons.Outlined.Notifications, "Notifications", 0) { onNavigate(12) }
            HomeIconButton(Icons.Outlined.ChatBubbleOutline, "Chats", unreadChats) { onNavigate(14) }
            Box(Modifier.castDooPress(cue = CastDooCue.Tap) { onNavigate(13) }) { HomeAvatar(name, 40, 0) }
        }

        // The deck
        Surface(shape = RoundedCornerShape(28.dp), color = CastDooPalette.Ink, modifier = Modifier.fillMaxWidth().castDooEntrance(1)) {
            Column(
                Modifier.drawBehind {
                    drawCircle(CastDooPalette.GlowBlue.copy(alpha = .42f), radius = size.height * .9f, center = Offset(size.width * (.05f + .3f * drift), 0f))
                    drawCircle(CastDooPalette.GlowPink.copy(alpha = .38f), radius = size.height * .8f, center = Offset(size.width * (.98f - .3f * drift), size.height))
                }.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(if (isStreaming) "You are live" else if (isRecording) "Recording now" else "Your control deck", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(if (active) "Tap a pad to jump back in" else "Everything for your stream, one tap away", color = Color.White.copy(alpha = .78f), fontSize = 12.sp)
                    }
                    Row(Modifier.height(30.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                        bars.forEachIndexed { i, st ->
                            Box(
                                Modifier.width(5.dp).fillMaxHeight().graphicsLayer {
                                    scaleY = if (active) st.value else .25f
                                    transformOrigin = TransformOrigin(.5f, 1f)
                                }.clip(RoundedCornerShape(3.dp)).background(if (i % 2 == 0) CastDooPalette.GlowBlue else CastDooPalette.GlowPink)
                            )
                        }
                    }
                }
                val pads = listOf(
                    HomePad(if (isStreaming) "Live" else "Go live", Icons.Outlined.Sensors, 0, Color(0xFFF06A93), Color.White),
                    HomePad(if (isRecording) "Recording" else "Record", Icons.Outlined.FiberManualRecord, 0, Color(0xFF4C8DF0), Color.White),
                    HomePad("Scenes", Icons.Outlined.ViewQuilt, 2, Color(0xFF8E7CE8), Color.White),
                    HomePad("Party", Icons.Outlined.Groups, 9, Color(0xFF3FBF94), Color.White)
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pads.forEach { p ->
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(Brush.verticalGradient(listOf(p.color, p.color.copy(alpha = .72f))))
                                .castDooPress(cue = CastDooCue.Select) { onNavigate(p.tab) }.padding(vertical = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(p.icon, contentDescription = null, tint = p.onInk, modifier = Modifier.size(26.dp))
                            Text(p.label, color = p.onInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
            }
        }

        // Quick jumps
        val chips = buildList {
            add(HomeChip("Studio", Icons.Outlined.Videocam, 0, Color(0xFFD0E3FC), Color(0xFF1763C6)))
            add(HomeChip("Recordings", Icons.Outlined.VideoLibrary, 3, Color(0xFFF8EADF), Color(0xFFB8631C)))
            if (aiEnabled) add(HomeChip("CastDoo AI", Icons.Outlined.AutoAwesome, 5, Color(0xFFE6E1F7), Color(0xFF5B4BD6)))
            add(HomeChip("Chat", Icons.Outlined.ChatBubbleOutline, 14, Color(0xFFF6E4ED), Color(0xFFC0467A)))
            add(HomeChip("Settings", Icons.Outlined.Settings, 4, Color(0xFFDCEEE6), Color(0xFF1F7A5C)))
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).castDooEntrance(2), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            chips.forEach { c ->
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(c.tint).castDooPress(cue = CastDooCue.Select) { if (c.tab == 5) onOpenAi() else onNavigate(c.tab) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(c.icon, contentDescription = null, tint = c.ink, modifier = Modifier.size(18.dp))
                    Text(c.label, color = c.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Community cards
        SectionTitle("Hang out")
        val friendsNow = CastDooChatBridge.friends
        val cards = listOf(
            Triple("Party room" to "Talk live with up to 8 friends", 9, listOf(Color(0xFF1F9D74), Color(0xFF58D0A3))),
            Triple("Friends chat" to "Messages, calls and shared clips", 14, listOf(Color(0xFFD96A9D), Color(0xFFF5A0C4))),
            Triple("Invite friends" to "Add people from your profile", 13, listOf(Color(0xFF246FE5), Color(0xFF7DB2FF)))
        )
        val cardState = rememberLazyListState()
        LaunchedEffect(Unit) {
            var next = 0
            while (true) {
                delay(4500L)
                if (!cardState.isScrollInProgress) {
                    next = (next + 1) % cards.size
                    cardState.animateScrollToItem(next)
                }
            }
        }
        LazyRow(state = cardState, modifier = Modifier.fillMaxWidth().castDooEntrance(3), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(cards.size) { i ->
                val (text, tab, colors) = cards[i]
                Column(
                    Modifier.width(230.dp).height(112.dp).clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(colors))
                        .castDooPress(cue = CastDooCue.Select) { onNavigate(tab) }.padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(text.first, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(text.second, color = Color.White.copy(alpha = .92f), fontSize = 12.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
                        friendsNow.take(4).forEachIndexed { k, fr ->
                            Box(Modifier.clip(CircleShape).background(Color.White).padding(1.5.dp)) { HomeAvatar(fr.name, 24, k) }
                        }
                    }
                }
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
