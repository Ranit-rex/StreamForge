package app.streamforge.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Headset
import androidx.compose.material.icons.outlined.HeadsetOff
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.VideocamOff
import java.util.Calendar
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.EmojiEmotions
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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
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

private fun accentOf(hex: String): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(DiscordBlue)

private tailrec fun android.content.Context.findCommunityActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findCommunityActivity()
    else -> null
}

/** Role colours for names, the way Discord colours them: owner warm, moderator pink, creator lilac, members plain. */
private fun bannerPresetColor(preset: String): Color = when (preset) {
    "violet" -> Color(0xFFEDE7FA)
    "pink" -> Color(0xFFF8E7EF)
    "mint" -> Color(0xFFE4F3EC)
    "sand" -> Color(0xFFF3EDE2)
    else -> Color(0xFFE5EFFB)
}

private fun roleColor(role: String): Color = when (role) {
    "Owner" -> Color(0xFFB8741A)
    "Moderator" -> CommunityPink
    "Creator" -> Color(0xFF7C6BE0)
    else -> DiscordText
}

private val COMMUNITY_PERMISSIONS = listOf(
    "View channels", "Manage server", "Manage channels", "Manage roles", "Manage webhooks",
    "View audit log", "Create invites", "Manage invites", "Manage events", "Manage emojis and stickers",
    "Change nickname", "Manage nicknames", "Kick members", "Ban members", "Timeout members",
    "Moderate members", "Manage messages", "Pin messages", "Send messages", "Send messages in threads",
    "Create public threads", "Create private threads", "Manage threads", "Embed links", "Attach files",
    "Add reactions", "Use external emojis", "Mention everyone", "Connect to voice", "Speak",
    "Stream video", "Mute members", "Deafen members", "Move members", "Priority speaker"
)

private fun defaultCommunityPermissions(role: String): List<String> = when (role) {
    "Owner" -> COMMUNITY_PERMISSIONS
    "Moderator" -> COMMUNITY_PERMISSIONS.filterNot { it in setOf("Manage server", "Manage roles", "Manage webhooks", "View audit log") }
    "Creator" -> listOf("View channels", "Send messages", "Send messages in threads", "Create public threads", "Manage own threads", "Embed links", "Attach files", "Add reactions", "Use external emojis", "Connect to voice", "Speak", "Stream video", "Create invites")
    else -> listOf("View channels", "Send messages", "Send messages in threads", "Embed links", "Attach files", "Add reactions", "Use external emojis", "Connect to voice", "Speak")
}

private fun dayKey(ms: Long): Int {
    val c = Calendar.getInstance().apply { timeInMillis = ms }
    return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
}

@Composable
private fun CommunityDayDivider(ms: Long) {
    val today = dayKey(System.currentTimeMillis())
    val key = dayKey(ms)
    val label = when (key) {
        today -> "Today"
        today - 1 -> "Yesterday"
        else -> SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(ms))
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f).height(1.dp).background(DiscordDivider))
        Text(label, color = DiscordMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Box(Modifier.weight(1f).height(1.dp).background(DiscordDivider))
    }
}

