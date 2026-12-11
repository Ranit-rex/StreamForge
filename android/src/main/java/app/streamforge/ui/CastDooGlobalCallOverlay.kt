package app.streamforge.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.core.app.NotificationManagerCompat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Activity-level incoming-call UI. It is deliberately independent of ChatPage,
 * so a user can answer a private call while browsing Studio, Scene, Party or Profile.
 */
@Composable
internal fun CastDooGlobalCallOverlay() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val activeProvider = remember {
        context.getSharedPreferences("castdoo_auth_state", android.content.Context.MODE_PRIVATE)
            .getString("active_provider", "").orEmpty()
    }
    val voiceState by PartyVoiceService.state.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var awaitingMicForCall by remember { mutableStateOf("") }
    var showNotificationSettings by remember { mutableStateOf(false) }
    var incomingMessage by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    fun clearIncoming() {
        CastDooChatBridge.pendingCallId = ""
        CastDooChatBridge.pendingCallFromId = ""
        CastDooChatBridge.pendingCallFromName = ""
        CastDooChatBridge.pendingCallAction = ""
    }

    fun decline(callId: String) {
        if (callId.isBlank()) return
        busy = true
        scope.launch {
            runCatching { CastDooChatNetwork.updatePrivateCall(context, callId, "decline") }
                .onFailure { Toast.makeText(context, it.message ?: "Could not decline call", Toast.LENGTH_LONG).show() }
            clearIncoming()
            busy = false
        }
    }

    fun accept(callId: String, callerName: String) {
        if (callId.isBlank() || busy) return
        busy = true
        scope.launch {
            try {
                val profileId = CastDooChatBridge.myProfileId.ifBlank {
                    CastDooChatNetwork.registerIdentity(context)
                }
                val token = CastDooChatNetwork.currentAccessToken(context)
                val accepted = CastDooChatNetwork.updatePrivateCall(context, callId, "accept")
                if (accepted.optString("status") != "accepted") throw IllegalStateException("This call is no longer available.")
                PartyVoiceService.join(
                    context,
                    CastDooChatNetwork.BASE_URL,
                    callId,
                    profileId,
                    token,
                    CastDooChatBridge.myDisplayName.ifBlank { "CastDoo User" },
                    "Private call · $callerName"
                )
                CastDooChatBridge.activePrivateCallId = callId
                CastDooChatBridge.activePrivateCallName = callerName
                CastDooChatBridge.activePrivateCallPeerId = CastDooChatBridge.pendingCallFromId
                CastDooChatBridge.activePrivateCallStatus = "Connecting…"
                CastDooChatBridge.activeVoiceCallMinimized = false
                clearIncoming()
            } catch (error: Exception) {
                Toast.makeText(context, error.message ?: "Could not answer call", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val callId = awaitingMicForCall
        awaitingMicForCall = ""
        if (granted) accept(callId, CastDooChatBridge.pendingCallFromName.ifBlank { "CastDoo User" })
        else Toast.makeText(context, "Microphone permission is required to answer calls", Toast.LENGTH_LONG).show()
    }

    // One foreground inbox connection keeps call events live even when ChatPage is not mounted.
    LaunchedEffect(activeProvider, lifecycleOwner, CastDooChatBridge.chatPageActive) {
        if ((activeProvider == "google" || activeProvider == "supabase") && !CastDooChatBridge.chatPageActive) {
            var reconnectAttempts = 0
            var lastContactsWarmAt = 0L
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                val disconnected = CompletableDeferred<Unit>()
                val openedAt = AtomicLong(0L)
                var callSocket: okhttp3.WebSocket? = null
                try {
                    val cachedProfileId = context.getSharedPreferences("castdoo_chat_identity", android.content.Context.MODE_PRIVATE)
                        .getString("profile_id", "").orEmpty()
                    val profileId = CastDooChatBridge.myProfileId.ifBlank {
                        cachedProfileId.ifBlank { CastDooChatNetwork.registerIdentity(context) }
                    }
                    if (profileId.isNotBlank()) {
                        CastDooChatBridge.myProfileId = profileId
                        context.getSharedPreferences("castdoo_chat_identity", android.content.Context.MODE_PRIVATE)
                            .edit().putString("profile_id", profileId).apply()
                    }
                    val now = System.currentTimeMillis()
                    if (CastDooChatBridge.contacts.isEmpty() && now - lastContactsWarmAt >= 300_000L) {
                        lastContactsWarmAt = now
                        scope.launch(Dispatchers.IO) {
                            runCatching { loadCastDooChatContacts(context) }
                                .onFailure { android.util.Log.w("CastDooCalls", "Could not warm social names", it) }
                        }
                    }
                    callSocket = CastDooChatNetwork.connect(
                        context,
                        onPacket = { packet ->
                            android.os.Handler(context.mainLooper).post {
                                when (packet.optString("type")) {
                                    "envelope" -> {
                                        val kind = packet.optString("kind")
                                        if (!CastDooChatBridge.chatPageActive && (kind == "direct_message" || kind == "group_message")) {
                                            scope.launch {
                                                runCatching {
                                                    val profileId = CastDooChatBridge.myProfileId.ifBlank { CastDooChatNetwork.registerIdentity(context) }
                                                    val senderId = packet.optString("senderId")
                                                    val roomId = packet.optString("roomId").ifBlank { packet.optString("room_id") }
                                                    val targetId = if (kind == "group_message") roomId else senderId
                                                    val envelope = packet.optJSONObject("envelope") ?: JSONObject()
                                                    val message = CastDooChatCrypto.decryptFor(context, profileId, envelope)
                                                    val fallback = CastDooChatBridge.contacts.firstOrNull { it.id == senderId }?.name ?: "CastDoo User"
                                                    val sender = packet.optString("senderName").takeUnless { it.isBlank() || it == "CastDoo User" } ?: fallback
                                                    val label = if (kind == "group_message") "$sender · Group message" else sender
                                                    incomingMessage = Triple(targetId, label, message)
                                                }.onFailure { android.util.Log.w("CastDooMessages", "Could not prepare foreground message popup", it) }
                                            }
                                        }
                                    }
                                    "incoming_call" -> {
                                        CastDooChatBridge.pendingCallId = packet.optString("callId")
                                        CastDooChatBridge.pendingCallFromId = packet.optString("callerId").ifBlank { packet.optString("senderId") }
                                        CastDooChatBridge.pendingCallFromName = packet.optString("callerName").ifBlank {
                                            packet.optString("senderName", "CastDoo User")
                                        }
                                        CastDooChatBridge.pendingCallAction = ""
                                    }
                                    "call_accepted" -> {
                                        if (packet.optString("callId") == CastDooChatBridge.activePrivateCallId) {
                                            CastDooChatBridge.activePrivateCallStatus = "Call accepted · connecting…"
                                        }
                                    }
                                    "call_declined", "call_missed", "call_ended" -> {
                                        val endedId = packet.optString("callId")
                                        if (endedId.isNotBlank() && (endedId == CastDooChatBridge.activePrivateCallId || endedId == CastDooChatBridge.activeGroupCallRoomId)) {
                                            PartyVoiceService.leave(context)
                                            if (endedId == CastDooChatBridge.activePrivateCallId) {
                                                CastDooChatBridge.activePrivateCallId = ""
                                                CastDooChatBridge.activePrivateCallName = ""
                                                CastDooChatBridge.activePrivateCallPeerId = ""
                                                CastDooChatBridge.activePrivateCallStatus = ""
                                            }
                                            if (endedId == CastDooChatBridge.activeGroupCallRoomId) {
                                                CastDooChatBridge.activeGroupCallRoomId = ""
                                                CastDooChatBridge.activeGroupCallName = ""
                                            }
                                            CastDooChatBridge.activeVoiceCallMinimized = false
                                        }
                                    }
                                }
                            }
                        },
                        onConnected = { openedAt.set(System.currentTimeMillis()) },
                        onFailure = { disconnected.complete(Unit) },
                        onClosed = { disconnected.complete(Unit) }
                    )
                    disconnected.await()
                } catch (error: Exception) {
                    android.util.Log.w("CastDooCalls", "Foreground call inbox reconnecting", error)
                } finally {
                    callSocket?.close(1000, "Foreground call listener reconnect")
                }
                if (isActive) {
                    val connectedAt = openedAt.get()
                    if (connectedAt > 0L && System.currentTimeMillis() - connectedAt >= 20_000L) {
                        reconnectAttempts = 0
                    }
                    val backoff = longArrayOf(1500L, 3000L, 6000L, 12000L, 24000L, 30000L)
                    val waitMs = backoff[reconnectAttempts.coerceIn(0, backoff.lastIndex)]
                    reconnectAttempts = (reconnectAttempts + 1).coerceAtMost(backoff.lastIndex)
                    delay(waitMs)
                }
            }
            }
        }
    }

    LaunchedEffect(Unit) {
        val provider = activeProvider
        if ((provider == "google" || provider == "supabase") &&
            !NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            val prefs = context.getSharedPreferences("castdoo_notifications", android.content.Context.MODE_PRIVATE)
            val lastPrompt = prefs.getLong("permission_settings_prompt_at", 0L)
            if (System.currentTimeMillis() - lastPrompt > 24L * 60L * 60L * 1000L) {
                prefs.edit().putLong("permission_settings_prompt_at", System.currentTimeMillis()).apply()
                showNotificationSettings = true
            }
        }
    }

    LaunchedEffect(incomingMessage) {
        if (incomingMessage != null) {
            delay(6500)
            incomingMessage = null
        }
    }

    val incomingId = CastDooChatBridge.pendingCallId
    val incomingAction = CastDooChatBridge.pendingCallAction
    val callerName = CastDooChatBridge.pendingCallFromName.takeUnless { it.isBlank() || it == "CastDoo User" }
        ?: CastDooChatBridge.contacts.firstOrNull { it.id == CastDooChatBridge.pendingCallFromId }?.name
        ?: "CastDoo User"

    LaunchedEffect(incomingId, incomingAction, CastDooChatBridge.chatPageActive) {
        if (CastDooChatBridge.chatPageActive || incomingId.isBlank()) return@LaunchedEffect
        when (incomingAction) {
            "decline" -> decline(incomingId)
            "accept" -> {
                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    accept(incomingId, callerName)
                } else {
                    awaitingMicForCall = incomingId
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
    }

    if (!CastDooChatBridge.chatPageActive && incomingId.isNotBlank()) {
        CastDooIncomingCallScreen(
            name = callerName,
            busy = busy,
            onAnswer = {
                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    accept(incomingId, callerName)
                } else {
                    awaitingMicForCall = incomingId
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
            onDecline = { decline(incomingId) }
        )
    }

    incomingMessage?.let { (targetId, sender, message) ->
        if (!CastDooChatBridge.chatPageActive) {
            CastDooMessageBanner(sender, message, onDismiss = { incomingMessage = null }, onOpenChat = {
                if (sender.endsWith("· Group message")) {
                    CastDooChatBridge.pendingRoomId = targetId
                    CastDooChatBridge.pendingRoomKind = "group_message"
                } else {
                    CastDooChatBridge.openWith = ChatContact(targetId, sender)
                }
                incomingMessage = null
            })
        }
    }

    if (showNotificationSettings && incomingId.isBlank() && CastDooChatBridge.activePrivateCallId.isBlank()) {
        AlertDialog(
            onDismissRequest = { showNotificationSettings = false },
            title = { Text("Enable CastDoo notifications") },
            text = { Text("Android is currently blocking CastDoo notifications. Enable notifications so messages and incoming calls can alert you when the app is in the background.") },
            confirmButton = {
                TextButton(onClick = {
                    showNotificationSettings = false
                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    runCatching { context.startActivity(intent) }.onFailure {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
                    }
                }) { Text("Open settings") }
            },
            dismissButton = { TextButton(onClick = { showNotificationSettings = false }) { Text("Not now") } }
        )
    }

    val activeId = CastDooChatBridge.activePrivateCallId
    if (!CastDooChatBridge.chatPageActive && activeId.isNotBlank() && !CastDooChatBridge.activeVoiceCallMinimized) {
        CastDooActiveCallScreen(
            title = CastDooChatBridge.activePrivateCallName.ifBlank { "Private call" },
            status = CastDooChatBridge.activePrivateCallStatus.ifBlank { voiceState.status },
            connected = voiceState.mediaConnected,
            micOn = voiceState.micEnabled,
            speakerOn = voiceState.speakerEnabled,
            onMic = { PartyVoiceService.setMicEnabled(context, !voiceState.micEnabled) },
            onSpeaker = { PartyVoiceService.setSpeakerEnabled(context, !voiceState.speakerEnabled) },
            onEnd = {
                val callId = CastDooChatBridge.activePrivateCallId
                scope.launch { runCatching { CastDooChatNetwork.updatePrivateCall(context, callId, "end") } }
                PartyVoiceService.leave(context)
                CastDooChatBridge.activePrivateCallId = ""
                CastDooChatBridge.activePrivateCallName = ""
                CastDooChatBridge.activePrivateCallStatus = ""
                CastDooChatBridge.activePrivateCallPeerId = ""
                CastDooChatBridge.activeVoiceCallMinimized = false
            },
            onMinimize = { CastDooChatBridge.activeVoiceCallMinimized = true }
        )
    }

    val activeGroupId = CastDooChatBridge.activeGroupCallRoomId
    if (!CastDooChatBridge.chatPageActive && activeGroupId.isNotBlank() && !CastDooChatBridge.activeVoiceCallMinimized) {
        CastDooActiveCallScreen(
            title = CastDooChatBridge.activeGroupCallName.ifBlank { "Group call" },
            status = voiceState.status, connected = voiceState.mediaConnected,
            micOn = voiceState.micEnabled, speakerOn = voiceState.speakerEnabled,
            onMic = { PartyVoiceService.setMicEnabled(context, !voiceState.micEnabled) },
            onSpeaker = { PartyVoiceService.setSpeakerEnabled(context, !voiceState.speakerEnabled) },
            onEnd = {
                PartyVoiceService.leave(context)
                CastDooChatBridge.activeGroupCallRoomId = ""
                CastDooChatBridge.activeGroupCallName = ""
                CastDooChatBridge.activeVoiceCallMinimized = false
            },
            endLabel = "Leave", note = "Group voice call · up to 8 participants",
            onMinimize = { CastDooChatBridge.activeVoiceCallMinimized = true }
        )
    }

    if (CastDooChatBridge.activeVoiceCallMinimized && (activeId.isNotBlank() || activeGroupId.isNotBlank())) {
        CastDooMiniCallBanner(
            title = if (activeId.isNotBlank()) CastDooChatBridge.activePrivateCallName.ifBlank { "Private call" }
                else CastDooChatBridge.activeGroupCallName.ifBlank { "Group call" },
            status = voiceState.status,
            onResume = {
                if (activeId.isNotBlank()) {
                    val peerId = CastDooChatBridge.activePrivateCallPeerId
                    if (peerId.isNotBlank()) CastDooChatBridge.openWith = ChatContact(peerId, CastDooChatBridge.activePrivateCallName)
                } else {
                    CastDooChatBridge.pendingRoomId = activeGroupId
                    CastDooChatBridge.pendingRoomKind = "group_message"
                }
                if (CastDooChatBridge.chatPageActive) CastDooChatBridge.activeVoiceCallMinimized = false
            },
            onEnd = {
                val callId = CastDooChatBridge.activePrivateCallId
                scope.launch {
                    if (callId.isNotBlank()) runCatching { CastDooChatNetwork.updatePrivateCall(context, callId, "end") }
                    PartyVoiceService.leave(context)
                    CastDooChatBridge.activePrivateCallId = ""
                    CastDooChatBridge.activePrivateCallName = ""
                    CastDooChatBridge.activePrivateCallPeerId = ""
                    CastDooChatBridge.activeGroupCallRoomId = ""
                    CastDooChatBridge.activeGroupCallName = ""
                    CastDooChatBridge.activeVoiceCallMinimized = false
                }
            }
        )
    }
}
