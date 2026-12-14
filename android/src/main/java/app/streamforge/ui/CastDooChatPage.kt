package app.streamforge.ui

import android.graphics.Bitmap
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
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
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONObject
import android.util.Base64
import android.widget.Toast
import okhttp3.WebSocket
import coil.compose.AsyncImage
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val CHAT_REPLIES = listOf("Haha nice", "Going live in 10, join in?", "Send me the scene when it's ready", "On my way", "Sounds good", "Can you share the stream link?", "Let me check and tell you")
private val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "😮", "😢", "🔥")
private val EMOJIS = listOf(
    "😀", "😁", "😂", "🤣", "😊", "😍", "😘", "😎", "🤔", "😴", "😭", "😡",
    "👍", "👎", "👏", "🙏", "💪", "🔥", "🎉", "❤️", "💙", "💜", "✨", "⭐",
    "🎮", "🎧", "🎤", "📹", "📺", "🚀", "💯", "✅", "❌", "👀", "🙌", "🤝"
)

private fun clock(ms: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

private suspend fun savePickedChatImage(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalStateException("Could not read this image.")
    var sample = 1
    while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: throw IllegalStateException("Could not open this image.")
    val scale = minOf(1f, 1600f / maxOf(bitmap.width, bitmap.height))
    val resized = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true) else bitmap
    val output = java.io.ByteArrayOutputStream()
    var quality = 90
    resized.compress(Bitmap.CompressFormat.JPEG, quality, output)
    while (output.size() > 2_800_000 && quality > 70) {
        output.reset()
        quality -= 5
        resized.compress(Bitmap.CompressFormat.JPEG, quality, output)
    }
    require(output.size() <= 3_000_000) { "Image must be 3 MB or smaller." }
    if (resized !== bitmap) resized.recycle()
    bitmap.recycle()
    val folder = File(context.cacheDir, "castdoo_chat_images").apply { mkdirs() }
    val target = File(folder, "chat_" + java.util.UUID.randomUUID().toString() + ".jpg")
    target.writeBytes(output.toByteArray())
    target.absolutePath
}

private suspend fun saveIncomingChatImage(context: Context, encoded: String): String = withContext(Dispatchers.IO) {
    val bytes = Base64.decode(encoded, Base64.NO_WRAP)
    require(bytes.size <= 3_000_000) { "Image exceeds the 3 MB chat limit." }
    val folder = File(context.cacheDir, "castdoo_chat_images").apply { mkdirs() }
    val target = File(folder, "received_" + java.util.UUID.randomUUID().toString() + ".jpg")
    target.writeBytes(bytes)
    target.absolutePath
}


