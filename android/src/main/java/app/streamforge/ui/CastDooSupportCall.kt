package app.streamforge.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray
import org.webrtc.IceCandidate
import java.net.HttpURLConnection
import java.net.URL

private const val SUPPORT_CALL_API = "https://streamforge-admin-api-y6ie.onrender.com"

@Composable
fun CastDooSupportCallCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var callId by remember { mutableStateOf("") }
    var callStatus by remember { mutableStateOf("Talk to a CastDoo support admin in real time.") }
    var busy by remember { mutableStateOf(false) }
    var micEnabled by remember { mutableStateOf(true) }
    var peer by remember { mutableStateOf<SupportVoicePeer?>(null) }

    suspend fun api(path: String, method: String = "GET", payload: JSONObject? = null): JSONObject {
        val token = CastDooChatNetwork.currentAccessToken(context)
        return withContext(Dispatchers.IO) {
            val connection = (URL(SUPPORT_CALL_API + path).openConnection() as HttpURLConnection)
            try {
                connection.requestMethod = method
                connection.connectTimeout = 10000
                connection.readTimeout = 15000
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Accept", "application/json")
                if (payload != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val result = JSONObject(stream?.bufferedReader()?.use { it.readText() } ?: "{}")
                if (code !in 200..299) throw IllegalStateException(result.optString("error").ifBlank { "Support call unavailable ($code)." })
                result
            } finally { connection.disconnect() }
        }
    }

    suspend fun beginCall() {
        if (busy || callId.isNotBlank()) return
        busy = true
        callStatus = "Requesting a support admin…"
        try {
            val created = api("/api/support/calls", "POST",
                JSONObject().put("displayName", CastDooChatBridge.myDisplayName.trim().take(60)).put("topic", "CastDoo app support"))
            val id = created.optString("callId")
            if (id.isBlank()) throw IllegalStateException("Support call request did not return a call ID.")
            callId = id
            callStatus = "Preparing your microphone and secure voice connection…"
            val rtc = SupportVoicePeer(
                context,
                onIceCandidate = { candidate: IceCandidate ->
                    scope.launch {
                        runCatching {
                            api("/api/support/calls/$id/candidates", "POST",
                                JSONObject().put("candidate", candidate.sdp).put("sdpMid", candidate.sdpMid).put("sdpMLineIndex", candidate.sdpMLineIndex))
                        }
                    }
                },
                onState = { next -> Handler(Looper.getMainLooper()).post { callStatus = next } }
            )
            peer?.close()
            peer = rtc
            rtc.createOffer { sdp ->
                scope.launch {
                    runCatching { api("/api/support/calls/$id/offer", "POST", JSONObject().put("sdp", sdp)) }
                        .onSuccess { callStatus = "Calling support… keep this screen open." }
                        .onFailure { callStatus = it.message ?: "Could not start the call." }
                }
            }
        } catch (error: Exception) {
            callStatus = error.message ?: "Could not request a support call."
            peer?.close()
            peer = null
            callId = ""
        } finally { busy = false }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scope.launch { beginCall() }
        else callStatus = "Microphone permission is required for a voice support call."
    }

    fun endCall() {
        val id = callId
        if (id.isNotBlank()) scope.launch { runCatching { api("/api/support/calls/$id/end", "POST", JSONObject()) } }
        peer?.close()
        peer = null
        callId = ""
        busy = false
        callStatus = "Call ended."
    }

    DisposableEffect(Unit) {
        onDispose { peer?.close() }
    }

    LaunchedEffect(callId) {
        if (callId.isNotBlank()) {
            var appliedAnswer = ""
            val seenCandidates = mutableSetOf<String>()
            while (callId.isNotBlank()) {
                try {
                    val result = api("/api/support/calls/$callId")
                    val remoteAnswer = result.optString("answerSdp")
                    if (result.optString("status") == "accepted" && remoteAnswer.isNotBlank() && remoteAnswer != appliedAnswer) {
                        peer?.setAnswer(remoteAnswer)
                        appliedAnswer = remoteAnswer
                        callStatus = "Support admin answered · connecting audio…"
                    }
                    if (appliedAnswer.isNotBlank()) {
                        val candidates: JSONArray = result.optJSONArray("adminCandidates") ?: JSONArray()
                        for (index in 0 until candidates.length()) {
                            val item = candidates.optJSONObject(index) ?: continue
                            val candidate = item.optString("candidate")
                            val key = candidate + "|" + item.optString("sdpMid") + "|" + item.optInt("sdpMLineIndex")
                            if (candidate.isNotBlank() && seenCandidates.add(key)) {
                                peer?.addRemoteCandidate(candidate, item.optString("sdpMid"), item.optInt("sdpMLineIndex"))
                            }
                        }
                    }
                    when (result.optString("status")) {
                        "declined" -> { callStatus = "The support admin could not take this call."; peer?.close(); peer = null; callId = "" }
                        "ended" -> { callStatus = "Support call ended."; peer?.close(); peer = null; callId = "" }
                    }
                } catch (error: Exception) {
                    callStatus = error.message ?: "Connection to support was lost."
                    peer?.close()
                    peer = null
                    callId = ""
                }
                if (callId.isNotBlank()) delay(1500)
            }
        }
    }

    Surface(
        color = CastDooPalette.Surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, CastDooPalette.Rule),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Voice call with support", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(callStatus, color = CastDooPalette.Muted, fontSize = 11.sp, lineHeight = 16.sp)
            if (callId.isBlank()) {
                Button(
                    onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            scope.launch { beginCall() }
                        } else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (busy) "Connecting…" else "Start voice call") }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { micEnabled = !micEnabled; peer?.setMicEnabled(micEnabled) }, modifier = Modifier.weight(1f)) {
                        Text(if (micEnabled) "Mute mic" else "Unmute mic")
                    }
                    Button(onClick = ::endCall, modifier = Modifier.weight(1f)) { Text("End call") }
                }
            }
        }
    }
}
