package app.streamforge.ui

import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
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
    var supportVoiceCallId by remember { mutableStateOf("") }
    var supportVoiceStatus by remember { mutableStateOf("") }
    var supportVoiceEngine by remember { mutableStateOf<SupportVoiceEngine?>(null) }
    var supportVoiceMuted by remember { mutableStateOf(false) }
    var supportVoiceSpeaker by remember { mutableStateOf(true) }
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
                val payload = JSONObject().put("displayName", CastDooChatBridge.myDisplayName.trim().take(60)).put("topic", "CastDoo app support").put("device", Build.MANUFACTURER + " " + Build.MODEL).put("platform", "android")
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = JSONObject(stream?.bufferedReader()?.use { it.readText() } ?: "{}")
                val callId = response.optString("callId")
                val statusText = if (code in 200..299) "Calling CastDoo support…" else response.optString("error", "Could not start a support call.")
                Handler(Looper.getMainLooper()).post {
                    requestingCall = false
                    callStatus = statusText
                    if (code in 200..299 && callId.isNotBlank()) {
                        supportVoiceEngine?.close()
                        supportVoiceCallId = callId
                        supportVoiceEngine = SupportVoiceEngine(context, callId, token, false) { next ->
                            supportVoiceStatus = next
                            if (next == "Call ended" || next == "Support call was declined") {
                                supportVoiceCallId = ""
                                supportVoiceEngine = null
                            }
                        }.also { it.start() }
                    }
                }
            } catch (error: Exception) {
                Handler(Looper.getMainLooper()).post { requestingCall = false; callStatus = "Could not connect. Please email support instead." }
            } finally { connection?.disconnect() }
        }.start()
    }
    fun requestSupportCall() {
        if (requestingCall) return
        requestingCall = true
        callStatus = "Requesting a live support call…"
        val firebaseUser = FirebaseAuth.getInstance().currentUser
        if (firebaseUser != null) {
            firebaseUser.getIdToken(false).addOnSuccessListener { result -> sendCallRequest(result.token.orEmpty()) }
                .addOnFailureListener { requestingCall = false; callStatus = "Could not verify your account. Please sign in again." }
        } else {
            Thread {
                val token = getCastDooSupabaseAccessToken(context).orEmpty()
                Handler(Looper.getMainLooper()).post { sendCallRequest(token) }
            }.start()
        }
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) requestSupportCall() else callStatus = "Microphone permission is required for a live support call."
    }
    DisposableEffect(supportVoiceEngine) {
        onDispose { supportVoiceEngine?.close() }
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
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("CASTDOO CARE", color = CastDooPalette.Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                Text("Help & support", color = CastDooPalette.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = onBack) { Text("Close") }
        }

        Surface(color = CastDooPalette.Ink, shape = RoundedCornerShape(26.dp), modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("A real person when you need one.", color = androidx.compose.ui.graphics.Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 25.sp)
                    Text("Find an answer, start a live voice call or chat with our team. We’ll help you get back to creating.", color = androidx.compose.ui.graphics.Color.White.copy(alpha = .78f), fontSize = 12.sp, lineHeight = 18.sp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(color = CastDooPalette.Accent.copy(alpha = .18f), shape = RoundedCornerShape(50)) {
                            Text("CREATOR SUPPORT", color = CastDooPalette.Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                        }
                    }
                }
                Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                    Surface(color = androidx.compose.ui.graphics.Color.White.copy(alpha = .07f), shape = CircleShape, modifier = Modifier.size(98.dp)) {}
                    Surface(color = androidx.compose.ui.graphics.Color.White.copy(alpha = .10f), shape = CircleShape, modifier = Modifier.size(76.dp)) {}
                    Surface(color = CastDooPalette.Accent, shape = RoundedCornerShape(24.dp), modifier = Modifier.size(54.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.HelpOutline, contentDescription = "CastDoo support", tint = CastDooPalette.Ink, modifier = Modifier.size(30.dp))
                        }
                    }
                    Surface(color = CastDooPalette.Danger, shape = CircleShape, modifier = Modifier.size(17.dp).align(Alignment.TopEnd)) {}
                    Surface(color = CastDooPalette.AccentAlt, shape = CircleShape, modifier = Modifier.size(13.dp).align(Alignment.BottomStart)) {}
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Surface(
                color = CastDooPalette.Surface, shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, CastDooPalette.Rule),
                modifier = Modifier.weight(1f).clickable {
                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$CASTDOO_SUPPORT_EMAIL")).apply {
                        putExtra(Intent.EXTRA_SUBJECT, "CastDoo support")
                    }
                    runCatching { context.startActivity(intent) }
                }
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(color = CastDooPalette.BlueTint, shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.Outlined.Email, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.padding(10.dp).size(21.dp))
                    }
                    Text("Email us", color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("Send details and screenshots", color = CastDooPalette.Muted, fontSize = 10.sp, lineHeight = 14.sp)
                }
            }
            Surface(
                color = CastDooPalette.Surface, shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, CastDooPalette.Rule),
                modifier = Modifier.weight(1f).clickable(enabled = !requestingCall && supportVoiceCallId.isBlank()) {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        requestSupportCall()
                    } else {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.Outlined.Mic, contentDescription = null, tint = CastDooPalette.AccentAlt, modifier = Modifier.padding(10.dp).size(21.dp))
                    }
                    Text(if (requestingCall) "Requesting…" else "Call support", color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("Talk live with a CastDoo support admin", color = CastDooPalette.Muted, fontSize = 10.sp, lineHeight = 14.sp)
                }
            }
        }
        if (callStatus.isNotBlank()) {
            Surface(color = CastDooPalette.BlueTint, shape = RoundedCornerShape(13.dp), modifier = Modifier.fillMaxWidth()) {
                Text(callStatus, color = CastDooPalette.Text, fontSize = 11.sp, lineHeight = 16.sp, modifier = Modifier.padding(12.dp))
            }
        }
        if (supportVoiceCallId.isNotBlank()) {
            Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(supportVoiceStatus.ifBlank { "Connecting to CastDoo support…" }, color = CastDooPalette.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        OutlinedButton(onClick = { supportVoiceMuted = !supportVoiceMuted; supportVoiceEngine?.setMuted(supportVoiceMuted) }, modifier = Modifier.weight(1f)) { Text(if (supportVoiceMuted) "Unmute" else "Mute") }
                        OutlinedButton(onClick = { supportVoiceSpeaker = !supportVoiceSpeaker; supportVoiceEngine?.setSpeaker(supportVoiceSpeaker) }, modifier = Modifier.weight(1f)) { Text(if (supportVoiceSpeaker) "Speaker on" else "Speaker off") }
                        Button(onClick = { supportVoiceEngine?.endCall(); supportVoiceEngine = null; supportVoiceCallId = ""; supportVoiceStatus = ""; callStatus = "Support call ended." }, modifier = Modifier.weight(1f)) { Text("End call") }
                    }
                }
            }
        }

        CastDooSupportChat()

        Text("Find your answer", color = CastDooPalette.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it; expanded = -1 },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            label = { Text("Search the help library") },
            placeholder = { Text("Try “screen capture” or “audio”") }
        )

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Help language", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("English by default. Translation uses the internet.", color = CastDooPalette.Muted, fontSize = 10.sp)
            }
            Box {
                OutlinedButton(onClick = { languageMenu = true }, contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp), modifier = Modifier.height(38.dp)) {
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
        }
        if (languageCode != "en") {
            OutlinedButton(
                onClick = {
                    val url = "https://translate.google.com/?sl=en&tl=$languageCode&text=${Uri.encode(translateText)}&op=translate"
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Outlined.Translate, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(7.dp))
                Text("Translate help with Google")
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Feature guides", color = CastDooPalette.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${filteredFaqs.size} articles", color = CastDooPalette.Muted, fontSize = 10.sp)
        }
        if (filteredFaqs.isEmpty()) {
            Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Text("No article matches that search. Try another phrase or email our team.", color = CastDooPalette.Muted, fontSize = 12.sp, modifier = Modifier.padding(16.dp))
            }
        }
        filteredFaqs.forEachIndexed { index, item ->
            Surface(
                color = CastDooPalette.Surface,
                shape = RoundedCornerShape(17.dp),
                border = BorderStroke(1.dp, CastDooPalette.Rule),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    Modifier.clickable { expanded = if (expanded == index) -1 else index }.padding(15.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.first, color = CastDooPalette.Text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text(if (expanded == index) "−" else "+", color = CastDooPalette.Accent, fontSize = 21.sp)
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
                            if (languageCode != "en") {
                                TextButton(onClick = {
                                    val url = "https://translate.google.com/?sl=en&tl=$languageCode&text=${Uri.encode(item.first + "\n" + item.second)}&op=translate"
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                }) {
                                    Icon(Icons.Outlined.Translate, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Translate")
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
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
