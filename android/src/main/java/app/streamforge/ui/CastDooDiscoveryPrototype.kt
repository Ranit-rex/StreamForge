package app.streamforge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CommunityBlue = Color(0xFF246FE5)
private val CommunityPink = Color(0xFFD96A9D)

// Discord-inspired navigation and conversation structure, using CastDoo's light theme.
private val DiscordCanvas = CastDooPalette.LightBackground
private val DiscordHeader = CastDooPalette.LightSurface
private val DiscordPanel = CastDooPalette.LightSurface
private val DiscordRail = CastDooPalette.LightSurfaceRaised
private val DiscordInput = CastDooPalette.LightBackground
private val DiscordActive = CastDooPalette.BlueTint
private val DiscordDivider = CastDooPalette.LightRule
private val DiscordText = CastDooPalette.LightText
private val DiscordMuted = CastDooPalette.LightMuted
private val DiscordBlue = CastDooPalette.Accent
private val DiscordGreen = CastDooPalette.Success

@Composable
fun CastDooDiscoveryPrototype() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val prefs = remember { context.getSharedPreferences("castdoo_community_preview", android.content.Context.MODE_PRIVATE) }
    var state by remember { mutableStateOf(CastDooCommunityLogic.decode(prefs.getString("state", null))) }
    var selectedServerId by remember { mutableStateOf(state.servers.firstOrNull()?.id.orEmpty()) }
    var selectedChannelId by remember { mutableStateOf(state.servers.firstOrNull()?.channels?.firstOrNull()?.id.orEmpty()) }
    var messageText by remember { mutableStateOf("") }
    var searchText by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf("") }
    var serverName by remember { mutableStateOf("") }
    var serverDescription by remember { mutableStateOf("") }
    var inviteText by remember { mutableStateOf("") }
    var channelName by remember { mutableStateOf("") }
    var channelCategory by remember { mutableStateOf("GENERAL") }
    var channelKind by remember { mutableStateOf("TEXT") }
    var editText by remember { mutableStateOf("") }
    var editingMessageId by remember { mutableStateOf<Long?>(null) }
    var replyToId by remember { mutableStateOf<Long?>(null) }
    var threadRootId by remember { mutableStateOf<Long?>(null) }
    var joinedVoice by remember { mutableStateOf(false) }
    var showServerMenu by remember { mutableStateOf(false) }
    var showChannelPicker by remember { mutableStateOf(false) }
    var drawerOpen by remember { mutableStateOf(false) }
    var showPinnedOnly by remember { mutableStateOf(false) }
    var showMembers by remember { mutableStateOf(false) }
    var memberRoleMenuFor by remember { mutableStateOf("") }
    var settingsPage by remember { mutableStateOf<String?>(null) }
    var customRoleName by remember { mutableStateOf("") }
    var customRoles by remember { mutableStateOf(listOf("Owner", "Moderator", "Creator", "Member")) }
    var serverLogo by remember(selectedServerId) { mutableStateOf("") }
    var serverBanner by remember(server?.id) { mutableStateOf("") }
    var serverAccentHex by remember(selectedServerId) { mutableStateOf("#246FE5") }
    var serverBackgroundHex by remember(selectedServerId) { mutableStateOf("#E0EAF7") }
    var categoryName by remember { mutableStateOf("") }
    var swipeDistance by remember { mutableStateOf(0f) }
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun persist(next: CommunityState) {
        state = next
        prefs.edit().putString("state", CastDooCommunityLogic.encode(next)).apply()
    }
    fun updateServer(next: CommunityServer) {
        persist(state.copy(servers = state.servers.map { if (it.id == next.id) next else it }))
    }

    val server = state.servers.firstOrNull { it.id == selectedServerId } ?: state.servers.firstOrNull()
    val channel = server?.channels?.firstOrNull { it.id == selectedChannelId } ?: server?.channels?.firstOrNull()
    val isVoice = channel?.kind == "VOICE" || channel?.kind == "STAGE"
    val visibleMessages = channel?.messages.orEmpty().let { messages ->
        val thread = threadRootId
        when {
            showPinnedOnly -> messages.filter { it.pinned && !it.deleted }
            thread != null -> messages.filter { it.id == thread || it.replyTo == thread }
            else -> messages.filter { it.replyTo == null || it.replyTo == 0L }
        }
    }

    Box(Modifier.fillMaxSize().background(DiscordCanvas).pointerInput(drawerOpen, settingsPage) {
        detectHorizontalDragGestures(
            onHorizontalDrag = { _, drag -> swipeDistance += drag },
            onDragEnd = {
                if (settingsPage == null && swipeDistance > 64f) drawerOpen = true
                if (swipeDistance < -64f) { drawerOpen = false; settingsPage = null }
                swipeDistance = 0f
            }
        )
    }) {
        if (server != null && channel != null) {
            Column(Modifier.fillMaxSize().background(DiscordCanvas)) {
                Row(
                    Modifier.fillMaxWidth().background(DiscordHeader).padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { drawerOpen = true }) {
                        Icon(Icons.Outlined.Menu, "Open server and channel list", tint = DiscordText, modifier = Modifier.size(24.dp))
                    }
                    Column(Modifier.weight(1f).clickable { drawerOpen = true }.padding(start = 3.dp)) {
                        Text(server.name, color = DiscordText, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Tap to browse channels", color = DiscordMuted, fontSize = 10.sp)
                    }
                    IconButton(onClick = { dialog = "search" }) {
                        Icon(Icons.Outlined.Search, "Search", tint = DiscordMuted)
                    }
                    IconButton(onClick = { dialog = "members" }) {
                        Icon(Icons.Outlined.Groups, "Members", tint = DiscordMuted)
                    }
                    Box {
                        IconButton(onClick = { showServerMenu = true }) {
                            Icon(Icons.Outlined.MoreVert, "Server options", tint = DiscordMuted)
                        }
                        DropdownMenu(expanded = showServerMenu, onDismissRequest = { showServerMenu = false }) {
                            DropdownMenuItem(text = { Text("Invite people") }, onClick = { showServerMenu = false; dialog = "invite" })
                            DropdownMenuItem(text = { Text("Members and roles") }, onClick = { showServerMenu = false; dialog = "members" })
                            DropdownMenuItem(text = { Text("Server settings") }, onClick = { showServerMenu = false; settingsPage = "Overview"; drawerOpen = false })
                            DropdownMenuItem(text = { Text(if (server.muted) "Unmute server" else "Mute server") }, onClick = { showServerMenu = false; updateServer(server.copy(muted = !server.muted)) })
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth().background(DiscordCanvas).padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val channelIcon = when (channel.kind) {
                        "VOICE", "STAGE" -> Icons.Outlined.Videocam
                        "ANNOUNCEMENT" -> Icons.Outlined.Campaign
                        "FORUM" -> Icons.Outlined.Forum
                        else -> Icons.Outlined.Tag
                    }
                    Icon(channelIcon, null, tint = DiscordMuted, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(channel.name, color = DiscordText, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                    if (showPinnedOnly) Text("Pinned", color = DiscordBlue, fontSize = 11.sp)
                    IconButton(onClick = { showPinnedOnly = !showPinnedOnly; threadRootId = null }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Outlined.PushPin, "Toggle pinned messages", tint = if (showPinnedOnly) DiscordBlue else DiscordMuted, modifier = Modifier.size(18.dp))
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(DiscordDivider))

                if (isVoice) {
                    Box(Modifier.weight(1f).fillMaxWidth().background(DiscordCanvas).padding(14.dp)) {
                        VoiceChannelPreview(channel = channel, joined = joinedVoice, onJoin = { joinedVoice = !joinedVoice })
                    }
                } else {
                    if (threadRootId != null) {
                        Row(
                            Modifier.fillMaxWidth().background(DiscordPanel).padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Thread", color = DiscordText, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { threadRootId = null }) { Text("Back to channel", color = DiscordBlue) }
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth().background(DiscordCanvas).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (visibleMessages.isEmpty()) {
                            item {
                                Column(Modifier.fillMaxWidth().padding(top = 42.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.size(54.dp).clip(CircleShape).background(DiscordPanel), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Outlined.Tag, null, tint = DiscordText, modifier = Modifier.size(27.dp))
                                    }
                                    Text("Welcome to #${channel.name}!", color = DiscordText, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                    Text("This is the beginning of this channel. Say hello and start the conversation.", color = DiscordMuted, fontSize = 13.sp, lineHeight = 19.sp)
                                }
                            }
                        }
                        items(visibleMessages, key = { it.id }) { message ->
                            CommunityMessageRow(
                                message = message,
                                isMine = message.authorId == state.currentUserId,
                                isModerator = server.members.any { it.id == state.currentUserId && it.role in listOf("Owner", "Moderator") },
                                onReply = { replyToId = message.id; threadRootId = null },
                                onThread = { threadRootId = message.id; showPinnedOnly = false },
                                onEdit = { editingMessageId = message.id; editText = message.text; dialog = "edit-message" },
                                onDelete = { updateServer(CastDooCommunityLogic.deleteMessage(server, channel.id, message.id, state.currentUserId)) },
                                onPin = { updateServer(CastDooCommunityLogic.togglePin(server, channel.id, message.id, state.currentUserId)) },
                                onReport = {
                                    val reports = prefs.getStringSet("reports", emptySet())?.toMutableSet() ?: mutableSetOf()
                                    reports.add("${server.id}:${channel.id}:${message.id}")
                                    prefs.edit().putStringSet("reports", reports).apply()
                                    scope.launch { snackbar.showSnackbar("Report added to this device's test queue.") }
                                },
                                onReact = { emoji -> updateServer(CastDooCommunityLogic.toggleReaction(server, channel.id, message.id, emoji)) }
                            )
                        }
                    }
                    if (replyToId != null) {
                        val target = channel.messages.firstOrNull { it.id == replyToId }
                        Row(Modifier.fillMaxWidth().background(DiscordPanel).padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Replying to ${target?.authorName ?: "message"}", color = DiscordMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            IconButton(onClick = { replyToId = null }, modifier = Modifier.size(26.dp)) { Icon(Icons.Outlined.Close, null, tint = DiscordMuted, modifier = Modifier.size(15.dp)) }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().background(DiscordCanvas).padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(DiscordInput).padding(horizontal = 4.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { scope.launch { snackbar.showSnackbar("Attachments will be enabled with server connection.") } }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Outlined.Add, "Add attachment", tint = DiscordMuted)
                            }
                            BasicTextField(
                                value = messageText,
                                onValueChange = { messageText = it.take(4000) },
                                modifier = Modifier.weight(1f).padding(horizontal = 6.dp, vertical = 10.dp),
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = DiscordText, fontSize = 14.sp),
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(DiscordBlue),
                                decorationBox = { inner ->
                                    if (messageText.isBlank()) Text("Message #${channel.name}", color = DiscordMuted, fontSize = 13.sp)
                                    inner()
                                }
                            )
                            IconButton(onClick = { messageText += if (messageText.isEmpty()) "👋 " else " 👋 " }, modifier = Modifier.size(34.dp)) {
                                Text("☺", color = DiscordMuted, fontSize = 20.sp)
                            }
                        }
                        Spacer(Modifier.width(7.dp))
                        IconButton(
                            onClick = {
                                val next = CastDooCommunityLogic.sendMessage(server, channel.id, state.currentUserId, "You", messageText, System.currentTimeMillis(), replyToId)
                                updateServer(next); messageText = ""; replyToId = null
                            },
                            enabled = messageText.isNotBlank() && CastDooCommunityLogic.canPost(channel, server, state.currentUserId),
                            modifier = Modifier.size(40.dp).clip(CircleShape).background(if (messageText.isNotBlank()) DiscordBlue else DiscordPanel)
                        ) {
                            Icon(Icons.Outlined.Send, "Send message", tint = if (messageText.isNotBlank()) Color.White else DiscordMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().background(DiscordCanvas).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("Your servers", color = DiscordText, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Create a server or join one with an invite link.", color = DiscordMuted, fontSize = 13.sp)
                Spacer(Modifier.height(14.dp))
                Button(onClick = { dialog = "create-server" }) { Text("Create server") }
                TextButton(onClick = { dialog = "join"; inviteText = "" }) { Text("Join a server", color = DiscordBlue) }
            }
        }

        if (drawerOpen && server != null) {
            Row(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .58f))) {
                Row(Modifier.width(318.dp).fillMaxHeight()) {
                    Column(
                        Modifier.width(66.dp).fillMaxHeight().background(DiscordRail).padding(vertical = 9.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        state.servers.forEach { item ->
                            val selected = item.id == server.id
                            Box(
                                Modifier.size(46.dp).clip(if (selected) RoundedCornerShape(14.dp) else CircleShape)
                                    .background(if (selected) DiscordActive else DiscordPanel)
                                    .border(if (selected) 2.dp else 1.dp, if (selected) DiscordBlue else DiscordDivider, if (selected) RoundedCornerShape(14.dp) else CircleShape)
                                    .clickable {
                                        selectedServerId = item.id
                                        selectedChannelId = item.channels.firstOrNull()?.id.orEmpty()
                                        threadRootId = null; showPinnedOnly = false; replyToId = null
                                        joinedVoice = false
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(item.name.take(1).uppercase(), color = if (selected) DiscordBlue else DiscordText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Box(Modifier.size(46.dp).clip(CircleShape).background(DiscordPanel).clickable { dialog = "create-server"; serverName = ""; serverDescription = "" }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Add, "Create server", tint = DiscordGreen, modifier = Modifier.size(23.dp))
                        }
                        Box(Modifier.size(46.dp).clip(CircleShape).background(DiscordPanel).clickable { dialog = "join"; inviteText = "" }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Groups, "Join server", tint = DiscordGreen, modifier = Modifier.size(21.dp))
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight().background(DiscordPanel)) {
                        Row(Modifier.fillMaxWidth().padding(start = 13.dp, end = 5.dp, top = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(server.name, color = DiscordText, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = { showServerMenu = true }, modifier = Modifier.size(30.dp)) { Icon(Icons.Outlined.MoreVert, "Server options", tint = DiscordMuted, modifier = Modifier.size(18.dp)) }
                            IconButton(onClick = { drawerOpen = false }, modifier = Modifier.size(30.dp)) { Icon(Icons.Outlined.Close, "Close channel list", tint = DiscordMuted, modifier = Modifier.size(18.dp)) }
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(DiscordDivider))
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 10.dp)) {
                            server.channels.groupBy { it.category.uppercase() }.forEach { (category, channels) ->
                                Row(Modifier.fillMaxWidth().padding(top = 9.dp, bottom = 4.dp, start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(category.ifBlank { "CHANNELS" }, color = DiscordMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    Icon(Icons.Outlined.Add, "Create channel", tint = DiscordMuted, modifier = Modifier.size(15.dp).clickable { dialog = "create-channel"; channelName = ""; channelKind = "TEXT"; channelCategory = category })
                                }
                                channels.forEach { item ->
                                    val active = item.id == channel?.id
                                    val icon = when (item.kind) {
                                        "VOICE", "STAGE" -> Icons.Outlined.Videocam
                                        "ANNOUNCEMENT" -> Icons.Outlined.Campaign
                                        "FORUM" -> Icons.Outlined.Forum
                                        else -> Icons.Outlined.Tag
                                    }
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(5.dp))
                                            .background(if (active) DiscordActive else Color.Transparent)
                                            .clickable {
                                                selectedChannelId = item.id
                                                threadRootId = null; showPinnedOnly = false; replyToId = null
                                                joinedVoice = false; drawerOpen = false
                                            }
                                            .padding(horizontal = 8.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        Icon(icon, null, tint = if (active) DiscordText else DiscordMuted, modifier = Modifier.size(17.dp))
                                        Text(item.name, color = if (active) DiscordText else DiscordMuted, fontSize = 13.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth().background(DiscordRail).padding(horizontal = 8.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(32.dp).clip(CircleShape).background(DiscordBlue), contentAlignment = Alignment.Center) {
                                Text("Y", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                            Column(Modifier.weight(1f).padding(start = 7.dp)) {
                                Text("You", color = DiscordText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text("Online", color = DiscordGreen, fontSize = 10.sp)
                            }
                            IconButton(onClick = { settingsPage = "Overview"; drawerOpen = false }, modifier = Modifier.size(30.dp)) { Icon(Icons.Outlined.Settings, "Server settings", tint = DiscordMuted, modifier = Modifier.size(17.dp)) }
                        }
                    }
                }
                Spacer(Modifier.fillMaxSize().clickable { drawerOpen = false })
            }
        }
        if (settingsPage != null && server != null) {
            Surface(Modifier.fillMaxSize(), color = DiscordCanvas) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().background(DiscordHeader).padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { settingsPage = null }) { Icon(Icons.Outlined.ArrowBack, "Back to server", tint = DiscordText) }
                        Column(Modifier.weight(1f)) {
                            Text("Server settings", color = DiscordText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text(server.name, color = DiscordMuted, fontSize = 11.sp)
                        }
                        Text("CASTDOO", color = DiscordBlue, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(Modifier.fillMaxSize()) {
                        Column(
                            Modifier.width(116.dp).fillMaxHeight().background(DiscordRail).verticalScroll(rememberScrollState()).padding(7.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf("Overview", "Profile", "Appearance", "Roles", "Members", "Categories", "Channels", "Permissions", "Invites", "Moderation", "Audit log", "Notifications").forEach { page ->
                                val active = settingsPage == page
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
                                        .background(if (active) DiscordActive else Color.Transparent)
                                        .border(if (active) 1.dp else 0.dp, if (active) DiscordBlue else Color.Transparent, RoundedCornerShape(9.dp))
                                        .clickable { settingsPage = page }.padding(horizontal = 8.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(page, color = if (active) DiscordBlue else DiscordText, fontSize = 11.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                                }
                            }
                        }
                        Column(
                            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(settingsPage!!, color = DiscordText, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                            when (settingsPage) {
                                "Overview" -> {
                                    Text("Manage your community from dedicated settings pages. Changes in this prototype are stored locally on this device.", color = DiscordMuted, fontSize = 12.sp)
                                    listOf("Profile", "Appearance", "Roles", "Members", "Categories", "Channels", "Permissions", "Invites", "Moderation", "Audit log", "Notifications").forEach { page ->
                                        Surface(
                                            Modifier.fillMaxWidth().clickable { settingsPage = page },
                                            color = DiscordPanel, shape = RoundedCornerShape(12.dp),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, DiscordDivider)
                                        ) {
                                            Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(page, color = DiscordText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                                Text("›", color = DiscordBlue, fontSize = 22.sp)
                                            }
                                        }
                                    }
                                }
                                "Profile" -> {
                                    OutlinedTextField(value = server.name, onValueChange = { updateServer(server.copy(name = it.take(32))) }, label = { Text("Server name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    OutlinedTextField(value = server.description, onValueChange = { updateServer(server.copy(description = it.take(240))) }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                                    OutlinedTextField(value = serverLogo, onValueChange = { serverLogo = it.take(300) }, label = { Text("Logo image URL (preview only)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    OutlinedTextField(value = serverBanner, onValueChange = { serverBanner = it.take(500) }, label = { Text("Banner / background URL (preview only)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    Text("Image upload and cloud hosting will be connected with the server backend.", color = DiscordMuted, fontSize = 11.sp)
                                }
                                "Appearance" -> {
                                    OutlinedTextField(value = serverAccentHex, onValueChange = { serverAccentHex = it.take(7) }, label = { Text("Accent color (HEX)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    OutlinedTextField(value = serverBackgroundHex, onValueChange = { serverBackgroundHex = it.take(7) }, label = { Text("Server background (HEX)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        listOf("#246FE5", "#D96A9D", "#219653", "#7B61D1").forEach { hex ->
                                            val swatch = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(DiscordBlue)
                                            Box(Modifier.size(36.dp).clip(CircleShape).background(swatch).border(2.dp, DiscordDivider, CircleShape).clickable { serverAccentHex = hex })
                                        }
                                    }
                                    Text("Preview colors are scoped to this server. Text contrast stays on accessible light/dark text tokens.", color = DiscordMuted, fontSize = 11.sp)
                                }
                                "Roles" -> {
                                    Text("Create custom roles and manage the role list. Permission enforcement is still local-preview only.", color = DiscordMuted, fontSize = 12.sp)
                                    OutlinedTextField(value = customRoleName, onValueChange = { customRoleName = it.take(24) }, label = { Text("New role name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    Button(onClick = { val clean = customRoleName.trim(); if (clean.isNotBlank() && customRoles.none { it.equals(clean, true) }) { customRoles = customRoles + clean; customRoleName = "" } }, modifier = Modifier.fillMaxWidth()) { Text("Create custom role") }
                                    customRoles.forEach { role ->
                                        Surface(color = DiscordPanel, shape = RoundedCornerShape(10.dp), border = androidx.compose.foundation.BorderStroke(1.dp, DiscordDivider)) {
                                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(role, color = DiscordText, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                                if (role !in listOf("Owner", "Moderator", "Creator", "Member")) TextButton(onClick = { customRoles = customRoles - role }) { Text("Remove", color = Color(0xFFB42318)) }
                                            }
                                        }
                                    }
                                }
                                "Members" -> server.members.forEach { member ->
                                    Row(Modifier.fillMaxWidth().background(DiscordPanel, RoundedCornerShape(10.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(member.name, color = DiscordText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                        Text(member.role, color = DiscordBlue, fontSize = 11.sp)
                                    }
                                }
                                "Categories" -> {
                                    OutlinedTextField(value = categoryName, onValueChange = { categoryName = it.take(24) }, label = { Text("New category name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    Button(onClick = { val clean = categoryName.trim().uppercase(); if (clean.isNotBlank() && server.channels.none { it.category.equals(clean, true) }) { updateServer(server.copy(channels = server.channels + CommunityChannel("category-${System.currentTimeMillis()}", "new-channel", category = clean))); categoryName = "" } }, modifier = Modifier.fillMaxWidth()) { Text("Create category") }
                                    server.channels.map { it.category }.distinct().forEach { Text(it, color = DiscordText, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().background(DiscordPanel, RoundedCornerShape(8.dp)).padding(12.dp)) }
                                }
                                "Channels" -> {
                                    server.channels.forEach { item ->
                                        Row(Modifier.fillMaxWidth().background(DiscordPanel, RoundedCornerShape(9.dp)).padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text("# ${item.name}", color = DiscordText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                            Text(item.kind, color = DiscordMuted, fontSize = 10.sp)
                                        }
                                    }
                                    Button(onClick = { settingsPage = null; drawerOpen = true; dialog = "create-channel"; channelName = ""; channelKind = "TEXT"; channelCategory = "GENERAL" }, modifier = Modifier.fillMaxWidth()) { Text("Add channel") }
                                }
                                "Permissions" -> listOf("Manage server", "Manage channels", "Manage roles", "Moderate members", "Send messages", "Create threads", "Connect to voice", "Mention everyone").forEach { permission ->
                                    var enabled by remember(server.id, permission) { mutableStateOf(permission in listOf("Manage server", "Manage channels", "Send messages", "Connect to voice")) }
                                    Row(Modifier.fillMaxWidth().background(DiscordPanel, RoundedCornerShape(9.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(permission, color = DiscordText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                        androidx.compose.material3.Switch(checked = enabled, onCheckedChange = { enabled = it })
                                    }
                                }
                                "Invites" -> {
                                    Text("Invite code", color = DiscordMuted, fontSize = 11.sp)
                                    Text(server.inviteCode, color = DiscordBlue, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                    Button(onClick = { clipboard.setText(AnnotatedString(server.inviteCode)); scope.launch { snackbar.showSnackbar("Invite code copied.") } }, modifier = Modifier.fillMaxWidth()) { Text("Copy invite") }
                                    Text("Expiry, usage limits and revocation need server-side invite storage.", color = DiscordMuted, fontSize = 11.sp)
                                }
                                "Moderation" -> {
                                    Text("Moderation tools", color = DiscordText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    listOf("Auto moderation", "Blocked words", "Spam protection", "Member verification", "Timeout and ban controls", "Report queue").forEach { item ->
                                        Text(item, color = DiscordText, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().background(DiscordPanel, RoundedCornerShape(9.dp)).padding(12.dp))
                                    }
                                    Text("These controls are UI planning only until server-authoritative moderation is connected.", color = DiscordMuted, fontSize = 11.sp)
                                }
                                "Audit log" -> {
                                    Text("Recent local activity", color = DiscordText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    listOf("Server opened", "Channel list viewed", "Local preview settings visited").forEach { Text(it, color = DiscordMuted, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().background(DiscordPanel, RoundedCornerShape(9.dp)).padding(12.dp)) }
                                    Text("A trusted audit log must be written by the backend, not this device.", color = DiscordMuted, fontSize = 11.sp)
                                }
                                "Notifications" -> listOf("All messages", "Mentions only", "Mute server", "Mobile push", "Email updates").forEach { item ->
                                    var enabled by remember(server.id, item) { mutableStateOf(item == "Mentions only") }
                                    Row(Modifier.fillMaxWidth().background(DiscordPanel, RoundedCornerShape(9.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(item, color = DiscordText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                        androidx.compose.material3.Switch(checked = enabled, onCheckedChange = { enabled = it })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        androidx.compose.material3.SnackbarHost(hostState = snackbar, modifier = Modifier.align(Alignment.BottomCenter))
    }

    when (dialog) {
        "channels" -> AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text(server?.name ?: "Channels") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    server?.channels?.forEach { item ->
                        val icon = when (item.kind) {
                            "VOICE", "STAGE" -> Icons.Outlined.Videocam
                            "ANNOUNCEMENT" -> Icons.Outlined.Campaign
                            "FORUM" -> Icons.Outlined.Forum
                            else -> Icons.Outlined.Tag
                        }
                        Surface(
                            color = if (item.id == channel?.id) CastDooPalette.BlueTint else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().clickable {
                                selectedChannelId = item.id
                                threadRootId = null
                                showPinnedOnly = false
                                replyToId = null
                                joinedVoice = false
                                dialog = ""
                            }
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                Icon(icon, null, tint = if (item.id == channel?.id) CommunityBlue else CastDooPalette.Muted, modifier = Modifier.size(17.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(item.name, color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = if (item.id == channel?.id) FontWeight.Bold else FontWeight.Medium)
                                    Text(item.category.lowercase().replaceFirstChar { it.uppercase() }, color = CastDooPalette.Muted, fontSize = 10.sp)
                                }
                                if (item.id == channel?.id) Icon(Icons.Outlined.Check, null, tint = CommunityBlue, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    TextButton(onClick = { dialog = "create-channel"; channelName = ""; channelKind = "TEXT"; channelCategory = "GENERAL" }) {
                        Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Create channel")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = "" }) { Text("Done") } }
        )
        "create-server" -> AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("Create a community") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = serverName, onValueChange = { serverName = it.take(32) }, label = { Text("Community name") }, singleLine = true)
                    OutlinedTextField(value = serverDescription, onValueChange = { serverDescription = it.take(120) }, label = { Text("Description") }, minLines = 2)
                    Text("A starter general channel and an owner role will be created.", color = CastDooPalette.Muted, fontSize = 11.sp)
                }
            },
            confirmButton = { TextButton(onClick = {
                val next = CastDooCommunityLogic.createServer(state, serverName, serverDescription)
                if (next != state) {
                    persist(next); selectedServerId = next.servers.last().id; selectedChannelId = next.servers.last().channels.first().id
                    dialog = ""
                } else scope.launch { snackbar.showSnackbar("Enter a unique community name.") }
            }) { Text("Create") } },
            dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } }
        )
        "join" -> AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("Join with invite code") },
            text = { OutlinedTextField(value = inviteText, onValueChange = { inviteText = it.take(40) }, label = { Text("Invite code") }, singleLine = true) },
            confirmButton = { TextButton(onClick = {
                val target = state.servers.firstOrNull { it.inviteCode.equals(inviteText.trim(), true) }
                if (target != null) {
                    persist(CastDooCommunityLogic.joinByInvite(state, inviteText))
                    selectedServerId = target.id
                    selectedChannelId = target.channels.firstOrNull()?.id.orEmpty()
                    dialog = ""
                } else scope.launch { snackbar.showSnackbar("That invite code is not available in this local preview.") }
            }) { Text("Join") } },
            dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } }
        )
        "create-channel" -> AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("Create channel") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = channelName, onValueChange = { channelName = it.take(32) }, label = { Text("Channel name") }, singleLine = true)
                    OutlinedTextField(value = channelCategory, onValueChange = { channelCategory = it.take(24) }, label = { Text("Category") }, singleLine = true)
                    Text("Channel type", color = CastDooPalette.Muted, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("TEXT", "VOICE", "ANNOUNCEMENT", "FORUM").forEach { kind ->
                            FilterChip(selected = channelKind == kind, onClick = { channelKind = kind }, label = { Text(kind.lowercase().replaceFirstChar { it.uppercase() }, fontSize = 9.sp) })
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = {
                val next = CastDooCommunityLogic.createChannel(server!!, channelName, channelKind, channelCategory)
                if (next != server) { updateServer(next); selectedChannelId = next.channels.last().id; dialog = "" }
                else scope.launch { snackbar.showSnackbar("Enter a unique channel name.") }
            }) { Text("Create channel") } },
            dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } }
        )
        "invite" -> AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("Invite to ${server?.name.orEmpty()}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Share this local test code with another tester on this device preview.", color = CastDooPalette.Muted, fontSize = 12.sp)
                    Surface(color = CastDooPalette.BlueTint, shape = RoundedCornerShape(12.dp)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(server?.inviteCode.orEmpty(), color = CommunityBlue, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            IconButton(onClick = { clipboard.setText(AnnotatedString(server?.inviteCode.orEmpty())); scope.launch { snackbar.showSnackbar("Invite code copied.") } }) { Icon(Icons.Outlined.ContentCopy, "Copy invite code", tint = CommunityBlue) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = "" }) { Text("Done") } }
        )
        "members" -> AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("Members and roles") },
            text = {
                Column(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    server?.members?.forEach { member ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(32.dp).clip(CircleShape).background(CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
                                Text(member.name.take(1), color = CommunityBlue, fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                Text(member.name, color = CastDooPalette.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text(if (member.online) "Online" else "Offline", color = CastDooPalette.Muted, fontSize = 10.sp)
                            }
                            Box {
                                Text(member.role + if (state.currentUserId == server?.members?.firstOrNull { it.role == "Owner" }?.id && member.role != "Owner") "  ▾" else "",
                                    color = if (member.role == "Owner") CommunityPink else CommunityBlue, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable {
                                        if (state.currentUserId == server?.members?.firstOrNull { it.role == "Owner" }?.id && member.role != "Owner") memberRoleMenuFor = member.id
                                    }.padding(4.dp))
                                DropdownMenu(expanded = memberRoleMenuFor == member.id, onDismissRequest = { memberRoleMenuFor = "" }) {
                                    listOf("Moderator", "Creator", "Member").forEach { role ->
                                        DropdownMenuItem(text = { Text(role) }, onClick = {
                                            val current = server
                                            if (current != null) updateServer(CastDooCommunityLogic.setMemberRole(current, state.currentUserId, member.id, role))
                                            memberRoleMenuFor = ""
                                        })
                                    }
                                }
                            }
                        }
                    }
                    Text("Role editing is previewed through the server settings in this build.", color = CastDooPalette.Muted, fontSize = 10.sp)
                }
            },
            confirmButton = { TextButton(onClick = { dialog = "" }) { Text("Close") } }
        )
        "settings-legacy" -> AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("Server settings") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(server?.description.orEmpty(), color = CastDooPalette.Muted, fontSize = 12.sp)
                    Text("Invite code: ${server?.inviteCode.orEmpty()}", color = CommunityBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text("Owner: ${server?.members?.firstOrNull { it.role == "Owner" }?.name ?: "You"}", color = CastDooPalette.Text, fontSize = 12.sp)
                    Text("Local preview supports server creation, channels, member list, mute, messages, reactions, pins and threads.", color = CastDooPalette.Muted, fontSize = 11.sp)
                }
            },
            confirmButton = { TextButton(onClick = { dialog = "" }) { Text("Done") } }
        )
        "search" -> AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("Search this community") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = searchText, onValueChange = { searchText = it }, label = { Text("Search messages") }, singleLine = true)
                    val results = server?.let { CastDooCommunityLogic.search(it, searchText) }.orEmpty().take(8)
                    if (searchText.isNotBlank()) {
                        if (results.isEmpty()) Text("No matching messages.", color = CastDooPalette.Muted, fontSize = 11.sp)
                        results.forEach { (foundChannel, foundMessage) ->
                            TextButton(onClick = { selectedChannelId = foundChannel.id; dialog = ""; showPinnedOnly = false; threadRootId = null }) {
                                Column(horizontalAlignment = Alignment.Start) {
                                    Text("#${foundChannel.name}  ·  ${foundMessage.authorName}", color = CommunityBlue, fontSize = 10.sp)
                                    Text(foundMessage.text, color = CastDooPalette.Text, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = "" }) { Text("Close") } }
        )
        "edit-message" -> AlertDialog(
            onDismissRequest = { dialog = ""; editingMessageId = null },
            title = { Text("Edit message") },
            text = { OutlinedTextField(value = editText, onValueChange = { editText = it.take(4000) }, minLines = 2) },
            confirmButton = { TextButton(onClick = {
                val id = editingMessageId
                if (id != null && server != null && channel != null) updateServer(CastDooCommunityLogic.editMessage(server, channel.id, id, state.currentUserId, editText))
                dialog = ""; editingMessageId = null
            }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { dialog = ""; editingMessageId = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun VoiceChannelPreview(channel: CommunityChannel, joined: Boolean, onJoin: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(DiscordPanel).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(66.dp).clip(CircleShape).background(DiscordActive), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Videocam, null, tint = DiscordGreen, modifier = Modifier.size(30.dp))
        }
        Text(channel.name, color = DiscordText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text("Voice room preview", color = DiscordMuted, fontSize = 12.sp)
        Text("Audio connection is not enabled in this test build.", color = DiscordMuted, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("You", "Mira", "Aarav").forEachIndexed { index, name ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(if (index == 0 && joined) DiscordBlue else DiscordActive), contentAlignment = Alignment.Center) {
                        Text(name.take(1), color = DiscordBlue, fontWeight = FontWeight.Bold)
                    }
                    Text(if (index == 0 && !joined) "You" else name, color = DiscordMuted, fontSize = 10.sp)
                }
            }
        }
        Button(onClick = onJoin) { Text(if (joined) "Leave preview room" else "Join voice preview") }
    }
}

@Composable
private fun CommunityMessageRow(
    message: CommunityMessage,
    isMine: Boolean,
    isModerator: Boolean,
    onReply: () -> Unit,
    onThread: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onPin: () -> Unit,
    onReport: () -> Unit,
    onReact: (String) -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(13.dp)).background(if (isMine) DiscordActive else DiscordPanel), contentAlignment = Alignment.Center) {
                Text(message.authorName.take(1).uppercase(), color = if (isMine) DiscordBlue else DiscordBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(message.authorName, color = DiscordText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(message.createdAt)), color = DiscordMuted, fontSize = 9.sp)
                    if (message.edited) Text("edited", color = DiscordMuted, fontSize = 9.sp)
                    if (message.pinned) Icon(Icons.Outlined.PushPin, null, tint = DiscordBlue, modifier = Modifier.size(12.dp))
                }
                if (message.replyTo != null) Text("↳ Reply", color = DiscordBlue, fontSize = 9.sp)
                Text(if (message.deleted) "This message was deleted" else message.text, color = if (message.deleted) DiscordMuted else DiscordText, fontSize = 14.sp, lineHeight = 20.sp)
                if (!message.deleted) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        message.reactions.forEach { (emoji, count) ->
                            Surface(color = DiscordActive, shape = RoundedCornerShape(12.dp), modifier = Modifier.clickable { onReact(emoji) }) {
                                Text("$emoji $count", color = DiscordText, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                            }
                        }
                        listOf("👍", "❤️", "😂").forEach { emoji ->
                            Text(emoji, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onReact(emoji) }.padding(horizontal = 3.dp, vertical = 2.dp), fontSize = 12.sp)
                        }
                        TextButton(onClick = onThread, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                            Icon(Icons.Outlined.Forum, null, modifier = Modifier.size(12.dp), tint = DiscordMuted)
                            Spacer(Modifier.width(3.dp)); Text("Thread", fontSize = 9.sp, color = DiscordMuted)
                        }
                    }
                }
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(28.dp)) { Icon(Icons.Outlined.MoreVert, null, tint = DiscordMuted, modifier = Modifier.size(17.dp)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Reply") }, onClick = { menu = false; onReply() })
                    DropdownMenuItem(text = { Text("Open thread") }, onClick = { menu = false; onThread() })
                    if (isMine && !message.deleted) DropdownMenuItem(text = { Text("Edit") }, onClick = { menu = false; onEdit() })
                    if ((isMine || isModerator) && !message.deleted) DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() })
                    if (isModerator && !message.deleted) DropdownMenuItem(text = { Text(if (message.pinned) "Unpin" else "Pin") }, onClick = { menu = false; onPin() })
                    if (!isMine) DropdownMenuItem(text = { Text("Report") }, onClick = { menu = false; onReport() })
                }
            }
        }
    }
}
