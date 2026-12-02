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
                    requestMethod = "POST"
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