@Composable
private fun DrawerChip(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, accent: Color, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(accent.copy(alpha = .12f)).clickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, null, tint = accent, modifier = Modifier.size(14.dp))
        Text(label, color = DiscordText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun CastDooDiscoveryPrototype() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val prefs = remember { context.getSharedPreferences("castdoo_community_preview", android.content.Context.MODE_PRIVATE) }
    var state by remember {
        mutableStateOf(
            prefs.getString("state", null)?.let { saved ->
                CastDooCommunityLogic.decode(saved).let { decoded ->
                    decoded.copy(servers = decoded.servers.filterNot { it.id in setOf("creator-lab", "gaming-lounge", "castdoo-hub") })
                }
            } ?: CommunityState(emptyList())
        )
    }
    var selectedServerId by remember { mutableStateOf(state.servers.firstOrNull()?.id.orEmpty()) }
    var selectedChannelId by remember { mutableStateOf(state.servers.firstOrNull()?.channels?.firstOrNull()?.id.orEmpty()) }
    var messageText by remember { mutableStateOf("") }
    var searchText by remember { mutableStateOf("") }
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
    var showChannelPicker by remember { mutableStateOf(false) }
    var drawerOpen by remember { mutableStateOf(true) }
    var showEmojiPicker by remember { mutableStateOf(false) }
    var emojiSearch by remember { mutableStateOf("") }
    val messageFocusRequester = remember { FocusRequester() }
    var channelActionTarget by remember { mutableStateOf<String?>(null) }
    var showDeleteChannelConfirm by remember { mutableStateOf(false) }
    var showDeleteServerConfirm by remember { mutableStateOf(false) }
    val channelHistory = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    val flowBackStack = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    var showPinnedOnly by remember { mutableStateOf(false) }
    var showMembers by remember { mutableStateOf(false) }
    var memberRoleMenuFor by remember { mutableStateOf("") }
    var selectedCreatorProfileId by remember { mutableStateOf<String?>(null) }
    var permissionChannelId by remember { mutableStateOf("") }
    var settingsPage by remember { mutableStateOf<String?>(null) }
    var flowPage by remember { mutableStateOf<String?>(null) }
    var permissionRole by remember { mutableStateOf("Member") }
    var customRoleName by remember { mutableStateOf("") }
    var categoryName by remember { mutableStateOf("") }
    var swipeDistance by remember { mutableStateOf(0f) }
    val settingsBackStack = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun persist(next: CommunityState) {
        state = next
        prefs.edit().putString("state", CastDooCommunityLogic.encode(next)).apply()
    }
    fun updateServer(next: CommunityServer) {
        persist(state.copy(servers = state.servers.map { if (it.id == next.id) next else it }))
    }

    suspend fun refreshRemoteMessages(serverId: String, channelId: String) {
        try {
            val response = CastDooServerApi.call(
                context,
                "list_messages",
                CastDooServerApi.params("server_id" to serverId, "channel_id" to channelId, "limit" to 100)
            )
            val rows = response.optJSONArray("messages") ?: return
            val remoteMessages = (0 until rows.length()).mapNotNull { index ->
                val row = rows.optJSONObject(index) ?: return@mapNotNull null
                val profile = row.optJSONObject("profiles")
                val username = profile?.optString("username").orEmpty().trim()
                val displayName = profile?.optString("display_name").orEmpty().trim()
                val authorName = username.ifBlank { displayName }.ifBlank { "CastDoo member" }
                val messageId = row.optString("id")
                val createdAt = runCatching {
                    java.time.Instant.parse(row.optString("created_at")).toEpochMilli()
                }.getOrDefault(System.currentTimeMillis())
                CommunityMessage(
                    id = messageId.hashCode().toLong(),
                    authorId = row.optString("sender_profile_id"),
                    authorName = authorName,
                    text = row.optString("content"),
                    createdAt = createdAt,
                    edited = row.optString("edited_at").isNotBlank(),
                    deleted = !row.isNull("deleted_at") && row.optString("deleted_at").isNotBlank()
                )
            }
            val current = state.servers.firstOrNull { it.id == serverId } ?: return
            updateServer(
                current.copy(
                    channels = current.channels.map { item ->
                        if (item.id == channelId) item.copy(messages = remoteMessages) else item
                    }
                )
            )
        } catch (_: Exception) {
            // Keep the last visible messages during temporary network interruptions.
        }
    }
    fun openFlow(page: String) {
        if (flowPage == null) flowBackStack.clear()
        flowPage?.takeIf { it != page }?.let { flowBackStack.add(it) }
        flowPage = page; settingsPage = null; drawerOpen = false
        focusManager.clearFocus(force = true); keyboardController?.hide()
    }
    fun navigateBack() {
        when {
            selectedCreatorProfileId != null -> selectedCreatorProfileId = null
            flowPage != null -> { flowPage = if (flowBackStack.isNotEmpty()) flowBackStack.removeAt(flowBackStack.lastIndex) else null; focusManager.clearFocus(force = true); keyboardController?.hide() }
            settingsPage != null -> {
                if (settingsBackStack.isNotEmpty()) settingsPage = settingsBackStack.removeAt(settingsBackStack.lastIndex)
                else settingsPage = null
            }
            drawerOpen -> drawerOpen = false
            threadRootId != null -> threadRootId = null
            showPinnedOnly -> showPinnedOnly = false
            showMembers -> showMembers = false
            channelHistory.isNotEmpty() -> selectedChannelId = channelHistory.removeAt(channelHistory.lastIndex)
            else -> { /* Root back is handled by Android and exits the activity. */ }
        }
    }
    val hasCommunityBackTarget = selectedCreatorProfileId != null || flowPage != null || settingsPage != null || drawerOpen || threadRootId != null || showPinnedOnly || showMembers || channelHistory.isNotEmpty()
    BackHandler(enabled = hasCommunityBackTarget) { navigateBack() }

    LaunchedEffect(settingsPage, flowPage, drawerOpen, selectedServerId, selectedChannelId, showMembers, threadRootId, showPinnedOnly) {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }
    LaunchedEffect(selectedServerId, selectedChannelId) {
        if (selectedServerId.isNotBlank() && selectedChannelId.isNotBlank()) {
            prefs.edit().putString("last_channel:" + selectedServerId, selectedChannelId).apply()
        }
    }
    val server = state.servers.firstOrNull { it.id == selectedServerId } ?: state.servers.firstOrNull()
    val channel = server?.channels?.firstOrNull { it.id == selectedChannelId } ?: server?.channels?.firstOrNull()
    LaunchedEffect(server?.id, channel?.id) {
        val serverId = server?.id ?: return@LaunchedEffect
        val channelId = channel?.id ?: return@LaunchedEffect
        if (channel.kind == "VOICE" || channel.kind == "STAGE") return@LaunchedEffect
        while (true) {
            refreshRemoteMessages(serverId, channelId)
            kotlinx.coroutines.delay(2500)
        }
    }

    val activeCanvas = remember(server?.backgroundHex) { runCatching { Color(android.graphics.Color.parseColor(server?.backgroundHex ?: "#E0EAF7")) }.getOrDefault(DiscordCanvas) }
    val accent = remember(server?.accentHex) { accentOf(server?.accentHex.orEmpty()) }
    val isVoice = channel?.kind == "VOICE" || channel?.kind == "STAGE"
    val visibleMessages = channel?.messages.orEmpty().let { messages ->
        val thread = threadRootId
        when {
            showPinnedOnly -> messages.filter { it.pinned && !it.deleted }
            thread != null -> messages.filter { it.id == thread || it.replyTo == thread }
            else -> messages.filter { it.replyTo == null || it.replyTo == 0L }
        }
    }

    Box(Modifier.fillMaxSize().background(activeCanvas).pointerInput(drawerOpen, settingsPage) {
        detectHorizontalDragGestures(
            onHorizontalDrag = { _, drag -> swipeDistance += drag },
            onDragEnd = {
                if (swipeDistance > 72f) { if (hasCommunityBackTarget) navigateBack() else if (!drawerOpen && server != null) drawerOpen = true }
                else if (swipeDistance < -72f && !drawerOpen && settingsPage == null && flowPage == null) drawerOpen = true
                swipeDistance = 0f
            }
        )
    }) {
        if (server != null && channel != null) {
            Column(Modifier.fillMaxSize().background(activeCanvas)) {
                val channelIcon = when (channel.kind) {
                    "VOICE", "STAGE" -> Icons.Outlined.Videocam
                    "ANNOUNCEMENT" -> Icons.Outlined.Campaign
                    "FORUM" -> Icons.Outlined.Forum
                    else -> Icons.Outlined.Tag
                }
                Column(Modifier.fillMaxWidth().shadow(3.dp).background(DiscordHeader)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        IconButton(
                            onClick = { drawerOpen = true },
                            modifier = Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(DiscordActive)
                        ) {
                            Icon(Icons.Outlined.Menu, "Open servers and channels", tint = DiscordBlue, modifier = Modifier.size(19.dp))
                        }
                        Column(Modifier.weight(1f).clickable { drawerOpen = true }) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(channelIcon, null, tint = accent, modifier = Modifier.size(16.dp))
                                Text(channel.name, color = DiscordText, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                Box(
                                    Modifier.size(22.dp).clip(CircleShape).background(DiscordActive.copy(alpha = .55f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Outlined.ExpandMore, "Browse channels", tint = DiscordMuted, modifier = Modifier.size(14.dp))
                                }
                            }
                            Text(channel.topic.ifBlank { server.name + " · tap to browse channels" }, color = DiscordMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { showPinnedOnly = !showPinnedOnly; threadRootId = null }, modifier = Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(if (showPinnedOnly) DiscordActive else DiscordCanvas)) {
                            Icon(Icons.Outlined.PushPin, "Toggle pinned messages", tint = if (showPinnedOnly) accent else DiscordMuted, modifier = Modifier.size(19.dp))
                        }
                        IconButton(onClick = { openFlow("search") }, modifier = Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(DiscordCanvas)) {
                            Icon(Icons.Outlined.Search, "Search", tint = DiscordMuted, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { openFlow("members") }, modifier = Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(DiscordCanvas)) {
                            Icon(Icons.Outlined.Groups, "Members", tint = DiscordMuted, modifier = Modifier.size(21.dp))
                        }
                        IconButton(onClick = { openFlow("server-menu") }, modifier = Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(DiscordCanvas)) {
                            Icon(Icons.Outlined.MoreVert, "Server options", tint = DiscordMuted, modifier = Modifier.size(20.dp))
                        }
                    }
                    // The one signature line: the server's own colour fading out under the header
                    Box(Modifier.fillMaxWidth().height(2.dp).background(accent.copy(alpha = .38f)))
                    if (showPinnedOnly) Text("Showing pinned messages", color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth().background(accent.copy(alpha = .08f)).padding(horizontal = 14.dp, vertical = 5.dp))
                }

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
                        verticalArrangement = Arrangement.spacedBy(0.dp)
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
                        itemsIndexed(visibleMessages, key = { _, item -> item.id }) { index, message ->
                            val previous = visibleMessages.getOrNull(index - 1)
                            val sameDay = previous != null && dayKey(previous.createdAt) == dayKey(message.createdAt)
                            if (!sameDay) CommunityDayDivider(message.createdAt)
                            val grouped = sameDay && previous != null && previous.authorId == message.authorId &&
                                message.createdAt - previous.createdAt < 5 * 60_000L && message.replyTo == null && !previous.deleted
                            CommunityMessageRow(
                                message = message,
                                grouped = grouped,
                                accent = accent,
                                authorRole = server.members.firstOrNull { it.id == message.authorId }?.role ?: "Member",
                                replyPreview = message.replyTo?.let { target -> channel.messages.firstOrNull { it.id == target } },
                                isMine = message.authorId == state.currentUserId,
                                isModerator = server.members.any { it.id == state.currentUserId && it.role in listOf("Owner", "Moderator") },
                                onOpenCreatorProfile = { creatorId ->
                                    scope.launch {
                                        val resolved = runCatching { resolveCommunityCreatorPublicId(context, creatorId, message.authorName) }.getOrNull()
                                        if (!resolved.isNullOrBlank()) selectedCreatorProfileId = resolved
                                        else snackbar.showSnackbar("Creator profile could not be matched to this chat account yet.")
                                    }
                                },
                                onReply = { replyToId = message.id; threadRootId = null },
                                onThread = { threadRootId = message.id; showPinnedOnly = false },
                                onEdit = { editingMessageId = message.id; editText = message.text; openFlow("edit-message") },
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
                    val mentionToken = messageText.substringAfterLast(" ").takeIf { it.startsWith("@") && it.length > 1 }
                    if (mentionToken != null) {
                        val query = mentionToken.drop(1)
                        val special = listOf("all", "everyone", "here").filter { it.startsWith(query, true) }
                        val matches = server.members.filter { it.name.contains(query, ignoreCase = true) }.take(5)
                        if (matches.isNotEmpty() || special.isNotEmpty()) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).clip(RoundedCornerShape(14.dp)).background(DiscordPanel).border(1.dp, DiscordDivider, RoundedCornerShape(14.dp))) {
                                special.forEach { target ->
                                    Text("@" + target + " · " + if (target == "here") "Online members" else "Everyone in this server",
                                        color = DiscordBlue, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            messageText = messageText.substringBeforeLast("@") + "@" + target + " "
                                        }.padding(horizontal = 14.dp, vertical = 9.dp))
                                }
                                matches.forEach { member ->
                                    Text("@${member.name}", color = DiscordBlue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            messageText = messageText.substringBeforeLast("@") + "@${member.name} "
                                        }.padding(horizontal = 14.dp, vertical = 9.dp))
                                }
                            }
                        }
                    }
                    val slashCommands = listOf("/help", "/me ", "/shrug", "/spoiler ", "/tableflip")
                    if (messageText.startsWith("/") && messageText.length < 24) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            slashCommands.filter { it.startsWith(messageText, true) || messageText == "/" }.forEach { command ->
                                Surface(color = DiscordActive, shape = RoundedCornerShape(16.dp), modifier = Modifier.clickable { messageText = command }) {
                                    Text(command, color = DiscordBlue, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
                                }
                            }
                        }
                    }
                    if (showEmojiPicker) {
                        val emojiCatalog = listOf("😀" to "smile", "😃" to "happy", "😄" to "grin", "😂" to "laugh", "🤣" to "rofl", "😊" to "blush", "😍" to "heart eyes", "🥰" to "love", "😎" to "cool", "🥳" to "party", "😭" to "cry", "😢" to "sad", "😡" to "angry", "🤔" to "think", "😴" to "sleep", "🤯" to "mind blown", "👍" to "thumbs up", "👎" to "thumbs down", "👏" to "clap", "🙌" to "celebrate", "🙏" to "thanks", "🤝" to "handshake", "❤️" to "heart", "💛" to "yellow heart", "💚" to "green heart", "💙" to "blue heart", "💜" to "purple heart", "💔" to "broken heart", "🔥" to "fire", "✨" to "sparkles", "⭐" to "star", "🎉" to "party popper", "🚀" to "rocket", "💯" to "hundred", "👀" to "eyes", "💀" to "skull", "👻" to "ghost", "🐱" to "cat", "🐶" to "dog", "🍕" to "pizza", "☕" to "coffee", "⚽" to "football", "🎮" to "game", "🎧" to "headphones")
                        val filteredEmoji = emojiCatalog.filter { it.second.contains(emojiSearch, true) || it.first.contains(emojiSearch) }
                        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp).clip(RoundedCornerShape(16.dp)).background(DiscordPanel).border(1.dp, DiscordDivider, RoundedCornerShape(16.dp)).padding(10.dp)) {
                            OutlinedTextField(value = emojiSearch, onValueChange = { emojiSearch = it }, placeholder = { Text("Search emoji") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            LazyVerticalGrid(columns = GridCells.Adaptive(40.dp), modifier = Modifier.fillMaxWidth().height(156.dp), verticalArrangement = Arrangement.spacedBy(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                items(filteredEmoji) { entry -> Text(entry.first, fontSize = 23.sp, modifier = Modifier.fillMaxWidth().clickable { messageText += entry.first; showEmojiPicker = false; emojiSearch = "" }.padding(5.dp)) }
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().background(DiscordCanvas).padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Row(
                            Modifier.weight(1f).shadow(2.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(DiscordPanel).padding(horizontal = 5.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            IconButton(onClick = { scope.launch { snackbar.showSnackbar("Attachments will be enabled with server connection.") } }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Outlined.Add, "Add attachment", tint = DiscordBlue)
                            }
                            BasicTextField(
                                value = messageText,
                                onValueChange = { messageText = it.take(4000) },
                                modifier = Modifier.weight(1f).focusRequester(messageFocusRequester).padding(horizontal = 7.dp, vertical = 10.dp),
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = DiscordText, fontSize = 14.sp, lineHeight = 20.sp),
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(accent),
                                minLines = 1,
                                maxLines = 5,
                                                                decorationBox = { inner ->
                                    if (messageText.isBlank()) Text("Message #${channel.name}", color = DiscordMuted, fontSize = 13.sp)
                                    inner()
                                }
                            )
                            IconButton(onClick = { showEmojiPicker = !showEmojiPicker; focusManager.clearFocus(force = true); keyboardController?.hide() }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Outlined.EmojiEmotions, "Open emoji and custom emoji picker", tint = if (showEmojiPicker) DiscordBlue else DiscordMuted, modifier = Modifier.size(21.dp))
                            }
                            IconButton(
                                onClick = {
                                    val raw = messageText.trim()
                                    val outgoing = when {
                                        raw.startsWith("/me ", true) -> "*You ${raw.drop(4)}*"
                                        raw.equals("/shrug", true) -> "¯\\_(ツ)_/¯"
                                        raw.startsWith("/spoiler ", true) -> "||${raw.drop(9)}||"
                                        raw.startsWith("/tableflip", true) -> "(╯°□°）╯︵ ┻━┻"
                                        raw.equals("/help", true) -> "Commands: /me <action>, /shrug, /spoiler <text>, /tableflip"
                                        else -> raw
                                    }
                                    if (outgoing.isNotBlank()) {
                                        val massPing = Regex("@(all|everyone|here)\\b", RegexOption.IGNORE_CASE).containsMatchIn(outgoing)
                                        if (massPing && !CastDooCommunityLogic.canMentionEveryone(server, state.currentUserId)) {
                                            scope.launch { snackbar.showSnackbar("You don't have permission to mention everyone here.") }
                                        } else {
                                            scope.launch {
                                                try {
                                                    CastDooServerApi.call(context, "send_message", CastDooServerApi.params("server_id" to server.id, "channel_id" to channel.id, "content" to outgoing))
                                                    refreshRemoteMessages(server.id, channel.id)
                                                    if (massPing) snackbar.showSnackbar("Message sent. Mention notifications are not enabled yet.")
                                                } catch (e: Exception) {
                                                    snackbar.showSnackbar(e.message ?: "Message could not be sent.")
                                                }
                                            }
                                        }
                                    }
                                    messageText = ""; replyToId = null; showEmojiPicker = false; focusManager.clearFocus(force = true); keyboardController?.hide()
                                },
                                enabled = messageText.isNotBlank() && CastDooCommunityLogic.canPost(channel, server, state.currentUserId),
                                modifier = Modifier.size(36.dp).clip(CircleShape).background(if (messageText.isNotBlank()) accent else DiscordPanel)
                            ) {
                                Icon(Icons.Outlined.Send, "Send message", tint = if (messageText.isNotBlank()) Color.White else DiscordMuted, modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().background(DiscordCanvas).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(64.dp).clip(RoundedCornerShape(20.dp)).background(DiscordActive), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Groups, null, tint = DiscordBlue, modifier = Modifier.size(30.dp))
                }
                Spacer(Modifier.height(14.dp))
                Text("Your server list", color = DiscordText, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("No demo servers are preloaded. Create a community or join with an invite.", color = DiscordMuted, fontSize = 13.sp)
                Spacer(Modifier.height(14.dp))
                Button(onClick = { openFlow("create-server") }) { Text("Create server") }
                TextButton(onClick = { openFlow("join"); inviteText = "" }) { Text("Join a server", color = DiscordBlue) }
            }
        }

        AnimatedVisibility(
            visible = drawerOpen && server != null,
            enter = slideInHorizontally(
                initialOffsetX = { -it },
                animationSpec = tween(420, easing = CubicBezierEasing(.22f, 1f, .36f, 1f))
            ) + fadeIn(animationSpec = tween(300)),
            exit = slideOutHorizontally(
                targetOffsetX = { -it },
                animationSpec = tween(420, easing = CubicBezierEasing(.22f, 1f, .36f, 1f))
            ) + fadeOut(animationSpec = tween(300))
        ) {
            val drawerServer = server ?: return@AnimatedVisibility
            Row(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .64f))) {
                Row(Modifier.width(300.dp).fillMaxHeight().border(
                    androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF111827)),
                    RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
                )) {
                    Column(
                        Modifier.width(62.dp).fillMaxHeight().background(DiscordRail).verticalScroll(rememberScrollState()).padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        state.servers.forEach { item ->
                            val selected = item.id == drawerServer.id
                            val tileAccent = accentOf(item.accentHex)
                            val itemBorder = runCatching { Color(android.graphics.Color.parseColor(item.borderHex)) }.getOrDefault(DiscordDivider)
                            val tileShape = if (selected) RoundedCornerShape(15.dp) else RoundedCornerShape(23.dp)
                            Box(Modifier.fillMaxWidth().height(46.dp)) {
                                Box(
                                    Modifier.align(Alignment.CenterStart).width(4.dp).height(if (selected) 30.dp else 8.dp)
                                        .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(if (selected) tileAccent else Color.Transparent)
                                )
                                Box(
                                    Modifier.align(Alignment.Center).size(46.dp).clip(tileShape)
                                        .background(if (selected) tileAccent else DiscordPanel)
                                        .border(if (selected) 0.dp else 1.dp, if (selected) Color.Transparent else itemBorder, tileShape)
                                        .clickable {
                                            selectedServerId = item.id
                                            channelHistory.clear()
                                            selectedChannelId = prefs.getString("last_channel:" + item.id, null)
                                                ?.takeIf { saved -> item.channels.any { it.id == saved } }
                                                ?: item.channels.firstOrNull()?.id.orEmpty()
                                            threadRootId = null; showPinnedOnly = false; replyToId = null
                                            joinedVoice = false
                                            // Keep channel browser open until a channel is selected.
                                            drawerOpen = true
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (item.logoUrl.isNotBlank()) {
                                        AsyncImage(model = item.logoUrl, contentDescription = "${item.name} server logo", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    } else {
                                        val presetArt = profileAvatars.firstOrNull { it.id == item.logoPreset }
                                        if (presetArt != null) ProfileAvatarArt(presetArt, Modifier.fillMaxSize(), tileShape)
                                        else Box(Modifier.fillMaxSize().background(if (selected) tileAccent else DiscordActive), contentAlignment = Alignment.Center) {
                                            Text(item.name.trim().split(Regex("\\s+")).take(2).mapNotNull { it.firstOrNull()?.uppercaseChar() }.joinToString("").ifBlank { "S" },
                                                color = if (selected) Color.White else DiscordBlue, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                                        }
                                    }
                                }
                            }
                        }
                        Box(Modifier.width(28.dp).height(2.dp).clip(RoundedCornerShape(2.dp)).background(DiscordDivider))
                        Box(Modifier.size(46.dp).clip(RoundedCornerShape(16.dp)).background(DiscordGreen.copy(alpha = .14f)).clickable { openFlow("server-entry") }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Add, "Join or create server", tint = DiscordGreen, modifier = Modifier.size(23.dp))
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight().background(DiscordPanel)
                        .border(androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF202A3A)))) {
                        Box(Modifier.fillMaxWidth().height(104.dp)) {
                            if (drawerServer.bannerUrl.isNotBlank()) AsyncImage(model = drawerServer.bannerUrl, contentDescription = "Server banner", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            else {
                                val banner = profileBanners.firstOrNull { it.id == drawerServer.bannerPreset } ?: profileBanners.firstOrNull()
                                if (banner != null) ProfileBannerArt(banner, Modifier.fillMaxSize())
                                else Box(Modifier.fillMaxSize().background(bannerPresetColor(drawerServer.bannerPreset)))
                            }
                            Row(Modifier.align(Alignment.TopEnd).padding(2.dp)) {
                                IconButton(onClick = { openFlow("server-menu") }, modifier = Modifier.size(32.dp)) { Icon(Icons.Outlined.MoreVert, "Server options", tint = DiscordText, modifier = Modifier.size(18.dp)) }
                                IconButton(onClick = { drawerOpen = false }, modifier = Modifier.size(32.dp)) { Icon(Icons.Outlined.ChevronLeft, "Return to chat", tint = DiscordText, modifier = Modifier.size(22.dp)) }
                            }
                            Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                                Text(drawerServer.name, color = DiscordText, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${drawerServer.members.size} members · ${drawerServer.members.count { it.online }} online", color = DiscordMuted, fontSize = 11.sp)
                            }
                        }
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            DrawerChip("Invite", Icons.Outlined.Add, accent) { openFlow("invite") }
                            DrawerChip("Members", Icons.Outlined.Groups, accent) { openFlow("members") }
                            DrawerChip(if (drawerServer.muted) "Muted" else "Alerts on", Icons.Outlined.Notifications, accent) { updateServer(drawerServer.copy(muted = !drawerServer.muted)) }
                        }
                        val collapsed = remember { mutableStateMapOf<String, Boolean>() }
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp)) {
                            drawerServer.channels.groupBy { it.category.uppercase() }.forEach { (category, channels) ->
                                val isCollapsed = collapsed[category] == true
                                Row(
                                    Modifier.fillMaxWidth().clickable { collapsed[category] = !isCollapsed }.padding(top = 10.dp, bottom = 4.dp, start = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(if (isCollapsed) Icons.Outlined.ChevronRight else Icons.Outlined.ExpandMore, null, tint = DiscordMuted, modifier = Modifier.size(15.dp))
                                    Text(category.ifBlank { "CHANNELS" }, color = DiscordMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    Text("${channels.size}", color = DiscordMuted, fontSize = 10.sp)
                                    Icon(Icons.Outlined.Add, "Create channel", tint = DiscordMuted, modifier = Modifier.size(16.dp).clickable { openFlow("create-channel"); channelName = ""; channelKind = "TEXT"; channelCategory = category })
                                }
                                channels.filter { !isCollapsed || it.id == channel?.id }.forEach { item ->
                                    val active = item.id == channel?.id
                                    val icon = when (item.kind) {
                                        "VOICE", "STAGE" -> Icons.Outlined.Videocam
                                        "ANNOUNCEMENT" -> Icons.Outlined.Campaign
                                        "FORUM" -> Icons.Outlined.Forum
                                        else -> Icons.Outlined.Tag
                                    }
                                    Row(
                                        Modifier.fillMaxWidth().padding(vertical = 1.dp).clip(RoundedCornerShape(10.dp))
                                            .background(if (active) accent.copy(alpha = .14f) else Color.Transparent)
                                            .combinedClickable(
                                                onClick = {
                                                    if (selectedChannelId != item.id) channelHistory.add(selectedChannelId)
                                                    selectedChannelId = item.id
                                                    threadRootId = null; showPinnedOnly = false; replyToId = null
                                                    joinedVoice = false; drawerOpen = false
                                                },
                                                onLongClick = { channelActionTarget = item.id }
                                            )
                                            .padding(horizontal = 10.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(icon, null, tint = if (active) accent else DiscordMuted, modifier = Modifier.size(17.dp))
                                        Text(item.name, color = if (active) DiscordText else DiscordMuted, fontSize = 13.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        if (item.kind == "ANNOUNCEMENT") Text("NEWS", color = accent, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth().background(DiscordRail).padding(horizontal = 8.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            val myMember = drawerServer.members.firstOrNull { it.id == state.currentUserId }
                            CommunityCreatorAvatar(profileId = state.currentUserId, name = myMember?.name ?: "Member", modifier = Modifier.size(34.dp))
                            Column(Modifier.weight(1f).padding(start = 7.dp)) {
                                Text(myMember?.name ?: "Member", color = DiscordText, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text("Online", color = DiscordGreen, fontSize = 10.sp)
                            }
                            if (CastDooCommunityLogic.canManageServer(drawerServer, state.currentUserId)) {
                                IconButton(onClick = { settingsBackStack.clear(); settingsPage = "Overview"; drawerOpen = false }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Outlined.Settings, "Server settings", tint = DiscordMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.fillMaxSize().clickable { drawerOpen = false })
            }
        }
        if (settingsPage != null && server != null && CastDooCommunityLogic.canManageServer(server, state.currentUserId)) {
            Surface(Modifier.fillMaxSize(), color = DiscordCanvas) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().background(DiscordHeader).padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { settingsPage = null }) { Icon(Icons.Outlined.ArrowBack, "Back to server", tint = DiscordText) }
                        Column(Modifier.weight(1f)) {
                            Text("⚙️ Server settings", color = DiscordText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(server.name, color = DiscordMuted, fontSize = 11.sp)
                        }
                        Text("CASTDOO", color = DiscordBlue, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(Modifier.fillMaxSize()) {
                        Column(
                            Modifier.width(116.dp).fillMaxHeight().background(DiscordRail).verticalScroll(rememberScrollState()).padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf("Overview", "Profile", "Appearance", "Roles", "Members", "Categories", "Channels", "Permissions", "Channel permissions", "Invites", "Moderation", "Audit log", "Notifications").forEach { page ->
                                val active = settingsPage == page
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
                                        .background(if (active) DiscordActive else Color.Transparent)
                                        .border(if (active) 1.dp else 0.dp, if (active) DiscordBlue else Color.Transparent, RoundedCornerShape(9.dp))
                                        .clickable { settingsPage?.let { settingsBackStack.add(it) }; settingsPage = page }.padding(horizontal = 7.dp, vertical = 9.dp),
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
                            Text("⚙️  " + settingsPage!!, color = DiscordText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            when (settingsPage) {
                                "Overview" -> {
                                    Text("Manage your community from dedicated settings pages. Changes in this prototype are stored locally on this device.", color = DiscordMuted, fontSize = 12.sp)
                                    val settingGroups = listOf(
                                        "SERVER" to listOf("Profile", "Appearance"),
                                        "PEOPLE" to listOf("Roles", "Members", "Permissions"),
                                        "STRUCTURE" to listOf("Categories", "Channels", "Channel permissions"),
                                        "SAFETY" to listOf("Invites", "Moderation", "Audit log", "Notifications")
                                    )
                                    settingGroups.forEach { (group, pages) ->
                                        Text(group, color = DiscordMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 5.dp))
                                        pages.chunked(2).forEach { rowPages ->
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                rowPages.forEach { page ->
                                                    Surface(Modifier.weight(1f).clickable { settingsPage = page }, color = DiscordPanel, shape = RoundedCornerShape(14.dp), border = androidx.compose.foundation.BorderStroke(1.dp, DiscordDivider)) {
                                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                                            Text(page, color = DiscordText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                            Text("Manage  ›", color = DiscordBlue, fontSize = 10.sp)
                                                        }
                                                    }
                                                }
                                                if (rowPages.size == 1) Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                                "Profile" -> {
                                    OutlinedTextField(value = server.name, onValueChange = { updateServer(server.copy(name = it.take(32))) }, label = { Text("Server name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    OutlinedTextField(value = server.description, onValueChange = { updateServer(server.copy(description = it.take(240))) }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                                    Text("Server logo preset", color = DiscordText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                        profileAvatars.filter { it.free }.forEach { avatar ->
                                            val selectedLogo = server.logoPreset == avatar.id
                                            Column(
                                                Modifier.width(62.dp).clip(RoundedCornerShape(13.dp))
                                                    .background(if (selectedLogo) DiscordActive else DiscordPanel)
                                                    .clickable { updateServer(server.copy(logoPreset = avatar.id, logoUrl = "")) }
                                                    .padding(6.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Box(Modifier.size(46.dp).clip(RoundedCornerShape(12.dp))) {
                                                    ProfileAvatarArt(avatar, Modifier.fillMaxSize(), RoundedCornerShape(12.dp))
                                                    if (selectedLogo) Icon(Icons.Outlined.Check, "Selected", tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(2.dp).size(13.dp))
                                                }
                                                Text(avatar.name, color = if (selectedLogo) DiscordBlue else DiscordMuted, fontSize = 10.sp, fontWeight = if (selectedLogo) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                                            }
                                        }
                                    }
                                    Text("No logo is selected by default. Choose one whenever you are ready.", color = DiscordMuted, fontSize = 10.sp)
                                    OutlinedTextField(value = server.logoUrl, onValueChange = { updateServer(server.copy(logoUrl = it.take(500))) }, label = { Text("Custom server logo URL (optional)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    Text("Server banner", color = DiscordText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Text("Choose a wide banner style for your community.", color = DiscordMuted, fontSize = 11.sp)
                                    profileBanners.filter { it.free }.chunked(2).forEach { bannerRow ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                            bannerRow.forEach { preset ->
                                                val chosen = server.bannerPreset == preset.id
                                                Box(Modifier.weight(1f).height(68.dp).clip(RoundedCornerShape(13.dp))
                                                    .border(if (chosen) 2.dp else 1.dp, if (chosen) DiscordBlue else DiscordDivider, RoundedCornerShape(13.dp))
                                                    .clickable { updateServer(server.copy(bannerPreset = preset.id, bannerUrl = "")) }) {
                                                    ProfileBannerArt(preset, Modifier.fillMaxSize())
                                                    Text(preset.name, Modifier.align(Alignment.BottomStart).padding(7.dp), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                    if (chosen) Icon(Icons.Outlined.Check, null, tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp))
                                                }
                                            }
                                            if (bannerRow.size == 1) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                    OutlinedTextField(value = server.bannerUrl, onValueChange = { updateServer(server.copy(bannerUrl = it.take(1000))) }, label = { Text("Custom banner URL (optional)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    if (server.bannerUrl.isNotBlank()) AsyncImage(model = server.bannerUrl, contentDescription = "Server banner preview", modifier = Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(12.dp)))
                                    if (server.logoUrl.isNotBlank()) AsyncImage(model = server.logoUrl, contentDescription = "Server logo preview", modifier = Modifier.size(76.dp).clip(RoundedCornerShape(18.dp)))
                                    Text("Image URLs are saved locally. Uploading images to shared server storage requires backend media support.", color = DiscordMuted, fontSize = 11.sp)
                                    val isServerCreator = server.members.firstOrNull { it.role == "Owner" }?.id == state.currentUserId
                                    if (isServerCreator) {
                                        Spacer(Modifier.height(8.dp))
                                        Text("DANGER ZONE", color = Color(0xFFB42318), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        Surface(
                                            Modifier.fillMaxWidth().clickable { showDeleteServerConfirm = true },
                                            color = Color(0xFFFFF1F0), shape = RoundedCornerShape(12.dp),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF2B8B5))
                                        ) {
                                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text("Delete server", color = Color(0xFFB42318), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                                Text("Only the person who created this server can delete it.", color = Color(0xFF8F2D28), fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                                "Appearance" -> {
                                    OutlinedTextField(value = server.accentHex, onValueChange = { value -> if (value.matches(Regex("#?[0-9A-Fa-f]{0,6}"))) updateServer(server.copy(accentHex = if (value.startsWith("#")) value else "#$value")) }, label = { Text("Accent color (HEX)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    OutlinedTextField(value = server.backgroundHex, onValueChange = { value -> if (value.matches(Regex("#?[0-9A-Fa-f]{0,6}"))) updateServer(server.copy(backgroundHex = if (value.startsWith("#")) value else "#$value")) }, label = { Text("Server background (HEX)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    OutlinedTextField(value = server.borderHex, onValueChange = { value -> if (value.matches(Regex("#?[0-9A-Fa-f]{0,6}"))) updateServer(server.copy(borderHex = if (value.startsWith("#")) value else "#$value")) }, label = { Text("Server list border (HEX)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        listOf("#246FE5", "#D96A9D", "#219653", "#7B61D1").forEach { hex ->
                                            val swatch = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(DiscordBlue)
                                            Box(Modifier.size(36.dp).clip(CircleShape).background(swatch).border(2.dp, DiscordDivider, CircleShape).clickable { updateServer(server.copy(accentHex = hex)) })
                                        }
                                    }
                                    Text("Preview colors are scoped to this server. Text contrast stays on accessible light/dark text tokens.", color = DiscordMuted, fontSize = 11.sp)
                                }
                                "Roles" -> {
                                    Text("Create custom roles and manage the role list. Permission enforcement is still local-preview only.", color = DiscordMuted, fontSize = 12.sp)
                                    OutlinedTextField(value = customRoleName, onValueChange = { customRoleName = it.take(24) }, label = { Text("New role name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    Button(onClick = { val clean = customRoleName.trim(); if (clean.isNotBlank() && server.customRoles.none { it.equals(clean, true) }) { updateServer(server.copy(customRoles = server.customRoles + clean)); customRoleName = "" } }, modifier = Modifier.fillMaxWidth()) { Text("Create custom role") }
                                    server.customRoles.forEach { role ->
                                        val hoistKey = "role:$role:hoist"
                                        val hiddenKey = "role:$role:hidden"
                                        val mentionKey = "role:$role:mentionable"
                                        Surface(color = DiscordPanel, shape = RoundedCornerShape(12.dp), border = androidx.compose.foundation.BorderStroke(1.dp, DiscordDivider)) {
                                            Column(Modifier.fillMaxWidth().padding(11.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text("🏷️  $role", color = DiscordText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                                    if (role !in listOf("Owner", "Moderator", "Creator", "Member")) TextButton(onClick = { updateServer(server.copy(customRoles = server.customRoles - role, rolePermissions = server.rolePermissions - role, featureSettings = server.featureSettings.filterKeys { !it.startsWith("role:$role:") })) }) { Text("Remove", color = Color(0xFFB42318)) }
                                                }
                                                listOf("Show separately in member list" to hoistKey, "Hide role badge from members" to hiddenKey, "Allow @mention of this role" to mentionKey).forEach { (label, key) ->
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text(label, color = DiscordMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                                        androidx.compose.material3.Switch(checked = server.featureSettings[key] ?: (key == hoistKey), onCheckedChange = { updateServer(server.copy(featureSettings = server.featureSettings + (key to it))) })
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                "Members" -> server.members.forEach { member ->
                                    Row(Modifier.fillMaxWidth().background(DiscordPanel, RoundedCornerShape(10.dp)).clickable { memberRoleMenuFor = member.id }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(member.name, color = DiscordText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                        Text(member.role, color = DiscordBlue, fontSize = 11.sp)
                                    }
                                }
                                "Categories" -> {
                                    OutlinedTextField(value = categoryName, onValueChange = { categoryName = it.take(24) }, label = { Text("New category name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    Button(onClick = { val clean = categoryName.trim().uppercase(); if (clean.isNotBlank() && clean !in server.categories && server.channels.none { it.category.equals(clean, true) }) { updateServer(server.copy(categories = server.categories + clean)); categoryName = "" } }, modifier = Modifier.fillMaxWidth()) { Text("Create category") }
                                    (server.categories + server.channels.map { it.category }).distinct().forEach { category ->
                                        Row(Modifier.fillMaxWidth().background(DiscordPanel, RoundedCornerShape(8.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(category, color = DiscordText, modifier = Modifier.weight(1f))
                                            if (category !in listOf("GENERAL", "CHAT", "COMMUNITY", "SUPPORT", "VOICE", "START HERE", "HANGOUT", "MEDIA", "UPDATES")) TextButton(onClick = { updateServer(server.copy(categories = server.categories - category)) }) { Text("Remove") }
                                        }
                                    }
                                }
                                "Channels" -> {
                                    server.channels.forEach { item ->
                                        Row(
                                            Modifier.fillMaxWidth().background(DiscordPanel, RoundedCornerShape(9.dp))
                                                .combinedClickable(
                                                    onClick = { if (selectedChannelId != item.id) channelHistory.add(selectedChannelId); selectedChannelId = item.id; settingsPage = null },
                                                    onLongClick = { channelActionTarget = item.id }
                                                ).padding(11.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("# ${item.name}", color = DiscordText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                            Text("Hold for channel actions · ${item.kind}", color = DiscordMuted, fontSize = 9.sp)
                                        }
                                    }
                                    Button(onClick = { channelName = ""; channelKind = "TEXT"; channelCategory = server.categories.firstOrNull() ?: "GENERAL"; openFlow("create-channel") }, modifier = Modifier.fillMaxWidth()) { Text("Add channel") }
                                }
                                "Permissions" -> {
                                    Text("Server wide role permissions. Owner and moderator access is separated from creator and member tools.", color = DiscordMuted, fontSize = 12.sp)
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        server.customRoles.forEach { role ->
                                            val selected = permissionRole == role
                                            Surface(color = if (selected) DiscordActive else DiscordPanel, shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) DiscordBlue else DiscordDivider), modifier = Modifier.clickable { permissionRole = role }) {
                                                Text(role, color = if (selected) DiscordBlue else DiscordText, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                                            }
                                        }
                                    }
                                    COMMUNITY_PERMISSIONS.forEach { permission ->
                                        val defaults = defaultCommunityPermissions(permissionRole)
                                        val enabled = permission in (server.rolePermissions[permissionRole] ?: defaults)
                                        Row(Modifier.fillMaxWidth().background(DiscordPanel, RoundedCornerShape(9.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(permission, color = DiscordText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                            androidx.compose.material3.Switch(checked = enabled, onCheckedChange = { checked ->
                                                val next = (server.rolePermissions[permissionRole] ?: defaults).toMutableSet()
                                                if (checked) next.add(permission) else next.remove(permission)
                                                updateServer(server.copy(rolePermissions = server.rolePermissions + (permissionRole to next.toList())))
                                            })
                                        }
                                    }
                                    Text("These settings are currently stored in this device's community preview. Backend enforcement is not connected yet.", color = DiscordMuted, fontSize = 11.sp)
                                }
                                "Channel permissions" -> {
                                    Text("🎛️ Hold any channel to open these controls. Choose a role and tune its access here without changing server-wide permissions.", color = DiscordMuted, fontSize = 11.sp)
                                    val permissionChannel = server.channels.firstOrNull { it.id == permissionChannelId } ?: server.channels.firstOrNull()
                                    if (permissionChannel != null) {
                                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            server.channels.forEach { item ->
                                                val selected = item.id == permissionChannel.id
                                                Surface(
                                                    color = if (selected) DiscordActive else DiscordPanel,
                                                    shape = RoundedCornerShape(16.dp),
                                                    border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) DiscordBlue else DiscordDivider),
                                                    modifier = Modifier.clickable { permissionChannelId = item.id }
                                                ) {
                                                    Text("#${item.name}", color = if (selected) DiscordBlue else DiscordText, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp))
                                                }
                                            }
                                        }
                                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            server.customRoles.forEach { role ->
                                                val selected = permissionRole == role
                                                Surface(color = if (selected) DiscordActive else DiscordPanel, shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) DiscordBlue else DiscordDivider), modifier = Modifier.clickable { permissionRole = role }) {
                                                    Text(role, color = if (selected) DiscordBlue else DiscordText, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                                                }
                                            }
                                        }
                                        val defaults = defaultCommunityPermissions(permissionRole)
                                        val overrideKey = "${permissionChannel.id}:$permissionRole"
                                        val effective = server.rolePermissions[overrideKey] ?: server.rolePermissions[permissionRole] ?: defaults
                                        COMMUNITY_PERMISSIONS.forEach { permission ->
                                            val enabled = permission in effective
                                            Row(Modifier.fillMaxWidth().background(DiscordPanel, RoundedCornerShape(9.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(permission, color = DiscordText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                                androidx.compose.material3.Switch(checked = enabled, onCheckedChange = { checked ->
                                                    val next = effective.toMutableSet()
                                                    if (checked) next.add(permission) else next.remove(permission)
                                                    updateServer(server.copy(rolePermissions = server.rolePermissions + (overrideKey to next.toList())))
                                                })
                                            }
                                        }
                                        TextButton(onClick = { updateServer(server.copy(rolePermissions = server.rolePermissions - "${permissionChannel.id}:$permissionRole")) }, modifier = Modifier.fillMaxWidth()) {
                                            Text("Reset channel overrides", color = DiscordBlue)
                                        }
                                    }
                                    Text("Channel overrides are stored in the local preview. Server side permission checks must be connected before production use.", color = DiscordMuted, fontSize = 11.sp)
                                }
                                "Invites" -> {
                                    Text("Invite code", color = DiscordMuted, fontSize = 11.sp)
                                    Text(server.inviteCode, color = DiscordBlue, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                    Button(onClick = { clipboard.setText(AnnotatedString(server.inviteCode)); scope.launch { snackbar.showSnackbar("Invite code copied.") } }, modifier = Modifier.fillMaxWidth()) { Text("Copy invite") }
                                    Text("Expiry, usage limits and revocation need server-side invite storage.", color = DiscordMuted, fontSize = 11.sp)
                                }
                                "Moderation" -> {
                                    Text("Saved moderation preferences. Server-side enforcement is not connected in this local preview.", color = DiscordMuted, fontSize = 12.sp)
                                    listOf("Auto moderation", "Blocked words filter", "Spam protection", "Member verification", "Link filtering", "New member quarantine", "Report queue", "Slow mode defaults").forEach { item ->
                                        val enabled = server.featureSettings[item] ?: false
                                        Row(Modifier.fillMaxWidth().background(DiscordPanel, RoundedCornerShape(9.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(item, color = DiscordText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                            androidx.compose.material3.Switch(checked = enabled, onCheckedChange = { updateServer(server.copy(featureSettings = server.featureSettings + (item to it))) })
                                        }
                                    }
                                }
                                "Audit log" -> {
                                    Text("Recent local activity", color = DiscordText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    listOf("Server opened", "Channel list viewed", "Local preview settings visited").forEach { Text(it, color = DiscordMuted, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().background(DiscordPanel, RoundedCornerShape(9.dp)).padding(12.dp)) }
                                    Text("A trusted audit log must be written by the backend, not this device.", color = DiscordMuted, fontSize = 11.sp)
                                }
                                "Notifications" -> listOf("All messages", "Mentions only", "Mute server", "Mobile push", "Email updates", "Voice activity", "Thread replies").forEach { item ->
                                    val enabled = server.featureSettings[item] ?: (item == "Mentions only")
                                    Row(Modifier.fillMaxWidth().background(DiscordPanel, RoundedCornerShape(9.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(item, color = DiscordText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                        androidx.compose.material3.Switch(checked = enabled, onCheckedChange = { updateServer(server.copy(featureSettings = server.featureSettings + (item to it))) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (flowPage != null) {
            Surface(Modifier.fillMaxSize(), color = DiscordCanvas) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().background(DiscordHeader).padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { flowPage = null; focusManager.clearFocus(force = true); keyboardController?.hide() }) {
                            Icon(Icons.Outlined.ArrowBack, "Back", tint = DiscordText)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(flowPage!!.replace('-', ' ').replaceFirstChar { it.uppercase() }, color = DiscordText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text(server?.name ?: "Discovery", color = DiscordMuted, fontSize = 11.sp)
                        }
                    }
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (flowPage) {
                            "server-menu" -> {
                                val actions = buildList {
                                    add("Invite people" to "invite")
                                    add("Members and roles" to "members")
                                    if (server != null && CastDooCommunityLogic.canManageServer(server, state.currentUserId)) add("Server settings" to "settings")
                                    add((if (server?.muted == true) "Unmute server" else "Mute server") to "mute")
                                }
                                actions.forEach { (label, action) ->
                                    Surface(Modifier.fillMaxWidth().clickable {
                                        when (action) {
                                            "invite" -> flowPage = "invite"
                                            "members" -> flowPage = "members"
                                            "settings" -> { flowPage = null; settingsBackStack.clear(); settingsPage = "Overview" }
                                            "mute" -> { server?.let { updateServer(it.copy(muted = !it.muted)) }; flowPage = null }
                                        }
                                    }, color = DiscordPanel, shape = RoundedCornerShape(12.dp), border = androidx.compose.foundation.BorderStroke(1.dp, DiscordDivider)) {
                                        Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = .13f)), contentAlignment = Alignment.Center) {
                                                Icon(when (action) { "invite" -> Icons.Outlined.Add; "members" -> Icons.Outlined.Groups; "settings" -> Icons.Outlined.Settings; else -> Icons.Outlined.Notifications }, null, tint = accent, modifier = Modifier.size(19.dp))
                                            }
                                            Text(label, color = DiscordText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                            Icon(Icons.Outlined.ChevronRight, null, tint = DiscordMuted, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                            "server-entry" -> {
                                 Text("Your next community", color = DiscordText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                 Text("Join an invite or create a new server from one place.", color = DiscordMuted, fontSize = 12.sp)
                                 Button(onClick = { openFlow("create-server"); serverName = ""; serverDescription = "" }, modifier = Modifier.fillMaxWidth()) { Text("＋  Create a server") }
                                 TextButton(onClick = { openFlow("join"); inviteText = "" }, modifier = Modifier.fillMaxWidth()) { Text("Join with invite", color = DiscordBlue) }
                             }
                             "create-server" -> {
                                Text("Start a new community", color = DiscordText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                Text("Choose a starter template", color = DiscordMuted, fontSize = 12.sp)
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("Creator community" to ("Creator Hub" to "A home for creators, streams and community events."), "Gaming squad" to ("Gaming Squad" to "Find teammates, share clips and play together."), "Friends hangout" to ("Friends Lounge" to "A private space for your friends and conversations."), "Blank server" to ("" to "" )).forEach { (label, preset) ->
                                        Surface(color = DiscordPanel, shape = RoundedCornerShape(12.dp), border = androidx.compose.foundation.BorderStroke(1.dp, DiscordDivider), modifier = Modifier.fillMaxWidth().clickable { serverName = preset.first; serverDescription = preset.second }) {
                                            Text(label, color = DiscordText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(12.dp))
                                        }
                                    }
                                }
                                OutlinedTextField(value = serverName, onValueChange = { serverName = it.take(32) }, label = { Text("Community name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                OutlinedTextField(value = serverDescription, onValueChange = { serverDescription = it.take(120) }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                                Text("A starter general channel and owner role will be created.", color = DiscordMuted, fontSize = 12.sp)
                                Button(onClick = {
                                    if (serverName.trim().length < 2) {
                                        scope.launch { snackbar.showSnackbar("Enter a community name with at least 2 characters.") }
                                    } else {
                                        scope.launch {
                                            try {
                                                val response = CastDooServerApi.call(context, "create_server", CastDooServerApi.params("name" to serverName.trim().take(80), "description" to serverDescription.trim().take(500), "visibility" to "public", "discoverable" to true))
                                                val remote = response.optJSONObject("server") ?: throw IllegalStateException("Server was created but no server details were returned.")
                                                val cat = response.optJSONObject("category")
                                                val ch = response.optJSONObject("channel")
                                                val ownerId = remote.optString("owner_profile_id")
                                                val channel = CommunityChannel(ch?.optString("id").orEmpty(), ch?.optString("name").orEmpty().ifBlank { "general" }, "TEXT", cat?.optString("name").orEmpty().ifBlank { "TEXT CHANNELS" }, ch?.optString("topic").orEmpty())
                                                val created = CommunityServer(remote.optString("id"), remote.optString("name"), remote.optString("description"), "", listOf(channel), listOf(CommunityMember(ownerId, "You", "Owner", true)), categories = listOf(channel.category))
                                                val next = state.copy(currentUserId = ownerId, servers = state.servers.filterNot { it.id == created.id } + created)
                                                persist(next)
                                                selectedServerId = created.id
                                                selectedChannelId = channel.id
                                                flowPage = null
                                                snackbar.showSnackbar("Community created.")
                                            } catch (e: Exception) {
                                                snackbar.showSnackbar(e.message ?: "Could not create community.")
                                            }
                                        }
                                    }
                                }, modifier = Modifier.fillMaxWidth()) { Text("Create community") }
                            }
                            "join" -> {
                                Text("Join an existing community", color = DiscordText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                OutlinedTextField(value = inviteText, onValueChange = { inviteText = it.take(40) }, label = { Text("Invite code") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                Button(onClick = {
                                    scope.launch {
                                        try {
                                            val response = CastDooServerApi.call(context, "join_invite", CastDooServerApi.params("code" to inviteText.trim().uppercase()))
                                            val serverId = response.optString("server_id")
                                            val detail = CastDooServerApi.call(context, "get_server", CastDooServerApi.params("server_id" to serverId))
                                            val remote = detail.optJSONObject("server") ?: throw IllegalStateException("Joined, but server details could not be loaded.")
                                            val categories = detail.optJSONArray("categories") ?: org.json.JSONArray()
                                            val categoryNames = (0 until categories.length()).mapNotNull { categories.optJSONObject(it)?.optString("name") }
                                            val rows = detail.optJSONArray("channels") ?: org.json.JSONArray()
                                            val channels = (0 until rows.length()).mapNotNull { i -> rows.optJSONObject(i)?.let { row -> CommunityChannel(row.optString("id"), row.optString("name"), "TEXT", categoryNames.firstOrNull().orEmpty().ifBlank { "TEXT CHANNELS" }, row.optString("topic"), row.optInt("slow_mode_seconds")) } }
                                            val currentId = remote.optString("owner_profile_id")
                                            val joinedServer = CommunityServer(remote.optString("id"), remote.optString("name"), remote.optString("description"), inviteText.trim().uppercase(), channels, emptyList(), categories = categoryNames)
                                            persist(state.copy(currentUserId = detail.optString("current_profile_id", state.currentUserId), servers = state.servers.filterNot { it.id == joinedServer.id } + joinedServer.copy(members = listOf(CommunityMember(detail.optString("current_profile_id"), "You", "Member", true)))))
                                            selectedServerId = joinedServer.id
                                            selectedChannelId = channels.firstOrNull()?.id.orEmpty()
                                            flowPage = null
                                            snackbar.showSnackbar("Joined community.")
                                        } catch (e: Exception) { snackbar.showSnackbar(e.message ?: "Could not join community.") }
                                    }
                                }, modifier = Modifier.fillMaxWidth()) { Text("Join community") }
                            }
                            "edit-channel" -> {
                                 val target = server?.channels?.firstOrNull { it.id == permissionChannelId }
                                 Text("Edit channel", color = DiscordText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                 OutlinedTextField(value = channelName, onValueChange = { channelName = it.take(32) }, label = { Text("Channel name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                 OutlinedTextField(value = channelCategory, onValueChange = { channelCategory = it.take(24) }, label = { Text("Category") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                 Text("Channel type", color = DiscordText, fontWeight = FontWeight.SemiBold)
                                 listOf("TEXT", "VOICE", "ANNOUNCEMENT", "FORUM", "STAGE").forEach { kind -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (channelKind == kind) DiscordActive else DiscordPanel).border(1.dp, if (channelKind == kind) DiscordBlue else DiscordDivider, RoundedCornerShape(10.dp)).clickable { channelKind = kind }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Text(kind.lowercase().replaceFirstChar { it.uppercase() }, color = DiscordText, modifier = Modifier.weight(1f)); if (channelKind == kind) Icon(Icons.Outlined.Check, null, tint = DiscordBlue) } }
                                 Button(onClick = { if (target != null && server != null) { val clean = channelName.trim().lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-'); if (clean.isNotBlank() && server.channels.none { it.id != target.id && it.name.equals(clean, true) }) { updateServer(server.copy(channels = server.channels.map { if (it.id == target.id) it.copy(name = clean, category = channelCategory.trim().uppercase(), kind = channelKind) else it }, categories = (server.categories + channelCategory.trim().uppercase()).distinct())); flowPage = null } } }, modifier = Modifier.fillMaxWidth()) { Text("Save channel") }
                             }
                             "create-channel" -> {
                                Text("Create a channel inside this server", color = DiscordMuted, fontSize = 12.sp)
                                OutlinedTextField(value = channelName, onValueChange = { channelName = it.take(32) }, label = { Text("Channel name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                OutlinedTextField(value = channelCategory, onValueChange = { channelCategory = it.take(24) }, label = { Text("Category") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                Text("Category", color = DiscordText, fontWeight = FontWeight.SemiBold)
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { (server?.categories.orEmpty() + listOf("GENERAL", "CHAT", "VOICE", "MEDIA", "UPDATES")).distinct().forEach { category -> FilterChip(selected = channelCategory.equals(category, true), onClick = { channelCategory = category }, label = { Text(category) }) } }
                                Text("Channel type", color = DiscordText, fontWeight = FontWeight.SemiBold)
                                listOf("TEXT", "VOICE", "ANNOUNCEMENT", "FORUM", "STAGE").forEach { kind ->
                                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (channelKind == kind) DiscordActive else DiscordPanel).border(1.dp, if (channelKind == kind) DiscordBlue else DiscordDivider, RoundedCornerShape(10.dp)).clickable { channelKind = kind }.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(kind.lowercase().replaceFirstChar { it.uppercase() }, color = DiscordText, modifier = Modifier.weight(1f))
                                        if (channelKind == kind) Icon(Icons.Outlined.Check, null, tint = DiscordBlue)
                                    }
                                }
                                Button(onClick = {
                                    val current = server
                                    if (current != null) {
                                        val next = CastDooCommunityLogic.createChannel(current, channelName, channelKind, channelCategory)
                                        if (next != current) { updateServer(next); selectedChannelId = next.channels.last().id; flowPage = null }
                                        else scope.launch { snackbar.showSnackbar("Enter a unique channel name.") }
                                    }
                                }, modifier = Modifier.fillMaxWidth()) { Text("Create channel") }
                            }
                            "invite" -> {
                                Text("Share this invite code with people you want to join.", color = DiscordMuted, fontSize = 12.sp)
                                Surface(color = DiscordActive, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(server?.inviteCode.orEmpty(), color = DiscordBlue, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                                        IconButton(onClick = { clipboard.setText(AnnotatedString(server?.inviteCode.orEmpty())); scope.launch { snackbar.showSnackbar("Invite code copied.") } }) { Icon(Icons.Outlined.ContentCopy, "Copy invite", tint = DiscordBlue) }
                                    }
                                }
                                Text("This is a local preview invite. Expiry and usage limits require server-side invite support.", color = DiscordMuted, fontSize = 11.sp)
                            }
                            "members" -> {
                                val currentServer = server
                                if (currentServer != null) {
                                    val memberGroups = listOf(
                                        "HOST" to currentServer.members.filter { it.role == "Owner" },
                                        "ONLINE" to currentServer.members.filter { it.role != "Owner" && it.online },
                                        "OFFLINE" to currentServer.members.filter { it.role != "Owner" && !it.online }
                                    )
                                    memberGroups.forEach { (groupName, groupMembers) ->
                                        if (groupMembers.isNotEmpty()) {
                                            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(groupName, color = if (groupName == "HOST") Color(0xFFB8741A) else DiscordMuted, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                                                Spacer(Modifier.width(7.dp))
                                                Text(groupMembers.size.toString(), color = DiscordMuted, fontSize = 10.sp)
                                            }
                                            groupMembers.forEach { member ->
                                                Row(Modifier.fillMaxWidth().background(DiscordPanel, RoundedCornerShape(12.dp)).clickable { memberRoleMenuFor = member.id }.padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    Box(Modifier.size(40.dp)) {
                                                        Box(Modifier.size(36.dp).align(Alignment.TopStart).clip(RoundedCornerShape(12.dp)).background(roleColor(member.role).copy(alpha = .14f)), contentAlignment = Alignment.Center) { Text(member.name.take(1).uppercase(), color = roleColor(member.role), fontWeight = FontWeight.Bold) }
                                                        Box(Modifier.size(12.dp).align(Alignment.BottomEnd).clip(CircleShape).background(DiscordPanel).padding(2.dp).clip(CircleShape).background(if (member.online) DiscordGreen else DiscordMuted.copy(alpha = .55f)))
                                                    }
                                                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                                        Text(member.name, color = roleColor(member.role), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                                        Text(if (member.online) "Online" else "Offline", color = DiscordMuted, fontSize = 10.sp)
                                                    }
                                                    Text(if (member.role == "Owner") "Host" else member.role, color = roleColor(member.role), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            "search" -> {
                                OutlinedTextField(value = searchText, onValueChange = { searchText = it }, label = { Text("Search messages") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                val results = server?.let { CastDooCommunityLogic.search(it, searchText) }.orEmpty().take(30)
                                if (searchText.isNotBlank() && results.isEmpty()) Text("No matching messages.", color = DiscordMuted, fontSize = 12.sp)
                                results.forEach { (foundChannel, foundMessage) ->
                                    Surface(color = DiscordPanel, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().clickable { selectedChannelId = foundChannel.id; flowPage = null; showPinnedOnly = false; threadRootId = null }) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text("#${foundChannel.name} · ${foundMessage.authorName}", color = DiscordBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            Text(foundMessage.text, color = DiscordText, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                            "edit-message" -> {
                                OutlinedTextField(value = editText, onValueChange = { editText = it.take(4000) }, label = { Text("Message") }, modifier = Modifier.fillMaxWidth(), minLines = 4)
                                Button(onClick = {
                                    val id = editingMessageId
                                    if (id != null && server != null && channel != null) updateServer(CastDooCommunityLogic.editMessage(server, channel.id, id, state.currentUserId, editText))
                                    editingMessageId = null; flowPage = null
                                }, modifier = Modifier.fillMaxWidth()) { Text("Save changes") }
                            }
                        }
                    }
                }
            }
        }

        if (channelActionTarget != null && server != null) {
            val targetChannel = server.channels.firstOrNull { it.id == channelActionTarget }
            if (targetChannel != null) {
                val canManage = CastDooCommunityLogic.canManageChannels(server, state.currentUserId, targetChannel.id)
                ModalBottomSheet(onDismissRequest = { channelActionTarget = null }, containerColor = DiscordPanel) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("#${targetChannel.name}", color = DiscordText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text("${targetChannel.kind} · ${targetChannel.category}", color = DiscordMuted, fontSize = 11.sp)
                        TextButton(onClick = { if (selectedChannelId != targetChannel.id) channelHistory.add(selectedChannelId); selectedChannelId = targetChannel.id; drawerOpen = false; channelActionTarget = null }, modifier = Modifier.fillMaxWidth()) { Text("Open channel") }
                        if (canManage) {
                            TextButton(onClick = { permissionChannelId = targetChannel.id; channelName = targetChannel.name; channelCategory = targetChannel.category; channelKind = targetChannel.kind; channelActionTarget = null; openFlow("edit-channel") }, modifier = Modifier.fillMaxWidth()) { Text("Edit channel") }
                            TextButton(onClick = { permissionChannelId = targetChannel.id; permissionRole = server.members.firstOrNull { it.id == state.currentUserId }?.role ?: "Member"; channelActionTarget = null; settingsBackStack.clear(); settingsPage = "Channel permissions"; drawerOpen = false }, modifier = Modifier.fillMaxWidth()) { Text("Channel permissions") }
                            if (server.channels.size > 1) TextButton(onClick = { permissionChannelId = targetChannel.id; channelActionTarget = null; showDeleteChannelConfirm = true }, modifier = Modifier.fillMaxWidth()) { Text("Delete channel", color = Color(0xFFB42318)) }
                        }
                    }
                }
            }
        }
        if (showDeleteChannelConfirm && server != null && permissionChannelId.isNotBlank()) {
            ModalBottomSheet(onDismissRequest = { showDeleteChannelConfirm = false }, containerColor = DiscordPanel) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Delete this channel?", color = DiscordText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Messages in this local preview channel will also be removed.", color = DiscordMuted, fontSize = 12.sp)
                    Button(onClick = { val updated = server.copy(channels = server.channels.filterNot { it.id == permissionChannelId }); updateServer(updated); if (selectedChannelId == permissionChannelId) selectedChannelId = updated.channels.firstOrNull()?.id.orEmpty(); showDeleteChannelConfirm = false; permissionChannelId = "" }, modifier = Modifier.fillMaxWidth()) { Text("Delete channel") }
                    TextButton(onClick = { showDeleteChannelConfirm = false }, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
                }
            }
        }
        if (showDeleteServerConfirm && server != null) {
            val ownerId = server.members.firstOrNull { it.role == "Owner" }?.id
            if (ownerId == state.currentUserId) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { showDeleteServerConfirm = false },
                    title = { Text("Delete ${server.name}?") },
                    text = { Text("This removes the server from your joined server list on this device. This action cannot be undone here.") },
                    confirmButton = {
                        TextButton(onClick = {
                            val remaining = state.servers.filterNot { it.id == server.id }
                            persist(state.copy(servers = remaining))
                            selectedServerId = remaining.firstOrNull()?.id.orEmpty()
                            selectedChannelId = remaining.firstOrNull()?.channels?.firstOrNull()?.id.orEmpty()
                            settingsPage = null
                            drawerOpen = true
                            showDeleteServerConfirm = false
                        }) { Text("Delete server", color = Color(0xFFB42318)) }
                    },
                    dismissButton = { TextButton(onClick = { showDeleteServerConfirm = false }) { Text("Cancel") }
                    }
                )
            } else {
                showDeleteServerConfirm = false
            }
        }
        if (memberRoleMenuFor.isNotBlank() && server != null) {
            val selectedMember = server.members.firstOrNull { it.id == memberRoleMenuFor }
            if (selectedMember != null) ModalBottomSheet(onDismissRequest = { memberRoleMenuFor = "" }, containerColor = DiscordPanel) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CommunityCreatorAvatar(profileId = selectedMember.id, name = selectedMember.name, modifier = Modifier.size(54.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(selectedMember.name, color = roleColor(selectedMember.role), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text("${if (selectedMember.role == "Owner") "Host" else selectedMember.role} · ${if (selectedMember.online) "Online" else "Offline"}", color = DiscordMuted, fontSize = 12.sp)
                            Text("Server profile", color = DiscordBlue, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (CastDooCommunityLogic.canManageRoles(server, state.currentUserId) && selectedMember.role != "Owner") {
                        Text("Assign role", color = DiscordText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        server.customRoles.filter { it != "Owner" }.forEach { role -> TextButton(onClick = { updateServer(CastDooCommunityLogic.setMemberRole(server, state.currentUserId, selectedMember.id, role)); memberRoleMenuFor = "" }, modifier = Modifier.fillMaxWidth()) { Text(if (selectedMember.role == role) "✓  $role" else role) } }
                    }
                }
            }
        }
        if (selectedCreatorProfileId != null) {
            val profileSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
            ModalBottomSheet(
                onDismissRequest = { selectedCreatorProfileId = null },
                sheetState = profileSheetState,
                containerColor = CastDooPalette.LightSurface
            ) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(.80f)) {
                    CastDooPublicCreatorProfile(
                        profileId = selectedCreatorProfileId.orEmpty(),
                        onBack = { selectedCreatorProfileId = null }
                    )
                }
            }
        }
        if (server != null && channel != null && !drawerOpen && settingsPage == null && flowPage == null) {
            IconButton(
                onClick = { drawerOpen = true },
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 0.dp)
                    .size(width = 20.dp, height = 44.dp)
                    .clip(RoundedCornerShape(topEnd = 9.dp, bottomEnd = 9.dp))
                    .background(DiscordActive.copy(alpha = .48f))
            ) {
                Icon(Icons.Outlined.ChevronRight, "Open channel drawer", tint = DiscordBlue.copy(alpha = .72f), modifier = Modifier.size(15.dp))
            }
        }
        androidx.compose.material3.SnackbarHost(hostState = snackbar, modifier = Modifier.align(Alignment.BottomCenter))
    }


}

private suspend fun resolveCommunityCreatorPublicId(context: android.content.Context, profileId: String, displayName: String): String? {
    val targetId = profileId.trim()
    if (targetId.isBlank()) return null

    // Discovery messages carry the Supabase profiles.id UUID, while the public
    // creator-profile endpoint accepts only the short public_id. Never send a
    // profile UUID to that endpoint or fall back to a name-only match: a sender
    // named "You" (or a duplicate display name) could open somebody else's page.
    val me = CastDooSocialCache.myProfile ?: runCatching {
        castDooLoadSocial(context)
        CastDooSocialCache.myProfile
    }.getOrNull()
    if (me?.id == targetId) {
        return me.publicId.takeIf { it.matches(Regex("^[A-Z0-9]{5,7}$")) }
    }

    val contact = CastDooChatBridge.contacts.firstOrNull { it.id == targetId }
    contact?.publicId?.takeIf { it.matches(Regex("^[A-Z0-9]{5,7}$")) }?.let { return it }

    // Resolve other senders only by their exact internal profile UUID. Display
    // names are not unique and must never be used as an identity fallback.
    val matches = runCatching { castDooSearchCreatorProfiles(context, displayName) }.getOrNull().orEmpty()
    return matches.firstOrNull { it.id == targetId }
        ?.publicId
        ?.takeIf { it.matches(Regex("^[A-Z0-9]{5,7}$")) }
}

@Composable
private fun CommunityCreatorAvatar(profileId: String, name: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var avatarId by remember(profileId, name) { mutableStateOf("photo") }
    var photoUrl by remember(profileId, name) { mutableStateOf<String?>(null) }
    LaunchedEffect(profileId, name) {
        if (profileId.isBlank() && name.isBlank()) return@LaunchedEffect
        val profile = runCatching { castDooLookupCreatorProfile(context, profileId) }.getOrNull()
        if (profile != null) {
            avatarId = profile.optString("avatarId").ifBlank { "photo" }
            photoUrl = profile.optString("photoUrl").takeIf { it.isNotBlank() }
        } else {
            val match = runCatching { castDooSearchCreatorProfiles(context, name) }.getOrNull().orEmpty()
                .firstOrNull { it.id == profileId || it.displayName.equals(name, true) || it.username.equals(name, true) }
            if (match != null) {
                avatarId = match.avatarId
                photoUrl = match.avatarUrl.takeIf { it.isNotBlank() }
            }
        }
    }
    CreatorAvatar(
        avatarId = avatarId,
        photoUrl = photoUrl,
        name = name,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp)
    )
}

@Composable
private fun VoiceDock(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, enabled: Boolean, tint: Color, onClick: () -> Unit) {
    Column(Modifier.clickable(enabled = enabled, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(48.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(if (on) tint.copy(alpha = .16f) else DiscordCanvas).border(1.dp, if (on) tint else DiscordDivider, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = if (enabled) (if (on) tint else DiscordText) else DiscordMuted.copy(alpha = .5f), modifier = Modifier.size(22.dp))
        }
        Text(label, color = DiscordMuted, fontSize = 10.sp)
    }
}

@Composable
private fun VoiceChannelPreview(channel: CommunityChannel, joined: Boolean, onJoin: () -> Unit) {
    var micOff by remember(channel.id) { mutableStateOf(false) }
    var deafened by remember(channel.id) { mutableStateOf(false) }
    var cameraOn by remember(channel.id) { mutableStateOf(false) }
    val people = listOf("You", "Mira", "Aarav")
    Column(Modifier.fillMaxWidth().animateContentSize(tween(180)).shadow(5.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp)).background(DiscordPanel).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(DiscordGreen.copy(alpha = .15f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Videocam, null, tint = DiscordGreen, modifier = Modifier.size(21.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(channel.name, color = DiscordText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(if (joined) "Connected to the preview room" else "${people.size - 1} people here", color = DiscordMuted, fontSize = 11.sp)
            }
            Text(if (joined) "LIVE" else "OPEN", color = if (joined) DiscordGreen else DiscordMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        // Participant tiles, the speaking one gets a ring
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            people.forEachIndexed { index, name ->
                val here = index != 0 || joined
                val speaking = here && index == 1
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (here) DiscordActive else DiscordCanvas)
                        .border(if (speaking) 2.dp else 1.dp, if (speaking) DiscordGreen else DiscordDivider, RoundedCornerShape(16.dp)).padding(vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(15.dp)).background(if (here) DiscordBlue.copy(alpha = .18f) else DiscordPanel), contentAlignment = Alignment.Center) {
                        Text(name.take(1), color = if (here) DiscordBlue else DiscordMuted, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    }
                    Text(name, color = if (here) DiscordText else DiscordMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    if (index == 0 && joined && micOff) Icon(Icons.Outlined.MicOff, null, tint = Color(0xFFD14343), modifier = Modifier.size(13.dp))
                }
            }
        }
        // Control dock
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            VoiceDock(if (micOff) Icons.Outlined.MicOff else Icons.Outlined.Mic, if (micOff) "Unmute" else "Mute", micOff, joined, Color(0xFFD14343)) { micOff = !micOff }
            VoiceDock(if (deafened) Icons.Outlined.HeadsetOff else Icons.Outlined.Headset, if (deafened) "Undeafen" else "Deafen", deafened, joined, Color(0xFFD14343)) { deafened = !deafened }
            VoiceDock(if (cameraOn) Icons.Outlined.Videocam else Icons.Outlined.VideocamOff, "Camera", cameraOn, joined, DiscordBlue) { cameraOn = !cameraOn }
            VoiceDock(if (joined) Icons.Outlined.CallEnd else Icons.Outlined.Add, if (joined) "Leave" else "Join", joined, true, if (joined) Color(0xFFD14343) else DiscordGreen) { onJoin() }
        }
        Text("Audio connects when the server is online. This room is a local preview.", color = DiscordMuted, fontSize = 10.sp)
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun CommunityMessageRow(
    message: CommunityMessage,
    grouped: Boolean,
    accent: Color,
    authorRole: String,
    replyPreview: CommunityMessage?,
    isMine: Boolean,
    isModerator: Boolean,
    onReply: () -> Unit,
    onThread: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onPin: () -> Unit,
    onReport: () -> Unit,
    onOpenCreatorProfile: (String) -> Unit,
    onReact: (String) -> Unit
) {
    val linkContext = LocalContext.current
    var showActions by remember(message.id) { mutableStateOf(false) }
    val nameColor = roleColor(authorRole)
    Column(Modifier.fillMaxWidth().animateContentSize(tween(160)).padding(top = if (grouped) 1.dp else 9.dp, bottom = 2.dp).pointerInput(message.id) {
        detectTapGestures(onLongPress = { showActions = true })
    }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        // The reply quote sits above the message with a small elbow, like Discord's
        if (replyPreview != null && !grouped) Row(Modifier.padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("↳", color = DiscordMuted, fontSize = 12.sp)
            Text(replyPreview.authorName, color = roleColor("Member").copy(alpha = .75f), fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(if (replyPreview.deleted) "Original message was deleted" else replyPreview.text, color = DiscordMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (grouped) {
                Spacer(Modifier.width(40.dp).clickable { onOpenCreatorProfile(message.authorId) })
            } else {
                CommunityCreatorAvatar(
                    profileId = message.authorId,
                    name = message.authorName,
                    modifier = Modifier.size(40.dp).clickable { onOpenCreatorProfile(message.authorId) }
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (!grouped) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        message.authorName,
                        color = nameColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.clickable { onOpenCreatorProfile(message.authorId) }
                    )
                    if (authorRole == "Owner" || authorRole == "Moderator") Text(if (authorRole == "Owner") "Host" else authorRole, color = nameColor, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(nameColor.copy(alpha = .13f)).padding(horizontal = 5.dp, vertical = 1.dp))
                    Text(SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(message.createdAt)), color = DiscordMuted, fontSize = 10.sp)
                    if (message.edited) Text("edited", color = DiscordMuted, fontSize = 10.sp)
                    if (message.pinned) Icon(Icons.Outlined.PushPin, null, tint = accent, modifier = Modifier.size(12.dp))
                }
                if (message.deleted) {
                    Text("This message was deleted", color = DiscordMuted, fontSize = 14.sp, lineHeight = 20.sp)
                } else {
                    val urlMatches = remember(message.id, message.text) { Regex("https?://[^\\s<>]+", RegexOption.IGNORE_CASE).findAll(message.text).toList() }
                    val mentionMatches = remember(message.id, message.text) { Regex("@[A-Za-z0-9_]+").findAll(message.text).toList() }
                    val annotated = remember(message.id, message.text) {
                        buildAnnotatedString {
                            val segments = (urlMatches.map { Triple(it.range.first, it.range.last + 1, "URL") } +
                                mentionMatches.map { Triple(it.range.first, it.range.last + 1, "MENTION") }).sortedBy { it.first }
                            var cursor = 0
                            segments.forEach { (start, end, kind) ->
                                if (start >= cursor) {
                                    append(message.text.substring(cursor, start))
                                    val value = message.text.substring(start, end)
                                    if (kind == "URL") {
                                        val safeUrl = value.trimEnd('.', ',', ')', ']', '!', '?')
                                        pushStringAnnotation(tag = "URL", annotation = safeUrl)
                                        pushStyle(androidx.compose.ui.text.SpanStyle(color = Color(0xFF1769D2), fontWeight = FontWeight.Bold, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline))
                                        append(safeUrl)
                                        pop()
                                        pop()
                                    } else {
                                        pushStyle(androidx.compose.ui.text.SpanStyle(color = DiscordBlue, fontWeight = FontWeight.Bold, background = DiscordActive))
                                        append(value)
                                        pop()
                                    }
                                    cursor = end
                                }
                            }
                            if (cursor < message.text.length) append(message.text.substring(cursor))
                        }
                    }
                    ClickableText(text = annotated, style = MaterialTheme.typography.bodyMedium.copy(color = DiscordText, fontSize = 14.sp, lineHeight = 20.sp), onClick = { offset ->
                        annotated.getStringAnnotations("URL", offset, offset).firstOrNull()?.let { annotation ->
                            runCatching { linkContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(annotation.item))) }
                        }
                    })
                    urlMatches.distinctBy { it.value }.forEach { match ->
                        val url = match.value.trimEnd('.', ',', ')', ']', '!', '?')
                        val host = runCatching { Uri.parse(url).host?.removePrefix("www.") }.getOrNull().orEmpty()
                        val label = when {
                            host.contains("whatsapp.com") || host.contains("wa.me") -> "WhatsApp"
                            host.contains("discord.com") || host.contains("discord.gg") -> "Discord"
                            host.startsWith("docs.") || host.contains("developer.") || host.contains("readthedocs") || host.contains("github.com") -> "Documentation"
                            else -> "Website"
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable { runCatching { linkContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
                            color = Color(0xFFF0F5FF), shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFB8D1F5))
                        ) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                Box(Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFDCEAFF)), contentAlignment = Alignment.Center) {
                                    Text("↗", color = Color(0xFF1769D2), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(label, color = Color(0xFF174B91), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Text(host.ifBlank { url }, color = Color(0xFF1769D2), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("Open link", color = Color(0xFF5B6F8A), fontSize = 10.sp)
                                }
                                Icon(Icons.Outlined.ChevronRight, null, tint = Color(0xFF1769D2))
                            }
                        }
                    }
                }
                if (!message.deleted && message.reactions.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        message.reactions.forEach { (emoji, count) ->
                            Surface(color = accent.copy(alpha = .10f), shape = RoundedCornerShape(12.dp), border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = .35f)), modifier = Modifier.clickable { onReact(emoji) }) {
                                Text("$emoji $count", color = DiscordText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    if (showActions) {
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { showActions = false }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(message.authorName, color = nameColor, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(if (message.deleted) "Deleted message" else message.text, color = DiscordMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    listOf("👍","❤️","😂","🔥","😮").forEach { emoji ->
                        Text(emoji, fontSize = 25.sp, modifier = Modifier.clickable { onReact(emoji); showActions = false }.padding(8.dp))
                    }
                }
                TextButton(onClick = { onReply(); showActions = false }, modifier = Modifier.fillMaxWidth()) { Text("Reply") }
                TextButton(onClick = { onThread(); showActions = false }, modifier = Modifier.fillMaxWidth()) { Text("Open thread") }
                if (isMine && !message.deleted) TextButton(onClick = { onEdit(); showActions = false }, modifier = Modifier.fillMaxWidth()) { Text("Edit message") }
                if ((isMine || isModerator) && !message.deleted) TextButton(onClick = { onDelete(); showActions = false }, modifier = Modifier.fillMaxWidth()) { Text("Delete message", color = Color(0xFFD14343)) }
                if (isModerator && !message.deleted) TextButton(onClick = { onPin(); showActions = false }, modifier = Modifier.fillMaxWidth()) { Text(if (message.pinned) "Unpin message" else "Pin message") }
                if (!isMine) TextButton(onClick = { onReport(); showActions = false }, modifier = Modifier.fillMaxWidth()) { Text("Report message") }
            }
        }
    }
}
