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
    val membershipPrefs = remember(context) { context.getSharedPreferences("castdoo_demo_subscription", android.content.Context.MODE_PRIVATE) }
    var activePlan by remember { mutableStateOf(membershipPrefs.getString("active_plan", "free") ?: "free") }
    LaunchedEffect(Unit) { while (true) { val latest = membershipPrefs.getString("active_plan", "free") ?: "free"; if (latest != activePlan) activePlan = latest; delay(2000) } }
    val chats by produceState(initialValue = emptyList<ChatConvo>(), CastDooChatBridge.refreshChats, CastDooChatBridge.unread) {
        value = withContext(Dispatchers.IO) {
            runCatching { CastDooChatStore.load(context) }.getOrDefault(emptyList())
                .filter { !it.archived && it.messages.isNotEmpty() }
                .sortedByDescending { it.messages.lastOrNull()?.at ?: 0L }
                .take(3)
        }
    }
    val t = rememberInfiniteTransition(label = "deck")
    val animatedLevel by t.animateFloat(.25f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "level")
    // Weak phones get a steady meter instead of the moving one.
    val level = if (remember { CastDooPerformance.animationsEnabled(context) }) animatedLevel else .7f
    val active = isStreaming || isRecording

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().castDooEntrance(0), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                CastDooWordmark(fontSize = 28.sp, animated = true, modifier = Modifier.padding(start = 2.dp, bottom = 3.dp))
                val hour = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
                Text("${if (hour < 5) "Late night" else if (hour < 12) "Good morning" else if (hour < 17) "Good afternoon" else "Good evening"}, $name", color = CastDooPalette.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 2.dp, top = 2.dp))
            }
            HomeIconButton(Icons.Outlined.Notifications, "Notifications", 0) { onNavigate(12) }
            HomeIconButton(Icons.Outlined.ChatBubbleOutline, "Chats", unreadChats) { onNavigate(14) }
            Box(Modifier.castDooPress(cue = CastDooCue.Tap) { onNavigate(18) }) { HomeAvatar(name, 40, 0) }
        }

        HomeMembershipCard(activePlan = activePlan, onClick = { onNavigate(17) })

        // Promo banner, swipes by itself
        HomePromoBanner(Modifier.castDooEntrance(2), onNavigate)

        // The deck: a flat console panel with an LED level meter
        Surface(
            shape = RoundedCornerShape(26.dp), color = Color(0xFF2B2D38),
            border = BorderStroke(1.dp, Color(0xFF454856)), modifier = Modifier.fillMaxWidth().castDooEntrance(2)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (isStreaming) "You are live" else if (isRecording) "Recording now" else "Your control deck", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text(if (active) "Tap a pad to jump back in" else "Everything for your stream, one tap away", color = Color(0xFFC9CCDA), fontSize = 12.sp)
                    }
                }
                // LED meter: lit segments sweep only while live or recording
                Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                    val count = 24
                    val gap = 4.dp.toPx()
                    val w = (size.width - gap * (count - 1)) / count
                    val lit = if (active) (level * count).toInt() else 0
                    for (i in 0 until count) {
                        val on = i < lit
                        val tone = when {
                            i < count * 0.6f -> Color(0xFF58D0A3)
                            i < count * 0.85f -> Color(0xFF7DB2FF)
                            else -> Color(0xFFF06A93)
                        }
                        drawRoundRect(if (on) tone else Color(0xFF3C3F4D), topLeft = Offset(i * (w + gap), 0f), size = androidx.compose.ui.geometry.Size(w, size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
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
                            Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(Color(0xFF383B49))
                                .castDooPress(cue = CastDooCue.Select) { onNavigate(p.tab) }.padding(top = 12.dp, bottom = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(Modifier.size(42.dp).clip(CircleShape).background(p.color), contentAlignment = Alignment.Center) {
                                Icon(p.icon, contentDescription = null, tint = p.onInk, modifier = Modifier.size(23.dp))
                            }
                            Text(p.label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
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
            add(HomeChip("Creator", Icons.Outlined.Groups, 18, CastDooPalette.LavenderTint, Color(0xFF5B4BD6)))
            add(HomeChip("Help", Icons.Outlined.Forum, 19, CastDooPalette.BlueTint, Color(0xFF1763C6)))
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
            Triple("Invite friends" to "Add people from your creator profile", 18, listOf(Color(0xFF246FE5), Color(0xFF7DB2FF)))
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
        LazyRow(state = cardState, modifier = Modifier.fillMaxWidth().castDooEntrance(4), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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

        HomeWeekStats(Modifier.castDooEntrance(5), friendsNow.size)
        HomeChecklist(Modifier.castDooEntrance(6))
        HomeNextStream(Modifier.castDooEntrance(7))
        Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth().castDooEntrance(8).castDooPress(cue = CastDooCue.Select) { onNavigate(19) }) {
            Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.HelpOutline, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.size(23.dp))
                Column(Modifier.weight(1f)) {
                    Text("Need a hand?", color = CastDooPalette.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text("Visit the CastDoo Help Center", color = CastDooPalette.Muted, fontSize = 12.sp)
                }
                Text("Open", color = CastDooPalette.Accent, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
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

private class Promo(val title: String, val text: String, val tab: Int, val a: Color, val b: Color, val art: Int)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HomePromoBanner(modifier: Modifier, onNavigate: (Int) -> Unit) {
    val fallbackPromos = remember {
        listOf(
            Promo("Go live in one tap", "Pick a scene, press Go live", 0, Color(0xFFD96A9D), Color(0xFFF6A9C8), 0),
            Promo("Record in full quality", "Countdown, floating controls, saved here", 0, Color(0xFF246FE5), Color(0xFF7DB2FF), 1),
            Promo("Party rooms with friends", "Talk live with up to 8 people", 9, Color(0xFF1F9D74), Color(0xFF6BDDB2), 2),
            Promo("Build scenes your way", "Camera, overlays and chroma key", 2, Color(0xFF6A56D6), Color(0xFFB4A3FA), 3)
        )
    }
    val serverPromos by produceState(initialValue = emptyList<Promo>()) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val connection = (URL("https://streamforge-admin-api-y6ie.onrender.com/api/home-posters").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3500; readTimeout = 3500; requestMethod = "GET"
                }
                try {
                    val response = connection.inputStream.bufferedReader().use { it.readText() }
                    val array = JSONObject(response).optJSONArray("posters") ?: org.json.JSONArray()
                    (0 until array.length()).mapNotNull { index ->
                        val item = array.optJSONObject(index) ?: return@mapNotNull null
                        val target = item.optInt("targetTab", 0).takeIf { it in listOf(0, 2, 3, 9, 17, 18, 19) } ?: 0
                        val art = when (item.optString("artKey")) { "record" -> 1; "party" -> 2; "scene" -> 3; else -> 0 }
                        val palette = when (art) {
                            1 -> Pair(Color(0xFF246FE5), Color(0xFF7DB2FF))
                            2 -> Pair(Color(0xFF1F9D74), Color(0xFF6BDDB2))
                            3 -> Pair(Color(0xFF6A56D6), Color(0xFFB4A3FA))
                            else -> Pair(Color(0xFFD96A9D), Color(0xFFF6A9C8))
                        }
                        val title = item.optString("title").take(90)
                        val subtitle = item.optString("subtitle").take(160)
                        if (title.isBlank() || subtitle.isBlank()) null else Promo(title, subtitle, target, palette.first, palette.second, art)
                    }
                } finally { connection.disconnect() }
            }.getOrDefault(emptyList())
        }
    }
    val promos = serverPromos.ifEmpty { fallbackPromos }
    val pager = androidx.compose.foundation.pager.rememberPagerState { promos.size }
    LaunchedEffect(pager) {
        while (true) {
            delay(4000L)
            if (!pager.isScrollInProgress) pager.animateScrollToPage((pager.currentPage + 1) % promos.size)
        }
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxWidth().height(116.dp), pageSpacing = 10.dp) { page ->
            val p = promos[page]
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(p.a, p.b)))
                    .castDooPress(cue = CastDooCue.Select) { onNavigate(p.tab) }
            ) {
                Canvas(Modifier.matchParentSize()) { drawPromoArt(p.art) }
                Column(Modifier.align(Alignment.CenterStart).padding(start = 18.dp).fillMaxWidth(.62f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(p.title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, lineHeight = 22.sp)
                    Text(p.text, color = Color.White.copy(alpha = .95f), fontSize = 12.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            promos.indices.forEach { i ->
                val on = pager.currentPage == i
                Box(Modifier.padding(horizontal = 2.dp).height(5.dp).width(if (on) 16.dp else 5.dp).clip(CircleShape).background(if (on) CastDooPalette.Accent else CastDooPalette.Rule))
            }
        }
    }
}

/** Simple vector illustrations for the promo slides, drawn on the right side of each card. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPromoArt(kind: Int) {
    val w = size.width
    val h = size.height
    val white = Color.White
    when (kind) {
        0 -> { // phone with a live badge
            drawCircle(white.copy(alpha = .18f), h * .75f, Offset(w * .86f, h * .5f))
            drawRoundRect(white, Offset(w * .74f, h * .14f), androidx.compose.ui.geometry.Size(w * .17f, h * .72f), androidx.compose.ui.geometry.CornerRadius(14f))
            drawRoundRect(Color(0xFF23242C), Offset(w * .755f, h * .22f), androidx.compose.ui.geometry.Size(w * .135f, h * .54f), androidx.compose.ui.geometry.CornerRadius(8f))
            drawRoundRect(Color(0xFFFF4D6D), Offset(w * .765f, h * .27f), androidx.compose.ui.geometry.Size(w * .06f, h * .12f), androidx.compose.ui.geometry.CornerRadius(8f))
        }
        1 -> { // record dot with ring
            drawCircle(white.copy(alpha = .2f), h * .8f, Offset(w * .84f, h * .5f))
            drawCircle(white, h * .34f, Offset(w * .84f, h * .5f), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 8f))
            drawCircle(Color(0xFFFF4D6D), h * .2f, Offset(w * .84f, h * .5f))
        }
        2 -> { // three friends
            listOf(.72f to .62f, .84f to .38f, .94f to .64f).forEachIndexed { i, (x, y) ->
                drawCircle(white.copy(alpha = if (i == 1) 1f else .85f), h * .2f, Offset(w * x, h * y))
                drawCircle(Color(0xFF1F9D74).copy(alpha = .35f), h * .09f, Offset(w * x, h * y))
            }
        }
        else -> { // stacked scene layers
            listOf(0f, 1f, 2f).forEach { i ->
                drawRoundRect(white.copy(alpha = .3f + i * .3f), Offset(w * (.68f + i * .05f), h * (.5f - i * .1f)), androidx.compose.ui.geometry.Size(w * .2f, h * .3f), androidx.compose.ui.geometry.CornerRadius(14f))
            }
        }
    }
}

@Composable
private fun HomeWeekStats(modifier: Modifier, friendCount: Int) {
    val context = LocalContext.current
    val stats by produceState(initialValue = Triple(0, 0f, 0), CastDooChatBridge.refreshChats) {
        value = withContext(Dispatchers.IO) {
            val files = runCatching {
                context.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES)?.listFiles { f -> f.extension.equals("mp4", true) }?.toList().orEmpty()
            }.getOrDefault(emptyList())
            val weekAgo = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
            Triple(files.size, files.sumOf { it.length() } / 1048576f / 1024f, files.count { it.lastModified() >= weekAgo })
        }
    }
    SectionTitle("Your activity")
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatBox("${stats.third}", "Recorded this week", Color(0xFFD0E3FC), Color(0xFF1763C6), Modifier.weight(1f))
        StatBox("${stats.first}", "Videos saved", Color(0xFFF8EADF), Color(0xFFB8631C), Modifier.weight(1f))
        StatBox(String.format(java.util.Locale.US, "%.1f GB", stats.second), "Storage used", Color(0xFFE6E1F7), Color(0xFF5B4BD6), Modifier.weight(1f))
        StatBox("$friendCount", "Friends", Color(0xFFF6E4ED), Color(0xFFC0467A), Modifier.weight(1f))
    }
}

@Composable
private fun StatBox(value: String, label: String, tint: Color, ink: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(tint).padding(horizontal = 8.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, color = CastDooPalette.Text, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 2)
    }
}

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
                            Modifier.size(22.dp).clip(CircleShape).background(if (checked[i]) Color(0xFF3FBF94) else Color.Transparent)
                                .border(2.dp, if (checked[i]) Color(0xFF3FBF94) else CastDooPalette.Rule, CircleShape),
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
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(Color(0xFFE6E1F7), Color(0xFFF6E4ED))))
            .castDooPress(cue = CastDooCue.Select) { draft = plan; editing = true }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(Icons.Outlined.Event, contentDescription = null, tint = Color(0xFF5B4BD6), modifier = Modifier.size(26.dp))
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
private fun HomeMembershipCard(activePlan: String, onClick: () -> Unit) {
    val plan = activePlan.lowercase()
    val accent = when (plan) {
        "plus" -> Color(0xFF9A82F4)
        "studio" -> Color(0xFFEF78A8)
        else -> Color(0xFF65A9F5)
    }
    val label = when (plan) {
        "plus" -> "Plus"
        "studio" -> "Studio"
        else -> "Free"
    }
    Surface(
        color = Color(0xFF25283A),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = .58f)),
        modifier = Modifier.fillMaxWidth().castDooEntrance(1)
            .castDooPress(cue = CastDooCue.Select) { onClick() }
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 17.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            Box(Modifier.size(54.dp).clip(RoundedCornerShape(18.dp)).background(accent), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.WorkspacePremium, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("YOUR MEMBERSHIP", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Text("$label plan", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(if (plan == "free") "Explore Plus and Studio creator benefits." else "View your membership and plan details.", color = Color(0xFFD0D4E2), fontSize = 11.sp, lineHeight = 15.sp)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Surface(color = accent, shape = RoundedCornerShape(50.dp)) {
                    Text("VIEW", Modifier.padding(horizontal = 12.dp, vertical = 7.dp), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                Text("Plans  ›", color = Color.White.copy(alpha = .82f), fontSize = 10.sp)
            }
        }
    }
}

