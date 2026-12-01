package app.streamforge.ui

import android.graphics.Bitmap
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Forward
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Reply
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONObject
import android.util.Base64
import okhttp3.WebSocket

private val CHAT_REPLIES = listOf("Haha nice", "Going live in 10, join in?", "Send me the scene when it's ready", "On my way", "Sounds good", "Can you share the stream link?", "Let me check and tell you")
private val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "😮", "😢", "🔥")
private val EMOJIS = listOf(
    "😀", "😁", "😂", "🤣", "😊", "😍", "😘", "😎", "🤔", "😴", "😭", "😡",
    "👍", "👎", "👏", "🙏", "💪", "🔥", "🎉", "❤️", "💙", "💜", "✨", "⭐",
    "🎮", "🎧", "🎤", "📹", "📺", "🚀", "💯", "✅", "❌", "👀", "🙌", "🤝"
)

private fun clock(ms: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

/** Chat tab. Encrypted messages are relayed through CastDoo's Cloudflare chat server. */
@Composable
fun CastDooChatPage(onHome: () -> Unit) {
    val context = LocalContext.current
    val networkAvailable = rememberCastDooInternetAvailable()
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        CastDooChatBridge.chatPageActive = true
        onDispose { CastDooChatBridge.chatPageActive = false }
    }
    var convos by remember { mutableStateOf(CastDooChatStore.load(context)) }
    var openId by remember { mutableStateOf<String?>(null) }
    var socket by remember { mutableStateOf<WebSocket?>(null) }
    var connection by remember { mutableStateOf("Connecting securely…") }
    val typing = remember { mutableStateMapOf<String, Boolean>() }
    var incomingCallId by remember { mutableStateOf("") }
    var incomingCallerId by remember { mutableStateOf("") }
    var incomingCallerName by remember { mutableStateOf("CastDoo User") }
    var activeCallId by remember { mutableStateOf("") }
    var activeCallStatus by remember { mutableStateOf("Calling…") }
    val callVoiceState by PartyVoiceService.state.collectAsState()
    val readAcked = remember { mutableSetOf<String>() }
    // Keep the resolved profile ID in Compose state. The previous immutable snapshot
    // stayed blank after cold-start identity resolution, so the socket effect never retried.
    var profileId by remember { mutableStateOf(CastDooChatBridge.myProfileId) }

    fun update(f: (List<ChatConvo>) -> List<ChatConvo>) {
        convos = f(convos)
        CastDooChatStore.save(context, convos)
        CastDooChatBridge.unread = totalUnread(convos)
    }

    fun updateDurably(f: (List<ChatConvo>) -> List<ChatConvo>) {
        val latest = CastDooChatStore.load(context)
        val next = f(latest)
        if (!CastDooChatStore.saveDurably(context, next)) throw IllegalStateException("The received message could not be saved locally.")
        convos = next
        CastDooChatBridge.unread = totalUnread(next)
    }

    fun acceptIncomingCall() {
        val callId = incomingCallId
        val callerId = incomingCallerId
        val callerName = incomingCallerName
        if (callId.isBlank()) return
        incomingCallId = ""
        scope.launch {
            runCatching {
                val accepted = CastDooChatNetwork.updatePrivateCall(context, callId, "accept")
                if (accepted.optString("status") != "accepted") throw IllegalStateException("This call is no longer available.")
                val token = CastDooChatNetwork.currentAccessToken(context)
                val resolvedProfileId = profileId.ifBlank { CastDooChatNetwork.registerIdentity(context) }
                if (resolvedProfileId.isBlank()) throw IllegalStateException("Your CastDoo profile is still loading. Try answering again.")
                CastDooChatBridge.myProfileId = resolvedProfileId
                val myName = CastDooChatBridge.myDisplayName.ifBlank { "CastDoo User" }
                PartyVoiceService.join(context, CastDooChatNetwork.BASE_URL, callId, resolvedProfileId, token, myName, "Private call · $callerName")
                activeCallId = callId
                activeCallStatus = "Connecting to $callerName…"
                CastDooChatBridge.activePrivateCallId = callId
                CastDooChatBridge.activePrivateCallName = callerName
                CastDooChatBridge.activePrivateCallStatus = activeCallStatus
                val contact = CastDooChatBridge.friends.firstOrNull { it.id == callerId } ?: ChatContact(callerId, callerName)
                update { ensureConvo(it, contact) }
                openId = callerId
            }.onFailure { Toast.makeText(context, it.message ?: "Could not answer the call.", Toast.LENGTH_LONG).show() }
        }
    }

    val incomingCallMicPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) acceptIncomingCall()
        else Toast.makeText(context, "Microphone permission is required to answer calls.", Toast.LENGTH_LONG).show()
    }

    LaunchedEffect(profileId, networkAvailable) {
        if (!networkAvailable) {
            connection = "No internet access"
            return@LaunchedEffect
        }
        if (connection == "No internet access") connection = "Reconnecting securely…"
        if (profileId.isBlank()) {
            connection = "Resolving your CastDoo profile…"
            try {
                val resolved = CastDooChatNetwork.registerIdentity(context)
                if (resolved.isNotBlank()) {
                    CastDooChatBridge.myProfileId = resolved
                    profileId = resolved
                    connection = "Starting secure chat…"
                }
            } catch (error: Exception) {
                connection = error.message ?: "Sign in to use chat"
            }
            return@LaunchedEffect
        }
        if (CastDooChatBridge.friends.isEmpty()) {
            runCatching { loadCastDooChatContacts(context) }
                .onSuccess { CastDooChatBridge.friends = it }
        }
        while (isActive) {
            val disconnected = CompletableDeferred<Unit>()
            try {
                val resolvedProfileId = CastDooChatNetwork.registerIdentity(context)
                if (resolvedProfileId.isNotBlank() && resolvedProfileId != profileId) {
                    profileId = resolvedProfileId
                    CastDooChatBridge.myProfileId = resolvedProfileId
                    return@LaunchedEffect
                }
                CastDooChatNetwork.warmChat(context)
                socket?.close(1000, "Reconnecting")
                socket = CastDooChatNetwork.connect(context, onPacket = { packet ->
                    scope.launch {
                        val type = packet.optString("type")
                        if (type == "envelope") {
                            val kind = packet.optString("kind")
                            val roomId = packet.optString("roomId").ifBlank { packet.optString("room_id") }
                            val senderId = packet.optString("senderId").ifBlank { packet.optString("sender_id") }
                            val messageId = packet.optString("messageId").ifBlank { packet.optString("message_id") }
                            val createdAt = packet.optLong("createdAt", packet.optLong("created_at", System.currentTimeMillis()))
                            android.util.Log.i("CastDooChatTiming", "incoming kind=$kind queueAgeMs=${(System.currentTimeMillis() - createdAt).coerceAtLeast(0)}")
                            val envelope = packet.optJSONObject("envelope") ?: JSONObject()
                            try {
                                when (kind) {
                                    "group_key" -> {
                                        val rawKey = CastDooChatCrypto.decryptFor(context, profileId, envelope)
                                        val groupKey = Base64.decode(rawKey, Base64.NO_WRAP)
                                        if (!CastDooChatCrypto.saveGroupKeyDurably(context, roomId, groupKey)) throw IllegalStateException("Group encryption key could not be saved.")
                                        val meta = CastDooChatNetwork.request(context, "/v1/groups/" + roomId)
                                        val memberArray = meta.optJSONArray("members") ?: org.json.JSONArray()
                                        val members = (0 until memberArray.length()).map { memberArray.optString(it) }
                                        updateDurably { ensureGroupConvo(it, roomId, meta.optString("name").ifBlank { "Group" }, members) }
                                    }
                                    "direct_message" -> {
                                        val plain = CastDooChatCrypto.decryptFor(context, profileId, envelope)
                                        val contact = CastDooChatBridge.friends.firstOrNull { it.id == senderId }
                                            ?: ChatContact(senderId, "CastDoo User")
                                        updateDurably {
                                            receiveMessage(ensureConvo(it, contact), senderId, plain, createdAt, openId == senderId, messageId)
                                        }
                                    }
                                    "group_message" -> {
                                        val key = CastDooChatCrypto.groupKey(context, roomId) ?: return@launch
                                        val plain = CastDooChatCrypto.decryptGroup(roomId, key, envelope)
                                        val current = convos.firstOrNull { it.id == roomId }
                                        val group = current ?: runCatching {
                                            val meta = CastDooChatNetwork.request(context, "/v1/groups/" + roomId)
                                            val memberArray = meta.optJSONArray("members") ?: org.json.JSONArray()
                                            val members = (0 until memberArray.length()).map { memberArray.optString(it) }
                                            ChatConvo(roomId, meta.optString("name").ifBlank { "Group" }, isGroup = true, members = members)
                                        }.getOrElse { ChatConvo(roomId, "Group", isGroup = true) }
                                        updateDurably {
                                            receiveMessage(
                                                if (it.any { convo -> convo.id == roomId }) it else it + group,
                                                roomId, plain, createdAt, openId == roomId, messageId
                                            )
                                        }
                                    }
                                }
                                if (messageId.isNotBlank()) {
                                    val readNow = openId == if (kind == "direct_message") senderId else roomId
                                    val ackBody = JSONObject().put("messageId", messageId).put("read", readNow)
                                    val socketAckQueued = socket?.send(JSONObject(ackBody.toString()).put("type", "ack").toString()) == true
                                    // Use HTTP only when the WebSocket cannot queue the ACK. Sending both
                                    // on every message caused duplicate Durable Object work and races.
                                    if (!socketAckQueued) scope.launch {
                                        runCatching { CastDooChatNetwork.request(context, "/v1/messages/ack", "POST", ackBody) }
                                            .onFailure { android.util.Log.w("CastDooChat", "HTTP delivery/read ACK will retry on reconnect", it) }
                                    }
                                }
                            } catch (error: Exception) {
                                android.util.Log.w("CastDooChat", "Could not decrypt incoming message", error)
                            }
                        } else if (type == "delivered" || type == "read") {
                            val roomId = packet.optString("roomId").ifBlank { packet.optString("room_id") }
                            val messageId = packet.optString("messageId").ifBlank { packet.optString("message_id") }
                            if (roomId.isNotBlank()) update {
                                if (messageId.isNotBlank()) markMessageStatus(it, roomId, messageId, if (type == "read") 2 else 1)
                                else if (type == "read") markMineRead(it, roomId) else markMineDelivered(it, roomId)
                            }
                        } else if (type == "incoming_call") {
                            CastDooChatBridge.pendingCallId = packet.optString("callId")
                            CastDooChatBridge.pendingCallFromId = packet.optString("callerId").ifBlank { packet.optString("senderId") }
                            CastDooChatBridge.pendingCallFromName = packet.optString("callerName").ifBlank { packet.optString("senderName", "CastDoo User") }
                        } else if (type == "call_accepted") {
                            if (packet.optString("callId") == activeCallId) {
                                activeCallStatus = "Call accepted · connecting…"
                                CastDooChatBridge.activePrivateCallStatus = activeCallStatus
                            }
                        } else if (type == "call_declined" || type == "call_missed" || type == "call_ended") {
                            val endedId = packet.optString("callId")
                            if (endedId == activeCallId) {
                                PartyVoiceService.leave(context)
                                activeCallId = ""
                                activeCallStatus = if (type == "call_declined") "Call declined" else if (type == "call_missed") "No answer" else "Call ended"
                                CastDooChatBridge.activePrivateCallId = ""
                                CastDooChatBridge.activePrivateCallName = ""
                                CastDooChatBridge.activePrivateCallStatus = ""
                                Toast.makeText(context, activeCallStatus, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }, onFailure = { message ->
                    scope.launch { connection = message }
                    disconnected.complete(Unit)
                }, onConnected = {
                    scope.launch {
                        connection = "Encrypted chat ready"
                        runCatching {
                            val receiptData = CastDooChatNetwork.request(context, "/v1/messages/receipts")
                            val items = receiptData.optJSONArray("items") ?: org.json.JSONArray()
                            if (items.length() > 0) {
                                update { current ->
                                    (0 until items.length()).fold(current) { acc, index ->
                                        val item = items.optJSONObject(index) ?: return@fold acc
                                        val status = item.optInt("status", 0)
                                        if (status > 0) markMessageStatus(acc, item.optString("room_id"), item.optString("message_id"), status)
                                        else acc
                                    }
                                }
                            }
                        }.onFailure { android.util.Log.w("CastDooChat", "Receipt recovery will retry on next connection", it) }
                    }
                }, onClosed = {
                    disconnected.complete(Unit)
                })
                disconnected.await()
            } catch (error: Exception) {
                connection = error.message ?: "Chat server unavailable"
            } finally {
                socket?.close(1000, "Reconnecting")
                socket = null
            }
            if (isActive) delay(2000)
        }
    }

    DisposableEffect(socket) {
        onDispose { socket?.close(1000, "Chat screen closed") }
    }

    LaunchedEffect(profileId) {
        if (profileId.isBlank()) return@LaunchedEffect
        while (isActive) {
            delay(45_000)
            runCatching { CastDooChatNetwork.warmChat(context) }
        }
    }

    val pendingCall = CastDooChatBridge.pendingCallId
    val pendingCallAction = CastDooChatBridge.pendingCallAction
    LaunchedEffect(pendingCall, pendingCallAction) {
        if (pendingCall.isNotBlank()) {
            incomingCallId = pendingCall
            incomingCallerId = CastDooChatBridge.pendingCallFromId
            incomingCallerName = CastDooChatBridge.pendingCallFromName.ifBlank { "CastDoo User" }
            CastDooChatBridge.pendingCallId = ""
            CastDooChatBridge.pendingCallFromId = ""
            CastDooChatBridge.pendingCallFromName = ""
            CastDooChatBridge.pendingCallAction = ""
            when (pendingCallAction) {
                "decline" -> {
                    incomingCallId = ""
                    scope.launch { runCatching { CastDooChatNetwork.updatePrivateCall(context, pendingCall, "decline") } }
                }
                "accept" -> {
                    if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        acceptIncomingCall()
                    } else {
                        incomingCallMicPermission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            }
        }
    }

    LaunchedEffect(openId, convos, socket) {
        val currentRoom = openId ?: return@LaunchedEffect
        val activeSocket = socket ?: return@LaunchedEffect
        val incomingMessages = convos.firstOrNull { it.id == currentRoom }?.messages.orEmpty()
            .filter { !it.mine && it.remoteId.isNotBlank() }
        incomingMessages.forEach { message ->
            if (readAcked.add(message.remoteId)) {
                val ackBody = JSONObject().put("messageId", message.remoteId).put("read", true)
                val socketAckQueued = activeSocket.send(JSONObject(ackBody.toString()).put("type", "ack").toString())
                if (!socketAckQueued) scope.launch {
                    runCatching { CastDooChatNetwork.request(context, "/v1/messages/ack", "POST", ackBody) }
                        .onFailure { android.util.Log.w("CastDooChat", "Read receipt HTTP retry needed", it) }
                }
            }
        }
    }
    LaunchedEffect(socket) { readAcked.clear() }

    LaunchedEffect(CastDooChatBridge.refreshChats) {
        val refreshed = CastDooChatStore.load(context)
        convos = refreshed
        CastDooChatBridge.unread = totalUnread(refreshed)
    }

    val pending = CastDooChatBridge.openWith
    LaunchedEffect(pending) {
        if (pending != null) {
            update { markOpened(ensureConvo(it, pending), pending.id) }
            openId = pending.id
            CastDooChatBridge.openWith = null
        }
    }

    val pendingRoom = CastDooChatBridge.pendingRoomId
    LaunchedEffect(pendingRoom) {
        if (pendingRoom.isNotBlank()) {
            val kind = CastDooChatBridge.pendingRoomKind
            if (kind == "incoming_call") {
                incomingCallId = pendingRoom
                incomingCallerId = CastDooChatBridge.pendingCallFromId
                incomingCallerName = CastDooChatBridge.pendingCallFromName.ifBlank { "CastDoo User" }
            } else if (kind.startsWith("group")) {
                runCatching {
                    val meta = CastDooChatNetwork.request(context, "/v1/groups/" + pendingRoom)
                    val array = meta.optJSONArray("members") ?: org.json.JSONArray()
                    val members = (0 until array.length()).map { array.optString(it) }
                    update { ensureGroupConvo(it, pendingRoom, meta.optString("name").ifBlank { "Group" }, members) }
                }
            } else if (kind != "incoming_call") {
                val contact = CastDooChatBridge.friends.firstOrNull { it.id == pendingRoom }
                    ?: ChatContact(pendingRoom, "CastDoo User")
                update { ensureConvo(it, contact) }
                openId = pendingRoom
            }
            CastDooChatBridge.pendingRoomId = ""
            CastDooChatBridge.pendingRoomKind = ""
        }
    }

    BackHandler { if (openId != null) openId = null else onHome() }
    val open = openId?.let { id -> convos.firstOrNull { it.id == id } }
    if (open == null) {
        ChatList(
            convos = convos, typing = typing, connection = connection, onHome = onHome,
            onOpen = { id -> update { markOpened(it, id) }; openId = id },
            onStart = { contact -> update { markOpened(ensureConvo(it, contact), contact.id) }; openId = contact.id },
            onCreateGroup = { name, contacts ->
                scope.launch {
                    try {
                        val members = contacts.map { it.id }.distinct()
                        CastDooChatNetwork.verifyGroupMembers(context, members)
                        val groupId = CastDooChatNetwork.createGroup(context, name, members)
                        val key = CastDooChatCrypto.newGroupKey()
                        CastDooChatCrypto.saveGroupKey(context, groupId, key)
                        CastDooChatNetwork.distributeGroupKey(context, groupId, members, key)
                        update { ensureGroupConvo(it, groupId, name, (members + profileId).distinct()) }
                        openId = groupId
                    } catch (error: Exception) {
                        Toast.makeText(context, error.message ?: "Could not create group.", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onChange = { f -> update(f) }
        )
    } else {
        ChatRoom(
            convo = open, all = convos, isTyping = typing[open.id] == true, chatReady = connection == "Encrypted chat ready", connection = connection, onHome = onHome,
            onBack = { openId = null },
            onChange = { f -> update(f) },
            onPrivateCall = {
                scope.launch {
                    try {
                        val callerName = CastDooChatBridge.myDisplayName.ifBlank { "CastDoo User" }
                        val callId = CastDooChatNetwork.startPrivateCall(context, open.id, callerName)
                        val token = CastDooChatNetwork.currentAccessToken(context)
                        PartyVoiceService.join(context, CastDooChatNetwork.BASE_URL, callId, profileId, token, callerName, "Private call · ${open.name}")
                        activeCallId = callId
                        activeCallStatus = "Calling ${open.name}…"
                        CastDooChatBridge.activePrivateCallId = callId
                        CastDooChatBridge.activePrivateCallName = open.name
                        CastDooChatBridge.activePrivateCallStatus = activeCallStatus
                    } catch (error: Exception) {
                        Toast.makeText(context, error.message ?: "Could not start the private call.", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onSent = { text, messageId ->
                if (text.isNotBlank()) scope.launch {
                    try {
                        if (open.isGroup) {
                            val key = CastDooChatCrypto.groupKey(context, open.id)
                                ?: throw IllegalStateException("This group’s encryption key is missing.")
                            CastDooChatNetwork.sendGroup(context, open.id, open.members.filter { it != profileId }, key, messageId.toString(), text, CastDooChatBridge.myDisplayName.ifBlank { "CastDoo User" })
                        } else {
                            CastDooChatNetwork.sendDirect(context, open.id, messageId.toString(), text, CastDooChatBridge.myDisplayName.ifBlank { "CastDoo User" })
                        }
                    } catch (error: Exception) {
                        Toast.makeText(context, error.message ?: "Message could not be sent.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
    }

    if (incomingCallId.isNotBlank()) {
        AlertDialog(
            onDismissRequest = {
                val callId = incomingCallId
                incomingCallId = ""
                scope.launch { runCatching { CastDooChatNetwork.updatePrivateCall(context, callId, "decline") } }
            },
            title = { Text("Incoming private call") },
            text = { Text("${incomingCallerName.ifBlank { "CastDoo User" }} is calling you on CastDoo.") },
            confirmButton = {
                TextButton(onClick = {
                    if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) acceptIncomingCall()
                    else incomingCallMicPermission.launch(Manifest.permission.RECORD_AUDIO)
                }) { Text("Accept") }
            },
            dismissButton = {
                TextButton(onClick = {
                    val callId = incomingCallId
                    incomingCallId = ""
                    scope.launch { runCatching { CastDooChatNetwork.updatePrivateCall(context, callId, "decline") } }
                }) { Text("Decline") }
            }
        )
    }

    if (activeCallId.isNotBlank()) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Private voice call") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(activeCallStatus, color = CastDooPalette.Text, fontSize = 14.sp)
                    Text(callVoiceState.status, color = CastDooPalette.Muted, fontSize = 12.sp)
                    Text(if (callVoiceState.mediaConnected) "Audio connected" else "Waiting for audio connection…", color = CastDooPalette.Muted, fontSize = 12.sp)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { PartyVoiceService.setMicEnabled(context, !callVoiceState.micEnabled) }) { Text(if (callVoiceState.micEnabled) "Mute" else "Unmute") }
                    TextButton(onClick = { PartyVoiceService.setSpeakerEnabled(context, !callVoiceState.speakerEnabled) }) { Text(if (callVoiceState.speakerEnabled) "Speaker off" else "Speaker on") }
                    TextButton(onClick = {
                        val callId = activeCallId
                        scope.launch { runCatching { CastDooChatNetwork.updatePrivateCall(context, callId, "end") } }
                        PartyVoiceService.leave(context)
                        activeCallId = ""
                        CastDooChatBridge.activePrivateCallId = ""
                        CastDooChatBridge.activePrivateCallName = ""
                        CastDooChatBridge.activePrivateCallStatus = ""
                    }) { Text("End call", color = CastDooPalette.Danger) }
                }
            }
        )
    }
}

@Composable
private fun Avatar(name: String, size: Int) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(Brush.linearGradient(listOf(CastDooPalette.BlueTint, CastDooPalette.PinkTint))), contentAlignment = Alignment.Center) {
        Text(name.firstOrNull()?.uppercase() ?: "C", color = CastDooPalette.Accent, fontSize = (size * 0.4f).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SearchField(value: String, hint: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(50), border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Search, contentDescription = null, tint = CastDooPalette.Muted, modifier = Modifier.size(18.dp))
            BasicTextField(value, { onChange(it.take(40)) }, singleLine = true, modifier = Modifier.weight(1f),
                textStyle = TextStyle(color = CastDooPalette.Text, fontSize = 14.sp),
                decorationBox = { inner -> Box { if (value.isEmpty()) Text(hint, color = CastDooPalette.Muted, fontSize = 14.sp); inner() } })
            if (value.isNotEmpty()) Icon(Icons.Outlined.Close, contentDescription = "Clear search", tint = CastDooPalette.Muted, modifier = Modifier.size(18.dp).castDooPress(cue = CastDooCue.Tap) { onChange("") })
        }
    }
}

// ------------------------------------------------------------------------------------------
// Chat list
// ------------------------------------------------------------------------------------------

@Composable
private fun ChatList(
    convos: List<ChatConvo>, typing: Map<String, Boolean>, connection: String, onHome: () -> Unit,
    onOpen: (String) -> Unit, onStart: (ChatContact) -> Unit,
    onCreateGroup: (String, List<ChatContact>) -> Unit,
    onChange: ((List<ChatConvo>) -> List<ChatConvo>) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("all") }
    var picker by remember { mutableStateOf(false) }
    var groupPicker by remember { mutableStateOf(false) }
    var groupName by remember { mutableStateOf("") }
    val selectedGroupMembers = remember { mutableStateListOf<String>() }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<ChatConvo?>(null) }
    val unread = totalUnread(convos)
    val shown = visibleChats(convos, query, archived = filter == "archived", unreadOnly = filter == "unread")

    deleteTarget?.let { t ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete chat with ${t.name}?") },
            text = { Text("All messages in this chat will be removed from this phone.") },
            confirmButton = { TextButton(onClick = { onChange { deleteChat(it, t.id) }; deleteTarget = null }) { Text("Delete", color = CastDooPalette.Danger) } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Keep") } }
        )
    }
    if (picker) {
        val contacts = CastDooChatBridge.friends
        AlertDialog(
            onDismissRequest = { picker = false },
            title = { Text("New chat") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (contacts.isEmpty()) Text("Add friends first to start a private chat.", color = CastDooPalette.Muted, fontSize = 13.sp)
                    contacts.forEach { c ->
                        Row(Modifier.fillMaxWidth().castDooPress(cue = CastDooCue.Select) { picker = false; onStart(c) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Avatar(c.name, 40)
                            Text(c.name, color = CastDooPalette.Text, fontSize = 15.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picker = false }) { Text("Cancel") } }
        )
    }
    if (groupPicker) {
        val contacts = CastDooChatBridge.friends
        AlertDialog(
            onDismissRequest = { groupPicker = false },
            title = { Text("Create group") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = groupName, onValueChange = { groupName = it.take(60) }, singleLine = true, label = { Text("Group name") })
                    Text("Choose at least 2 friends", color = CastDooPalette.Muted, fontSize = 12.sp)
                    contacts.forEach { person ->
                        Row(Modifier.fillMaxWidth().castDooPress(cue = CastDooCue.Select) {
                            if (person.id in selectedGroupMembers) selectedGroupMembers.remove(person.id) else selectedGroupMembers.add(person.id)
                        }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = person.id in selectedGroupMembers, onCheckedChange = { checked ->
                                if (checked) { if (person.id !in selectedGroupMembers) selectedGroupMembers.add(person.id) }
                                else selectedGroupMembers.remove(person.id)
                            })
                            Avatar(person.name, 34)
                            Text(person.name, Modifier.padding(start = 10.dp), color = CastDooPalette.Text, fontSize = 14.sp)
                        }
                    }
                    if (contacts.isEmpty()) Text("Add friends before creating a group.", color = CastDooPalette.Muted, fontSize = 13.sp)
                }
            },
            confirmButton = {
                TextButton(enabled = groupName.isNotBlank() && selectedGroupMembers.size >= 1, onClick = {
                    val selected = contacts.filter { it.id in selectedGroupMembers }
                    onCreateGroup(groupName.trim(), selected)
                    groupPicker = false
                    groupName = ""
                    selectedGroupMembers.clear()
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { groupPicker = false }) { Text("Cancel") } }
        )
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onHome) { Icon(Icons.Default.ArrowBack, contentDescription = "Back to home", tint = CastDooPalette.Text) }
                Column(Modifier.weight(1f)) {
                    Text("Chats", color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(if (unread > 0) "$unread unread · $connection" else connection, color = CastDooPalette.Muted, fontSize = 12.sp)
                }
                IconButton(onClick = onHome) { Icon(Icons.Outlined.Home, contentDescription = "Go to home", tint = CastDooPalette.Accent) }
            }
            if (connection == "No internet access") CastDooOfflineBanner("Chat unavailable", "Reconnect to the internet to send and receive encrypted messages. Saved conversations remain available.")
            SearchField(query, "Search chats and messages", { query = it })
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("all" to "All", "unread" to "Unread", "archived" to "Archived").forEach { (key, label) ->
                    FilterChip(selected = filter == key, onClick = { filter = key }, label = { Text(label) })
                }
            }
            if (shown.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (convos.isEmpty()) "No chats yet" else "Nothing here", color = CastDooPalette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (convos.isEmpty()) "Start a private chat or create a group." else "Try another filter or search.", color = CastDooPalette.Muted, fontSize = 13.sp)
                }
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
                items(shown, key = { it.id }) { c ->
                    Box {
                        Row(
                            Modifier.fillMaxWidth().pointerInput(c.id) { detectTapGestures(onTap = { onOpen(c.id) }, onLongPress = { menuFor = c.id }) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Avatar(c.name, 50)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(c.name + if (c.isGroup) " · " + c.members.size + " members" else "", color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                val t = typing[c.id] == true
                                Text(
                                    if (t) "typing…" else if (c.draft.isNotBlank()) "Draft: ${c.draft}" else previewOf(c),
                                    color = if (t) CastDooPalette.Accent else if (c.unread > 0) CastDooPalette.Text else CastDooPalette.Muted,
                                    fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (c.unread > 0) FontWeight.Medium else FontWeight.Normal
                                )
                            }
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(c.messages.lastOrNull()?.let { clock(it.at) } ?: "", color = CastDooPalette.Muted, fontSize = 11.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (c.muted) Text("Muted", color = CastDooPalette.Muted, fontSize = 10.sp)
                                    if (c.pinned) Text("Pinned", color = CastDooPalette.Accent, fontSize = 10.sp)
                                    if (c.unread > 0) Surface(color = CastDooPalette.AccentPink, shape = CircleShape) {
                                        Text("${c.unread}", Modifier.padding(horizontal = 7.dp, vertical = 2.dp), color = CastDooPalette.Ink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                        DropdownMenu(expanded = menuFor == c.id, onDismissRequest = { menuFor = null }) {
                            DropdownMenuItem(text = { Text(if (c.pinned) "Unpin" else "Pin to top") }, onClick = { onChange { setPinned(it, c.id, !c.pinned) }; menuFor = null })
                            DropdownMenuItem(text = { Text(if (c.muted) "Unmute" else "Mute") }, onClick = { onChange { setMuted(it, c.id, !c.muted) }; menuFor = null })
                            DropdownMenuItem(text = { Text(if (c.archived) "Unarchive" else "Archive") }, onClick = { onChange { setArchived(it, c.id, !c.archived) }; menuFor = null })
                            DropdownMenuItem(text = { Text("Delete chat", color = CastDooPalette.Danger) }, onClick = { deleteTarget = c; menuFor = null })
                        }
                    }
                    HorizontalDivider(Modifier.padding(start = 62.dp), color = CastDooPalette.Rule)
                }
            }
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.End) {
            ExtendedFloatingActionButton(
                onClick = { groupPicker = true }, containerColor = CastDooPalette.Surface, contentColor = CastDooPalette.Accent
            ) { Text("New group", fontWeight = FontWeight.SemiBold) }
            ExtendedFloatingActionButton(
                onClick = { picker = true }, containerColor = CastDooPalette.Accent, contentColor = CastDooPalette.LightSurface
            ) { Text("New chat", fontWeight = FontWeight.SemiBold) }
        }
    }
}

// ------------------------------------------------------------------------------------------
// One conversation
// ------------------------------------------------------------------------------------------

private fun startChatGroupVoice(context: android.content.Context, scope: kotlinx.coroutines.CoroutineScope, convo: ChatConvo, onStarted: () -> Unit) {
    scope.launch {
        try {
            val profileId = CastDooChatBridge.myProfileId
            if (profileId.isBlank()) throw IllegalStateException("Your CastDoo profile is still loading.")
            val token = CastDooChatNetwork.currentAccessToken(context)
            PartyVoiceService.join(context, CastDooChatNetwork.BASE_URL, convo.id, profileId, token,
                CastDooChatBridge.myDisplayName.ifBlank { "CastDoo User" }, convo.name)
            onStarted()
        } catch (error: Exception) {
            Toast.makeText(context, error.message ?: "Could not start the group call.", Toast.LENGTH_LONG).show()
        }
    }
}
@Composable
private fun ChatRoom(
    convo: ChatConvo, all: List<ChatConvo>, isTyping: Boolean, chatReady: Boolean, connection: String, onHome: () -> Unit, onBack: () -> Unit,
    onChange: ((List<ChatConvo>) -> List<ChatConvo>) -> Unit, onPrivateCall: () -> Unit, onSent: (String, String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var callDialog by remember(convo.id) { mutableStateOf(false) }
    val voiceState by PartyVoiceService.state.collectAsState()
    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            if (convo.isGroup) startChatGroupVoice(context, scope, convo) { callDialog = true }
            else onPrivateCall()
        } else Toast.makeText(context, "Microphone permission is required for calls.", Toast.LENGTH_LONG).show()
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    var text by remember(convo.id) { mutableStateOf(convo.draft) }
    var selected by remember { mutableStateOf<Long?>(null) }
    var replyTo by remember { mutableStateOf(0L) }
    var editing by remember { mutableStateOf(0L) }
    var emojiOpen by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var matchIndex by remember { mutableStateOf(0) }
    var starredOnly by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var forwardId by remember { mutableStateOf(0L) }
    var deleteId by remember { mutableStateOf(0L) }
    var clearAsk by remember { mutableStateOf(false) }

    fun leave() { onChange { setDraft(it, convo.id, text) }; onBack() }
    BackHandler {
        when {
            callDialog -> callDialog = false
            selected != null -> selected = null
            emojiOpen -> emojiOpen = false
            searching -> { searching = false; query = "" }
            else -> leave()
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val path = withContext(Dispatchers.IO) { runCatching { savePickedImage(context, uri) }.getOrNull() }
            if (path == null) Toast.makeText(context, "Could not attach this image", Toast.LENGTH_SHORT).show()
            else {
                val now = System.currentTimeMillis()
                val remoteId = java.util.UUID.randomUUID().toString()
                onChange { sendMessage(it, convo.id, text, now, replyTo, image = path, remoteId = remoteId) }
                text = ""; replyTo = 0L
                onSent("", remoteId)
            }
        }
    }

    val matches = remember(convo.messages, query) { searchInChat(convo, query) }
    val visible = remember(convo.messages, starredOnly) { if (starredOnly) convo.messages.filter { it.starred } else convo.messages }
    val rows: List<Any> = remember(visible) {
        val now = System.currentTimeMillis()
        buildList { var last = ""; visible.forEach { m -> val d = dayLabel(m.at, now); if (d != last) { add(d); last = d }; add(m) } }
    }
    LaunchedEffect(visible.size, isTyping) { if (rows.isNotEmpty() && !searching) listState.animateScrollToItem(rows.lastIndex) }
    LaunchedEffect(matchIndex, matches) {
        val id = matches.getOrNull(matchIndex) ?: return@LaunchedEffect
        val at = rows.indexOfFirst { it is ChatEntry && it.id == id }
        if (at >= 0) listState.animateScrollToItem(at)
    }

    val sel = convo.messages.firstOrNull { it.id == selected }
    val replyMsg = convo.messages.firstOrNull { it.id == replyTo }

    forwardId.takeIf { it != 0L }?.let { mid ->
        AlertDialog(
            onDismissRequest = { forwardId = 0L }, title = { Text("Forward to") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    all.filter { it.id != convo.id }.ifEmpty { emptyList() }.forEach { c ->
                        Row(Modifier.fillMaxWidth().castDooPress(cue = CastDooCue.Select) {
                            onChange { forwardMessage(it, convo.id, mid, c.id, System.currentTimeMillis()) }
                            forwardId = 0L; selected = null
                            Toast.makeText(context, "Forwarded to ${c.name}", Toast.LENGTH_SHORT).show()
                        }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Avatar(c.name, 36); Text(c.name, color = CastDooPalette.Text, fontSize = 15.sp)
                        }
                    }
                    if (all.size < 2) Text("Start another chat first, then forward to it.", color = CastDooPalette.Muted, fontSize = 13.sp)
                }
            },
            confirmButton = { TextButton(onClick = { forwardId = 0L }) { Text("Cancel") } }
        )
    }
    deleteId.takeIf { it != 0L }?.let { mid ->
        val mine = convo.messages.firstOrNull { it.id == mid }?.mine == true
        AlertDialog(
            onDismissRequest = { deleteId = 0L }, title = { Text("Delete message?") },
            text = { Text(if (mine) "You can remove it for yourself or for everyone in this chat." else "This removes it from your phone only.") },
            confirmButton = {
                Column {
                    if (mine) TextButton(onClick = { onChange { deleteForEveryone(it, convo.id, mid) }; deleteId = 0L; selected = null }) { Text("Delete for everyone", color = CastDooPalette.Danger) }
                    TextButton(onClick = { onChange { deleteForMe(it, convo.id, mid) }; deleteId = 0L; selected = null }) { Text("Delete for me", color = CastDooPalette.Danger) }
                }
            },
            dismissButton = { TextButton(onClick = { deleteId = 0L }) { Text("Cancel") } }
        )
    }
    if (clearAsk) AlertDialog(
        onDismissRequest = { clearAsk = false }, title = { Text("Clear this chat?") }, text = { Text("All messages with ${convo.name} are removed from this phone.") },
        confirmButton = { TextButton(onClick = { onChange { clearChat(it, convo.id) }; clearAsk = false }) { Text("Clear", color = CastDooPalette.Danger) } },
        dismissButton = { TextButton(onClick = { clearAsk = false }) { Text("Keep") } }
    )

    Column(Modifier.fillMaxSize()) {
        if (connection == "No internet access") CastDooOfflineBanner("Chat unavailable", "Reconnect to the internet to send and receive encrypted messages. Saved messages are still on this device.")
        // Top bar: normal, or actions for the selected message.
        Surface(color = CastDooPalette.Surface, shadowElevation = 1.dp) {
            if (sel != null) {
                Column {
                    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selected = null }) { Icon(Icons.Outlined.Close, contentDescription = "Cancel selection", tint = CastDooPalette.Text) }
                        Spacer(Modifier.weight(1f))
                        if (!sel.deleted) {
                            IconButton(onClick = { replyTo = sel.id; editing = 0L; selected = null }) { Icon(Icons.Outlined.Reply, contentDescription = "Reply", tint = CastDooPalette.Text) }
                            if (sel.text.isNotEmpty()) IconButton(onClick = { clipboard.setText(AnnotatedString(sel.text)); selected = null; Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show() }) { Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy", tint = CastDooPalette.Text) }
                            IconButton(onClick = { onChange { toggleStar(it, convo.id, sel.id) }; selected = null }) {
                                Icon(if (sel.starred) Icons.Filled.Star else Icons.Outlined.StarBorder, contentDescription = if (sel.starred) "Remove star" else "Star", tint = if (sel.starred) CastDooPalette.Warning else CastDooPalette.Text)
                            }
                            IconButton(onClick = { forwardId = sel.id }) { Icon(Icons.Outlined.Forward, contentDescription = "Forward", tint = CastDooPalette.Text) }
                            if (sel.mine && sel.image.isEmpty()) IconButton(onClick = { editing = sel.id; replyTo = 0L; text = sel.text; selected = null }) { Icon(Icons.Outlined.Edit, contentDescription = "Edit", tint = CastDooPalette.Text) }
                        }
                        IconButton(onClick = { deleteId = sel.id }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete", tint = CastDooPalette.Danger) }
                    }
                    if (!sel.deleted) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        QUICK_REACTIONS.forEach { e ->
                            Text(e, fontSize = 24.sp, modifier = Modifier.castDooPress(cue = CastDooCue.Select) { onChange { toggleReaction(it, convo.id, sel.id, e) }; selected = null }.padding(6.dp))
                        }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { leave() }) { Icon(Icons.Default.ArrowBack, contentDescription = "Back to chats", tint = CastDooPalette.Text) }
                    Avatar(convo.name, 38)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(convo.name, color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(if (isTyping) "typing…" else if (starredOnly) "Starred messages" else "Online", color = if (isTyping) CastDooPalette.Accent else CastDooPalette.Success, fontSize = 12.sp)
                    }
                    if (!convo.isGroup) IconButton(enabled = chatReady, onClick = {
                        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) onPrivateCall()
                        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }) { Icon(Icons.Outlined.Call, contentDescription = "Start private voice call", tint = if (chatReady) CastDooPalette.Accent else CastDooPalette.Muted) }
                    IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { Icon(Icons.Outlined.Search, contentDescription = "Search in chat", tint = CastDooPalette.Text) }
                    IconButton(onClick = onHome) { Icon(Icons.Outlined.Home, contentDescription = "Go to home", tint = CastDooPalette.Accent) }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "More options", tint = CastDooPalette.Text) }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text(if (starredOnly) "Show all messages" else "Starred messages") }, onClick = { starredOnly = !starredOnly; menuOpen = false })
                            DropdownMenuItem(text = { Text(if (convo.muted) "Unmute" else "Mute") }, onClick = { onChange { setMuted(it, convo.id, !convo.muted) }; menuOpen = false })
                            DropdownMenuItem(text = { Text(if (convo.archived) "Unarchive" else "Archive") }, onClick = { onChange { setArchived(it, convo.id, !convo.archived) }; menuOpen = false })
                            DropdownMenuItem(text = { Text("Clear chat", color = CastDooPalette.Danger) }, onClick = { clearAsk = true; menuOpen = false })
                        }
                    }
                }
            }
        }
        if (callDialog) AlertDialog(
            onDismissRequest = { callDialog = false },
            title = { Text("Group voice · " + convo.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(voiceState.status, color = CastDooPalette.Text, fontSize = 14.sp)
                    Text(if (voiceState.connected) "Signaling connected" else "Connecting securely…", color = CastDooPalette.Muted, fontSize = 12.sp)
                    Text("Voice only · up to 8 participants", color = CastDooPalette.Muted, fontSize = 12.sp)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { PartyVoiceService.setMicEnabled(context, !voiceState.micEnabled) }) { Text(if (voiceState.micEnabled) "Mute" else "Unmute") }
                    TextButton(onClick = { PartyVoiceService.setSpeakerEnabled(context, !voiceState.speakerEnabled) }) { Text(if (voiceState.speakerEnabled) "Speaker off" else "Speaker on") }
                    TextButton(onClick = { PartyVoiceService.leave(context); callDialog = false }) { Text("Leave", color = CastDooPalette.Danger) }
                }
            }
        )
        if (searching && sel == null) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchField(query, "Search in this chat", { query = it; matchIndex = 0 }, Modifier.weight(1f))
            Text(if (query.isBlank()) "" else if (matches.isEmpty()) "0" else "${matchIndex + 1}/${matches.size}", color = CastDooPalette.Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp))
            IconButton(onClick = { if (matches.isNotEmpty()) matchIndex = (matchIndex - 1 + matches.size) % matches.size }, enabled = matches.size > 1) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous match") }
            IconButton(onClick = { if (matches.isNotEmpty()) matchIndex = (matchIndex + 1) % matches.size }, enabled = matches.size > 1) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next match") }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (rows.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Avatar(convo.name, 64)
                    Spacer(Modifier.height(10.dp))
                    Text(if (starredOnly) "No starred messages" else "Say hi to ${convo.name}", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (starredOnly) "Long-press a message and tap the star." else "End-to-end encrypted conversation.", color = CastDooPalette.Muted, fontSize = 13.sp)
                }
            }
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(rows, key = { if (it is ChatEntry) "m${it.id}" else "d$it" }) { row ->
                    if (row is String) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                            Surface(color = CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(50)) { Text(row, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), color = CastDooPalette.Muted, fontSize = 11.sp) }
                        }
                    } else if (row is ChatEntry) {
                        Bubble(
                            m = row, replied = convo.messages.firstOrNull { it.id == row.replyTo },
                            highlighted = row.id == selected || (query.isNotBlank() && row.id == matches.getOrNull(matchIndex)),
                            matched = query.isNotBlank() && row.id in matches,
                            onTap = { if (selected != null) selected = if (selected == row.id) null else row.id },
                            onLong = { selected = row.id; keyboard?.hide() }
                        )
                    }
                }
                if (isTyping) item {
                    Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, CastDooPalette.Rule)) {
                        Text("typing…", Modifier.padding(horizontal = 14.dp, vertical = 8.dp), color = CastDooPalette.Muted, fontSize = 13.sp)
                    }
                }
            }
        }

        // Composer sits at the bottom and rides above the keyboard.
        Column(Modifier.fillMaxWidth().background(CastDooPalette.LightBackground).padding(horizontal = 10.dp).padding(top = 4.dp, bottom = 8.dp)) {
            if (replyMsg != null || editing != 0L) {
                Surface(color = CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                    Row(Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(3.dp).height(30.dp).background(CastDooPalette.Accent))
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            Text(if (editing != 0L) "Editing message" else if (replyMsg?.mine == true) "Replying to yourself" else "Replying to ${convo.name}", color = CastDooPalette.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(if (editing != 0L) "Change the text and tap send" else (replyMsg?.text?.ifEmpty { "Photo" } ?: ""), color = CastDooPalette.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { replyTo = 0L; if (editing != 0L) { editing = 0L; text = "" } }) { Icon(Icons.Outlined.Close, contentDescription = "Cancel", tint = CastDooPalette.Muted, modifier = Modifier.size(18.dp)) }
                    }
                }
            }
            Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(26.dp), border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.defaultMinSize(minHeight = 50.dp).padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { emojiOpen = !emojiOpen; if (emojiOpen) keyboard?.hide() }) { Icon(Icons.Outlined.EmojiEmotions, contentDescription = "Emoji", tint = if (emojiOpen) CastDooPalette.Accent else CastDooPalette.Muted) }
                    BasicTextField(
                        value = text, onValueChange = { text = it.take(CHAT_MAX_LENGTH) }, maxLines = 5,
                        modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                        textStyle = TextStyle(color = CastDooPalette.Text, fontSize = 15.sp, lineHeight = 20.sp),
                        cursorBrush = Brush.verticalGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink)),
                        decorationBox = { inner -> Box { if (text.isEmpty()) Text("Message ${convo.name}", color = CastDooPalette.Muted, fontSize = 15.sp); inner() } }
                    )
                    if (text.isBlank() && editing == 0L) IconButton(onClick = { imagePicker.launch("image/*") }) { Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = "Send a photo", tint = CastDooPalette.Muted) }
                    val ready = text.isNotBlank() && chatReady
                    Surface(
                        onClick = {
                            val now = System.currentTimeMillis()
                            if (editing != 0L) { onChange { editMessage(it, convo.id, editing, text) }; editing = 0L }
                            else {
                                val remoteId = java.util.UUID.randomUUID().toString()
                                onChange { sendMessage(it, convo.id, text, now, replyTo, remoteId = remoteId) }
                                onSent(text, remoteId)
                            }
                            text = ""; replyTo = 0L
                            CastDooFeedback.perform(context, CastDooCue.Tap)
                        },
                        enabled = ready, color = Color.Transparent, shape = CircleShape
                    ) {
                        Box(
                            Modifier.size(40.dp).background(if (ready) Brush.linearGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentAlt)) else Brush.linearGradient(listOf(CastDooPalette.SurfaceRaised, CastDooPalette.SurfaceRaised)), CircleShape),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Default.Send, contentDescription = "Send message", tint = if (ready) CastDooPalette.LightSurface else CastDooPalette.Muted, modifier = Modifier.size(18.dp)) }
                    }
                }
            }
            if (emojiOpen) Column(Modifier.fillMaxWidth().height(170.dp).verticalScroll(rememberScrollState()).padding(top = 6.dp)) {
                EMOJIS.chunked(8).forEach { line ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        line.forEach { e -> Text(e, fontSize = 26.sp, modifier = Modifier.castDooPress(cue = CastDooCue.Tap) { text += e }.padding(6.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Bubble(m: ChatEntry, replied: ChatEntry?, highlighted: Boolean, matched: Boolean, onTap: () -> Unit, onLong: () -> Unit) {
    val shape = if (m.mine) RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp) else RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)
    val ink = if (m.mine) CastDooPalette.LightSurface else CastDooPalette.Text
    val soft = if (m.mine) CastDooPalette.LightSurface.copy(alpha = .82f) else CastDooPalette.Muted
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
        Box(
            Modifier.widthIn(max = 300.dp).clip(shape)
                .then(if (m.mine) Modifier.background(Brush.linearGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentAlt))) else Modifier.background(if (matched) CastDooPalette.PeachTint else CastDooPalette.Surface))
                .then(if (highlighted) Modifier.border(2.dp, CastDooPalette.AccentPink, shape) else if (!m.mine) Modifier.border(1.dp, CastDooPalette.Rule, shape) else Modifier)
                .pointerInput(m.id) { detectTapGestures(onTap = { onTap() }, onLongPress = { onLong() }) }
        ) {
            Column(Modifier.padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 5.dp)) {
                if (m.forwarded) Text("Forwarded", color = soft, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                if (replied != null && !m.deleted) Row(Modifier.padding(bottom = 4.dp).clip(RoundedCornerShape(8.dp)).background(if (m.mine) Color(0x33FFFFFF) else CastDooPalette.SurfaceRaised)) {
                    Box(Modifier.width(3.dp).height(32.dp).background(if (m.mine) CastDooPalette.LightSurface else CastDooPalette.Accent))
                    Text(if (replied.deleted) "Message deleted" else replied.text.ifEmpty { "Photo" }, Modifier.padding(horizontal = 8.dp, vertical = 6.dp), color = soft, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (m.deleted) Text("This message was deleted", color = soft, fontSize = 14.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
                else {
                    if (m.image.isNotEmpty()) ChatImage(m.image)
                    if (m.text.isNotEmpty()) Text(m.text, color = ink, fontSize = 15.sp, lineHeight = 21.sp)
                }
                Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (m.starred) Icon(Icons.Filled.Star, contentDescription = "Starred", tint = if (m.mine) CastDooPalette.LightSurface else CastDooPalette.Warning, modifier = Modifier.size(11.dp))
                    if (m.edited && !m.deleted) Text("edited", color = soft, fontSize = 10.sp)
                    Text(clock(m.at), color = soft, fontSize = 10.sp)
                    if (m.mine && !m.deleted) {
                        Text(when (m.status) { 0 -> "Sent"; 1 -> "Delivered"; else -> "Read" }, color = soft, fontSize = 9.sp)
                        Text(if (m.status == 0) "✓" else "✓✓", color = if (m.status == 2) CastDooPalette.PinkTint else soft, fontSize = 11.sp, fontWeight = if (m.status == 2) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
        if (m.reaction.isNotEmpty()) Surface(color = CastDooPalette.Surface, shape = CircleShape, border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.offset(y = (-6).dp).padding(horizontal = 8.dp)) {
            Text(m.reaction, Modifier.padding(horizontal = 6.dp, vertical = 1.dp), fontSize = 13.sp)
        }
    }
}

@Composable
private fun ChatImage(path: String) {
    val bitmap by produceState<Bitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 2 }) }.getOrNull() }
    }
    Box(Modifier.padding(bottom = 4.dp).size(width = 220.dp, height = 160.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x22000000)), contentAlignment = Alignment.Center) {
        val b = bitmap
        if (b != null) Image(b.asImageBitmap(), contentDescription = "Photo in chat", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** Copies a picked image into app storage, scaled down so chats stay small. */
private fun savePickedImage(context: android.content.Context, uri: Uri): String? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
    val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
    val dir = File(context.filesDir, "chat_media").apply { mkdirs() }
    val file = File(dir, "img_${System.currentTimeMillis()}.jpg")
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    return file.absolutePath
}
