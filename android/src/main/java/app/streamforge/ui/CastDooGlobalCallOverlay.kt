package app.streamforge.ui

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

/**
 * Activity-level incoming-call UI. It is deliberately independent of ChatPage,
 * so a user can answer a private call while browsing Studio, Scene, Party or Profile.
 */
@Composable
internal fun CastDooGlobalCallOverlay() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val voiceState by PartyVoiceService.state.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var awaitingMicForCall by remember { mutableStateOf("") }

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
                CastDooChatNetwork.updatePrivateCall(context, callId, "accept")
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
                CastDooChatBridge.activePrivateCallStatus = "Connecting…"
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

    val incomingId = CastDooChatBridge.pendingCallId
    val incomingAction = CastDooChatBridge.pendingCallAction
    val callerName = CastDooChatBridge.pendingCallFromName.ifBlank { "CastDoo User" }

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
        AlertDialog(
            onDismissRequest = { if (!busy) decline(incomingId) },
            title = { Text("Incoming CastDoo call") },
            text = { Text("$callerName is calling you. You can answer without opening Chat.") },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            accept(incomingId, callerName)
                        } else {
                            awaitingMicForCall = incomingId
                            micPermission.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                ) { Text(if (busy) "Please wait…" else "Answer") }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { decline(incomingId) }) { Text("Decline") }
            }
        )
    }

    val activeId = CastDooChatBridge.activePrivateCallId
    if (!CastDooChatBridge.chatPageActive && activeId.isNotBlank()) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Private call · ${CastDooChatBridge.activePrivateCallName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(androidx.compose.ui.unit.dp(8))) {
                    Text(CastDooChatBridge.activePrivateCallStatus.ifBlank { voiceState.status })
                    Text(if (voiceState.mediaConnected) "Audio connected" else voiceState.status)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(androidx.compose.ui.unit.dp(4))) {
                    TextButton(onClick = { PartyVoiceService.setMicEnabled(context, !voiceState.micEnabled) }) {
                        Text(if (voiceState.micEnabled) "Mute" else "Unmute")
                    }
                    TextButton(onClick = { PartyVoiceService.setSpeakerEnabled(context, !voiceState.speakerEnabled) }) {
                        Text(if (voiceState.speakerEnabled) "Speaker off" else "Speaker on")
                    }
                    TextButton(onClick = {
                        val callId = CastDooChatBridge.activePrivateCallId
                        scope.launch { runCatching { CastDooChatNetwork.updatePrivateCall(context, callId, "end") } }
                        PartyVoiceService.leave(context)
                        CastDooChatBridge.activePrivateCallId = ""
                        CastDooChatBridge.activePrivateCallName = ""
                        CastDooChatBridge.activePrivateCallStatus = ""
                    }) { Text("End") }
                }
            }
        )
    }
}
