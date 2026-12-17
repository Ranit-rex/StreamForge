package app.streamforge.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private const val CASTDOO_SUPPORT_API = "https://streamforge-admin-api-y6ie.onrender.com"

@Composable
fun CastDooSupportChat() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("streamforge_studio", 0) }
    var conversationId by remember { mutableStateOf(prefs.getString("support_chat_id", "").orEmpty()) }
    var messages by remember { mutableStateOf(emptyList<JSONObject>()) }
    var draft by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Send a message and our team will reply here.") }
    var sending by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf(false) }

    suspend fun supportRequest(path: String, method: String = "GET", payload: JSONObject? = null): JSONObject {
        val token = CastDooChatNetwork.currentAccessToken(context)
        return withContext(Dispatchers.IO) {
            val connection = (URL(CASTDOO_SUPPORT_API + path).openConnection() as HttpURLConnection)
            try {
                connection.requestMethod = method
                connection.connectTimeout = 8000
                connection.readTimeout = 12000
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Accept", "application/json")
                if (payload != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = JSONObject(stream?.bufferedReader()?.use { it.readText() } ?: "{}")
                if (code !in 200..299) throw IllegalStateException(response.optString("error", "Support request failed."))
                response
            } finally {
                connection.disconnect()
            }
        }
    }

    suspend fun openConversation() {
        if (conversationId.isNotBlank() || opening) return
        opening = true
        try {
            val response = supportRequest(
                "/api/support/conversations",
                "POST",
                JSONObject().put("displayName", CastDooChatBridge.myDisplayName.trim().take(60))
                    .put("platform", "android")
                    .put("device", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
            )
            val conversation = response.optJSONObject("conversation")
            val id = conversation?.optString("id").orEmpty()
            if (id.isBlank()) throw IllegalStateException("Support chat could not be opened.")
            conversationId = id
            prefs.edit().putString("support_chat_id", id).apply()
            status = "Connected to CastDoo support."
        } finally {
            opening = false
        }
    }

    suspend fun refreshMessages() {
        if (conversationId.isBlank()) return
        val encoded = URLEncoder.encode(conversationId, "UTF-8")
        val response = supportRequest("/api/support/conversations/$encoded/messages")
        val rows = response.optJSONArray("messages") ?: JSONArray()
        messages = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
        status = if (response.optString("status") == "closed") "This conversation is closed." else "Replies refresh automatically."
    }

    LaunchedEffect(Unit) {
        try {
            openConversation()
            while (true) {
                refreshMessages()
                delay(4000)
            }
        } catch (error: Exception) {
            status = error.message ?: "Support chat is temporarily unavailable."
        }
    }

    Surface(
        color = CastDooPalette.Surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, CastDooPalette.Rule),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("Chat with CastDoo Support", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(status, color = CastDooPalette.Muted, fontSize = 11.sp)
            if (messages.isNotEmpty()) {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 230.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    messages.forEach { item ->
                        val fromSupport = item.optString("sender") == "admin"
                        Surface(
                            color = if (fromSupport) CastDooPalette.BlueTint else CastDooPalette.LavenderTint,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(if (fromSupport) "CastDoo Support" else "You", color = CastDooPalette.Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text(item.optString("message"), color = CastDooPalette.Text, fontSize = 12.sp, lineHeight = 17.sp)
                            }
                        }
                    }
                }
            }
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(4000) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 4,
                placeholder = { Text("Describe what you need help with…") },
                shape = RoundedCornerShape(13.dp)
            )
            Button(
                onClick = {
                    val text = draft.trim()
                    if (text.isNotBlank() && !sending) scope.launch {
                        sending = true
                        status = "Sending message…"
                        try {
                            openConversation()
                            val encoded = URLEncoder.encode(conversationId, "UTF-8")
                            supportRequest(
                                "/api/support/conversations/$encoded/messages",
                                "POST",
                                JSONObject().put("message", text)
                            )
                            draft = ""
                            refreshMessages()
                        } catch (error: Exception) {
                            status = error.message ?: "Could not send the message."
                        } finally {
                            sending = false
                        }
                    }
                },
                enabled = draft.isNotBlank() && !sending && !opening,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (sending) "Sending…" else "Send message") }
        }
    }
}
