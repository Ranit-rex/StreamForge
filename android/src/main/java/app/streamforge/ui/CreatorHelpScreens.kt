package app.streamforge.ui

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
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
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

private const val CASTDOO_SUPPORT_EMAIL = "riderog27@gmail.com"

@Composable
fun CastDooHelpCenter(onBack: () -> Unit = {}, onOpenRecordings: () -> Unit = {}, onOpenStudio: () -> Unit = {}) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(-1) }
    var requestingCall by remember { mutableStateOf(false) }
    var callStatus by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var languageMenu by remember { mutableStateOf(false) }
    var languageName by remember { mutableStateOf("English") }
    var languageCode by remember { mutableStateOf("en") }
    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember {
        TextToSpeech(context) { status -> ttsReady = status == TextToSpeech.SUCCESS }
    }
    DisposableEffect(tts) {
        onDispose { tts.stop(); tts.shutdown() }
    }
    val languages = listOf(
        "English" to "en", "Hindi" to "hi", "Bengali" to "bn", "Tamil" to "ta",
        "Telugu" to "te", "Marathi" to "mr", "Spanish" to "es", "French" to "fr",
        "Arabic" to "ar", "Portuguese" to "pt", "Indonesian" to "id"
    )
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
    val faqs = listOf(
        "How do I start a live stream?" to "Open Studio, choose your RTMP destination, add your server address and stream key, then tap Go Live. Keep your stream key private.",
        "How do I make a local recording?" to "Open Studio and tap Record. Choose video quality, audio and colour settings, then start your recording. You do not need a live stream destination.",
        "How do I build a Scene?" to "Open Scene. Add screen capture, camera, text, images, GIFs or video layers. Select a layer to move, resize, crop or adjust it.",
        "How do I change the output aspect ratio?" to "Use the output format selector in Studio or Scene. Stop an active stream or preview before changing the format.",
        "Where are my recordings saved?" to "Recordings are stored in CastDoo's app media folder. Use Save to gallery to copy a video into Movies / CastDoo.",
        "Why does my stream quality change?" to "Adaptive bitrate can lower the stream bitrate when network conditions become unstable. You can review quality and bitrate in Studio settings.",
        "How do I use Party?" to "Open Party to join or create a room and talk with friends. Allow microphone permission when Android asks.",
        "What does CastDoo AI do?" to "Open the floating AI button to ask for creator help, stream setup guidance and troubleshooting.",
        "How do I manage my account?" to "Open Account to review your profile, settings, friends and membership options.",
        "How do I report a problem?" to "Email riderog27@gmail.com with what happened, your device model and the approximate time of the issue."
    )
    val filteredFaqs = faqs.filter { (q, a) ->
        searchQuery.isBlank() || q.contains(searchQuery, true) || a.contains(searchQuery, true)
    }
    val translateText = filteredFaqs.firstOrNull()?.let { it.first + "\n" + it.second }
        ?: "CastDoo help and support"
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Help & Support", color = CastDooPalette.Text, fontSize = 23.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Back") }
        }
        Surface(color = CastDooPalette.Ink, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.HelpOutline, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.size(28.dp))
                Text("How can we help?", color = androidx.compose.ui.graphics.Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Search feature guides, listen to answers or translate help with Google Translate.", color = androidx.compose.ui.graphics.Color.White.copy(alpha = .78f), fontSize = 13.sp, lineHeight = 19.sp)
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
                            firebaseUser.getIdToken(false).addOnSuccessListener { result -> sendCallRequest(result.token.orEmpty()) }
                                .addOnFailureListener { requestingCall = false; callStatus = "Could not verify your account. Please email support." }
                        } else {
                            Thread {
                                val token = getCastDooSupabaseAccessToken(context).orEmpty()
                                Handler(Looper.getMainLooper()).post { sendCallRequest(token) }
                            }.start()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Outlined.Mic, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (requestingCall) "Requesting…" else "Request a support call")
                }
                if (callStatus.isNotBlank()) Text(callStatus, color = androidx.compose.ui.graphics.Color.White.copy(alpha = .82f), fontSize = 11.sp, lineHeight = 16.sp)
                Text(CASTDOO_SUPPORT_EMAIL, color = androidx.compose.ui.graphics.Color.White.copy(alpha = .72f), fontSize = 12.sp)
            }
        }
        OutlinedTextField(
            value = searchQuery, onValueChange = { searchQuery = it; expanded = -1 },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Search any CastDoo feature") },
            placeholder = { Text("Try: recording, scene, audio, live…") }
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Help language", color = CastDooPalette.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Box {
                OutlinedButton(onClick = { languageMenu = true }, contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp), modifier = Modifier.height(36.dp)) {
                    Icon(Icons.Outlined.Translate, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(languageName, fontSize = 11.sp)
                }
                DropdownMenu(expanded = languageMenu, onDismissRequest = { languageMenu = false }) {
                    languages.forEach { (name, code) ->
                        DropdownMenuItem(text = { Text(name) }, onClick = { languageName = name; languageCode = code; languageMenu = false })
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = {
                val url = "https://translate.google.com/?sl=en&tl=$languageCode&text=${Uri.encode(translateText)}&op=translate"
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            }, enabled = languageCode != "en") {
                Text("Translate", fontSize = 11.sp)
            }
        }
        if (languageCode != "en") {
            Text("Google Translate opens online with the selected help text and language.", color = CastDooPalette.Muted, fontSize = 10.sp)
        }
        Text("Feature guides & FAQs", color = CastDooPalette.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (filteredFaqs.isEmpty()) {
            Text("No matching help article. Try another keyword or email support.", color = CastDooPalette.Muted, fontSize = 12.sp)
        }
        filteredFaqs.forEachIndexed { index, item ->
            Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.clickable { expanded = if (expanded == index) -1 else index }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.first, color = CastDooPalette.Text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text(if (expanded == index) "−" else "+", color = CastDooPalette.Accent, fontSize = 20.sp)
                    }
                    if (expanded == index) {
                        Text(item.second, color = CastDooPalette.Muted, fontSize = 12.sp, lineHeight = 18.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                if (ttsReady) {
                                    tts.language = Locale.ENGLISH
                                    tts.speak(item.second, TextToSpeech.QUEUE_FLUSH, null, "castdoo-help-$index")
                                }
                            }, enabled = ttsReady) {
                                Icon(Icons.Outlined.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Listen")
                            }
                            TextButton(onClick = {
                                val url = "https://translate.google.com/?sl=en&tl=$languageCode&text=${Uri.encode(item.first + "\n" + item.second)}&op=translate"
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            }, enabled = languageCode != "en") {
                                Icon(Icons.Outlined.Translate, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Translate")
                            }
                        }
                    }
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
fun CastDooCreatorProfile(onOpenSettings: () -> Unit = {}, onOpenSubscription: () -> Unit = {}, onOpenHelp: () -> Unit = {}, onOpenCreatorProfile: (String) -> Unit = {}, onOpenCreatorSearch: () -> Unit = {}, onOpenEdit: () -> Unit = {}) {
    CastDooCreatorProfileScreen(onOpenSettings = onOpenSettings, onOpenSubscription = onOpenSubscription, onOpenHelp = onOpenHelp, onOpenCreatorProfile = onOpenCreatorProfile, onOpenCreatorSearch = onOpenCreatorSearch, onOpenEdit = onOpenEdit)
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
