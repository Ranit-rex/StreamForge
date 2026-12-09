package app.streamforge.ui

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val CASTDOO_SUPPORT_EMAIL = "riderog27@gmail.com"

@Composable
fun CastDooHelpCenter(onBack: () -> Unit = {}, onOpenRecordings: () -> Unit = {}, onOpenStudio: () -> Unit = {}) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(-1) }
    var requestingCall by remember { mutableStateOf(false) }
    var callStatus by remember { mutableStateOf("") }
    fun sendCallRequest(token: String) {
        if (token.isBlank()) { requestingCall = false; callStatus = "Please sign in again and retry."; return }
        Thread {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL("https://streamforge-admin-api-y6ie.onrender.com/api/support/calls").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 8000; readTimeout = 10000
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                }
                val payload = JSONObject().put("displayName", CastDooChatBridge.myDisplayName.trim().take(60)).put("topic", "CastDoo app support")
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = JSONObject(stream?.bufferedReader()?.use { it.readText() } ?: "{}")
                val statusText = if (code in 200..299) "Your request is in the support queue. An available admin may contact you." else response.optString("error", "Could not request a support call.")
                Handler(Looper.getMainLooper()).post { requestingCall = false; callStatus = statusText }
            } catch (error: Exception) {
                Handler(Looper.getMainLooper()).post { requestingCall = false; callStatus = "Could not connect. Please email support instead." }
            } finally { connection?.disconnect() }
        }.start()
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Help center", color = CastDooPalette.Text, fontSize = 23.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Back") }
        }
        Surface(color = CastDooPalette.Ink, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.HelpOutline, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.size(28.dp))
                Text("How can we help?", color = androidx.compose.ui.graphics.Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Find quick answers or contact the CastDoo support team. Include your app version and a short description when you email us.", color = androidx.compose.ui.graphics.Color.White.copy(alpha = .78f), fontSize = 13.sp, lineHeight = 19.sp)
                Button(onClick = {
                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$CASTDOO_SUPPORT_EMAIL")).apply {
                        putExtra(Intent.EXTRA_SUBJECT, "CastDoo support")
                    }
                    runCatching { context.startActivity(intent) }
                }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Outlined.Email, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Email support")
                }
                OutlinedButton(
                    enabled = !requestingCall,
                    onClick = {
                        requestingCall = true
                        callStatus = "Sending call request…"
                        val firebaseUser = FirebaseAuth.getInstance().currentUser
                        if (firebaseUser != null) {
                            firebaseUser.getIdToken(false).addOnSuccessListener { result ->
                                sendCallRequest(result.token.orEmpty())
                            }.addOnFailureListener {
                                requestingCall = false
                                callStatus = "Could not verify your account. Please email support."
                            }
                        } else {
                            Thread {
                                val token = getCastDooSupabaseAccessToken(context).orEmpty()
                                Handler(Looper.getMainLooper()).post { sendCallRequest(token) }
                            }.start()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Outlined.Mic, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (requestingCall) "Requesting…" else "Request a support call")
                }
                if (callStatus.isNotBlank()) Text(callStatus, color = androidx.compose.ui.graphics.Color.White.copy(alpha = .82f), fontSize = 11.sp, lineHeight = 16.sp)
                Text(CASTDOO_SUPPORT_EMAIL, color = androidx.compose.ui.graphics.Color.White.copy(alpha = .72f), fontSize = 12.sp)
            }
        }
        Text("Popular help", color = CastDooPalette.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        HelpActionRow(Icons.Outlined.LiveTv, "Going live", "Set up a destination and start your stream", onOpenStudio)
        HelpActionRow(Icons.Outlined.VideoLibrary, "Saved recordings", "Play, export or remove a local recording", onOpenRecordings)
        HelpActionRow(Icons.Outlined.Settings, "Audio and video quality", "Find stream and recording controls", onOpenStudio)
        Text("Frequently asked questions", color = CastDooPalette.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        val faqs = listOf(
            "Where are my recordings saved?" to "Recordings are stored in CastDoo's app media folder. Use Save to gallery to copy a video into Movies / CastDoo.",
            "Why does my stream quality change?" to "Adaptive bitrate can lower the stream bitrate when network conditions become unstable. You can review quality and bitrate in Studio settings.",
            "Can I use CastDoo without going live?" to "Yes. Use Record in Studio to capture a local recording without starting a live stream.",
            "How do I report a problem?" to "Email riderog27@gmail.com with what happened, your device model and the approximate time of the issue."
        )
        faqs.forEachIndexed { index, item ->
            Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.clickable { expanded = if (expanded == index) -1 else index }.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.first, color = CastDooPalette.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Text(if (expanded == index) "−" else "+", color = CastDooPalette.Accent, fontSize = 20.sp)
                    }
                    if (expanded == index) Text(item.second, color = CastDooPalette.Muted, fontSize = 13.sp, lineHeight = 19.sp)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun HelpActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, onClick: () -> Unit) {
    Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(12.dp)) { Icon(icon, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.padding(10.dp).size(20.dp)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(detail, color = CastDooPalette.Muted, fontSize = 12.sp)
            }
            Text("›", color = CastDooPalette.Accent, fontSize = 23.sp)
        }
    }
}

