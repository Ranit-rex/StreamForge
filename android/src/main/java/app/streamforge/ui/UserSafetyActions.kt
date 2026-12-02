package app.streamforge.ui

import android.os.Handler
import android.os.Looper
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val CASTDOO_SAFETY_API = "https://streamforge-admin-api-y6ie.onrender.com"

private fun sendSafetyRequest(
    path: String,
    payload: JSONObject?,
    method: String = "POST",
    callback: (Boolean, String) -> Unit
) {
    val user = FirebaseAuth.getInstance().currentUser
    if (user == null) {
        callback(false, "Sign in to use safety controls.")
        return
    }
    user.getIdToken(true).addOnSuccessListener { tokenResult ->
        val token = tokenResult.token
        if (token.isNullOrBlank()) {
            callback(false, "Could not verify your account. Please try again.")
            return@addOnSuccessListener
        }
        Thread {
            var connection: HttpURLConnection? = null
            val result = runCatching {
                connection = (URL(CASTDOO_SAFETY_API + path).openConnection() as HttpURLConnection).apply {
                    requestMethod = method
                    connectTimeout = 12000
                    readTimeout = 15000
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Accept", "application/json")
                    if (payload != null) {
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json")
                        outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                    }
                }
                val code = connection!!.responseCode
                val response = (if (code in 200..299) connection!!.inputStream else connection!!.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                val json = runCatching { JSONObject(response) }.getOrElse { JSONObject() }
                if (code !in 200..299) throw IllegalStateException(json.optString("error").ifBlank { "Request failed. Please try again." })
                json.optString("message").ifBlank { "Done." }
            }
            connection?.disconnect()
            Handler(Looper.getMainLooper()).post {
                result.onSuccess { callback(true, it) }
                    .onFailure { callback(false, it.localizedMessage ?: "Request failed. Please try again.") }
            }
        }.start()
    }.addOnFailureListener { error ->
        callback(false, error.localizedMessage ?: "Could not verify your account.")
    }
}

@Composable
fun UserSafetyActions(
    targetName: String,
    source: String,
    targetUid: String = "",
    targetMemberId: String = "",
    compact: Boolean = false,
    onBlocked: (() -> Unit)? = null
) {
    var showReport by remember(targetUid, targetMemberId) { mutableStateOf(false) }
    var showBlock by remember(targetUid, targetMemberId) { mutableStateOf(false) }
    var reason by remember(targetUid, targetMemberId) { mutableStateOf("Harassment or bullying") }
    var details by remember(targetUid, targetMemberId) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    val reasons = listOf("Harassment or bullying", "Hate or abusive content", "Spam or scam", "Inappropriate content", "Impersonation", "Other")

    if (targetUid.isBlank() && targetMemberId.isBlank()) return

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(enabled = !busy, onClick = { showReport = true }) {
            Text("Report", color = CastDooPalette.Danger, fontSize = if (compact) 11.sp else 13.sp)
        }
        TextButton(enabled = !busy, onClick = { showBlock = true }) {
            Text("Block", color = CastDooPalette.Danger, fontSize = if (compact) 11.sp else 13.sp)
        }
    }

    if (feedback.isNotBlank()) {
        Text(feedback, color = CastDooPalette.Muted, fontSize = 11.sp)
    }

    if (showReport) AlertDialog(
        onDismissRequest = { if (!busy) showReport = false },
        title = { Text("Report $targetName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Choose the reason that best describes the issue.", color = CastDooPalette.Muted, fontSize = 12.sp)
                reasons.forEach { item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = reason == item, onClick = { reason = item }, enabled = !busy)
                        Text(item, color = CastDooPalette.Text, fontSize = 13.sp)
                    }
                }
                OutlinedTextField(
                    value = details,
                    onValueChange = { details = it.take(1000) },
                    label = { Text("Additional details (optional)") },
                    minLines = 2,
                    maxLines = 4,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                val payload = JSONObject()
                    .put("targetUid", targetUid)
                    .put("targetMemberId", targetMemberId)
                    .put("targetName", targetName.take(80))
                    .put("source", source.take(40))
                    .put("reason", reason)
                    .put("details", details.trim())
                sendSafetyRequest("/api/user-safety/report", payload) { ok, message ->
                    busy = false
                    feedback = message
                    if (ok) showReport = false
                }
            }) { Text(if (busy) "Sending…" else "Submit report") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { showReport = false }) { Text("Cancel") } }
    )

    if (showBlock) AlertDialog(
        onDismissRequest = { if (!busy) showBlock = false },
        title = { Text("Block $targetName?") },
        text = { Text("You won't see this user in your CastDoo friends or party member lists where blocking is supported. You can unblock them later from your blocked users list.") },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                val payload = JSONObject()
                    .put("targetUid", targetUid)
                    .put("targetMemberId", targetMemberId)
                    .put("targetName", targetName.take(80))
                    .put("source", source.take(40))
                    .put("blocked", true)
                sendSafetyRequest("/api/user-safety/block", payload) { ok, message ->
                    busy = false
                    feedback = message
                    if (ok) {
                        showBlock = false
                        onBlocked?.invoke()
                    }
                }
            }) { Text(if (busy) "Blocking…" else "Block user", color = CastDooPalette.Danger) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { showBlock = false }) { Text("Cancel") } }
    )
}