/** Chat tab. Encrypted messages are relayed through CastDoo's Cloudflare chat server. */
@Composable
fun CastDooChatPage(onHome: () -> Unit, onConversationOpenChange: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val networkAvailable = rememberCastDooInternetAvailable()
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        CastDooChatBridge.chatPageActive = true
        onDispose { CastDooChatBridge.chatPageActive = false }
    }
    var convos by remember { mutableStateOf(CastDooChatStore.load(context)) }
    var openId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(openId) { onConversationOpenChange(openId != null) }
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
    var inviteCallOpen by remember { mutableStateOf(false) }
    var inviteCallBusy by remember { mutableStateOf(false) }
    val selectedCallInvitees = remember { mutableStateListOf<String>() }
    LaunchedEffect(CastDooChatBridge.activePrivateCallId, CastDooChatBridge.activeVoiceCallMinimized) {
        if (CastDooChatBridge.activePrivateCallId.isNotBlank() && !CastDooChatBridge.activeVoiceCallMinimized) {
            activeCallId = CastDooChatBridge.activePrivateCallId
            activeCallStatus = CastDooChatBridge.activePrivateCallStatus.ifBlank { "Connecting…" }
        }
    }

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

    suspend fun processSupabaseChatMessage(item: JSONObject) {
        val kind = item.optString("kind")
        val roomId = item.optString("conversation_id")
        val senderId = item.optString("sender_profile_id")
        val messageId = item.optString("message_id")
        val senderName = item.optString("sender_name").ifBlank { "CastDoo User" }
        val createdAt = runCatching { java.time.Instant.parse(item.optString("created_at")).toEpochMilli() }.getOrDefault(System.currentTimeMillis())
        val envelope = item.optJSONObject("envelope") ?: JSONObject()
        when (kind) {
            "group_key" -> {
                val rawKey = CastDooChatCrypto.decryptFor(context, profileId, envelope)
                val groupKey = Base64.decode(rawKey, Base64.NO_WRAP)
                if (!CastDooChatCrypto.saveGroupKeyDurably(context, roomId, groupKey)) throw IllegalStateException("Group key could not be saved.")
                val meta = CastDooChatNetwork.groupInfo(context, roomId)
                val membersArray = meta.optJSONArray("members") ?: org.json.JSONArray()
                val members = (0 until membersArray.length()).map { membersArray.optString(it) }
                updateDurably { ensureGroupConvo(it, roomId, meta.optString("name").ifBlank { "Group" }, members, meta.optString("owner_id")) }
            }
            "direct_message" -> {
                val plain = CastDooChatCrypto.decryptFor(context, profileId, envelope)
                val payload = runCatching { JSONObject(plain) }.getOrNull()
                val image = if (payload?.optString("type") == "image") saveIncomingChatImage(context, payload.optString("data")) else ""
                val messageText = if (image.isNotBlank()) payload?.optString("caption").orEmpty() else plain
                val contact = CastDooChatBridge.contacts.firstOrNull { it.id == senderId } ?: ChatContact(senderId, senderName)
                updateDurably { receiveMessage(ensureConvo(it, contact), senderId, messageText, createdAt, openId == senderId, messageId, senderId, senderName, image) }
            }
            "group_message" -> {
                val key = CastDooChatCrypto.groupKey(context, roomId) ?: throw IllegalStateException("Group encryption key is missing.")
                val plain = CastDooChatCrypto.decryptGroup(roomId, key, envelope)
                val payload = runCatching { JSONObject(plain) }.getOrNull()
                val image = if (payload?.optString("type") == "image") saveIncomingChatImage(context, payload.optString("data")) else ""
                val messageText = if (image.isNotBlank()) "" else plain
                val meta = CastDooChatNetwork.groupInfo(context, roomId)
                val membersArray = meta.optJSONArray("members") ?: org.json.JSONArray()
                val members = (0 until membersArray.length()).map { membersArray.optString(it) }
                val group = ChatConvo(roomId, meta.optString("name").ifBlank { "Group" }, isGroup = true, members = members, ownerId = meta.optString("owner_id"))
                updateDurably { receiveMessage(if (it.any { convo -> convo.id == roomId }) it else it + group, roomId, messageText, createdAt, openId == roomId, messageId, senderId, senderName, image) }
            }
        }
        if (messageId.isNotBlank()) CastDooChatNetwork.acknowledgeMessage(context, messageId)
    }

    suspend fun processSupabaseChatAction(item: JSONObject) {
        val roomId = item.optString("conversation_id")
        val messageId = item.optString("message_id")
        if (roomId.isBlank() || messageId.isBlank()) return
        updateDurably { applyRemoteMessageAction(it, roomId, messageId, item.optString("action"), item.optString("value")) }
        CastDooChatNetwork.acknowledgeAction(context, item.optString("id"))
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
                CastDooChatBridge.activePrivateCallPeerId = callerId
                CastDooChatBridge.activePrivateCallStatus = activeCallStatus
                CastDooChatBridge.activeVoiceCallMinimized = false
                val contact = CastDooChatBridge.contacts.firstOrNull { it.id == callerId } ?: ChatContact(callerId, callerName)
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
        try {
            val resolved = CastDooChatNetwork.registerIdentity(context)
            if (resolved.isBlank()) throw IllegalStateException("CastDoo profile is not ready.")
            if (resolved != profileId) {
                CastDooChatBridge.myProfileId = resolved
                profileId = resolved
                connection = "Starting secure chat…"
                return@LaunchedEffect
            }
            CastDooChatBridge.myProfileId = resolved
            connection = "Encrypted chat ready"
        } catch (error: Exception) {
            connection = error.message ?: "Sign in to use chat"
            return@LaunchedEffect
        }
        val pollingJob = launch {
            while (isActive) {
                runCatching { CastDooChatNetwork.pendingMessages(context) }
                    .onSuccess { pending ->
                        val messages = pending.optJSONArray("messages") ?: org.json.JSONArray()
                        for (index in 0 until messages.length()) {
                            val item = messages.optJSONObject(index) ?: continue
                            runCatching { processSupabaseChatMessage(item) }
                                .onFailure { android.util.Log.w("CastDooChat", "Supabase message processing failed", it) }
                        }
                        val actions = pending.optJSONArray("actions") ?: org.json.JSONArray()
                        for (index in 0 until actions.length()) {
                            val item = actions.optJSONObject(index) ?: continue
                            runCatching { processSupabaseChatAction(item) }
                                .onFailure { android.util.Log.w("CastDooChat", "Supabase action processing failed", it) }
                        }
                    }
                    .onFailure { android.util.Log.w("CastDooChat", "Supabase pending sync failed", it) }
                delay(3500)
            }
        }
        while (isActive) {
            val disconnected = CompletableDeferred<Unit>()
            val callbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            try {
                // This socket remains only for call signalling; message delivery is polled from Supabase.
                socket?.close(1000, "Reconnecting")
                socket = CastDooChatNetwork.connect(context, onPacket = { packet ->
                    callbackScope.launch {
                        val type = packet.optString("type")
                        if (type == "legacy_envelope_ignored") {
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
                                        val meta = CastDooChatNetwork.groupInfo(context, roomId)
                                        val memberArray = meta.optJSONArray("members") ?: org.json.JSONArray()
                                        val members = (0 until memberArray.length()).map { memberArray.optString(it) }
                                        updateDurably { ensureGroupConvo(it, roomId, meta.optString("name").ifBlank { "Group" }, members, meta.optString("owner_id")) }
                                    }
                                    "direct_message" -> {
                                        val plain = CastDooChatCrypto.decryptFor(context, profileId, envelope)
                                        val contact = CastDooChatBridge.contacts.firstOrNull { it.id == senderId }
                                            ?: ChatContact(senderId, "CastDoo User")
                                        updateDurably {
                                            receiveMessage(ensureConvo(it, contact), senderId, plain, createdAt, openId == senderId, messageId,
                                                senderId, packet.optString("senderName").ifBlank { contact.name })
                                        }
                                    }
                                    "group_message" -> {
                                        val key = CastDooChatCrypto.groupKey(context, roomId) ?: return@launch
                                        val plain = CastDooChatCrypto.decryptGroup(roomId, key, envelope)
                                        val current = convos.firstOrNull { it.id == roomId }
                                        val group = current ?: runCatching {
                                            val meta = CastDooChatNetwork.groupInfo(context, roomId)
                                            val memberArray = meta.optJSONArray("members") ?: org.json.JSONArray()
                                            val members = (0 until memberArray.length()).map { memberArray.optString(it) }
                                            ChatConvo(roomId, meta.optString("name").ifBlank { "Group" }, isGroup = true, members = members, ownerId = meta.optString("owner_id"))
                                        }.getOrElse { ChatConvo(roomId, "Group", isGroup = true) }
                                        updateDurably {
                                            receiveMessage(
                                                if (it.any { convo -> convo.id == roomId }) it else it + group,
                                                roomId, plain, createdAt, openId == roomId, messageId, senderId,
                                                packet.optString("senderName").ifBlank { CastDooChatBridge.contacts.firstOrNull { it.id == senderId }?.name ?: "CastDoo User" }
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
                                    if (!socketAckQueued) callbackScope.launch {
                                        runCatching { CastDooChatNetwork.acknowledgeMessage(context, messageId) }
                                            .onFailure { android.util.Log.w("CastDooChat", "HTTP delivery/read ACK will retry on reconnect", it) }
                                    }
                                }
                            } catch (error: Exception) {
                                android.util.Log.w("CastDooChat", "Could not decrypt incoming message", error)
                            }
                        } else if (type == "legacy_message_action_ignored") {
                            val roomId = packet.optString("roomId").ifBlank { packet.optString("room_id") }
                            val messageId = packet.optString("messageId").ifBlank { packet.optString("message_id") }
                            val action = packet.optString("action")
                            val value = packet.optString("value")
                            if (roomId.isNotBlank() && messageId.isNotBlank()) {
                                var applied = false
                                for (attempt in 0 until 6) {
                                    val latest = CastDooChatStore.load(context)
                                    val messageExists = latest.any { convo -> convo.id == roomId && convo.messages.any { it.remoteId == messageId } }
                                    if (messageExists) {
                                        val result = runCatching {
                                            updateDurably { current ->
                                                current.map { convo ->
                                                    if (convo.id != roomId) convo else convo.copy(messages = convo.messages.map { message ->
                                                        if (message.remoteId != messageId) message else when (action) {
                                                            "delete_for_everyone" -> message.copy(text = "", image = "", reaction = "", deleted = true)
                                                            "reaction" -> message.copy(reaction = value)
                                                            else -> message
                                                        }
                                                    })
                                                }
                                            }
                                        }
                                        if (result.isSuccess) { applied = true; break }
                                        result.exceptionOrNull()?.let { android.util.Log.w("CastDooChat", "Could not persist message action", it) }
                                    }
                                    delay(150)
                                }
                                if (!applied) android.util.Log.w("CastDooChat", "Message action arrived before its message or could not be saved: $messageId")
                            }
                        } else if (type == "legacy_receipt_ignored") {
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
                                CastDooChatBridge.activePrivateCallPeerId = ""
                                CastDooChatBridge.activePrivateCallStatus = ""
                                CastDooChatBridge.activeVoiceCallMinimized = false
                                Toast.makeText(context, activeCallStatus, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }, onFailure = { message ->
                    callbackScope.launch { if (connection != "Encrypted chat ready") connection = message }
                    disconnected.complete(Unit)
                }, onConnected = {
                    callbackScope.launch { connection = "Encrypted chat ready" }
                }, onClosed = {
                    disconnected.complete(Unit)
                })
                disconnected.await()
            } catch (error: Exception) {
                if (connection != "Encrypted chat ready") connection = error.message ?: "Call signalling unavailable"
            } finally {
                callbackScope.cancel()
                socket?.close(1000, "Reconnecting")
                socket = null
            }
            if (isActive) delay(2000)
        }
        pollingJob.cancel()
    }

    DisposableEffect(socket) {
        onDispose { socket?.close(1000, "Chat screen closed") }
    }

    LaunchedEffect(profileId) {
        if (profileId.isBlank() || CastDooChatBridge.messageContactsLoaded) return@LaunchedEffect
        runCatching { loadCastDooChatContacts(context) }
            .onSuccess { CastDooChatBridge.contacts = it }
            .onFailure { android.util.Log.w("CastDooChat", "Contacts will load after reconnect", it) }
    }

    val pendingCall = CastDooChatBridge.pendingCallId
    val pendingCallAction = CastDooChatBridge.pendingCallAction
    LaunchedEffect(pendingCall, pendingCallAction) {
        if (pendingCall.isNotBlank()) {
            incomingCallId = pendingCall
            incomingCallerId = CastDooChatBridge.pendingCallFromId
            incomingCallerName = CastDooChatBridge.pendingCallFromName.takeUnless { it.isBlank() || it == "CastDoo User" }
                ?: CastDooChatBridge.contacts.firstOrNull { it.id == CastDooChatBridge.pendingCallFromId }?.name
                ?: "CastDoo User"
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
                    update { ensureGroupConvo(it, pendingRoom, meta.optString("name").ifBlank { "Group" }, members, meta.optString("owner_id")) }
                }
            } else if (kind != "incoming_call") {
                val contact = CastDooChatBridge.contacts.firstOrNull { it.id == pendingRoom }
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
                        update { ensureGroupConvo(it, groupId, name, (members + profileId).distinct(), profileId) }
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
            convo = open, all = convos, profileId = profileId, isTyping = typing[open.id] == true, chatReady = connection == "Encrypted chat ready", connection = connection, onHome = onHome,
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
                        CastDooChatBridge.activePrivateCallPeerId = open.id
                        CastDooChatBridge.activePrivateCallStatus = activeCallStatus
                        CastDooChatBridge.activeVoiceCallMinimized = false
                    } catch (error: Exception) {
                        Toast.makeText(context, error.message ?: "Could not start the private call.", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onSent = { text, messageId ->
                if (text.isNotBlank()) {
                    CastDooChatNetwork.sendMessageInBackground(
                        context, open.id, open.isGroup, open.members, profileId, messageId.toString(), text,
                        CastDooChatBridge.myDisplayName.ifBlank { "CastDoo User" },
                        onSuccess = { CastDooTestingAnalytics.track(context, "chat_message") },
                        onFailure = { error -> Toast.makeText(context.applicationContext, error, Toast.LENGTH_LONG).show() }
                    )
                }
            }
        )
    }

    if (incomingCallId.isNotBlank()) {
        CastDooIncomingCallScreen(
            name = incomingCallerName.ifBlank { "CastDoo User" },
            busy = false,
            onAnswer = {
                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) acceptIncomingCall()
                else incomingCallMicPermission.launch(Manifest.permission.RECORD_AUDIO)
            },
            onDecline = {
                val callId = incomingCallId
                incomingCallId = ""
                scope.launch { runCatching { CastDooChatNetwork.updatePrivateCall(context, callId, "decline") } }
            }
        )
    }

    if (activeCallId.isNotBlank()) {
        CastDooActiveCallScreen(
            title = CastDooChatBridge.activePrivateCallName.ifBlank { "Private call" },
            status = activeCallStatus,
            connected = callVoiceState.mediaConnected,
            micOn = callVoiceState.micEnabled,
            speakerOn = callVoiceState.speakerEnabled,
            onMic = { PartyVoiceService.setMicEnabled(context, !callVoiceState.micEnabled) },
            onSpeaker = { PartyVoiceService.setSpeakerEnabled(context, !callVoiceState.speakerEnabled) },
            onEnd = {
                val callId = activeCallId
                scope.launch { runCatching { CastDooChatNetwork.updatePrivateCall(context, callId, "end") } }
                PartyVoiceService.leave(context)
                activeCallId = ""
                CastDooChatBridge.activePrivateCallId = ""
                CastDooChatBridge.activePrivateCallName = ""
                CastDooChatBridge.activePrivateCallStatus = ""
                CastDooChatBridge.activePrivateCallPeerId = ""
                CastDooChatBridge.activeVoiceCallMinimized = false
            },
            onMinimize = {
                activeCallId = ""
                CastDooChatBridge.activeVoiceCallMinimized = true
            },
            onAddPeople = { selectedCallInvitees.clear(); inviteCallOpen = true }
        )
    }
    if (inviteCallOpen) ChatSheet("Add people to call", onDismiss = { if (!inviteCallBusy) inviteCallOpen = false }) {
        val candidates = CastDooChatBridge.contacts.filter { it.id != openId }
        if (candidates.isEmpty()) {
            Text("Follow people who have enabled DMs before inviting them to a call.", color = Chat.muted, fontSize = 14.sp)
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                candidates.forEach { person ->
                    val checked = person.id in selectedCallInvitees
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !inviteCallBusy) {
                            if (checked) selectedCallInvitees.remove(person.id) else selectedCallInvitees.add(person.id)
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Avatar(person.name, 40, profile = person)
                        Text(person.name, color = Chat.text, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(start = 12.dp))
                        Checkbox(checked = checked, onCheckedChange = { value ->
                            if (value) selectedCallInvitees.add(person.id) else selectedCallInvitees.remove(person.id)
                        }, enabled = !inviteCallBusy)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { inviteCallOpen = false }, enabled = !inviteCallBusy) { Text("Cancel") }
                TextButton(enabled = selectedCallInvitees.isNotEmpty() && !inviteCallBusy, onClick = {
                    scope.launch {
                        inviteCallBusy = true
                        runCatching {
                            CastDooChatNetwork.addCallParticipants(
                                context, activeCallId, selectedCallInvitees.toList(),
                                CastDooChatBridge.myDisplayName.ifBlank { "CastDoo User" }
                            )
                        }.onSuccess {
                            Toast.makeText(context, "Call invitations sent.", Toast.LENGTH_SHORT).show()
                            inviteCallOpen = false
                            selectedCallInvitees.clear()
                        }.onFailure {
                            Toast.makeText(context, it.message ?: "Could not send invites.", Toast.LENGTH_LONG).show()
                        }
                        inviteCallBusy = false
                    }
                }) { Text(if (inviteCallBusy) "Inviting…" else "Invite") }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------
// Shared pieces
// ------------------------------------------------------------------------------------------

private val AVATAR_TINTS = listOf(Color(0xFFDCE9F8), Color(0xFFF9DDE9), Color(0xFFE4E0FB), Color(0xFFD8F1E6), Color(0xFFFBE5D3))
private val READ_TICK = Color(0xFF9BE7FF)

/** Light chat theme: clean white base, blue for what you send, pink as the small accent. */
internal val CastDooChatBackground: Color get() = CastDooPalette.ChatBackground
private object Chat {
    val bg: Color get() = CastDooPalette.ChatBackground
    val surface: Color get() = CastDooPalette.Surface
    val raised: Color get() = CastDooPalette.SurfaceRaised
    val rule: Color get() = CastDooPalette.Rule
    // A restrained white outline makes black-theme controls readable without bright boxes.
    val outline: Color get() = if (bg == Color.Black) Color.White.copy(alpha = 0.24f) else rule
    val text: Color get() = CastDooPalette.Text
    val muted: Color get() = CastDooPalette.Muted
    val onAccent: Color get() = Color.White
    val accent: Color get() = CastDooPalette.Accent
    val blueSoft: Color get() = CastDooPalette.GlowBlue
    val match: Color get() = CastDooPalette.WarningSurface
}

@Composable
private fun Avatar(name: String, size: Int, group: Boolean = false, profile: ChatContact? = null) {
    val tint = AVATAR_TINTS[(name.hashCode().and(0x7fffffff)) % AVATAR_TINTS.size]
    Box(Modifier.size(size.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
        val selectedAvatar = profile?.avatarId?.let { id -> profileAvatars.firstOrNull { it.id == id } }
        when {
            group -> Icon(Icons.Outlined.Groups, contentDescription = null, tint = Chat.text, modifier = Modifier.size((size * 0.5f).dp))
            selectedAvatar != null -> ProfileAvatarArt(selectedAvatar, Modifier.fillMaxSize())
            profile?.avatarUrl?.startsWith("https://") == true -> AsyncImage(profile.avatarUrl, contentDescription = "Creator avatar", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else -> Text(name.trim().firstOrNull()?.uppercase() ?: "C", color = Chat.text, fontSize = (size * 0.4f).sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun SearchField(value: String, hint: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    Surface(color = Chat.raised, shape = RoundedCornerShape(16.dp), modifier = modifier.fillMaxWidth().border(1.dp, Chat.outline, RoundedCornerShape(16.dp))) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.Search, contentDescription = null, tint = Chat.muted, modifier = Modifier.size(18.dp))
            BasicTextField(value, { onChange(it.take(40)) }, singleLine = true, modifier = Modifier.weight(1f),
                textStyle = TextStyle(color = Chat.text, fontSize = 14.sp),
                decorationBox = { inner -> Box { if (value.isEmpty()) Text(hint, color = Chat.muted, fontSize = 14.sp); inner() } })
            if (value.isNotEmpty()) Icon(Icons.Outlined.Close, contentDescription = "Clear search", tint = Chat.muted, modifier = Modifier.size(18.dp).castDooPress(cue = CastDooCue.Tap) { onChange("") })
        }
    }
}

/** A calm status line instead of a raw connection string. */
@Composable
private fun ConnectionLine(connection: String, extra: String = "") {
    val ready = connection == "Encrypted chat ready"
    val failed = !ready && !connection.contains("…")
    if (!ready && !failed) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(if (ready) CastDooPalette.Success else if (failed) CastDooPalette.Danger else CastDooPalette.Warning))
        Text(
            (if (ready) "Encrypted" else connection) + if (extra.isNotBlank()) " · $extra" else "",
            color = Chat.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

/** Bottom sheet built from a dialog, so it needs no experimental APIs. */
@Composable
private fun ChatSheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, onClick = onDismiss), contentAlignment = Alignment.BottomCenter) {
            Surface(
                color = Chat.bg, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.90f).widthIn(max = 560.dp).statusBarsPadding().navigationBarsPadding().imePadding()
                    .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, onClick = {})
            ) {
                Column(Modifier.fillMaxSize().padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 16.dp)) {
                    Box(Modifier.align(Alignment.CenterHorizontally).size(width = 40.dp, height = 4.dp).clip(CircleShape).background(Chat.rule))
                    Spacer(Modifier.height(14.dp))
                    Text(title, color = Chat.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    content()
                }
            }
        }
    }
}

@Composable
private fun TypingDots() {
    val t = rememberInfiniteTransition(label = "typing")
    Surface(color = Chat.surface, shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(3) { i ->
                val a by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(600, delayMillis = i * 160), RepeatMode.Reverse), label = "dot$i")
                Box(Modifier.size(7.dp).clip(CircleShape).background(Chat.muted.copy(alpha = a)))
            }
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
    var contactSearch by remember { mutableStateOf("") }
    var groupSearch by remember { mutableStateOf("") }
    val selectedGroupMembers = remember { mutableStateListOf<String>() }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<ChatConvo?>(null) }
    var fabOpen by remember { mutableStateOf(false) }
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
        val contacts = CastDooChatBridge.contacts.filter { it.name.contains(contactSearch, ignoreCase = true) }
        ChatSheet("Start a conversation", onDismiss = { picker = false; contactSearch = "" }) {
            Text("Choose an eligible contact to open a private chat.", color = Chat.muted, fontSize = 13.sp)
            SearchField(contactSearch, "Search contacts", { contactSearch = it })
            if (contacts.isEmpty()) {
                Surface(color = Chat.raised, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Avatar("Contacts", 52)
                        Text(if (CastDooChatBridge.contacts.isEmpty()) "No eligible contacts" else "No matching contacts", color = Chat.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("Follow someone who has enabled DMs to start a chat.", color = Chat.muted, fontSize = 12.sp)
                    }
                }
            } else {
                Text("CONTACTS", color = Chat.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    contacts.forEach { person ->
                        Row(Modifier.fillMaxWidth().castDooPress(cue = CastDooCue.Select) { picker = false; contactSearch = ""; onStart(person) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                            Avatar(person.name, 44, profile = person)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(person.name, color = Chat.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text("Start private chat", color = Chat.muted, fontSize = 11.sp)
                            }
                            Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null, tint = Chat.accent, modifier = Modifier.size(19.dp))
                        }
                    }
                }
            }
        }
    }
    if (groupPicker) {
        val allContacts = CastDooChatBridge.contacts
        val contacts = allContacts.filter { it.name.contains(groupSearch, ignoreCase = true) }
        ChatSheet("Create a group", onDismiss = { groupPicker = false; groupSearch = "" }) {
            Text("Give your group a name and choose the people to add.", color = Chat.muted, fontSize = 13.sp)
            Surface(color = Chat.raised, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                BasicTextField(
                    value = groupName, onValueChange = { groupName = it.take(60) }, singleLine = true,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                    textStyle = TextStyle(color = Chat.text, fontSize = 15.sp),
                    decorationBox = { inner -> Box { if (groupName.isEmpty()) Text("Group name", color = Chat.muted, fontSize = 15.sp); inner() } }
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (selectedGroupMembers.isEmpty()) "Choose members" else "${selectedGroupMembers.size} selected", color = Chat.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("GROUP MEMBERS", color = Chat.muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            SearchField(groupSearch, "Search contacts to add", { groupSearch = it })
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                contacts.forEach { person ->
                    val on = person.id in selectedGroupMembers
                    Row(Modifier.fillMaxWidth().castDooPress(cue = CastDooCue.Select) {
                        if (on) selectedGroupMembers.remove(person.id) else selectedGroupMembers.add(person.id)
                    }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Avatar(person.name, 42, profile = person)
                        Text(person.name, Modifier.weight(1f), color = Chat.text, fontSize = 15.sp)
                        Box(Modifier.size(24.dp).clip(CircleShape).background(if (on) Chat.accent else Chat.raised), contentAlignment = Alignment.Center) {
                            if (on) Icon(Icons.Outlined.Check, contentDescription = "Selected", tint = Chat.onAccent, modifier = Modifier.size(15.dp))
                        }
                    }
                }
                if (contacts.isEmpty()) Text("Follow people before adding them to a group.", color = Chat.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
            }
            Spacer(Modifier.height(10.dp))
            val canCreate = groupName.isNotBlank() && selectedGroupMembers.size >= 1
            Surface(
                color = if (canCreate) Chat.accent else Chat.raised, shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().castDooPress(enabled = canCreate, cue = CastDooCue.Success) {
                    val selected = allContacts.filter { it.id in selectedGroupMembers }
                    onCreateGroup(groupName.trim(), selected)
                    groupPicker = false
                    groupName = ""
                    selectedGroupMembers.clear()
                }
            ) {
                Box(Modifier.padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                    Text("Create group · ${selectedGroupMembers.size}", color = if (canCreate) Chat.onAccent else Chat.muted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(Chat.bg).padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(Chat.surface).border(1.dp, Chat.outline, CircleShape).castDooPress(cue = CastDooCue.Select, onClick = onHome),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.ArrowBack, contentDescription = "Back to home", tint = Chat.text, modifier = Modifier.size(20.dp)) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Chats", color = Chat.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    if (unread > 0) Text("$unread unread", color = Chat.muted, fontSize = 12.sp)
                }
            }
            if (connection == "No internet access") CastDooOfflineBanner("Chat unavailable", "Reconnect to the internet to send and receive encrypted messages. Saved conversations remain available.")
            Spacer(Modifier.height(14.dp))
            SearchField(query, "Search chats and messages", { query = it })
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                listOf("all" to "All", "unread" to if (unread > 0) "Unread ($unread)" else "Unread", "archived" to "Archived").forEach { (key, label) ->
                    val on = filter == key
                    Column(Modifier.castDooPress(cue = CastDooCue.Select) { filter = key }.padding(vertical = 8.dp)) {
                        Text(label, color = if (on) Chat.text else Chat.muted, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                        Spacer(Modifier.height(5.dp))
                        Box(Modifier.height(2.dp).width(if (on) 22.dp else 0.dp).background(CastDooPalette.AccentPink))
                    }
                }
            }
            if (shown.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(72.dp).clip(CircleShape).background(Chat.blueSoft), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null, tint = Chat.accent, modifier = Modifier.size(32.dp))
                    }
                    Text(if (convos.isEmpty()) "No chats yet" else "Nothing here", color = Chat.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (convos.isEmpty()) "Start a private chat or create a group." else "Try another tab or search.", color = Chat.muted, fontSize = 14.sp)
                }
            }
            LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)) {
                items(shown, key = { it.id }) { c ->
                    Box {
                        val t = typing[c.id] == true
                        val last = c.messages.lastOrNull()
                        Row(
                            Modifier.fillMaxWidth().pointerInput(c.id) { detectTapGestures(onTap = { onOpen(c.id) }, onLongPress = { menuFor = c.id }) }.padding(vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Avatar(c.name, 54, group = c.isGroup, profile = CastDooChatBridge.contacts.firstOrNull { it.id == c.id })
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(c.name, Modifier.weight(1f, fill = false), color = Chat.text, fontSize = 16.sp, fontWeight = if (c.unread > 0) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (c.pinned) Icon(Icons.Outlined.PushPin, contentDescription = "Pinned", tint = Chat.muted, modifier = Modifier.size(13.dp))
                                    if (c.muted) Icon(Icons.Outlined.NotificationsOff, contentDescription = "Muted", tint = Chat.muted, modifier = Modifier.size(13.dp))
                                }
                                Text(
                                    if (t) "typing…" else if (c.draft.isNotBlank()) "Draft: ${c.draft}" else if (c.isGroup && c.messages.isEmpty()) "${c.members.size} members" else previewOf(c),
                                    color = if (t) Chat.accent else if (c.unread > 0) Chat.text else Chat.muted,
                                    fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (c.unread > 0) FontWeight.Medium else FontWeight.Normal
                                )
                            }
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(last?.let { clock(it.at) } ?: "", color = if (c.unread > 0) Chat.accent else Chat.muted, fontSize = 12.sp)
                                if (c.unread > 0) Box(Modifier.defaultMinSize(minWidth = 20.dp, minHeight = 20.dp).clip(CircleShape).background(CastDooPalette.AccentPink), contentAlignment = Alignment.Center) {
                                    Text(if (c.unread > 99) "99+" else "${c.unread}", Modifier.padding(horizontal = 6.dp), color = CastDooPalette.Ink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                } else Spacer(Modifier.height(20.dp))
                            }
                        }
                        DropdownMenu(expanded = menuFor == c.id, onDismissRequest = { menuFor = null }) {
                            DropdownMenuItem(text = { Text(if (c.pinned) "Unpin" else "Pin to top") }, onClick = { onChange { setPinned(it, c.id, !c.pinned) }; menuFor = null })
                            DropdownMenuItem(text = { Text(if (c.muted) "Unmute" else "Mute") }, onClick = { onChange { setMuted(it, c.id, !c.muted) }; menuFor = null })
                            DropdownMenuItem(text = { Text(if (c.archived) "Unarchive" else "Archive") }, onClick = { onChange { setArchived(it, c.id, !c.archived) }; menuFor = null })
                            DropdownMenuItem(text = { Text("Delete chat", color = CastDooPalette.Danger) }, onClick = { deleteTarget = c; menuFor = null })
                        }
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 104.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.End) {
            AnimatedVisibility(fabOpen) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.End) {
                    listOf(Triple("New group", Icons.Outlined.Groups, 0), Triple("New chat", Icons.Outlined.ChatBubbleOutline, 1)).forEach { (label, icon, which) ->
                        Surface(
                            color = Chat.surface, shape = RoundedCornerShape(50), shadowElevation = 3.dp,
                            modifier = Modifier.castDooPress(cue = CastDooCue.Select) { fabOpen = false; if (which == 0) groupPicker = true else picker = true }
                        ) {
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(icon, contentDescription = null, tint = Chat.accent, modifier = Modifier.size(20.dp))
                                Text(label, color = Chat.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
            val turn by animateFloatAsState(if (fabOpen) 45f else 0f, tween(200), label = "fab-turn")
            Box(
                Modifier.size(56.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(Brush.linearGradient(listOf(Chat.accent, CastDooPalette.AccentAlt))).border(1.dp, Chat.outline, CircleShape)
                    .castDooPress(cue = CastDooCue.Tap) { fabOpen = !fabOpen },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Outlined.Add, contentDescription = if (fabOpen) "Close menu" else "New chat or group", tint = Chat.onAccent, modifier = Modifier.size(28.dp).rotate(turn)) }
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
            CastDooChatBridge.activeGroupCallRoomId = convo.id
            CastDooChatBridge.activeGroupCallName = convo.name
            CastDooChatBridge.activeVoiceCallMinimized = false
            onStarted()
        } catch (error: Exception) {
            Toast.makeText(context, error.message ?: "Could not start the group call.", Toast.LENGTH_LONG).show()
        }
    }
}

@Composable
private fun HeaderIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, tint: Color = Chat.text, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) { Icon(icon, contentDescription = description, tint = tint) }
}

@Composable
private fun ChatRoom(
    convo: ChatConvo, all: List<ChatConvo>, profileId: String, isTyping: Boolean, chatReady: Boolean, connection: String, onHome: () -> Unit, onBack: () -> Unit,
    onChange: ((List<ChatConvo>) -> List<ChatConvo>) -> Unit, onPrivateCall: () -> Unit, onSent: (String, String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var callDialog by remember(convo.id) { mutableStateOf(false) }
    val voiceState by PartyVoiceService.state.collectAsState()
        LaunchedEffect(CastDooChatBridge.activeGroupCallRoomId, CastDooChatBridge.activeVoiceCallMinimized) {
        if (CastDooChatBridge.activeGroupCallRoomId == convo.id && !CastDooChatBridge.activeVoiceCallMinimized) callDialog = true
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            if (convo.isGroup) startChatGroupVoice(context, scope, convo) { callDialog = true }
            else onPrivateCall()
        } else Toast.makeText(context, "Microphone permission is required for calls.", Toast.LENGTH_LONG).show()
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    var text by remember(convo.id) { mutableStateOf(convo.draft) }
    var selectedImagePath by remember(convo.id) { mutableStateOf("") }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            runCatching { savePickedChatImage(context, uri) }
                .onSuccess { selectedImagePath = it }
                .onFailure { Toast.makeText(context, it.message ?: "Could not attach image.", Toast.LENGTH_LONG).show() }
        }
    }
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
    var infoOpen by remember { mutableStateOf(false) }
    var blockUserAsk by remember { mutableStateOf(false) }
    var unblockUserAsk by remember { mutableStateOf(false) }
    var blockedByMe by remember(convo.id) { mutableStateOf(false) }
    var busyBlockUser by remember { mutableStateOf(false) }
    var addGroupMembersOpen by remember(convo.id) { mutableStateOf(false) }
    val selectedGroupAdds = remember(convo.id) { mutableStateListOf<String>() }
    var groupActionBusy by remember(convo.id) { mutableStateOf(false) }
    var kickTarget by remember(convo.id) { mutableStateOf<ChatContact?>(null) }
    var leaveGroupAsk by remember(convo.id) { mutableStateOf(false) }

    LaunchedEffect(convo.id, convo.isGroup) {
        if (!convo.isGroup) {
            runCatching { castDooSafetyRequest(context, "is_blocked", JSONObject().put("targetProfileId", convo.id)) }
                .onSuccess { blockedByMe = it.optBoolean("blocked") }
                .onFailure { android.util.Log.w("CastDooSafety", "Block status lookup failed", it) }
        }
    }
    val uiPrefs = remember { context.getSharedPreferences("castdoo_chat_ui", android.content.Context.MODE_PRIVATE) }
    var wallpaper by remember { mutableStateOf(uiPrefs.getString("wallpaper", "dusk") ?: "dusk") }
    var textScale by remember { mutableStateOf(uiPrefs.getFloat("text_scale", 1f)) }

    fun leave() { onChange { setDraft(it, convo.id, text) }; onBack() }
    BackHandler {
        when {
            callDialog -> {
                callDialog = false
                CastDooChatBridge.activeVoiceCallMinimized = true
            }
            selected != null -> selected = null
            emojiOpen -> emojiOpen = false
            searching -> { searching = false; query = "" }
            else -> leave()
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
        ChatSheet("Forward to", onDismiss = { forwardId = 0L }) {
            val targets = all.filter { it.id != convo.id }
            if (targets.isEmpty()) Text("Start another chat first, then forward to it.", color = Chat.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp))
            Column(Modifier.verticalScroll(rememberScrollState())) {
                targets.forEach { c ->
                    Row(Modifier.fillMaxWidth().castDooPress(cue = CastDooCue.Select) {
                        onChange { forwardMessage(it, convo.id, mid, c.id, System.currentTimeMillis()) }
                        forwardId = 0L; selected = null
                        Toast.makeText(context, "Forwarded to ${c.name}", Toast.LENGTH_SHORT).show()
                    }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Avatar(c.name, 42, group = c.isGroup, profile = CastDooChatBridge.contacts.firstOrNull { it.id == c.id }); Text(c.name, color = Chat.text, fontSize = 15.sp)
                    }
                }
            }
        }
    }
    deleteId.takeIf { it != 0L }?.let { mid ->
        val mine = convo.messages.firstOrNull { it.id == mid }?.mine == true
        AlertDialog(
            onDismissRequest = { deleteId = 0L }, title = { Text("Delete message?") },
            text = { Text(if (mine) "You can remove it for yourself or for everyone in this chat." else "This removes it from your phone only.") },
            confirmButton = {
                Column {
                    if (mine) TextButton(onClick = {
                        val remoteId = convo.messages.firstOrNull { it.id == mid }?.remoteId.orEmpty()
                        if (remoteId.isBlank()) {
                            Toast.makeText(context, "This message is not synced yet.", Toast.LENGTH_SHORT).show()
                        } else scope.launch {
                            runCatching { CastDooChatNetwork.syncMessageAction(context, convo.id, convo.isGroup, remoteId, "delete_for_everyone") }
                                .onSuccess {
                                    onChange { deleteForEveryone(it, convo.id, mid) }
                                    deleteId = 0L
                                    selected = null
                                }.onFailure { Toast.makeText(context, it.message ?: "Could not delete for everyone.", Toast.LENGTH_LONG).show() }
                        }
                    }) { Text("Delete for everyone", color = CastDooPalette.Danger) }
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
    if (blockUserAsk) AlertDialog(
        onDismissRequest = { if (!busyBlockUser) blockUserAsk = false },
        title = { Text("Block " + convo.name + "?") },
        text = { Text("They will be blocked from interacting with you on CastDoo.") },
        confirmButton = {
            TextButton(enabled = !busyBlockUser, onClick = {
                scope.launch {
                    busyBlockUser = true
                    runCatching {
                        castDooSafetyRequest(context, "block", JSONObject().put("targetProfileId", convo.id).put("targetName", convo.name))
                    }.onSuccess {
                        blockedByMe = true
                        Toast.makeText(context, convo.name + " blocked.", Toast.LENGTH_SHORT).show()
                        blockUserAsk = false
                        onBack()
                    }.onFailure {
                        Toast.makeText(context, it.message ?: "Could not block user.", Toast.LENGTH_LONG).show()
                    }
                    busyBlockUser = false
                }
            }) { Text(if (busyBlockUser) "Blocking…" else "Block", color = CastDooPalette.Danger) }
        },
        dismissButton = { TextButton(enabled = !busyBlockUser, onClick = { blockUserAsk = false }) { Text("Cancel") } }
    )
    if (unblockUserAsk) AlertDialog(
        onDismissRequest = { if (!busyBlockUser) unblockUserAsk = false },
        title = { Text("Unblock " + convo.name + "?") },
        text = { Text("They will be able to contact you again.") },
        confirmButton = {
            TextButton(enabled = !busyBlockUser, onClick = {
                scope.launch {
                    busyBlockUser = true
                    runCatching {
                        castDooSafetyRequest(context, "unblock", JSONObject().put("targetProfileId", convo.id))
                    }.onSuccess {
                        blockedByMe = false
                        Toast.makeText(context, convo.name + " unblocked.", Toast.LENGTH_SHORT).show()
                        unblockUserAsk = false
                    }.onFailure {
                        Toast.makeText(context, it.message ?: "Could not unblock user.", Toast.LENGTH_LONG).show()
                    }
                    busyBlockUser = false
                }
            }) { Text(if (busyBlockUser) "Unblocking…" else "Unblock") }
        },
        dismissButton = { TextButton(enabled = !busyBlockUser, onClick = { unblockUserAsk = false }) { Text("Cancel") } }
    )
    if (infoOpen) ChatSheet("Chat info", onDismiss = { infoOpen = false }) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Avatar(convo.name, 60, group = convo.isGroup, profile = CastDooChatBridge.contacts.firstOrNull { it.id == convo.id })
                Column {
                    Text(convo.name, color = Chat.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (convo.isGroup) "${convo.members.size} members" else "Private chat", color = Chat.muted, fontSize = 13.sp)
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = Chat.muted, modifier = Modifier.size(14.dp))
                Text("Messages are end-to-end encrypted.", color = Chat.muted, fontSize = 12.sp)
            }
            @Composable
            fun InfoToggle(label: String, on: Boolean, onToggle: (Boolean) -> Unit) {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, color = Chat.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Switch(checked = on, onCheckedChange = onToggle)
                }
            }
            @Composable
            fun InfoAction(label: String, color: Color = Chat.text, onClick: () -> Unit) {
                Text(label, color = color, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().castDooPress(cue = CastDooCue.Select, onClick = onClick).padding(vertical = 13.dp))
            }
            InfoToggle("Mute notifications", convo.muted) { onChange { l -> setMuted(l, convo.id, it) } }
            InfoToggle("Pin to top", convo.pinned) { onChange { l -> setPinned(l, convo.id, it) } }
            if (!convo.isGroup) {
                HorizontalDivider(color = Chat.rule)
                CastDooUserSafetyActions(convo.id, convo.name, "private_chat", onBlocked = { blockedByMe = true })
            } else {
                val isGroupOwner = convo.ownerId.isNotBlank() && convo.ownerId == profileId
                HorizontalDivider(color = Chat.rule)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Group members", color = Chat.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (isGroupOwner) TextButton(onClick = { selectedGroupAdds.clear(); addGroupMembersOpen = true }) {
                        Text("+ Add members", color = Chat.accent, fontSize = 12.sp)
                    }
                }
                convo.members.filter { it.isNotBlank() }.distinct().forEach { memberId ->
                    val isMe = memberId == profileId
                    val memberName = if (isMe) "You" else CastDooChatBridge.contacts.firstOrNull { it.id == memberId }?.name ?: "CastDoo User"
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Avatar(memberName, 34)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(memberName, color = Chat.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(if (memberId == convo.ownerId) "Group owner" else if (isMe) "You" else memberId.take(10), color = Chat.muted, fontSize = 10.sp)
                        }
                        if (isGroupOwner && !isMe) TextButton(onClick = { kickTarget = ChatContact(memberId, memberName) }, enabled = !groupActionBusy) {
                            Text("Remove", color = CastDooPalette.Danger, fontSize = 11.sp)
                        }
                        if (!isMe) CastDooUserSafetyActions(memberId, memberName, "group_chat")
                    }
                }
                InfoAction("Leave group", CastDooPalette.Danger) { leaveGroupAsk = true }
            }
            HorizontalDivider(color = Chat.rule)
            InfoAction("Search in chat") { infoOpen = false; searching = true }
            InfoAction(if (starredOnly) "Show all messages" else "Starred messages") { starredOnly = !starredOnly; infoOpen = false }
            InfoAction("Share chat as text") {
                infoOpen = false
                val fmt = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
                val body = convo.messages.filter { !it.deleted }.joinToString("\n") { m ->
                    "[" + fmt.format(Date(m.at)) + "] " + (if (m.mine) "You" else convo.name) + ": " + m.text.ifEmpty { "Photo" }
                }
                runCatching {
                    context.startActivity(android.content.Intent.createChooser(
                        android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, body),
                        "Share chat"
                    ))
                }
            }
            HorizontalDivider(color = Chat.rule)
            Text("Wallpaper", color = Chat.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("dusk" to "Dusk", "pink" to "Rose", "blue" to "Ocean", "plain" to "Plain").forEach { (key, label) ->
                    FilterChip(selected = wallpaper == key, onClick = { wallpaper = key; uiPrefs.edit().putString("wallpaper", key).apply() }, label = { Text(label, fontSize = 12.sp) })
                }
            }
            Text("Text size", color = Chat.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(.9f to "Small", 1f to "Normal", 1.15f to "Large", 1.3f to "Huge").forEach { (value, label) ->
                    FilterChip(selected = textScale == value, onClick = { textScale = value; uiPrefs.edit().putFloat("text_scale", value).apply() }, label = { Text(label, fontSize = 12.sp) })
                }
            }
            HorizontalDivider(color = Chat.rule, modifier = Modifier.padding(top = 8.dp))
            InfoAction("Clear chat", CastDooPalette.Danger) { infoOpen = false; clearAsk = true }
        }
    }
    if (kickTarget != null) {
        val target = kickTarget!!
        AlertDialog(
            onDismissRequest = { if (!groupActionBusy) kickTarget = null },
            title = { Text("Remove ${target.name}?") },
            text = { Text("They will no longer be able to send or receive messages in this group.") },
            confirmButton = {
                TextButton(enabled = !groupActionBusy, onClick = {
                    scope.launch {
                        groupActionBusy = true
                        runCatching { CastDooChatNetwork.removeGroupMember(context, convo.id, target.id) }
                            .onSuccess {
                                onChange { list -> list.map { item -> if (item.id == convo.id) item.copy(members = item.members.filterNot { it == target.id }) else item } }
                                kickTarget = null
                            }
                            .onFailure { Toast.makeText(context, it.message ?: "Could not remove member.", Toast.LENGTH_LONG).show() }
                        groupActionBusy = false
                    }
                }) { Text(if (groupActionBusy) "Removing…" else "Remove", color = CastDooPalette.Danger) }
            },
            dismissButton = { TextButton(enabled = !groupActionBusy, onClick = { kickTarget = null }) { Text("Cancel") } }
        )
    }
    if (leaveGroupAsk) {
        AlertDialog(
            onDismissRequest = { if (!groupActionBusy) leaveGroupAsk = false },
            title = { Text("Leave ${convo.name}?") },
            text = { Text(if (convo.ownerId == profileId) "Group ownership will pass to the next member. If you are the last member, the group will close." else "You will leave this group and stop receiving its messages.") },
            confirmButton = {
                TextButton(enabled = !groupActionBusy, onClick = {
                    scope.launch {
                        groupActionBusy = true
                        runCatching { CastDooChatNetwork.leaveGroup(context, convo.id, profileId) }
                            .onSuccess {
                                onChange { list -> deleteChat(list, convo.id) }
                                leaveGroupAsk = false
                                infoOpen = false
                                onBack()
                            }
                            .onFailure { Toast.makeText(context, it.message ?: "Could not leave group.", Toast.LENGTH_LONG).show() }
                        groupActionBusy = false
                    }
                }) { Text(if (groupActionBusy) "Leaving…" else "Leave group", color = CastDooPalette.Danger) }
            },
            dismissButton = { TextButton(enabled = !groupActionBusy, onClick = { leaveGroupAsk = false }) { Text("Stay") } }
        )
    }
    if (addGroupMembersOpen) {
        ChatSheet("Add people to group", onDismiss = { if (!groupActionBusy) addGroupMembersOpen = false }) {
            val candidates = CastDooChatBridge.contacts.filter { it.id !in convo.members }
            Text("Choose contacts to add. Only the group owner can manage members.", color = Chat.muted, fontSize = 12.sp)
            if (candidates.isEmpty()) Text("All eligible contacts are already in this group.", color = Chat.muted, fontSize = 13.sp)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                candidates.forEach { person ->
                    val checked = person.id in selectedGroupAdds
                    Row(Modifier.fillMaxWidth().castDooPress(cue = CastDooCue.Select) {
                        if (checked) selectedGroupAdds.remove(person.id) else selectedGroupAdds.add(person.id)
                    }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Avatar(person.name, 38, profile = person)
                        Text(person.name, Modifier.weight(1f), color = Chat.text, fontSize = 14.sp)
                        Checkbox(checked = checked, onCheckedChange = { value ->
                            if (value) selectedGroupAdds.add(person.id) else selectedGroupAdds.remove(person.id)
                        })
                    }
                }
            }
            Surface(color = if (selectedGroupAdds.isNotEmpty() && !groupActionBusy) Chat.accent else Chat.raised, shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().castDooPress(enabled = selectedGroupAdds.isNotEmpty() && !groupActionBusy, cue = CastDooCue.Success) {
                    val ids = selectedGroupAdds.toList()
                    scope.launch {
                        groupActionBusy = true
                        runCatching {
                            val result = CastDooChatNetwork.addGroupMembers(context, convo.id, ids)
                            val memberArray = result.optJSONArray("members") ?: org.json.JSONArray()
                            val updatedMembers = (0 until memberArray.length()).map { memberArray.optString(it) }.filter { it.isNotBlank() }
                            val key = CastDooChatCrypto.groupKey(context, convo.id) ?: throw IllegalStateException("Group encryption key is missing.")
                            CastDooChatNetwork.distributeGroupKey(context, convo.id, updatedMembers.filter { it != profileId }, key)
                            onChange { list -> list.map { item -> if (item.id == convo.id) item.copy(members = updatedMembers, ownerId = result.optString("owner_id").ifBlank { item.ownerId }) else item } }
                        }.onSuccess {
                            selectedGroupAdds.clear()
                            addGroupMembersOpen = false
                        }.onFailure { Toast.makeText(context, it.message ?: "Could not add members.", Toast.LENGTH_LONG).show() }
                        groupActionBusy = false
                    }
                }) {
                Box(Modifier.padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                    Text(if (groupActionBusy) "Please wait…" else "Add ${selectedGroupAdds.size} members", color = if (selectedGroupAdds.isNotEmpty()) Chat.onAccent else Chat.muted, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (callDialog) CastDooActiveCallScreen(
        title = convo.name, status = voiceState.status, connected = voiceState.mediaConnected,
        micOn = voiceState.micEnabled, speakerOn = voiceState.speakerEnabled,
        onMic = { PartyVoiceService.setMicEnabled(context, !voiceState.micEnabled) },
        onSpeaker = { PartyVoiceService.setSpeakerEnabled(context, !voiceState.speakerEnabled) },
        onEnd = {
            PartyVoiceService.leave(context)
            callDialog = false
            CastDooChatBridge.activeGroupCallRoomId = ""
            CastDooChatBridge.activeGroupCallName = ""
            CastDooChatBridge.activeVoiceCallMinimized = false
        },
        endLabel = "Leave", note = "Voice only · up to 8 participants", onMinimize = {
            callDialog = false
            CastDooChatBridge.activeVoiceCallMinimized = true
        }
    )

    Column(Modifier.fillMaxSize().background(Chat.bg)) {
        if (connection == "No internet access") CastDooOfflineBanner("Chat unavailable", "Reconnect to the internet to send and receive encrypted messages. Saved messages are still on this device.")
        // Top bar: normal, or actions for the selected message.
        Surface(color = Chat.bg) {
            if (sel != null) {
                Column(Modifier.padding(bottom = 8.dp)) {
                    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        HeaderIcon(Icons.Outlined.Close, "Cancel selection") { selected = null }
                        Text("1 selected", color = Chat.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (!sel.deleted) {
                            HeaderIcon(Icons.Outlined.Reply, "Reply") { replyTo = sel.id; editing = 0L; selected = null }
                            if (sel.text.isNotEmpty()) HeaderIcon(Icons.Outlined.ContentCopy, "Copy") { clipboard.setText(AnnotatedString(sel.text)); selected = null; Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show() }
                            HeaderIcon(if (sel.starred) Icons.Filled.Star else Icons.Outlined.StarBorder, if (sel.starred) "Remove star" else "Star", if (sel.starred) CastDooPalette.Warning else Chat.text) { onChange { toggleStar(it, convo.id, sel.id) }; selected = null }
                            HeaderIcon(Icons.Outlined.Forward, "Forward") { forwardId = sel.id }
                            if (sel.mine && sel.image.isEmpty()) HeaderIcon(Icons.Outlined.Edit, "Edit") { editing = sel.id; replyTo = 0L; text = sel.text; selected = null }
                        }
                        HeaderIcon(Icons.Outlined.Delete, "Delete", CastDooPalette.Danger) { deleteId = sel.id }
                    }
                    if (!sel.deleted) Surface(color = Chat.surface, shape = RoundedCornerShape(50), modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            QUICK_REACTIONS.forEach { e ->
                                Text(e, fontSize = 24.sp, modifier = Modifier.castDooPress(cue = CastDooCue.Select) {
                                    val remoteId = sel.remoteId
                                    val nextReaction = if (sel.reaction == e) "" else e
                                    if (remoteId.isBlank()) {
                                        onChange { toggleReaction(it, convo.id, sel.id, e) }
                                        selected = null
                                    } else scope.launch {
                                        runCatching { CastDooChatNetwork.syncMessageAction(context, convo.id, convo.isGroup, remoteId, "reaction", nextReaction) }
                                            .onSuccess {
                                                onChange { toggleReaction(it, convo.id, sel.id, e) }
                                                selected = null
                                            }.onFailure { Toast.makeText(context, it.message ?: "Could not sync reaction.", Toast.LENGTH_LONG).show() }
                                    }
                                }.padding(horizontal = 8.dp, vertical = 6.dp))
                            }
                        }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    HeaderIcon(Icons.Default.ArrowBack, "Back to chats") { leave() }
                    Avatar(convo.name, 40, group = convo.isGroup, profile = CastDooChatBridge.contacts.firstOrNull { it.id == convo.id })
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f).castDooPress(cue = CastDooCue.Tap) {
                        val chatContact = CastDooChatBridge.contacts.firstOrNull { it.id == convo.id }
                        if (!convo.isGroup && !chatContact?.publicId.isNullOrBlank()) CastDooChatBridge.openCreatorProfileId = chatContact!!.publicId
                        else infoOpen = true
                        keyboard?.hide()
                    }) {
                        Text(convo.name, color = Chat.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (isTyping) "typing…" else if (starredOnly) "Starred messages" else if (convo.isGroup) "${convo.members.size} members" else if (chatReady) "End-to-end encrypted" else "Private chat",
                            color = if (isTyping) Chat.accent else Chat.muted, fontSize = 12.sp, maxLines = 1
                        )
                    }
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(if (chatReady) Chat.blueSoft else Chat.raised)
                            .castDooPress(enabled = chatReady, cue = CastDooCue.Tap) {
                                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                    if (convo.isGroup) startChatGroupVoice(context, scope, convo) { callDialog = true }
                                    else onPrivateCall()
                                } else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Outlined.Call, contentDescription = if (convo.isGroup) "Start group voice call" else "Start private voice call", tint = if (chatReady) Chat.accent else Chat.muted, modifier = Modifier.size(20.dp)) }
                    HeaderIcon(Icons.Outlined.Search, "Search in chat") { searching = !searching; if (!searching) query = "" }
                    Box {
                        HeaderIcon(Icons.Outlined.MoreVert, "More options") { menuOpen = true }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("Go to home") }, onClick = { menuOpen = false; onHome() })
                            if (!convo.isGroup) {
                                DropdownMenuItem(
                                    text = { Text(if (blockedByMe) "Unblock user" else "Block user", color = CastDooPalette.Danger) },
                                    onClick = { menuOpen = false; if (blockedByMe) unblockUserAsk = true else blockUserAsk = true }
                                )
                                DropdownMenuItem(text = { Text("Report user") }, onClick = { menuOpen = false; infoOpen = true })
                            }
                            DropdownMenuItem(text = { Text(if (starredOnly) "Show all messages" else "Starred messages") }, onClick = { starredOnly = !starredOnly; menuOpen = false })
                            DropdownMenuItem(text = { Text(if (convo.muted) "Unmute" else "Mute") }, onClick = { onChange { setMuted(it, convo.id, !convo.muted) }; menuOpen = false })
                            DropdownMenuItem(text = { Text(if (convo.archived) "Unarchive" else "Archive") }, onClick = { onChange { setArchived(it, convo.id, !convo.archived) }; menuOpen = false })
                            DropdownMenuItem(text = { Text("Clear chat", color = CastDooPalette.Danger) }, onClick = { clearAsk = true; menuOpen = false })
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = Chat.rule.copy(alpha = .6f))
        if (searching && sel == null) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchField(query, "Search in this chat", { query = it; matchIndex = 0 }, Modifier.weight(1f))
            Text(if (query.isBlank()) "" else if (matches.isEmpty()) "0" else "${matchIndex + 1}/${matches.size}", color = Chat.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp))
            IconButton(onClick = { if (matches.isNotEmpty()) matchIndex = (matchIndex - 1 + matches.size) % matches.size }, enabled = matches.size > 1) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous match") }
            IconButton(onClick = { if (matches.isNotEmpty()) matchIndex = (matchIndex + 1) % matches.size }, enabled = matches.size > 1) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next match") }
        }

        val wallBrush = if (CastDooPalette.ChatBackground == Color(0xFF000000)) {
            Brush.verticalGradient(listOf(Color(0xFF000000), Color(0xFF000000)))
        } else when (wallpaper) {
            "pink" -> Brush.verticalGradient(listOf(Color(0xFFFBF3F7), Color(0xFFF5E4EE)))
            "blue" -> Brush.verticalGradient(listOf(Color(0xFFF3F8FF), Color(0xFFE3EEFC)))
            "plain" -> Brush.verticalGradient(listOf(Color.White, Color.White))
            else -> Brush.verticalGradient(listOf(Color(0xFFF5F7FC), Color(0xFFE9EEF9)))
        }
        val atBottom by remember(rows.size) { derivedStateOf { (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= rows.size - 1 } }
        Box(Modifier.weight(1f).fillMaxWidth().background(wallBrush)) {
            if (rows.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Avatar(convo.name, 72, group = convo.isGroup, profile = CastDooChatBridge.contacts.firstOrNull { it.id == convo.id })
                    Spacer(Modifier.height(14.dp))
                    Text(if (starredOnly) "No starred messages" else "Say hi to ${convo.name}", color = Chat.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (!starredOnly) Icon(Icons.Outlined.Lock, contentDescription = null, tint = Chat.muted, modifier = Modifier.size(14.dp))
                        Text(if (starredOnly) "Long-press a message and tap the star." else "Messages are end-to-end encrypted.", color = Chat.muted, fontSize = 13.sp)
                    }
                }
            }
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(rows, key = { _, it -> if (it is ChatEntry) "m${it.id}" else "d$it" }) { index, row ->
                    if (row is String) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            HorizontalDivider(Modifier.weight(1f), color = Chat.rule.copy(alpha = .6f))
                            Text(row, color = Chat.muted, fontSize = 12.sp)
                            HorizontalDivider(Modifier.weight(1f), color = Chat.rule.copy(alpha = .6f))
                        }
                    } else if (row is ChatEntry) {
                        if (convo.isGroup && !row.mine && row.senderName.isNotBlank()) {
                            val previousFromSameSender = (rows.getOrNull(index - 1) as? ChatEntry)?.takeIf { !it.mine && it.senderId == row.senderId }
                            if (previousFromSameSender == null) {
                                Row(Modifier.fillMaxWidth().clickable {
                                    CastDooChatBridge.contacts.firstOrNull { it.id == row.senderId }?.publicId?.takeIf { it.isNotBlank() }?.let { CastDooChatBridge.openCreatorProfileId = it }
                                }.padding(start = 5.dp, top = 5.dp, bottom = 1.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Avatar(row.senderName, 22, profile = CastDooChatBridge.contacts.firstOrNull { it.id == row.senderId })
                                    Text(row.senderName, color = Chat.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        val before = (rows.getOrNull(index - 1) as? ChatEntry)?.takeIf { it.mine == row.mine }
                        val after = (rows.getOrNull(index + 1) as? ChatEntry)?.takeIf { it.mine == row.mine }
                        Bubble(
                            m = row, replied = convo.messages.firstOrNull { it.id == row.replyTo },
                            first = before == null, last = after == null,
                            highlighted = row.id == selected || (query.isNotBlank() && row.id == matches.getOrNull(matchIndex)),
                            matched = query.isNotBlank() && row.id in matches,
                            onTap = { if (selected != null) selected = if (selected == row.id) null else row.id },
                            onLong = { selected = row.id; keyboard?.hide() },
                            textScale = textScale
                        )
                    }
                }
                if (isTyping) item { Box(Modifier.padding(top = 6.dp)) { TypingDots() } }
            }
            if (!atBottom && rows.isNotEmpty()) Box(
                Modifier.align(Alignment.BottomEnd).padding(14.dp).size(42.dp).clip(CircleShape).background(Chat.raised)
                    .castDooPress(cue = CastDooCue.Tap) { scope.launch { listState.animateScrollToItem(rows.lastIndex) } },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Jump to latest message", tint = Chat.text) }
        }

        // Composer sits at the bottom and rides above the keyboard.
        Column(Modifier.fillMaxWidth().background(Chat.bg).border(1.dp, Chat.outline, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)).navigationBarsPadding().padding(horizontal = 10.dp).padding(top = 6.dp, bottom = 10.dp)) {
            if (replyMsg != null || editing != 0L) {
                Surface(color = Chat.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().border(1.dp, Chat.outline, RoundedCornerShape(16.dp)).padding(bottom = 6.dp)) {
                    Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(3.dp).height(32.dp).clip(CircleShape).background(CastDooPalette.AccentPink))
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(if (editing != 0L) "Editing message" else if (replyMsg?.mine == true) "Replying to yourself" else "Replying to ${convo.name}", color = Chat.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(if (editing != 0L) "Change the text and tap send" else (replyMsg?.text?.ifEmpty { "Photo" } ?: ""), color = Chat.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { replyTo = 0L; if (editing != 0L) { editing = 0L; text = "" } }) { Icon(Icons.Outlined.Close, contentDescription = "Cancel", tint = Chat.muted, modifier = Modifier.size(18.dp)) }
                    }
                }
            }
            if (selectedImagePath.isNotBlank()) {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ChatImage(selectedImagePath)
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { selectedImagePath = "" }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Remove attached image", tint = Chat.muted)
                    }
                }
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(color = Chat.surface, shape = RoundedCornerShape(26.dp), modifier = Modifier.weight(1f).border(1.dp, Chat.outline, RoundedCornerShape(26.dp))) {
                    Row(Modifier.defaultMinSize(minHeight = 48.dp).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { imagePicker.launch("image/*") }, enabled = editing == 0L) {
                            Icon(Icons.Outlined.Add, contentDescription = "Attach image", tint = Chat.muted)
                        }
                        IconButton(onClick = { emojiOpen = !emojiOpen; if (emojiOpen) keyboard?.hide() }) { Icon(Icons.Outlined.EmojiEmotions, contentDescription = "Emoji", tint = if (emojiOpen) Chat.accent else Chat.muted) }
                        BasicTextField(
                            value = text, onValueChange = { text = it.take(CHAT_MAX_LENGTH) }, maxLines = 5,
                            modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                            textStyle = TextStyle(color = Chat.text, fontSize = 16.sp, lineHeight = 21.sp),
                            cursorBrush = Brush.verticalGradient(listOf(Chat.accent, CastDooPalette.AccentPink)),
                            decorationBox = { inner -> Box { if (text.isEmpty()) Text("Message", color = Chat.muted, fontSize = 16.sp); inner() } }
                        )
                    }
                }
                val ready = (text.isNotBlank() || selectedImagePath.isNotBlank()) && chatReady
                Surface(
                    onClick = {
                        val now = System.currentTimeMillis()
                        if (editing != 0L) { onChange { editMessage(it, convo.id, editing, text) }; editing = 0L }
                        else {
                            val remoteId = java.util.UUID.randomUUID().toString()
                            val attachment = selectedImagePath
                            val outgoing = if (attachment.isNotBlank()) {
                                val bytes = File(attachment).readBytes()
                                JSONObject().put("type", "image")
                                    .put("caption", text.trim())
                                    .put("data", Base64.encodeToString(bytes, Base64.NO_WRAP)).toString()
                            } else text
                            onChange { sendMessage(it, convo.id, text, now, replyTo, image = attachment, remoteId = remoteId) }
                            onSent(outgoing, remoteId)
                            selectedImagePath = ""
                        }
                        text = ""; replyTo = 0L
                        CastDooFeedback.perform(context, CastDooCue.Tap)
                    },
                    enabled = ready, color = Color.Transparent, shape = CircleShape
                ) {
                    Box(
                        Modifier.size(48.dp).background(if (ready) Chat.accent else Chat.raised, CircleShape),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Default.Send, contentDescription = "Send message", tint = if (ready) Chat.onAccent else Chat.muted, modifier = Modifier.size(20.dp)) }
                }
            }
            if (emojiOpen) Surface(color = Chat.surface, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Column(Modifier.fillMaxWidth().height(170.dp).verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                    EMOJIS.chunked(8).forEach { line ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            line.forEach { e -> Text(e, fontSize = 26.sp, modifier = Modifier.castDooPress(cue = CastDooCue.Tap) { text += e }.padding(6.dp)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Bubble(m: ChatEntry, replied: ChatEntry?, first: Boolean, last: Boolean, highlighted: Boolean, matched: Boolean, onTap: () -> Unit, onLong: () -> Unit, textScale: Float = 1f) {
    val big = 18.dp
    val small = 5.dp
    val tail = 4.dp
    // Messages in a run hug each other: only the outer corners stay round, and only the last one gets the tail.
    val shape = if (m.mine) RoundedCornerShape(topStart = big, topEnd = if (first) big else small, bottomEnd = if (last) tail else small, bottomStart = big)
    else RoundedCornerShape(topStart = if (first) big else small, topEnd = big, bottomEnd = big, bottomStart = if (last) tail else small)
    val ink = if (m.mine) Chat.onAccent else Chat.text
    val soft = if (m.mine) Chat.onAccent.copy(alpha = .8f) else Chat.muted
    Column(Modifier.fillMaxWidth().padding(top = if (first) 6.dp else 0.dp), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
        Box(
            Modifier.widthIn(max = 300.dp).clip(shape)
                .background(if (m.mine) CastDooPalette.Accent else if (matched) Chat.match else Chat.surface)
                .then(if (highlighted) Modifier.border(2.dp, CastDooPalette.AccentPink, shape) else if (!m.mine) Modifier.border(1.dp, Chat.outline, shape) else Modifier)
                .pointerInput(m.id) { detectTapGestures(onTap = { onTap() }, onLongPress = { onLong() }) }
        ) {
            Column(Modifier.padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 5.dp)) {
                if (m.forwarded) Text("Forwarded", color = soft, fontSize = 11.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
                if (replied != null && !m.deleted) Row(Modifier.padding(bottom = 5.dp).clip(RoundedCornerShape(10.dp)).background(if (m.mine) Color(0x26FFFFFF) else Chat.raised)) {
                    Box(Modifier.width(3.dp).height(34.dp).background(if (m.mine) Chat.onAccent else CastDooPalette.AccentPink))
                    Text(if (replied.deleted) "Message deleted" else replied.text.ifEmpty { "Photo" }, Modifier.padding(horizontal = 9.dp, vertical = 7.dp), color = soft, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (m.deleted) Text("This message was deleted", color = soft, fontSize = 14.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
                else {
                    if (m.image.isNotEmpty()) ChatImage(m.image)
                    if (m.text.isNotEmpty()) Text(m.text, color = ink, fontSize = (15f * textScale).sp, lineHeight = (21f * textScale).sp)
                }
                Row(Modifier.align(Alignment.End).padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (m.starred) Icon(Icons.Filled.Star, contentDescription = "Starred", tint = if (m.mine) Chat.onAccent else CastDooPalette.Warning, modifier = Modifier.size(11.dp))
                    if (m.edited && !m.deleted) Text("edited", color = soft, fontSize = 10.sp)
                    Text(clock(m.at), color = soft, fontSize = 10.sp)
                    if (m.mine && !m.deleted) Icon(
                        if (m.status == 0) Icons.Outlined.Done else Icons.Outlined.DoneAll,
                        contentDescription = when (m.status) { 0 -> "Sent"; 1 -> "Delivered"; else -> "Read" },
                        tint = if (m.status == 2) READ_TICK else soft, modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
        if (m.reaction.isNotEmpty()) Surface(color = Chat.surface, shape = CircleShape, shadowElevation = 1.dp, modifier = Modifier.offset(y = (-7).dp).padding(horizontal = 8.dp)) {
            Text(m.reaction, Modifier.padding(horizontal = 6.dp, vertical = 1.dp), fontSize = 13.sp)
        }
    }
}

@Composable
private fun ChatImage(path: String) {
    val bitmap by produceState<Bitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(path) }.getOrNull() }
    }
    var viewerOpen by remember(path) { mutableStateOf(false) }
    Box(
        Modifier.padding(bottom = 4.dp).size(220.dp)
            .clip(RoundedCornerShape(12.dp)).background(Color(0x22000000))
            .clickable { if (bitmap != null) viewerOpen = true },
        contentAlignment = Alignment.Center
    ) {
        bitmap?.let { b ->
            Image(b.asImageBitmap(), contentDescription = "Open photo", contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize())
        }
    }
    if (viewerOpen && bitmap != null) {
        var zoom by remember(path) { mutableFloatStateOf(1f) }
        var panX by remember(path) { mutableFloatStateOf(0f) }
        var panY by remember(path) { mutableFloatStateOf(0f) }
        val transform = rememberTransformableState { zoomChange, panChange, _ ->
            zoom = (zoom * zoomChange).coerceIn(1f, 5f)
            panX += panChange.x
            panY += panChange.y
        }
        Dialog(onDismissRequest = { viewerOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                Image(bitmap!!.asImageBitmap(), contentDescription = "Photo viewer",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = zoom; scaleY = zoom; translationX = panX; translationY = panY
                    }.transformable(transform).pointerInput(path) {
                        detectTapGestures(onDoubleTap = { zoom = if (zoom > 1f) 1f else 2.5f; if (zoom == 1f) { panX = 0f; panY = 0f } })
                    })
                IconButton(onClick = { viewerOpen = false }, modifier = Modifier.align(Alignment.TopEnd).padding(14.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close photo", tint = Color.White)
                }
            }
        }
    }
}
