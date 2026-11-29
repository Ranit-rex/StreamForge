package app.streamforge.ui

import android.content.Context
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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

private const val PLAYOVIA_AI_CHAT_URL = "https://playovia-ai.onrender.com/api/chat"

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
    val chatId = remember { UUID.randomUUID().toString() }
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
    var status by remember { mutableStateOf("Smart Auto · ready") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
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
            Surface(color = CastDooPalette.BlueTint, shape = CircleShape) {
                Text("AUTO", Modifier.padding(horizontal = 11.dp, vertical = 7.dp), color = CastDooPalette.Accent, fontSize = 9.sp, fontWeight = FontWeight.Black)
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth().animateContentSize(),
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

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("CHAT", color = CastDooPalette.Text, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            Text(status, color = CastDooPalette.Muted, fontSize = 9.sp)
            TextButton(
                onClick = {
                    messages = listOf(CastDooAiMessage("assistant", "New chat started. What would you like help with?"))
                    status = "Smart Auto · ready"
                },
                enabled = !sending
            ) { Text("NEW CHAT", fontSize = 10.sp) }
        }

        Surface(
            modifier = Modifier.fillMaxWidth().heightIn(min = 260.dp, max = 430.dp),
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

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it.take(1200) },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Message Playovia AI…") },
                minLines = 1,
                maxLines = 4,
                shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (prompt.isNotBlank() && !sending) {
                        val textToSend = prompt.trim()
                        prompt = ""
                        sendPlayoviaMessage(context, deviceId, chatId, appContext, messages, textToSend) { result, provider ->
                            messages = messages + CastDooAiMessage("user", textToSend) + CastDooAiMessage("assistant", result, provider)
                            status = provider + " · connected"
                        }
                    }
                })
            )
            FilledIconButton(
                onClick = {
                    val textToSend = prompt.trim()
                    if (textToSend.isNotEmpty() && !sending) {
                        prompt = ""
                        sending = true
                        val history = messages
                        scope.launch {
                            try {
                                val result = requestPlayoviaAi(context, deviceId, chatId, appContext, history, textToSend)
                                messages = history + CastDooAiMessage("user", textToSend) + CastDooAiMessage("assistant", result.first, result.second)
                                status = result.second + " · connected"
                            } catch (error: Exception) {
                                messages = history + CastDooAiMessage("user", textToSend) + CastDooAiMessage(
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
                enabled = prompt.isNotBlank() && !sending,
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

private fun sendPlayoviaMessage(
    context: Context,
    deviceId: String,
    chatId: String,
    appContext: String,
    history: List<CastDooAiMessage>,
    message: String,
    onResult: (String, String) -> Unit
) {
    // Kept for keyboard-send parity; the visible send action owns the coroutine lifecycle.
}

private suspend fun requestPlayoviaAi(
    context: Context,
    deviceId: String,
    chatId: String,
    appContext: String,
    history: List<CastDooAiMessage>,
    message: String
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