private data class CastDooBlockedUser(val targetUid: String, val targetMemberId: String, val name: String, val source: String)

@Composable
fun BlockedUsersSection() {
    var rows by remember { mutableStateOf(emptyList<CastDooBlockedUser>()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var busyRef by remember { mutableStateOf("") }

    fun refresh() {
        loading = true
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) { loading = false; message = "Sign in to manage blocked users."; return }
        user.getIdToken(true).addOnSuccessListener { tokenResult ->
            val token = tokenResult.token
            if (token.isNullOrBlank()) { loading = false; message = "Could not verify your account."; return@addOnSuccessListener }
            Thread {
                var connection: HttpURLConnection? = null
                val result = runCatching {
                    connection = (URL(CASTDOO_SAFETY_API + "/api/user-safety/blocks").openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 12000
                        readTimeout = 15000
                        setRequestProperty("Authorization", "Bearer " + token)
                    }
                    val code = connection!!.responseCode
                    val response = (if (code in 200..299) connection!!.inputStream else connection!!.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val json = JSONObject(response)
                    if (code !in 200..299) throw IllegalStateException(json.optString("error").ifBlank { "Could not load blocked users." })
                    val array = json.optJSONArray("blocks")
                    buildList {
                        if (array != null) for (i in 0 until array.length()) {
                            val item = array.optJSONObject(i) ?: continue
                            add(CastDooBlockedUser(item.optString("targetUid"), item.optString("targetMemberId"), item.optString("targetName", "CastDoo user"), item.optString("source", "app")))
                        }
                    }
                }
                connection?.disconnect()
                Handler(Looper.getMainLooper()).post {
                    loading = false
                    result.onSuccess { rows = it; message = "" }.onFailure { message = it.localizedMessage ?: "Could not load blocked users." }
                }
            }.start()
        }.addOnFailureListener { loading = false; message = it.localizedMessage ?: "Could not verify your account." }
    }

    LaunchedEffect(Unit) { refresh() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Blocked users", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (rows.isEmpty() && !loading) Text("No blocked users.", color = CastDooPalette.Muted, fontSize = 12.sp)
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(row.name, color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(if (row.targetUid.isNotBlank()) "CastDoo account" else "Party member", color = CastDooPalette.Muted, fontSize = 11.sp)
                }
                TextButton(enabled = busyRef != row.targetUid.ifBlank { row.targetMemberId }, onClick = {
                    val ref = row.targetUid.ifBlank { row.targetMemberId }
                    busyRef = ref
                    val payload = JSONObject().put("targetUid", row.targetUid).put("targetMemberId", row.targetMemberId).put("targetName", row.name).put("source", row.source).put("blocked", false)
                    sendSafetyRequest("/api/user-safety/block", payload) { ok, resultMessage ->
                        busyRef = ""
                        message = resultMessage
                        if (ok) refresh()
                    }
                }) { Text("Unblock", color = CastDooPalette.Accent, fontSize = 12.sp) }
            }
            HorizontalDivider(color = CastDooPalette.Rule)
        }
        if (message.isNotBlank()) Text(message, color = CastDooPalette.Muted, fontSize = 11.sp)
    }
}