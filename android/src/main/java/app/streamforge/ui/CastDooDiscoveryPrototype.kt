package app.streamforge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
    var showPinnedOnly by remember { mutableStateOf(false) }
    var showMembers by remember { mutableStateOf(false) }
    var memberRoleMenuFor by remember { mutableStateOf("") }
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

    Column(
        Modifier.fillMaxSize().background(CastDooPalette.LightBackground),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        if (server != null) {
            Row(
                Modifier.fillMaxWidth().background(CastDooPalette.LightSurface).padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(CastDooPalette.BlueTint),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.Groups, null, tint = CommunityBlue, modifier = Modifier.size(21.dp))
                }
                Column(
                    Modifier.weight(1f).clickable { showServerMenu = true }.padding(start = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(server.name, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Community server  ·  ${server.members.size} members", color = CastDooPalette.Muted, fontSize = 10.sp)
                }
                IconButton(onClick = { dialog = "search" }) {
                    Icon(Icons.Outlined.Search, "Search messages", tint = CastDooPalette.Muted)
                }
                Box {
                    IconButton(onClick = { showServerMenu = true }) {
                        Icon(Icons.Outlined.ExpandMore, "Server menu", tint = CastDooPalette.Text)
                    }
                    DropdownMenu(expanded = showServerMenu, onDismissRequest = { showServerMenu = false }) {
                        state.servers.forEach { item ->
                            DropdownMenuItem(
                                text = { Text(item.name, fontWeight = if (item.id == server.id) FontWeight.Bold else FontWeight.Normal) },
                                onClick = {
                                    selectedServerId = item.id
                                    selectedChannelId = item.channels.firstOrNull()?.id.orEmpty()
                                    threadRootId = null
                                    showPinnedOnly = false
                                    replyToId = null
                                    showServerMenu = false
                                }
                            )
                        }
                        DropdownMenuItem(text = { Text("Create a server") }, onClick = { showServerMenu = false; dialog = "create-server"; serverName = ""; serverDescription = "" })
                        DropdownMenuItem(text = { Text("Join with invite") }, onClick = { showServerMenu = false; dialog = "join"; inviteText = "" })
                        DropdownMenuItem(text = { Text("Invite people") }, onClick = { showServerMenu = false; dialog = "invite" })
                        DropdownMenuItem(text = { Text("Members and roles") }, onClick = { showServerMenu = false; dialog = "members" })
                        DropdownMenuItem(text = { Text("Server settings") }, onClick = { showServerMenu = false; dialog = "settings" })
                        DropdownMenuItem(text = { Text(if (server.muted) "Unmute server" else "Mute server") }, onClick = { showServerMenu = false; updateServer(server.copy(muted = !server.muted)) })
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Preview mode · changes saved on this device", color = CastDooPalette.Muted, fontSize = 10.sp, modifier = Modifier.weight(1f))
                Text("Live sync coming later", color = CastDooPalette.Muted, fontSize = 10.sp)
            }
            if (channel != null) {
                Row(
                    Modifier.fillMaxWidth().background(CastDooPalette.LightSurfaceRaised).padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showChannelPicker = true }) {
                        Icon(Icons.Outlined.ExpandMore, "Open channel list", tint = CastDooPalette.Text)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            val channelIcon = when (channel.kind) {
                                "VOICE", "STAGE" -> Icons.Outlined.Videocam
                                "ANNOUNCEMENT" -> Icons.Outlined.Campaign
                                "FORUM" -> Icons.Outlined.Forum
                                else -> Icons.Outlined.Tag
                            }
                            Icon(channelIcon, null, tint = CommunityBlue, modifier = Modifier.size(16.dp))
                            Text(channel.name, color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(channel.topic.ifBlank { channel.category.lowercase().replaceFirstChar { it.uppercase() } + " channel" }, color = CastDooPalette.Muted, fontSize = 10.sp, maxLines = 1)
                    }
                    FilterChip(selected = showPinnedOnly, onClick = { showPinnedOnly = !showPinnedOnly; threadRootId = null }, label = { Icon(Icons.Outlined.PushPin, null, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)); Text("Pinned") })
                    IconButton(onClick = { dialog = "members" }) { Icon(Icons.Outlined.Groups, "Members", tint = CastDooPalette.Muted) }
                }

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            (if (channel.kind == "VOICE") "◉ " else if (channel.kind == "STAGE") "◉ " else "# ") + channel.name,
                            color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold
                        )
                        Text(channel.topic.ifBlank { channel.category.lowercase().replaceFirstChar { it.uppercase() } + " channel" }, color = CastDooPalette.Muted, fontSize = 10.sp, maxLines = 1)
                    }
                    FilterChip(selected = showPinnedOnly, onClick = { showPinnedOnly = !showPinnedOnly; threadRootId = null }, label = { Icon(Icons.Outlined.PushPin, null, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)); Text("Pinned") })
                    IconButton(onClick = { dialog = "members" }) { Icon(Icons.Outlined.Groups, "Members", tint = CastDooPalette.Muted) }
                }
                if (isVoice) {
                    VoiceChannelPreview(channel = channel, joined = joinedVoice, onJoin = { joinedVoice = !joinedVoice })
                } else {
                    if (threadRootId != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Thread view", color = CommunityBlue, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { threadRootId = null }) { Text("Back to channel") }
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CastDooPalette.LightSurface).padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                        reverseLayout = false
                    ) {
                        if (visibleMessages.isEmpty()) {
                            item {
                                Column(Modifier.fillMaxWidth().padding(vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Icon(Icons.Outlined.Forum, null, tint = CastDooPalette.Accent, modifier = Modifier.size(32.dp))
                                    Text(if (showPinnedOnly) "No pinned messages yet" else "This is the beginning of #${channel.name}", color = CastDooPalette.Text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text("Say hello and start the conversation.", color = CastDooPalette.Muted, fontSize = 11.sp)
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
                        Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(10.dp)) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Replying to ${target?.authorName ?: "message"}", color = CastDooPalette.Text, fontSize = 10.sp, modifier = Modifier.weight(1f))
                                IconButton(onClick = { replyToId = null }, modifier = Modifier.size(25.dp)) { Icon(Icons.Outlined.Close, null, tint = CastDooPalette.Muted, modifier = Modifier.size(15.dp)) }
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(CastDooPalette.LightSurface).padding(horizontal = 7.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { scope.launch { snackbar.showSnackbar("Attachments are reserved for the connected server phase.") } }, modifier = Modifier.size(34.dp)) { Icon(Icons.Outlined.AttachFile, "Attach", tint = CastDooPalette.Muted, modifier = Modifier.size(19.dp)) }
                        BasicTextField(
                            value = messageText,
                            onValueChange = { messageText = it.take(4000) },
                            modifier = Modifier.weight(1f).padding(horizontal = 7.dp, vertical = 9.dp),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = CastDooPalette.Text, fontSize = 13.sp),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(CommunityBlue),
                            decorationBox = { inner ->
                                if (messageText.isBlank()) Text("Message #${channel.name}", color = CastDooPalette.Muted, fontSize = 12.sp)
                                inner()
                            }
                        )
                        IconButton(onClick = { messageText += if (messageText.isEmpty()) "👋 " else " 👋 " }, modifier = Modifier.size(34.dp)) { Text("☺", color = CommunityPink, fontSize = 19.sp) }
                        IconButton(
                            onClick = {
                                val next = CastDooCommunityLogic.sendMessage(server, channel.id, state.currentUserId, "You", messageText, System.currentTimeMillis(), replyToId)
                                updateServer(next); messageText = ""; replyToId = null
                            },
                            enabled = messageText.isNotBlank() && CastDooCommunityLogic.canPost(channel, server, state.currentUserId),
                            modifier = Modifier.size(36.dp).clip(CircleShape).background(if (messageText.isNotBlank()) CommunityBlue else CastDooPalette.LightSurfaceRaised)
                        ) { Icon(Icons.Outlined.Send, "Send message", tint = if (messageText.isNotBlank()) Color.White else CastDooPalette.Muted, modifier = Modifier.size(17.dp)) }
                    }
                }
            }
        } else {
            Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("Your community list is empty", color = CastDooPalette.Text, fontWeight = FontWeight.Bold)
                Text("Create a space or join one with an invite code.", color = CastDooPalette.Muted, fontSize = 12.sp)
                Button(onClick = { dialog = "create-server" }) { Text("Create a community") }
            }
        }

        androidx.compose.material3.SnackbarHost(hostState = snackbar)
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
        "settings" -> AlertDialog(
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
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CastDooPalette.LightSurface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(66.dp).clip(CircleShape).background(CastDooPalette.MintTint), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Videocam, null, tint = CastDooPalette.Success, modifier = Modifier.size(30.dp))
        }
        Text(channel.name, color = CastDooPalette.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text("Voice room preview", color = CastDooPalette.Muted, fontSize = 12.sp)
        Text("Audio connection is not enabled in this test build.", color = CastDooPalette.Warning, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("You", "Mira", "Aarav").forEachIndexed { index, name ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(if (index == 0 && joined) CastDooPalette.MintTint else CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
                        Text(name.take(1), color = CommunityBlue, fontWeight = FontWeight.Bold)
                    }
                    Text(if (index == 0 && !joined) "You" else name, color = CastDooPalette.Muted, fontSize = 10.sp)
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
            Box(Modifier.size(30.dp).clip(CircleShape).background(if (isMine) CastDooPalette.PinkTint else CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
                Text(message.authorName.take(1).uppercase(), color = if (isMine) CommunityPink else CommunityBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(message.authorName, color = CastDooPalette.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(message.createdAt)), color = CastDooPalette.Muted, fontSize = 9.sp)
                    if (message.edited) Text("edited", color = CastDooPalette.Muted, fontSize = 9.sp)
                    if (message.pinned) Icon(Icons.Outlined.PushPin, null, tint = CommunityPink, modifier = Modifier.size(12.dp))
                }
                if (message.replyTo != null) Text("↳ Reply", color = CommunityBlue, fontSize = 9.sp)
                Text(if (message.deleted) "This message was deleted" else message.text, color = if (message.deleted) CastDooPalette.Muted else CastDooPalette.Text, fontSize = 12.sp, lineHeight = 17.sp)
                if (!message.deleted) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        message.reactions.forEach { (emoji, count) ->
                            AssistChip(onClick = { onReact(emoji) }, label = { Text("$emoji $count", fontSize = 9.sp) })
                        }
                        listOf("👍", "❤️", "😂").forEach { emoji ->
                            Text(emoji, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onReact(emoji) }.padding(horizontal = 3.dp, vertical = 2.dp), fontSize = 12.sp)
                        }
                        TextButton(onClick = onThread, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                            Icon(Icons.Outlined.Forum, null, modifier = Modifier.size(12.dp), tint = CastDooPalette.Muted)
                            Spacer(Modifier.width(3.dp)); Text("Thread", fontSize = 9.sp, color = CastDooPalette.Muted)
                        }
                    }
                }
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(28.dp)) { Icon(Icons.Outlined.MoreVert, null, tint = CastDooPalette.Muted, modifier = Modifier.size(17.dp)) }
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
