package app.streamforge.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

private const val PLAYOVIA_AI_CHAT_URL = "https://streamforge-cloudflare-voice.mranit66.workers.dev/api/ai/chat"

private data class CastDooAiMessage(
    val role: String,
    val text: String,
    val assistantName: String = "Playovia AI"
)

@Composable
fun PlayoviaAiPage(
    onBack: () -> Unit,
    appContext: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var chatId by remember { mutableStateOf(UUID.randomUUID().toString()) }
    val deviceId = remember {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
    }
    var messages by remember {
        mutableStateOf(
            listOf(
                CastDooAiMessage(
                    "assistant",
                    "Hey! I'm Playovia AI inside CastDoo. Ask me about streaming, scenes, recording, audio, or app settings."
                )
            )
        )
    }
    var prompt by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var customExpanded by remember { mutableStateOf(false) }
    var pendingImageBase64 by remember { mutableStateOf<String?>(null) }
    var pendingImageMime by remember { mutableStateOf<String?>(null) }
    var imageError by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("Smart Auto · ready") }
    val listState = rememberLazyListState()
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        val mime = context.contentResolver.getType(uri)?.lowercase()
                        require(mime == "image/jpeg" || mime == "image/png" || mime == "image/webp") { "Choose a JPG, PNG, or WebP image." }
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: throw IllegalStateException("Could not read this image.")
                        require(bytes.size <= 1_700_000) { "Image is too large. Choose an image under 1.7 MB." }
                        Base64.encodeToString(bytes, Base64.NO_WRAP) to mime!!
                    }
                }.onSuccess { encoded ->
                    pendingImageBase64 = encoded.first
                    pendingImageMime = encoded.second
                    imageError = null
                }.onFailure { imageError = it.message ?: "Could not attach image." }
            }
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = CastDooPalette.Text)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("PLAYOVIA AI", color = CastDooPalette.Accent, fontSize = 10.sp, fontWeight = FontWeight.Black)
                Text("Your CastDoo assistant", color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = {
                val transcript = messages.joinToString("\\n\\n") { (if (it.role == "user") "You" else it.assistantName) + ": " + it.text }
                val shareIntent = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "CastDoo · Playovia AI\\n\\n" + transcript)
                context.startActivity(Intent.createChooser(shareIntent, "Share AI chat"))
            }) { Text("SHARE", fontSize = 10.sp) }
        }

        Surface(
            modifier = Modifier.fillMaxWidth().animateContentSize().padding(top = 8.dp),
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(18.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule)
        ) {
            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth().clickable { customExpanded = !customExpanded },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(color = CastDooPalette.BlueTint, shape = RoundedCornerShape(10.dp)) {
                        Text("⌘", Modifier.padding(horizontal = 10.dp, vertical = 8.dp), color = CastDooPalette.Accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Custom AI model", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("Use your own provider key and model", color = CastDooPalette.Muted, fontSize = 10.sp)
                    }
                    Icon(
                        if (customExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (customExpanded) "Collapse" else "Expand",
                        tint = CastDooPalette.Muted
                    )
                }
                if (customExpanded) {
                    HorizontalDivider(color = CastDooPalette.Rule)
                    Text(
                        "Your custom key stays encrypted on this device. Custom chats connect directly to the provider you choose; Playovia's server keys are never stored in the APK.",
                        color = CastDooPalette.Muted,
                        fontSize = 10.sp
                    )
                    AiAssistantPanel()
                }
            }
        }

        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("CHAT", color = CastDooPalette.Text, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            Text(status, color = CastDooPalette.Muted, fontSize = 9.sp)
            TextButton(
                onClick = {
                    chatId = UUID.randomUUID().toString()
                    messages = listOf(CastDooAiMessage("assistant", "New chat started. What would you like help with?"))
                    status = "Smart Auto · ready"
                },
                enabled = !sending
            ) { Text("NEW CHAT", fontSize = 10.sp) }
        }

        Surface(
            modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp),
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(20.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(messages) { _, message ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (message.role == "user") Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            modifier = Modifier.widthIn(max = 310.dp),
                            color = if (message.role == "user") CastDooPalette.BlueTint else CastDooPalette.SurfaceRaised,
                            shape = RoundedCornerShape(
                                topStart = 16.dp, topEnd = 16.dp,
                                bottomStart = if (message.role == "user") 16.dp else 5.dp,
                                bottomEnd = if (message.role == "user") 5.dp else 16.dp
                            )
                        ) {
                            Column(Modifier.padding(horizontal = 13.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (message.role != "user") {
                                    Text(message.assistantName.uppercase(), color = CastDooPalette.Accent, fontSize = 8.sp, fontWeight = FontWeight.Black)
                                }
                                Text(message.text, color = CastDooPalette.Text, fontSize = 13.sp, lineHeight = 19.sp)
                                if (message.role != "user") {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(
                                            onClick = { clipboard.setText(AnnotatedString(message.text)) },
                                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                                        ) { Text("COPY", color = CastDooPalette.Muted, fontSize = 9.sp) }
                                        val directLink = Regex("https?://[^\\\\s<>]+").find(message.text)?.value?.trimEnd('.', ')', ']', ',')
                                        if (!directLink.isNullOrBlank()) {
                                            TextButton(
                                                onClick = { clipboard.setText(AnnotatedString(directLink)) },
                                                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                                            ) { Text("COPY LINK", color = CastDooPalette.Muted, fontSize = 9.sp) }
                                            TextButton(
                                                onClick = {
                                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(directLink))) }
                                                },
                                                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                                            ) { Text("OPEN LINK", color = CastDooPalette.Accent, fontSize = 9.sp) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (sending) {
                    item {
                        Surface(color = CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(14.dp)) {
                            Text("Playovia AI is thinking…", Modifier.padding(horizontal = 13.dp, vertical = 10.dp), color = CastDooPalette.Muted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        if (pendingImageBase64 != null || imageError != null) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(imageError ?: "Image attached · ready for analysis",
                    color = if (imageError != null) Color(0xFFFF8A80) else CastDooPalette.Muted,
                    fontSize = 10.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { pendingImageBase64 = null; pendingImageMime = null; imageError = null }) {
                    Text("REMOVE", fontSize = 9.sp)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = { imagePicker.launch("image/*") },
                enabled = !sending,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                shape = RoundedCornerShape(16.dp)
            ) { Text("＋", fontSize = 17.sp) }
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it.take(1200) },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Message Playovia AI…") },
                minLines = 1,
                maxLines = 4,
                shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default)
            )
            FilledIconButton(
                onClick = {
                    val textToSend = prompt.trim()
                    if ((textToSend.isNotEmpty() || pendingImageBase64 != null) && !sending) {
                        prompt = ""
                        sending = true
                        val history = messages
                        val imageData = pendingImageBase64
                        val imageMime = pendingImageMime
                        pendingImageBase64 = null
                        pendingImageMime = null
                        val displayText = (if (imageData != null) "🖼 Image attached\n" else "") + textToSend
                        messages = history + CastDooAiMessage("user", displayText.ifBlank { "Please analyse this image." })
                        scope.launch {
                            try {
                                val result = requestPlayoviaAi(context, deviceId, chatId, appContext, history, textToSend.ifBlank { "Please analyse the attached image." }, imageData, imageMime)
                                messages = messages + CastDooAiMessage("assistant", result.first, result.second)
                                status = result.second + " · connected"
                            } catch (error: Exception) {
                                messages = messages + CastDooAiMessage(
                                    "assistant",
                                    error.message ?: "Playovia AI is temporarily unavailable. Please try again."
                                )
                                status = "Connection issue"
                            } finally {
                                sending = false
                            }
                        }
                    }
                },
                enabled = (prompt.isNotBlank() || pendingImageBase64 != null) && !sending,
                modifier = Modifier.size(52.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = CastDooPalette.Accent,
                    contentColor = Color.White,
                    disabledContainerColor = CastDooPalette.SurfaceRaised,
                    disabledContentColor = CastDooPalette.Muted
                )
            ) {
                Icon(Icons.Default.Send, contentDescription = "Send")
            }
        }
        Text(
            "Playovia Smart Auto routes requests across its available models. Usage limits help protect provider credits.",
            color = CastDooPalette.Muted,
            fontSize = 9.sp
        )
    }
}

private suspend fun requestPlayoviaAi(
    context: Context,
    deviceId: String,
    chatId: String,
    appContext: String,
    history: List<CastDooAiMessage>,
    message: String,
    imageData: String? = null,
    imageMime: String? = null
): Pair<String, String> = withContext(Dispatchers.IO) {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val network = connectivity?.activeNetwork
    val capabilities = network?.let { connectivity.getNetworkCapabilities(it) }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
        (capabilities == null || !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
    ) {
        throw IllegalStateException("You're offline. Connect to the internet and try again.")
    }

    val payloadHistory = JSONArray()
    history.takeLast(6).forEach { item ->
        payloadHistory.put(JSONObject().put("role", item.role).put("text", item.text.take(1600)))
    }
    val body = JSONObject()
        .put("message", message.take(1200))
        .put("history", payloadHistory)
        .put("provider", "auto")
        .put("chatId", chatId)
        .put("clientApp", "castdoo")
        .put("clientContext", appContext.take(500))
        .put("deviceId", deviceId)
        .put("requestId", UUID.randomUUID().toString())
    if (!imageData.isNullOrBlank() && !imageMime.isNullOrBlank()) {
        body.put("image", JSONObject().put("data", imageData).put("mimeType", imageMime))
    }

    val connection = URL(PLAYOVIA_AI_CHAT_URL).openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "POST"
        connection.connectTimeout = 15000
        connection.readTimeout = 45000
        connection.doOutput = true
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        connection.setRequestProperty("X-CastDoo-Client", "android")
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val responseText = (if (code in 200..299) connection.inputStream else connection.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        val response = runCatching { JSONObject(responseText) }.getOrElse { JSONObject() }
        if (code !in 200..299) {
            val messageText = response.optString("error").ifBlank {
                when (code) {
                    429 -> "Playovia AI is busy. Please wait a little before sending another message."
                    503 -> "Playovia AI is temporarily unavailable. Please try again later."
                    else -> "Playovia AI couldn't complete that request. Please try again."
                }
            }
            throw IllegalStateException(messageText)
        }
        val reply = response.optString("reply").trim()
        if (reply.isBlank()) throw IllegalStateException("Playovia AI returned an empty response. Please try again.")
        reply to response.optString("assistantName").ifBlank { "Playovia AI" }
    } finally {
        connection.disconnect()
    }
}