@Composable
fun CastDooCreatorProfile(onOpenSettings: () -> Unit = {}, onOpenSubscription: () -> Unit = {}, onOpenHelp: () -> Unit = {}) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("castdoo_demo_subscription", android.content.Context.MODE_PRIVATE) }
    var plan by remember { mutableStateOf(prefs.getString("active_plan", "free") ?: "free") }
    LaunchedEffect(Unit) { plan = prefs.getString("active_plan", "free") ?: "free" }
    val display = CastDooChatBridge.myDisplayName.trim().ifBlank { "Creator" }
    var showingAccount by remember { mutableStateOf(false) }
    if (showingAccount) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = { showingAccount = false }) { Text("‹ Creator profile") }
            CastDooProfileScreen(onOpenSettings = onOpenSettings, onOpenSubscription = onOpenSubscription)
        }
        return
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Creator profile", color = CastDooPalette.Text, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Surface(color = CastDooPalette.Ink, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = CastDooPalette.Accent, shape = CircleShape, modifier = Modifier.size(58.dp)) {
                        Box(contentAlignment = Alignment.Center) { Text(display.take(1).uppercase(), color = androidx.compose.ui.graphics.Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold) }
                    }
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Text(display, color = androidx.compose.ui.graphics.Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("CastDoo creator", color = androidx.compose.ui.graphics.Color.White.copy(alpha = .72f), fontSize = 12.sp)
                    }
                    Surface(color = androidx.compose.ui.graphics.Color.White.copy(alpha = .12f), shape = RoundedCornerShape(50.dp)) {
                        Text(plan.replaceFirstChar { it.uppercase() }, Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = androidx.compose.ui.graphics.Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Text("Your creator space is ready. Set up your profile and manage your membership.", color = androidx.compose.ui.graphics.Color.White.copy(alpha = .78f), fontSize = 13.sp, lineHeight = 19.sp)
            }
        }
        Text("Creator tools", color = CastDooPalette.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        CreatorAction(Icons.Outlined.Person, "Account profile", "Personal details, friends and account settings") { showingAccount = true }
        CreatorAction(Icons.Outlined.AutoAwesome, "Membership", "View Free, Plus and Studio plans", onOpenSubscription)
        CreatorAction(Icons.Outlined.HelpOutline, "Creator help", "Guides, common questions and support", onOpenHelp)
        Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Build your creator identity", color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("Manage your account, friends, personal details and creator membership from this space.", color = CastDooPalette.Muted, fontSize = 12.sp, lineHeight = 18.sp)
            }
        }
    }
}

@Composable
private fun CreatorAction(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, onClick: () -> Unit) {
    Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(detail, color = CastDooPalette.Muted, fontSize = 12.sp)
            }
            Text("›", color = CastDooPalette.Accent, fontSize = 23.sp)
        }
    }
}
