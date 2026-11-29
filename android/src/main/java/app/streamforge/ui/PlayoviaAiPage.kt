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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.ui.focus.onFocusChanged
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
fun PlayoviaAiPage(onBack: () -> Unit, appContext: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var chatId by remember { mutableStateOf(UUID.randomUUID().toString()) }
    val deviceId = remember {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
    }
    var messages by remember {
        mutableStateOf(listOf(CastDooAiMessage("assistant",
            "Hello! I'm your Playovia AI assistant. I can help you create scenes, improve your stream, and make your studio workflow smoother.")))
    }
    var prompt by remember { mutableStateOf("") }
    var chatMode by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var customExpanded by remember { mutableStateOf(false) }
    var keyMenuExpanded by remember { mutableStateOf(false) }
    var selectedKey by remember { mutableStateOf("auto") }
    var pendingImageBase64 by remember { mutableStateOf<String?>(null) }
    var pendingImageMime by remember { mutableStateOf<String?>(null) }
    var imageError by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("Ready to help") }
    val listState = rememberLazyListState()
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val mime = context.contentResolver.getType(uri)?.lowercase()
                    require(mime == "image/jpeg" || mime == "image/png" || mime == "image/webp") {
                        "Choose a JPG, PNG, or WebP image."
                    }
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

    LaunchedEffect(messages.size, sending) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex + if (sending) 1 else 0)
    }

    val sendMessage: () -> Unit = {
        val textToSend = prompt.trim()
        if ((textToSend.isNotEmpty() || pendingImageBase64 != null) && !sending) {
            prompt = ""
            sending = true
            val history = messages
            val imageData = pendingImageBase64
            val imageMime = pendingImageMime
            pendingImageBase64 = null
            pendingImageMime = null
            imageError = null
            val displayText = (if (imageData != null) "Image attached\n" else "") + textToSend
            messages = history + CastDooAiMessage("user", displayText.ifBlank { "Please analyse this image." })
            scope.launch {
                try {
                    val result = requestPlayoviaAi(context, deviceId, chatId, appContext, history,
                        textToSend.ifBlank { "Please analyse the attached image." },
                        selectedKey, imageData, imageMime)
                    messages = messages + CastDooAiMessage("assistant", result.first, result.second)
                    status = "${result.second} · connected"
                } catch (error: Exception) {
                    messages = messages + CastDooAiMessage("assistant",
                        error.message ?: "Playovia AI is temporarily unavailable. Please try again.")
                    status = "Connection issue"
                } finally { sending = false }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFFFFF7FB), Color(0xFFF8F5FA), Color(0xFFF4F6FB))))
            .imePadding().navigationBarsPadding().padding(horizontal = 18.dp)
    ) {
        Row(Modifier.fillMaxWidth().height(58.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(onClick = onBack, color = Color.White.copy(alpha = 0.84f), shape = CircleShape,
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF0E2EC))) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color(0xFF36313A))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Playovia AI", color = Color(0xFF29232D), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).background(Color(0xFF5FC7A3), CircleShape))
                    Spacer(Modifier.width(5.dp))
                    Text(status, color = Color(0xFF8C818D), fontSize = 10.sp, maxLines = 1)
                }
            }
            Box {
                Surface(modifier = Modifier.clickable { keyMenuExpanded = true }, color = Color.White,
                    shape = RoundedCornerShape(50), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEFE0EB))) {
                    Row(Modifier.padding(horizontal = 11.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(when {
                            selectedKey == "auto" -> "Auto"
                            selectedKey.startsWith("groq:") -> "Groq ${selectedKey.substringAfter(":")}"
                            selectedKey.startsWith("openrouter:") -> "Router ${selectedKey.substringAfter(":")}"
                            else -> "Gemini ${selectedKey.substringAfter(":")}"
                        }, color = Color(0xFF59465B), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        Icon(Icons.Default.ExpandMore, contentDescription = "Select provider key",
                            tint = Color(0xFFC45C9D), modifier = Modifier.size(16.dp))
                    }
                }
                DropdownMenu(expanded = keyMenuExpanded, onDismissRequest = { keyMenuExpanded = false }) {
                    DropdownMenuItem(text = { Text("Smart Auto · recommended") }, onClick = { selectedKey = "auto"; keyMenuExpanded = false })
                    HorizontalDivider(color = Color(0xFFF0E5ED))
                    (1..10).forEach { slot -> DropdownMenuItem(text = { Text("Groq · Key $slot") },
                        onClick = { selectedKey = "groq:$slot"; keyMenuExpanded = false }) }
                    HorizontalDivider(color = Color(0xFFF0E5ED))
                    (1..3).forEach { slot -> DropdownMenuItem(text = { Text("Router · Key $slot") },
                        onClick = { selectedKey = "openrouter:$slot"; keyMenuExpanded = false }) }
                    HorizontalDivider(color = Color(0xFFF0E5ED))
                    (1..3).forEach { slot -> DropdownMenuItem(text = { Text("Gemini · Key $slot") },
                        onClick = { selectedKey = "gemini:$slot"; keyMenuExpanded = false }) }
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("YOUR AI STUDIO", color = Color(0xFFB36A9B), fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.6.sp)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { customExpanded = !customExpanded }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                Text(if (customExpanded) "Hide custom key" else "Custom key", color = Color(0xFF98728F), fontSize = 10.sp)
            }
            TextButton(onClick = {
                chatId = UUID.randomUUID().toString()
                messages = listOf(CastDooAiMessage("assistant", "A fresh conversation, just for you. What shall we work on?"))
                prompt = ""
                chatMode = false
                status = "Ready to help"
                customExpanded = false
            }, enabled = !sending, contentPadding = PaddingValues(start = 4.dp, end = 0.dp, top = 0.dp, bottom = 0.dp)) {
                Text("＋ New", color = Color(0xFFB64E91), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (customExpanded) {
            Surface(Modifier.fillMaxWidth().padding(bottom = 8.dp), color = Color.White.copy(alpha = 0.92f),
                shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF0E0EA))) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Custom provider key", color = Color(0xFF3D3340), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text("Use your own key for a custom request. Your saved key stays in the app's secure settings.",
                        color = Color(0xFF958996), fontSize = 10.sp)
                    AiAssistantPanel()
                }
            }
        }

        if (!chatMode && messages.size <= 1) {
            Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                PlayoviaAiOrb(Modifier.size(184.dp))
                Spacer(Modifier.height(12.dp))
                Text("A smarter way to create", color = Color(0xFF332B36), fontSize = 22.sp,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Text("Your creative assistant for every stream, scene and idea.", color = Color(0xFF8D808E),
                    fontSize = 12.sp, textAlign = TextAlign.Center, lineHeight = 18.sp)
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Create a scene", "Improve my stream").forEach { suggestion ->
                        Surface(onClick = { prompt = suggestion }, color = Color.White.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(50), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF0DFEA))) {
                            Text(suggestion, Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                color = Color(0xFF775C75), fontSize = 10.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        } else {
            LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(top = 8.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                if (messages.size <= 1) item {
                    Column(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        PlayoviaAiOrb(Modifier.size(88.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("What shall we create?", color = Color(0xFF514453), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text("Type a message below to start chatting.", color = Color(0xFF9A8B99), fontSize = 11.sp)
                    }
                }
                itemsIndexed(messages) { _, message ->
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = if (message.role == "user") Arrangement.End else Arrangement.Start,
                        verticalAlignment = Alignment.Bottom) {
                        if (message.role != "user") {
                            Surface(color = Color.White, shape = CircleShape,
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF1DCEB))) {
                                Text("✦", Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                                    color = Color(0xFFC75B9F), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(7.dp))
                        }
                        Surface(Modifier.widthIn(max = 310.dp),
                            color = if (message.role == "user") Color(0xFFE9B8D8) else Color.White.copy(alpha = 0.96f),
                            shape = RoundedCornerShape(topStart = 19.dp, topEnd = 19.dp,
                                bottomStart = if (message.role == "user") 19.dp else 6.dp,
                                bottomEnd = if (message.role == "user") 6.dp else 19.dp),
                            shadowElevation = if (message.role == "user") 0.dp else 2.dp,
                            border = if (message.role == "user") null else androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF3E8F0))) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                                Text(message.text, color = Color(0xFF39313B), fontSize = 13.sp, lineHeight = 20.sp)
                                if (message.role != "user") {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { clipboard.setText(AnnotatedString(message.text)) },
                                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
                                            Text("COPY", color = Color(0xFFAA91A6), fontSize = 9.sp)
                                        }
                                        val directLink = Regex("https?://[^\\\\s<>]+").find(message.text)?.value?.trimEnd('.', ')', ']', ',')
                                        if (!directLink.isNullOrBlank()) {
                                            TextButton(onClick = { clipboard.setText(AnnotatedString(directLink)) },
                                                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
                                                Text("COPY LINK", color = Color(0xFFAA91A6), fontSize = 9.sp)
                                            }
                                            TextButton(onClick = {
                                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(directLink))) }
                                            }, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)) {
                                                Text("OPEN", color = Color(0xFFC45C9D), fontSize = 9.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (sending) item {
                    Surface(color = Color.White, shape = RoundedCornerShape(18.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF3E8F0))) {
                        Text("Thinking…", Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            color = Color(0xFF987E94), fontSize = 11.sp)
                    }
                }
            }
        }

        if (pendingImageBase64 != null || imageError != null) {
            Row(Modifier.fillMaxWidth().padding(bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(imageError ?: "Image attached · ready for analysis",
                    color = if (imageError != null) Color(0xFFCE5479) else Color(0xFF8E7189),
                    fontSize = 10.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { pendingImageBase64 = null; pendingImageMime = null; imageError = null }) {
                    Text("REMOVE", color = Color(0xFFBD659A), fontSize = 9.sp)
                }
            }
        }

        Surface(Modifier.fillMaxWidth().padding(top = 7.dp, bottom = 7.dp), color = Color.White,
            shape = RoundedCornerShape(30.dp), shadowElevation = 8.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF0E2EC))) {
            Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 58.dp).padding(horizontal = 8.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Surface(onClick = { imagePicker.launch("image/*") }, enabled = !sending,
                    color = Color(0xFFFFF1F8), shape = CircleShape) {
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        Text("＋", color = Color(0xFFC45C9D), fontSize = 24.sp, fontWeight = FontWeight.Light)
                    }
                }
                BasicTextField(value = prompt, onValueChange = { value -> prompt = value.take(1200); if (value.isNotBlank()) chatMode = true },
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp).onFocusChanged { if (it.isFocused) chatMode = true },
                    textStyle = TextStyle(color = Color(0xFF39313B), fontSize = 13.sp, lineHeight = 18.sp),
                    cursorBrush = Brush.verticalGradient(listOf(Color(0xFFCE70AB), Color(0xFF8B83D8))),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default), maxLines = 4,
                    decorationBox = { innerTextField ->
                        Box {
                            if (prompt.isEmpty()) Text("Ask me anything…", color = Color(0xFFB3A6B1), fontSize = 13.sp)
                            innerTextField()
                        }
                    })
                Surface(onClick = sendMessage, enabled = (prompt.isNotBlank() || pendingImageBase64 != null) && !sending,
                    color = if ((prompt.isNotBlank() || pendingImageBase64 != null) && !sending) Color(0xFFC85FA2) else Color(0xFFE9E1E8),
                    shape = CircleShape) {
                    Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                        if (sending) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                        else Icon(Icons.Default.Send, contentDescription = "Send message",
                            tint = if (prompt.isNotBlank() || pendingImageBase64 != null) Color.White else Color(0xFFB7AAB6),
                            modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        Text("Playovia AI · Your ideas, in motion", Modifier.fillMaxWidth().padding(bottom = 5.dp),
            color = Color(0xFFB4A5B2), fontSize = 9.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun PlayoviaAiOrb(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(brush = Brush.radialGradient(
                listOf(Color(0x66F4A7D4), Color(0x22B5B5F3), Color.Transparent),
                center = center, radius = size.minDimension * 0.49f),
                radius = size.minDimension * 0.49f, center = center)
            drawCircle(brush = Brush.linearGradient(
                listOf(Color(0xFFF5B4DC), Color(0xFFC8B9F4), Color(0xFF8EDCE5))),
                radius = size.minDimension * 0.31f, center = center)
            drawCircle(brush = Brush.radialGradient(
                listOf(Color(0xFFFFFDFE), Color(0xFFEBD6F3), Color(0xFFCEB2E8)),
                center = Offset(center.x - size.width * 0.09f, center.y - size.height * 0.11f),
                radius = size.minDimension * 0.30f),
                radius = size.minDimension * 0.275f,
                center = Offset(center.x - size.width * 0.025f, center.y - size.height * 0.025f))
            drawCircle(Color.White.copy(alpha = 0.88f), size.minDimension * 0.045f,
                Offset(center.x - size.width * 0.13f, center.y - size.height * 0.16f))
            drawCircle(Color(0xFF8DE1E7).copy(alpha = 0.72f), size.minDimension * 0.035f,
                Offset(center.x + size.width * 0.19f, center.y + size.height * 0.13f))
        }
    }
}

private suspend fun requestPlayoviaAi(
    context: Context,
    deviceId: String,
    chatId: String,
    appContext: String,
    history: List<CastDooAiMessage>,
    message: String,
    selectedKey: String,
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
    val keyParts = selectedKey.split(":")
    val selectedProvider = if (selectedKey == "auto") "auto" else keyParts.first()
    val selectedSlot = if (selectedKey == "auto") "auto" else keyParts.getOrNull(1) ?: "1"
    val body = JSONObject()
        .put("message", message.take(1200))
        .put("history", payloadHistory)
        .put("provider", selectedProvider)
        .put("keySlot", selectedSlot)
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
