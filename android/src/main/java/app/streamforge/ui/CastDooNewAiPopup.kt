package app.streamforge.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.compose.foundation.clickable
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloat
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalFocusManager
import android.content.Intent
import android.speech.tts.TextToSpeech
import java.util.Locale
import android.net.Uri
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONArray
import org.json.JSONObject

private fun chatLines(chats: JSONObject, id: String): List<String> {
    val array = chats.optJSONObject(id)?.optJSONArray("notes") ?: return emptyList()
    return List(array.length()) { array.optString(it) }
}

private const val NewAiName = "CastDoo AI"

private data class NewAiMenuItem(val label: String, val icon: ImageVector)

private val NewAiPrimary = setOf("Commands", "Automations", "Projects")

private val NewAiMenu = listOf(
    NewAiMenuItem("Commands", CreatorIcons.TerminalWindow),
    NewAiMenuItem("Automations", CreatorIcons.Lightning),
    NewAiMenuItem("Projects", CreatorIcons.FolderOpen),
    NewAiMenuItem("Usage & limits", CreatorIcons.ChartBar),
    NewAiMenuItem("Memory", CreatorIcons.Bookmark),
    NewAiMenuItem("AI instructions", CreatorIcons.SlidersHorizontal),
    NewAiMenuItem("Upcoming", CreatorIcons.Clock),
    NewAiMenuItem("Connections", CreatorIcons.Link),
    NewAiMenuItem("Shared links", CreatorIcons.Share),
    NewAiMenuItem("Tools", CreatorIcons.SlidersHorizontal),
)

@Composable
internal fun CastDooNewAiPopup(
    black: Boolean,
    onBlack: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    execute: (List<CreatorAction>) -> String
) {
    val haptics = LocalHapticFeedback.current
    val firstName = remember { CastDooMyProfile.name.trim().substringBefore(' ') }
    val initials = remember {
        CastDooMyProfile.name.trim().split(' ').filter { it.isNotBlank() }.take(2)
            .joinToString("") { it.take(1).uppercase() }.ifBlank { "CD" }
    }
    val context = LocalContext.current
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val uid = FirebaseAuth.getInstance().currentUser?.uid
    val prefs = remember(uid) { context.getSharedPreferences("creator_notes_${uid ?: "guest"}", 0) }
    var data by remember(prefs) { mutableStateOf(JSONObject(prefs.getString("workspace", "{}") ?: "{}")) }
    var settingsOpen by remember { mutableStateOf(false) }
    var current by remember(prefs) { mutableStateOf(data.optString("active")) }
    var draft by remember(prefs) { mutableStateOf(data.optString("draft")) }
    var drawerOpen by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf("") }
    var input by remember(panel) { mutableStateOf(if (panel == "AI instructions") prefs.getString("ai_instructions", "") ?: "" else "") }
    var toast by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    // JSON parsing and sorting must not run again on every keystroke, animation
    // frame, streaming token, or speech-recognition partial result.
    val chats = remember(data) { data.optJSONObject("chats") ?: JSONObject() }
    // save() replaces data but can reuse the mutable chats object.
    // Invalidate both snapshots on each workspace save, including async replies.
    val recents = remember(data) {
        chats.keys().asSequence()
            .sortedByDescending { chats.optJSONObject(it)?.optLong("time") ?: 0L }
            .toList()
    }
    val messages = remember(data, current) {
        val array = chats.optJSONObject(current)?.optJSONArray("notes")
        if (array == null) emptyList() else List(array.length()) { array.optString(it) }
    }
    fun save(change: (JSONObject) -> Unit) {
        val next = JSONObject(data.toString())
        change(next)
        next.put("active", current).put("draft", draft)
        prefs.edit().putString("workspace", next.toString()).apply()
        data = next
    }
    androidx.compose.runtime.DisposableEffect(prefs) {
        onDispose { prefs.edit().putString("workspace", data.put("draft", draft).toString()).apply() }
    }
    fun openChat(id: String = "") {
        if (prefs.getString("controlMode", "Chat") == "Agent") return
        val drafts = data.optJSONObject("drafts") ?: JSONObject()
        drafts.put(current, draft)
        data.put("drafts", drafts)
        current = id
        draft = drafts.optString(id)
        drawerOpen = false
        panel = ""
        save {}
    }
    val focus = LocalFocusManager.current
    var mode by remember(prefs) { mutableStateOf(prefs.getString("controlMode", "Chat") ?: "Chat") }
    // Opening the keyboard always jumps to the latest chat in every mode.
    // Keep following new messages while the keyboard is open.
    LaunchedEffect(mode) { if (mode == "Agent" && current != "ping_permanent_conversation") { current = "ping_permanent_conversation"; save {} } }
    var pending by remember { mutableStateOf<Pair<String, List<CreatorAction>>?>(null) }
    // Explicit per-category approvals; user can revoke them from the review screen.
    var alwaysAllowedActions by remember(prefs) {
        mutableStateOf(prefs.getStringSet("ai_always_allowed_actions", emptySet())?.toSet() ?: emptySet())
    }
    fun permissionKey(plan: List<CreatorAction>): String =
        plan.map { it.control.name }.distinct().sorted().joinToString(",")

    val bot = mode == "Bot"
    var thinking by remember(prefs) { mutableStateOf(prefs.getString("ai_thinking", "medium") ?: "medium") }
    var effortOpen by remember { mutableStateOf(false) }
    var revealKey by remember { mutableStateOf("") }
    var revealLen by remember { mutableStateOf(0) }
    var revealTotal by remember { mutableStateOf(0) }
    var pingCanEdit by remember { mutableStateOf(prefs.getBoolean("ping_can_edit", true)) }
    var creditInfo by remember { mutableStateOf<JSONObject?>(null) }
    var creditLoading by remember { mutableStateOf(false) }
    var creditError by remember { mutableStateOf<String?>(null) }
    var creditLastSyncedAt by remember(uid) { mutableStateOf(0L) }
    val creditRefreshIntervalMs = 120_000L
    fun refreshCredits(force: Boolean = false) {
        // RAM-only cache: never use displayed credits to authorize AI calls.
        if (!force && creditInfo != null && android.os.SystemClock.elapsedRealtime() - creditLastSyncedAt < creditRefreshIntervalMs) return
        val user = FirebaseAuth.getInstance().currentUser ?: return
        if (creditLoading) return
        creditLoading = true
        user.getIdToken(false).addOnCompleteListener { task ->
            val token = task.result?.token
            if (token.isNullOrBlank()) { creditError = "Firebase session unavailable. Sign in again."; creditLoading = false; return@addOnCompleteListener }
            kotlin.concurrent.thread(name = "CastDooAiCredits") {
                var failure: String? = null
                val info = runCatching {
                    val connection = java.net.URL("https://castdoo-ai.castdoowork-ai.workers.dev/v1/ai/credits")
                        .openConnection() as java.net.HttpURLConnection
                    try {
                        connection.connectTimeout = 12000
                        connection.readTimeout = 15000
                        connection.setRequestProperty("Authorization", "Bearer $token")
                        val status = connection.responseCode
                        val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                            ?.bufferedReader()?.use { it.readText() }.orEmpty()
                        val result = JSONObject(body)
                        if (status == 200) result.optJSONObject("credits")
                            ?: throw IllegalStateException("Missing credits in API response")
                        else {
                            failure = "API $status: " + result.optString("error", "unknown") +
                                result.optString("stage").takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                            null
                        }
                    } finally { connection.disconnect() }
                }.onFailure { failure = it.javaClass.simpleName + ": " + (it.message ?: "request failed") }.getOrNull()
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    creditError = if (info != null) null else (failure ?: "Unable to load credits")
                    if (info != null) {
                        creditInfo = info
                        creditLastSyncedAt = android.os.SystemClock.elapsedRealtime()
                    }
                    creditLoading = false
                }
            }
        }
    }
    LaunchedEffect(uid) { refreshCredits(force = true) }
    // Subscription tier and balance are loaded once when this AI screen starts.
    // No background polling; explicit user refresh remains available.
    var aiBusy by remember { mutableStateOf(false) }
    var aiStarted by remember { mutableStateOf(0L) }
    var aiElapsed by remember { mutableStateOf(0L) }
    var pingGreetingIndex by remember { mutableStateOf(0) }
    LaunchedEffect(mode, aiBusy) {
        if (mode == "Agent" && !aiBusy) while (true) {
            kotlinx.coroutines.delay(11000)
            pingGreetingIndex = (pingGreetingIndex + 1) % 5
        }
    }
    var htmlPreview by remember { mutableStateOf<String?>(null) }
    var selectedImage by remember { mutableStateOf<Uri?>(null) }
    val tts = remember(context) { TextToSpeech(context) { } }
    var pingSpeaking by remember { mutableStateOf(false) }
    var voiceChatEnabled by remember { mutableStateOf(false) }
    var voiceRoomOpen by remember { mutableStateOf(false) }
    var voiceListening by remember { mutableStateOf(false) }
    var voiceSessionActive by remember { mutableStateOf(false) }
    var voiceRestartCount by remember { mutableStateOf(0) }
    var voiceCommitted by remember { mutableStateOf("") }
    var voiceStarting by remember { mutableStateOf(false) }
    var voicePartial by remember { mutableStateOf("") }
    var voiceError by remember { mutableStateOf<String?>(null) }
    var speakNextReply by remember { mutableStateOf(false) }
    // Live voice: bumped when an utterance is ready to send, and set while waiting to listen again.
    var voiceAutoSend by remember { mutableStateOf(0) }
    var voiceResume by remember { mutableStateOf(false) }
    var speechLocale by remember { mutableStateOf(Locale.getDefault()) }
    LaunchedEffect(tts, mode) {
        while (mode == "Agent") {
            pingSpeaking = tts.isSpeaking
            kotlinx.coroutines.delay(160)
        }
        pingSpeaking = false
    }
    androidx.compose.runtime.DisposableEffect(tts) { onDispose { tts.stop(); tts.shutdown() } }
    LaunchedEffect(aiBusy) { while (aiBusy) { aiElapsed = (System.currentTimeMillis() - aiStarted) / 1000 * 1000; kotlinx.coroutines.delay(500) } }
    fun formattedReply(value: String) = buildAnnotatedString {
        value.split("**").forEachIndexed { index, part ->
            if (index % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = if (black) Color.White else Color(0xFF252525))) { append(part) }
            else append(part)
        }
    }
    val routinesJson = data.optJSONObject("automations") ?: JSONObject()
    val routines = routinesJson.keys().asSequence().associateWith { routinesJson.getString(it) }
    fun selectMode(next: String) {
        if (mode == next) return
        val drafts = data.optJSONObject("drafts") ?: JSONObject()
        drafts.put(current, draft)
        if (mode != "Agent") prefs.edit().putString("lastNormalChatId", current).apply()
        current = if (next == "Agent") "ping_permanent_conversation" else
            if (mode == "Agent") prefs.getString("lastNormalChatId", "") ?: "" else current
        draft = drafts.optString(current)
        mode = next
        prefs.edit().putString("controlMode", next).apply()
        save { it.put("drafts", drafts) }
    }
    fun send(note: String = draft.trim(), answer: String? = null, clear: Boolean = true) {
        if (note.isEmpty()) return
        if (current.isEmpty()) {
            data.optJSONObject("drafts")?.remove("")
            current = java.util.UUID.randomUUID().toString()
        }
        val chat = chats.optJSONObject(current) ?: JSONObject()
        val notes = chat.optJSONArray("notes") ?: JSONArray()
        notes.put(note)
        if (answer != null) {
            val replies = chat.optJSONObject("results") ?: JSONObject()
            chat.put("results", replies.put(notes.length().toString(), answer))
            notes.put(answer)
        }
        if (clear) draft = ""
        save { it.put("chats", chats.put(current, chat.put("notes", notes).put("time", System.currentTimeMillis()))) }
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    fun addAiReply(chatId: String, reply: String, elapsed: Long) {
        // Async callbacks must read the latest workspace snapshot, not the
        // 'chats' object captured by the composition that started the request.
        val latestChats = JSONObject(data.optJSONObject("chats")?.toString() ?: "{}")
        val chat = latestChats.optJSONObject(chatId) ?: return
        val notes = chat.optJSONArray("notes") ?: return
        val index = notes.length()
        val results = chat.optJSONObject("results") ?: JSONObject()
        results.put(index.toString(), true)
        val timings = chat.optJSONObject("timings") ?: JSONObject()
        timings.put(index.toString(), elapsed)
        notes.put(reply)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        if (!reply.startsWith("[Generated image:")) { revealKey = chatId + "#" + index; revealLen = 0; revealTotal = reply.length }
        if (speakNextReply && voiceChatEnabled) {
            speakNextReply = false
            tts.language = speechLocale
            tts.speak(reply.replace(Regex("[*`#_]"), "").take(3500), TextToSpeech.QUEUE_FLUSH, null, "elora-voice-reply")
        }
        chat.put("notes", notes).put("results", results).put("timings", timings)
        save { workspace ->
            val updatedChats = JSONObject(workspace.optJSONObject("chats")?.toString() ?: "{}")
            updatedChats.put(chatId, chat.put("time", System.currentTimeMillis()))
            workspace.put("chats", updatedChats)
        }
    }
    fun imageFile(name: String): java.io.File =
        java.io.File(context.filesDir, "elora_chat_images").apply { mkdirs() }.resolve(name)
    fun isImageRequest(message: String): Boolean =
        Regex("(?i)\\b(generate|create|draw|make)\\b.{0,65}\\b(image|picture|photo|art|illustration|wallpaper|poster)\\b|\\b(image|picture|photo|art|illustration|wallpaper|poster)\\b.{0,40}\\b(generate|create|draw)\\b").containsMatchIn(message)
    fun askAi(question: String) {
        if (aiBusy) return
        // UI gate only; the Worker remains authoritative for credit reservations.
        if (creditInfo != null && creditInfo!!.optInt("total_remaining", 0) <= 0) {
            panel = "AI credits"
            toast = "No credits left. Check your next reset or subscription."
            return
        }
        val imageUri = selectedImage
        selectedImage = null
        val generating = imageUri == null && isImageRequest(question)
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) { send(question, "Sign in to use CastDoo AI.", draft.trim() == question); return }
        aiBusy = true
        aiStarted = System.currentTimeMillis()
        aiElapsed = 0L
        send(if (imageUri == null) question else "[Image attached] $question", clear = draft.trim() == question)
        val sentIndex = (chats.optJSONObject(current)?.optJSONArray("notes")?.length() ?: 1) - 1
        val requestChatId = current
        val history = JSONArray()
        // Use only saved Chat-mode exchanges, not device-control command outputs.
        val previous = chats.optJSONObject(requestChatId)
        val previousNotes = previous?.optJSONArray("notes") ?: JSONArray()
        val previousReplies = previous?.optJSONObject("results")
        val from = maxOf(0, previousNotes.length() - 11)
        for (i in from until maxOf(from, previousNotes.length() - 1)) {
            val text = previousNotes.optString(i)
            if (text.startsWith("[Image attached]") || text.startsWith("/")) continue
            val role = if (previousReplies?.has(i.toString()) == true) "assistant" else "user"
            if (text.isNotBlank()) history.put(JSONObject().put("role", role).put("content", text.take(12000)))
        }
        history.put(JSONObject().put("role", "user").put("content", question))
        user.getIdToken(false).addOnCompleteListener { tokenTask ->
            val token = if (tokenTask.isSuccessful) tokenTask.result?.token else null
            if (token.isNullOrBlank()) {
                aiBusy = false
                addAiReply(requestChatId, "Sign-in session expired. Please sign in again.", System.currentTimeMillis() - aiStarted)
            } else {
                val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
                kotlin.concurrent.thread(name = "CastDooAiRequest") {
                    val answer = try {
                        val conn = (java.net.URL("https://castdoo-ai.castdoowork-ai.workers.dev/v1/ai/" + if (generating) "image" else "chat")
                            .openConnection() as java.net.HttpURLConnection)
                        try {
                            conn.requestMethod = "POST"
                            conn.connectTimeout = 15000
                            conn.readTimeout = 45000
                            conn.doOutput = true
                            conn.setRequestProperty("Authorization", "Bearer $token")
                            conn.setRequestProperty("Content-Type", "application/json")
                            if (imageUri != null) {
                                // Persist a compressed copy for the chat bubble after the picker URI expires.
                                val savedName = java.util.UUID.randomUUID().toString() + ".jpg"
                                val resolver = context.contentResolver
                                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                resolver.openInputStream(imageUri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
                                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalArgumentException("Invalid image")
                                val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 1200)
                                val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
                                val bitmap = resolver.openInputStream(imageUri)?.use {
                                    android.graphics.BitmapFactory.decodeStream(it, null, opts)
                                } ?: throw IllegalArgumentException("Cannot read image")
                                val out = java.io.ByteArrayOutputStream()
                                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 75, out)
                                bitmap.recycle()
                                if (out.size() > 1500000) throw IllegalArgumentException("Image too large")
                                imageFile(savedName).writeBytes(out.toByteArray())
                                mainHandler.post {
                                    val chat = chats.optJSONObject(requestChatId)
                                    if (chat != null) {
                                        val images = chat.optJSONObject("images") ?: JSONObject()
                                        images.put(sentIndex.toString(), savedName)
                                        chat.put("images", images)
                                        save { it.put("chats", chats.put(requestChatId, chat)) }
                                    }
                                }
                                val encoded = android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
                                val content = JSONArray()
                                    .put(JSONObject().put("type", "text").put("text", question.ifBlank { "Describe this image." }))
                                    .put(JSONObject().put("type", "image_url")
                                        .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$encoded")))
                                history.put(history.length() - 1, JSONObject().put("role", "user").put("content", content))
                            }
                            val requestId = java.util.UUID.randomUUID().toString()
                            val body = JSONObject().put("thinking", thinking).put("messages", history)
                                .put("memory", (data.optJSONArray("Memory") ?: JSONArray()).let { entries ->
                                    (0 until entries.length()).joinToString("; ") { entries.optString(it) }.take(800)
                                })
                                .put("instructions", prefs.getString("ai_instructions", "") ?: "")
                                .put("mode", if (mode == "Agent") "agent" else "chat")
                                .put("request_id", requestId).toString()
                            val requestBody = if (generating) JSONObject().put("prompt", question)
                                .put("request_id", requestId).toString() else body
                            conn.outputStream.use { it.write(requestBody.toByteArray(Charsets.UTF_8)) }
                            val status = conn.responseCode
                            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
                            val response = stream?.bufferedReader()?.use { it.readText() } ?: "{}"
                            val payload = JSONObject(response)
                            if (status in 200..299 && generating) {
                                val base64 = payload.optString("image")
                                if (base64.isBlank()) "Image generation returned no image."
                                else {
                                    val bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
                                    if (bytes.size > 8_000_000) "Generated image is too large."
                                    else {
                                        val name = java.util.UUID.randomUUID().toString() + ".jpg"
                                        imageFile(name).writeBytes(bytes)
                                        "[Generated image:$name]"
                                    }
                                }
                            } else if (status in 200..299) payload.optString("answer").ifBlank { "No response from model." }
                            else when (payload.optString("error")) {
                                "provider_not_configured" -> "AI provider keys are not configured yet."
                                "image_provider_not_configured" -> "Cloudflare image generation is not deployed yet."
                                "image_generation_failed" -> "Cloudflare could not generate the image. Try again."
                                "provider_rate_limited" -> "AI is busy. Please retry shortly."
                                "unauthorized" -> "Session expired. Please sign in again."
                                "provider_error" -> "Image/AI provider error ${payload.optInt("provider_status")}: ${payload.optString("provider_code")}. Try again."
                                else -> "AI unavailable (HTTP $status). Try again later."
                            }
                        } finally { conn.disconnect() }
                    } catch (_: Exception) { "Network error. Check your connection and retry." }
                    mainHandler.post {
                        aiBusy = false
                        addAiReply(requestChatId, answer, System.currentTimeMillis() - aiStarted)
                    }
                }
            }
        }
    }
    fun runPlan(command: String, plan: List<CreatorAction>) {
        if (mode == "Agent" && !pingCanEdit) {
            send(command, "I don't have permission to change app settings. Turn on \"Allow PING to change app settings\" in the menu under AI instructions and ask again.", clear = draft.trim() == command)
            pending = null; panel = ""; return
        }
        val result = execute(plan)
        send(command, result, clear = draft.trim() == command)
        pending = null
        panel = ""
    }
    fun submit(command: String, explicit: Boolean = false) {
        val text = command.trim()
        if (text.isEmpty()) return
        focus.clearFocus()
        panel = ""
        drawerOpen = false
        when {
            !explicit && mode == "Notes" -> send(text)
            !explicit && (mode == "Chat" || mode == "Agent") -> {
                // Native action engine owns execution. PING/chat routes recognized app
                // commands to the existing validated planner, never executes AI text.
                val appPlan = CastDooBot.plan(text, routines)
                if (appPlan == null) askAi(text)
                else if (appPlan.singleOrNull()?.control == CreatorControl.STATUS ||
                    permissionKey(appPlan) in alwaysAllowedActions ||
                    (mode == "Agent" && pingCanEdit)) runPlan(text, appPlan)
                else {
                    pending = text to appPlan
                    panel = "Review actions"
                }
            }
            text.lowercase() in setOf("commands", "help", "/help") -> panel = "Commands"
            else -> {
                val plan = CastDooBot.plan(text, routines)
                when {
                    plan == null -> if (text.startsWith("/")) send(text, "Unknown command. Type /help for supported commands.", draft.trim() == text) else askAi(text)
                    plan.singleOrNull()?.control == CreatorControl.STATUS -> runPlan(text, plan)
                    permissionKey(plan) in alwaysAllowedActions -> runPlan(text, plan)
                    else -> {
                        pending = text to plan
                        panel = "Review actions"
                    }
                }
            }
        }
    }
    fun launch(intent: Intent) {
        try { context.startActivity(intent) }
        catch (_: Exception) { toast = "No compatible app available" }
    }
    // A recognizer session can end after a short silence. Keep dictation alive
    // across provider-managed sessions; only the user's Done action sends text.
    val voiceHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    var restartVoice by remember { mutableStateOf<(() -> Unit)?>(null) }
    // Native TinyASR is in-app. Prefer it only after the user downloads
    // the VAD and a matching language pack; otherwise keep Android fallback.
    val activeAsrPack = when (speechLocale.language.lowercase()) {
        "hi", "mr", "ur" -> "hi-mr-ur.tzf.gz"
        "bn" -> "bn.tzf.gz"
        "ta", "te", "kn", "ml" -> "ta-te-kn-ml.tzf.gz"
        "en", "ru", "uk" -> "en-ru-uk.tzf.gz"
        "es", "it", "pt" -> "en-es-it-pt.tzf.gz"
        else -> "model.tzf"
    }
    val offlineAsrReady = TinyAsrNative.available &&
        TinyAsrAssets.installed(context, "silero_vad.onnx.gz") &&
        TinyAsrAssets.installed(context, activeAsrPack)
    val tinyAsrService = if (offlineAsrReady)
        android.content.ComponentName(context, TinyAsrRecognitionService::class.java) else null
    val recognizer = remember(context, tinyAsrService) {
        when {
            tinyAsrService != null -> SpeechRecognizer.createSpeechRecognizer(context, tinyAsrService)
            SpeechRecognizer.isRecognitionAvailable(context) -> SpeechRecognizer.createSpeechRecognizer(context)
            else -> null
        }
    }
    androidx.compose.runtime.DisposableEffect(recognizer) {
        onDispose {
            voiceSessionActive = false
            voiceHandler.removeCallbacksAndMessages(null)
            recognizer?.cancel()
            recognizer?.destroy()
        }
    }
    fun scheduleVoiceRestart(delayMs: Long = 350L) {
        if (!voiceSessionActive) return
        voiceListening = false
        voiceStarting = false
        voicePartial = ""
        voiceHandler.postDelayed({
            if (voiceSessionActive && !voiceStarting && !aiBusy) restartVoice?.invoke()
        }, delayMs)
    }
    fun startVoiceInput() {
        if (recognizer == null) { voiceSessionActive = false; toast = "Speech service unavailable"; return }
        if (!voiceSessionActive || voiceStarting) return
        voiceStarting = true
        voiceError = null
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { voiceStarting = false; voiceListening = true }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { voiceListening = false }
            override fun onError(error: Int) {
                voiceStarting = false
                voiceListening = false
                if (!voiceSessionActive) return
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        scheduleVoiceRestart(450L)
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                        scheduleVoiceRestart(1000L)
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                    SpeechRecognizer.ERROR_SERVER -> {
                        voiceRestartCount++
                        if (voiceRestartCount <= 3) scheduleVoiceRestart(1500L * voiceRestartCount)
                        else { voiceSessionActive = false; voiceError = "Speech service unavailable. Tap mic to retry; transcript is saved." }
                    }
                    else -> { voiceSessionActive = false; voiceError = "Microphone error $error. Your transcript is preserved." }
                }
            }
            override fun onResults(results: Bundle?) {
                voiceStarting = false
                voiceListening = false
                val segment = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                if (segment.isNotEmpty() && voiceSessionActive) {
                    speechLocale = when {
                        segment.any { it in '\u0980'..'\u09FF' } -> Locale.forLanguageTag("bn-IN")
                        segment.any { it in '\u0B80'..'\u0BFF' } -> Locale.forLanguageTag("ta-IN")
                        segment.any { it in '\u0900'..'\u097F' } -> Locale.forLanguageTag("hi-IN")
                        else -> Locale.getDefault()
                    }
                    voiceCommitted = listOf(voiceCommitted, segment).filter { it.isNotBlank() }.joinToString(" ")
                    draft = voiceCommitted
                    voiceRestartCount = 0
                    if (voiceRoomOpen && (mode == "Chat" || mode == "Agent")) {
                        voicePartial = ""
                        voiceAutoSend++
                        return
                    }
                }
                if (voiceSessionActive) scheduleVoiceRestart()
            }
            override fun onPartialResults(partialResults: Bundle?) {
                if (voiceSessionActive) voicePartial = partialResults?.getStringArrayList(
                    SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechLocale.language)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, if (voiceRoomOpen) 1500L else 8000L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, if (voiceRoomOpen) 1200L else 5000L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, if (voiceRoomOpen) 2000L else 12000L)
        runCatching { recognizer.startListening(intent) }.onFailure {
            voiceStarting = false
            voiceSessionActive = false
            voiceError = "Could not start microphone"
        }
    }
    restartVoice = { startVoiceInput() }
    fun finishVoiceInput(sendNow: Boolean) {
        voiceSessionActive = false
        voiceListening = false
        voiceStarting = false
        voiceHandler.removeCallbacksAndMessages(null)
        recognizer?.stopListening()
        val captured = listOf(voiceCommitted, voicePartial).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (captured.isNotBlank()) draft = captured
        voicePartial = ""
        voiceCommitted = ""
        if (sendNow && draft.isNotBlank() && !aiBusy && (mode == "Chat" || mode == "Agent")) {
            speakNextReply = voiceChatEnabled
            askAi(draft.trim())
        }
    }
    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            voiceCommitted = draft.trim()
            voiceSessionActive = true
            startVoiceInput()
        } else toast = "Microphone permission required"
    }
    fun requestVoiceInput() {
        if (voiceSessionActive) { finishVoiceInput(false); return }
        if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO)
            == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            voiceCommitted = draft.trim()
            voiceSessionActive = true
            startVoiceInput()
        } else microphonePermission.launch(android.Manifest.permission.RECORD_AUDIO)
    }
    LaunchedEffect(voiceAutoSend) {
        if (voiceAutoSend > 0 && voiceRoomOpen && voiceSessionActive) {
            voiceResume = true
            finishVoiceInput(true)
        }
    }
    // After the reply has been generated and read aloud, open the microphone again.
    val latestVoiceRequest = androidx.compose.runtime.rememberUpdatedState({ requestVoiceInput() })
    LaunchedEffect(voiceResume, voiceRoomOpen) {
        if (!voiceResume || !voiceRoomOpen) return@LaunchedEffect
        var quiet = 0
        while (quiet < 4) {
            kotlinx.coroutines.delay(300)
            quiet = if (!aiBusy && !tts.isSpeaking) quiet + 1 else 0
        }
        voiceResume = false
        if (!voiceSessionActive) latestVoiceRequest.value()
    }
    // TinyASR model packs are user-imported assets, never packaged into the APK.
    val tinyAsrScope = rememberCoroutineScope()
    val tinyAsrDirectory = remember(context) { java.io.File(context.filesDir, "tinyasr").apply { mkdirs() } }
    var tinyAsrManagerOpen by remember { mutableStateOf(false) }
    var tinyAsrDownloadBusy by remember { mutableStateOf(false) }
    var tinyAsrDownloadStatus by remember { mutableStateOf("") }
    var tinyAsrVadReady by remember { mutableStateOf(java.io.File(tinyAsrDirectory, "silero_vad.onnx").isFile) }
    var tinyAsrPack by remember { mutableStateOf(tinyAsrDirectory.listFiles()?.firstOrNull { it.extension == "tzf" }?.name.orEmpty()) }
    LaunchedEffect(tinyAsrService) {
        if (tinyAsrService != null) {
            // A compatible provider performs recognition through Android's speech API.
            // Local .tzf imports alone do not install an inference engine.
        }
    }
    val tinyAsrImport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            tinyAsrScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val temporary = java.io.File(tinyAsrDirectory, "import.part")
                val result = runCatching {
                    val displayName = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                        null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }.orEmpty()
                    val isVad = displayName.equals("silero_vad.onnx", true) || displayName.equals("silero_vad.onnx.gz", true)
                    require(isVad || displayName.endsWith(".tzf", true) || displayName.endsWith(".tzf.gz", true)) {
                        "Select a .tzf model or silero_vad.onnx file"
                    }
                    context.contentResolver.openInputStream(uri)?.use { raw ->
                        val input = if (displayName.endsWith(".gz", true)) java.util.zip.GZIPInputStream(raw) else raw
                        input.use { stream ->
                            temporary.outputStream().buffered().use { output ->
                                val buffer = ByteArray(65536)
                                var total = 0L
                                while (true) {
                                    val count = stream.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    require(total <= 150_000_000L) { "Model exceeds storage limit" }
                                    output.write(buffer, 0, count)
                                }
                            }
                        }
                    } ?: error("Cannot open model file")
                    require(temporary.length() >= 1_000_000L) { "Model is too small" }
                    if (!isVad) temporary.inputStream().use { input ->
                        val header = ByteArray(4)
                        require(input.read(header) == 4 && header[0] == 'T'.code.toByte() &&
                            header[1] == 'Z'.code.toByte() && header[2] == 'F'.code.toByte()) {
                            "Invalid TinyASR model header"
                        }
                    }
                    val target = java.io.File(tinyAsrDirectory, if (isVad) "silero_vad.onnx" else "model.tzf")
                    java.nio.file.Files.move(temporary.toPath(), target.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                    target.name
                }
                if (result.isFailure) temporary.delete()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    result.onSuccess { if (it.endsWith(".onnx")) tinyAsrVadReady = true else tinyAsrPack = it; toast = "TinyASR asset saved; native engine not installed yet" }
                        .onFailure { toast = "Model import failed: ${it.message}" }
                }
            }
        }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) selectedImage = uri
    }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            selectMode("Notes")
            draft = "$draft\n$uri".trim()
        }.onFailure { toast = "Could not keep access to this file" }
    }
    LaunchedEffect(toast) {
        if (toast != null) {
            android.widget.Toast.makeText(context, toast, android.widget.Toast.LENGTH_SHORT).show()
            toast = null
        }
    }
    // Always land on the end of the latest message when a chat opens or grows.
    LaunchedEffect(current, messages.size, mode, aiBusy, revealLen) {
        if (messages.isNotEmpty()) {
            // Anchor the last item when a message is sent, a response arrives, or loading ends.
            listState.scrollToItem(messages.lastIndex)
            listState.scrollBy(1_000_000f)
        }
    }
    // Avoid a full list relayout for each streamed text chunk.
    // Reveal a new reply quickly in chunks (about a second at most) instead of dropping it in at once.
    LaunchedEffect(revealKey) {
        if (revealKey.isEmpty()) return@LaunchedEffect
        val total = revealTotal
        val step = maxOf(6, total / 24)
        while (revealLen < total) {
            kotlinx.coroutines.delay(40)
            revealLen = minOf(total, revealLen + step)
        }
    }

    BackHandler {
        when {
            panel.isNotEmpty() -> panel = ""
            drawerOpen -> drawerOpen = false
            else -> onDismiss()
        }
    }
    LaunchedEffect(drawerOpen, panel) {
        if (drawerOpen || panel.isNotEmpty()) focus.clearFocus()
    }
    val surface = if (black) Color.Black else Color.White
    val AiPanel = if (black) Color(0xFF181818) else Color(0xFFF3F5F9)
    val AiPanelHigh = if (black) Color(0xFF272727) else Color(0xFFE6EAF2)
    val AiText = if (black) Color(0xFFF7F8FA) else Color(0xFF151C2B)
    val AiMuted = if (black) Color(0xFFB5BBC7) else Color(0xFF576275)
    val AiBlue = if (black) Color(0xFFA5C5FF) else Color(0xFF2352AB)
    val actionColor = Color(0xFF2856AC)
    val ai = remember(black) { AiColors(black) }
    @Composable fun iconButton(icon: ImageVector, description: String, onClick: () -> Unit) {
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, tint = AiText, modifier = Modifier.size(24.dp))
        }
    }
    if (htmlPreview != null) Dialog(onDismissRequest = { htmlPreview = null }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 600.dp)
            .clip(RoundedCornerShape(16.dp)).background(surface).padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("HTML preview • local sandbox", color = AiText, modifier = Modifier.weight(1f))
                Text("Close", color = AiBlue, modifier = Modifier.clickable { htmlPreview = null }.padding(8.dp))
            }
            val html = htmlPreview ?: ""
            AndroidView(factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.domStorageEnabled = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                            WebResourceResponse("text/plain", "UTF-8", java.io.ByteArrayInputStream(ByteArray(0)))
                    }
                    loadDataWithBaseURL("https://castdoo-preview.invalid/", html, "text/html", "UTF-8", null)
                }
            }, modifier = Modifier.fillMaxWidth().weight(1f))
        }
    }
    Surface(Modifier.fillMaxSize(), color = surface) {
        Box(Modifier.fillMaxSize().creatorSafeArea()) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    iconButton(CreatorIcons.ArrowLeft, "Back", onDismiss)
                    Row(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable { panel = "Mode" }
                        .heightIn(min = 48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (bot) "Command Bot" else if (mode == "Agent") "PING" else mode,
                            fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = AiText, maxLines = 1,
                            modifier = Modifier.weight(1f, fill = false), overflow = TextOverflow.Ellipsis)
                        Icon(CreatorIcons.CaretDown, "Choose mode", tint = AiMuted, modifier = Modifier.padding(start = 8.dp).size(16.dp))
                    }
                    
                    if (mode != "Agent") iconButton(CreatorIcons.NotePencil, "New chat") { openChat() }
                    iconButton(CreatorIcons.List, "Chats and tools") { drawerOpen = true }
                }
                var listHeight by remember { mutableStateOf(0) }
                val anchorScope = rememberCoroutineScope()
                // The chat keeps its bottom edge pinned: when the keyboard shrinks the area, the content is pushed up with it.
                Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { size ->
                    val old = listHeight
                    listHeight = size.height
                    if (old > 0 && old != size.height && messages.isNotEmpty()) anchorScope.launch { listState.scrollBy((old - size.height).toFloat()) }
                }) {
if (messages.isEmpty()) {
                        Column(Modifier.align(Alignment.Center).verticalScroll(rememberScrollState())
                            .padding(horizontal = 32.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (mode != "Agent") Icon(if (bot) CreatorIcons.Robot else if (mode == "Notes") CreatorIcons.NotePencil else CreatorIcons.Sparkle,
                                null, tint = AiBlue, modifier = Modifier.size(40.dp))
                            Text(when (mode) {
                                "Agent" -> "Hi, I’m PING!"
                                "Bot" -> "Your local bot"
                                "Notes" -> "Quick notes"
                                "Chat" -> "Ask CastDoo AI"
                                else -> if (firstName.isBlank()) "What’s the plan?" else "Hi, $firstName"
                            }, color = AiText, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold)
                            Text(when (mode) {
                                "Bot" -> "Type / for commands. Sent commands run immediately on this phone."
                                "Notes" -> "Write, dictate or attach a file. Notes stay on this phone."
                                "Chat" -> "Ask anything, explain images or generate code."
                                "Auto" -> "Speak or type to change your CastDoo settings immediately."
                                else -> "Tell me what to set up. You’ll see the steps before anything changes."
                            }, color = AiMuted, fontSize = 16.sp, lineHeight = 24.sp)
                            if (mode != "Notes") Text(if (bot) "Try /status" else if (mode == "Chat" || mode == "Agent") "What can you help me build?" else "Try a studio setup",
                                color = AiBlue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(AiPanel).clickable {
                                    draft = if (bot) "/status" else if (mode == "Chat") "What can you help me build?" else "Run studio setup"
                                }.padding(16.dp))
                        }
                    } else {
                        val results = chats.optJSONObject(current)?.optJSONObject("results")
                        val timings = chats.optJSONObject(current)?.optJSONObject("timings")
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().then(if (mode == "Agent") Modifier.background(if (black) Color(0xFF0B141A) else Color(0xFFECE5DD)) else Modifier),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            itemsIndexed(messages, key = { index, _ -> "$current:$index" }) { index, full ->
                                val response = results?.has(index.toString()) == true
                                val revealing = response && revealKey == current + "#" + index && revealLen < full.length
                                val m = if (revealing) full.take(revealLen) else full
                                val agentChat = mode == "Agent"
                                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (response) Alignment.Start else Alignment.End) {
                                    val chatImageName = if (!response) chats.optJSONObject(current)?.optJSONObject("images")?.optString(index.toString()).orEmpty()
                                        else if (m.startsWith("[Generated image:") && m.endsWith("]")) m.removePrefix("[Generated image:").removeSuffix("]") else ""
                                    val chatBitmap = remember(chatImageName) {
                                        if (chatImageName.matches(Regex("[a-fA-F0-9-]{36}\\.jpg"))) runCatching {
                                            android.graphics.BitmapFactory.decodeFile(imageFile(chatImageName).absolutePath)
                                        }.getOrNull() else null
                                    }
                                    if (chatBitmap != null) Image(chatBitmap.asImageBitmap(),
                                        if (response) "AI generated image" else "Uploaded image",
                                        modifier = Modifier.widthIn(max = 300.dp).heightIn(max = 330.dp)
                                            .clip(RoundedCornerShape(14.dp)))
                                    if (response && m.startsWith("[Generated image:") && chatBitmap != null) {
                                    } else if (response && m.contains("```")) {
                                        val chunks = m.split("```")
                                        chunks.forEachIndexed { chunkIndex, chunk ->
                                            if (chunkIndex % 2 == 0) {
                                                if (chunk.isNotBlank()) Text(formattedReply(chunk.trim()), color = AiText, fontSize = 13.5.sp, lineHeight = 19.sp)
                                            } else {
                                                val language = chunk.substringBefore("\n").trim().lowercase()
                                                val code = chunk.substringAfter("\n", chunk).trim()
                                                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)
                                                    .clip(RoundedCornerShape(12.dp)).background(AiPanel).padding(12.dp)) {
                                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                        Text(language.ifBlank { "Code" }, color = AiMuted, modifier = Modifier.weight(1f))
                                                        Text("⧉", color = AiMuted, fontSize = 20.sp, modifier = Modifier.clickable {
                                                            context.getSystemService(android.content.ClipboardManager::class.java)
                                                                ?.setPrimaryClip(android.content.ClipData.newPlainText("Code", code))
                                                            toast = "Code copied"
                                                        }.padding(8.dp))
                                                        if (language in setOf("html", "htm")) Text("▶ Preview", color = AiBlue,
                                                            modifier = Modifier.clickable { htmlPreview = code }.padding(8.dp))
                                                    }
                                                    Text(code, color = AiText, fontSize = 13.sp, lineHeight = 19.sp)
                                                }
                                            }
                                        }
                                    } else if (agentChat) {
                                        // WhatsApp-style bubbles: you on the right in green, PING on the left.
                                        val mine = !response
                                        val bubble = if (mine) (if (black) Color(0xFF005C4B) else Color(0xFFD9FDD3)) else (if (black) Color(0xFF202C33) else Color.White)
                                        val ink = if (black && mine) Color.White else AiText
                                        val shape = if (mine) RoundedCornerShape(14.dp, 14.dp, 3.dp, 14.dp) else RoundedCornerShape(14.dp, 14.dp, 14.dp, 3.dp)
                                        Text(if (response) formattedReply(m) else buildAnnotatedString { append(m) }, color = ink, fontSize = 14.sp, lineHeight = 19.sp,
                                            modifier = Modifier.widthIn(max = 300.dp).shadow(1.dp, shape).background(bubble, shape)
                                                .padding(horizontal = 12.dp, vertical = 8.dp).animateContentSize())
                                    } else Text(if (response) formattedReply(m) else buildAnnotatedString { append(m) }, color = AiText, fontSize = 13.5.sp, lineHeight = 19.sp,
                                        modifier = Modifier.widthIn(max = 312.dp).animateContentSize()
                                            .background(if (response) Color.Transparent else AiPanel, RoundedCornerShape(16.dp))
                                            .padding(horizontal = if (response) 0.dp else 14.dp, vertical = 6.dp))
                                    if (response && !revealing) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(CreatorIcons.Copy, contentDescription = "Copy reply", tint = AiMuted, modifier = Modifier.size(30.dp).clickable {
                                                context.getSystemService(android.content.ClipboardManager::class.java)
                                                    ?.setPrimaryClip(android.content.ClipData.newPlainText("CastDoo AI", m))
                                                toast = "Copied"
                                            }.padding(8.dp))
                                            Icon(CreatorIcons.ThumbsUp, contentDescription = "Good response", tint = AiMuted, modifier = Modifier.size(30.dp).clickable { toast = "Thanks for your feedback" }.padding(8.dp))
                                            Icon(CreatorIcons.ThumbsDown, contentDescription = "Bad response", tint = AiMuted, modifier = Modifier.size(30.dp).clickable { toast = "Feedback received" }.padding(8.dp))
                                            Icon(CreatorIcons.SpeakerHigh, contentDescription = "Read aloud", tint = AiMuted, modifier = Modifier.size(30.dp).clickable {
                                                if (tts.isSpeaking) tts.stop() else tts.speak(m, TextToSpeech.QUEUE_FLUSH, null, "reply-$index")
                                            }.padding(8.dp))
                                            Icon(CreatorIcons.Share, contentDescription = "Share reply", tint = AiMuted, modifier = Modifier.size(30.dp).clickable {
                                                launch(Intent.createChooser(Intent(Intent.ACTION_SEND)
                                                    .setType("text/plain").putExtra(Intent.EXTRA_TEXT, m), null))
                                            }.padding(8.dp))
                                            Text("Translate", color = AiMuted, fontSize = 11.sp, modifier = Modifier.clickable {
                                                draft = "Translate into Hindi:\n" + m.take(4000)
                                            }.padding(6.dp))
                                        }
                                        val elapsed = timings?.optLong(index.toString(), -1L) ?: -1L
                                        if (elapsed >= 0L) Text("Replied in ${"%.1f".format(java.util.Locale.US, elapsed / 1000.0)}s",
                                            color = AiMuted, fontSize = 10.sp)
                                    }
                                    if (m.contains("content://")) m.lines().filter { line -> line.startsWith("content://") && context.contentResolver.persistedUriPermissions.any { it.isReadPermission && it.uri.toString() == line } }.forEach { ref ->
                                        Text("Open attachment", color = AiBlue, modifier = Modifier.clickable {
                                            launch(Intent(Intent.ACTION_VIEW, Uri.parse(ref)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                                        }.padding(12.dp))
                                    }
                                }
                            }
                            if (aiBusy) item {
                                if (mode == "Agent") {
                                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("CastDoo PING", color = AiBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        Column(Modifier.widthIn(max = 280.dp).clip(RoundedCornerShape(18.dp))
                                            .background(AiPanel).padding(16.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Text("PING is typing…", color = AiMuted, fontSize = 13.sp)
                                            Box(Modifier.fillMaxWidth(.87f).height(9.dp).clip(RoundedCornerShape(8.dp)).background(AiPanelHigh))
                                            Box(Modifier.fillMaxWidth(.58f).height(9.dp).clip(RoundedCornerShape(8.dp)).background(AiPanelHigh))
                                            Text("●  ●  ●", color = AiBlue, fontSize = 13.sp)
                                        }
                                    }
                                } else {
                                    val pulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "thinking").animateFloat(
                                        .3f, 1f,
                                        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(700), androidx.compose.animation.core.RepeatMode.Reverse),
                                        label = "dot",
                                    )
                                    Row(
                                        Modifier.padding(vertical = 8.dp).clip(CircleShape).background(AiPanel).padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(ai.accent.copy(alpha = pulse)))
                                        Text("  Thinking · ${thinking.replaceFirstChar { it.uppercase() }} · ${aiElapsed / 1000}s", color = AiMuted, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                // Overlay PING on top of the chat, never reserving a separate content row.
                if (mode == "Agent") {
                    Column(
                        Modifier.align(Alignment.TopCenter).offset(y = (-26).dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        Box(
                            Modifier.size(78.dp).clip(CircleShape)
                                .background(Color(0xFF25212F)),
                            contentAlignment = Alignment.Center
                        ) {
                            PingMascot(size = 72.dp, working = aiBusy, speaking = pingSpeaking)
                        }
                        Box(
                            Modifier.offset(y = (-7).dp).clip(RoundedCornerShape(18.dp))
                                .background(Color(0xFF343039)).padding(horizontal = 14.dp, vertical = 5.dp)
                        ) {
                            Text(
                                if (pingSpeaking) "PING is speaking…" else if (aiBusy) {
                                    if (aiElapsed < 2000) "PING is reading…" else if (aiElapsed < 5000) "PING is thinking…" else "PING is typing…"
                                } else listOf("PING", "Hi, I’m PING!", "Here with you ✨", "Ready when you are", "What’s next?")[pingGreetingIndex],
                                color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                }
                if (mode != "Notes" && mode != "Chat" && draft.startsWith("/")) {
                    val matches = CastDooBot.hints(draft, routines)
                    if (matches.isNotEmpty()) LazyColumn(Modifier.fillMaxWidth().heightIn(max = 160.dp)
                        .padding(horizontal = 12.dp).clip(RoundedCornerShape(16.dp)).background(AiPanel)) {
                        items(matches) { hint ->
                            Row(Modifier.fillMaxWidth().clickable { draft = hint.example }
                                .heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(hint.example, color = AiBlue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f))
                                Text(hint.summary, color = AiMuted, fontSize = 12.sp, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (selectedImage != null && (mode == "Chat" || mode == "Agent")) {
                    val preview = remember(selectedImage) {
                        runCatching {
                            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }
                            context.contentResolver.openInputStream(selectedImage!!)?.use {
                                android.graphics.BitmapFactory.decodeStream(it, null, opts)
                            }
                        }.getOrNull()
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (preview != null) Image(preview.asImageBitmap(), "Selected image preview",
                            modifier = Modifier.size(78.dp).clip(RoundedCornerShape(12.dp)))
                        Text("Image ready to send", color = AiBlue, modifier = Modifier.weight(1f), fontSize = 13.sp)
                        Text("✕", color = AiMuted, modifier = Modifier.clickable { selectedImage = null }.padding(12.dp))
                    }
                }
                if (mode == "Chat" || mode == "Agent") AiEffortPanel(
                    ai, effortOpen, thinking,
                    onEffort = { next -> thinking = next; prefs.edit().putString("ai_thinking", next).apply() },
                    onOpenModels = { panel = "Model" },
                    onClose = { effortOpen = false },
                )
                if (voiceSessionActive || voicePartial.isNotBlank()) Text(if (voiceSessionActive) "● ● ●  Listening · ${voicePartial.ifBlank { "Speak naturally in your language" }}" else voicePartial, color = AiBlue, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 18.dp))
                if (voiceError != null) Text(voiceError.orEmpty(), color = AiMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 18.dp))
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)
                        .clip(RoundedCornerShape(28.dp)).background(AiPanel).animateContentSize().padding(horizontal = 6.dp, vertical = 4.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(value = draft, onValueChange = { draft = it },
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp),
                        textStyle = TextStyle(color = AiText, fontSize = 16.sp, lineHeight = 22.sp),
                        cursorBrush = SolidColor(AiBlue), maxLines = 5,
                        decorationBox = { field ->
                            Box {
                                if (draft.isEmpty()) Text(when (mode) {
                                    "Notes" -> "Write a note"
                                    "Bot" -> "Type / or speak"
                                    "Auto" -> "Run command"
                                    "Agent" -> "Ask PING"
                                    else -> "Ask CastDoo"
                                }, color = AiMuted, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                field()
                            }
                        })
                        val canSend = (draft.isNotBlank() || ((mode == "Chat" || mode == "Agent") && selectedImage != null)) && !aiBusy
                        val sendFill by androidx.compose.animation.animateColorAsState(if (canSend) actionColor else AiPanelHigh, label = "send")
                        Box(Modifier.size(44.dp).clip(CircleShape).background(sendFill)
                            .aiClickable(enabled = canSend) { if (voiceSessionActive) finishVoiceInput(false); if (mode == "Chat" || mode == "Agent") askAi(draft.trim()) else submit(draft) }, contentAlignment = Alignment.Center) {
                            Icon(CreatorIcons.ArrowUp, if (mode == "Notes") "Save note" else "Submit command",
                                tint = if (canSend) Color.White else AiMuted)
                        }
                    }
                    val compactComposer = keyboardVisible || androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 440
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (mode == "Chat" || mode == "Agent") iconButton(CreatorIcons.Paperclip, "Attach image") {
                            imagePicker.launch("image/*")
                        } else if (mode != "Notes") iconButton(CreatorIcons.TerminalWindow, "Slash commands") {
                            if (draft.isEmpty()) draft = "/" else panel = "Commands"
                        } else iconButton(CreatorIcons.Paperclip, "Attach a file to a note") {
                            runCatching { file.launch(arrayOf("*/*")) }.onFailure { toast = "File picker unavailable" }
                        }
                        if (!compactComposer && (mode == "Chat" || mode == "Agent")) {
                            val level = AiEffortLevels.indexOf(thinking).coerceAtLeast(0)
                            Row(
                                Modifier.clip(CircleShape).background(if (effortOpen) AiPanelHigh else Color.Transparent)
                                    .aiClickable { effortOpen = !effortOpen }.padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val ultra = level == AiEffortLevels.lastIndex
                                Icon(androidx.compose.material.icons.Icons.Outlined.Bolt, null, tint = if (ultra) AiUltra else AiBlue, modifier = Modifier.size(16.dp))
                                Text("  Elora 2.5", color = AiText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text("  ${AiEffortNames[level]}", color = if (ultra) AiUltra else AiMuted, fontSize = 13.sp, fontWeight = if (ultra) FontWeight.SemiBold else FontWeight.Normal)
                                Icon(androidx.compose.material.icons.Icons.Outlined.ExpandMore, "Model and effort", tint = AiMuted,
                                    modifier = Modifier.size(18.dp).rotate(if (effortOpen) 180f else 0f))
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        if (!keyboardVisible && (mode == "Chat" || mode == "Agent")) iconButton(CreatorIcons.Waveform, "Live voice chat") {
                            voiceRoomOpen = true; voiceChatEnabled = true; if (!voiceSessionActive) requestVoiceInput()
                        }
                        if (!keyboardVisible && (mode == "Chat" || mode == "Agent")) iconButton(CreatorIcons.FolderOpen, if (tinyAsrService != null) "Offline TinyASR · manage models" else "Download TinyASR models") {
                            tinyAsrManagerOpen = true
                        }
                        if (!keyboardVisible) iconButton(CreatorIcons.Microphone, if (voiceSessionActive) "Pause dictation" else "Start dictation") {
                            requestVoiceInput()
                        }
                        if (voiceSessionActive) Text("Done", color = AiBlue, fontSize = 13.sp,
                            modifier = Modifier.clickable { finishVoiceInput(true) }.padding(horizontal = 6.dp))
                    }
                }
            // Compact icon-only navigation; hidden while typing.
            if (!keyboardVisible) Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("Chat", "Agent", "Options").forEach { destination ->
                    val active = (destination == "Options" && drawerOpen) || (destination != "Options" && mode == destination)
                    val icon = when(destination) {
                        "Chat" -> Icons.Default.Home
                        "Agent" -> CreatorIcons.Sparkle
                        else -> CreatorIcons.SlidersHorizontal
                    }
                    Column(
                        Modifier.weight(1f).padding(horizontal = 3.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if(active) AiPanelHigh else Color.Transparent)
                            .clickable {
                                if(destination == "Options") drawerOpen = true
                                else { drawerOpen = false; selectMode(destination) }
                            }
                            .padding(vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(icon, destination, tint = if(active) AiText else AiMuted, modifier = Modifier.size(21.dp))
                    }
                }
            }
            }
            // Drawer scrim
            AnimatedVisibility(drawerOpen, enter = fadeIn(), exit = fadeOut()) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { drawerOpen = false },
                )
            }
            AnimatedVisibility(
                drawerOpen,
                enter = slideInHorizontally { -it },
                exit = slideOutHorizontally { -it },
            ) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.width((maxWidth * 0.88f).coerceAtMost(360.dp)).fillMaxHeight().background(surface)
                            .padding(top = 12.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(NewAiName, color = AiText, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            iconButton(if (black) CreatorIcons.Sun else CreatorIcons.Moon, "Switch theme") { onBlack(!black) }
                            iconButton(CreatorIcons.MagnifyingGlass, "Search chats") { panel = "Search chats" }
                        }
                        LazyColumn(Modifier.weight(1f)) {
                            items(NewAiMenu.filter { it.label in NewAiPrimary }) { item ->
                                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 1.dp).clip(RoundedCornerShape(14.dp))
                                    .aiClickable { panel = item.label }.padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Icon(item.icon, contentDescription = null, tint = AiBlue, modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.width(14.dp))
                                    Text(item.label, color = AiText, fontSize = 16.sp)
                                }
                            }
                            item {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 1.dp).clip(RoundedCornerShape(14.dp))
                                    .aiClickable { settingsOpen = !settingsOpen }.padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Icon(CreatorIcons.SlidersHorizontal, contentDescription = null, tint = AiMuted, modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.width(14.dp))
                                    Text("Settings & more", color = AiText, fontSize = 16.sp, modifier = Modifier.weight(1f))
                                    Text(if (settingsOpen) "Hide" else "Show", color = AiMuted, fontSize = 13.sp)
                                }
                            }
                            if (settingsOpen) items(NewAiMenu.filter { it.label !in NewAiPrimary }) { item ->
                                Row(Modifier.fillMaxWidth().padding(start = 26.dp, end = 10.dp).clip(RoundedCornerShape(12.dp))
                                    .aiClickable { panel = item.label }.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Icon(item.icon, contentDescription = null, tint = AiMuted, modifier = Modifier.size(19.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Text(item.label, color = AiText, fontSize = 14.sp)
                                }
                            }
                            item {
                                val available = creditInfo?.optInt("total_remaining", 0) ?: 0
                                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)
                                    .clip(RoundedCornerShape(14.dp)).background(AiPanel)
                                    .clickable { panel = "AI credits"; drawerOpen = false }
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.Bolt, contentDescription = null, tint = AiBlue, modifier = Modifier.size(19.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("AI credits", color = AiText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                        Text("$available / ${creditInfo?.optInt("weekly_limit", 0) ?: 0} available", color = AiMuted, fontSize = 12.sp)
                                    }
                                    Icon(CreatorIcons.CaretDown, contentDescription = "Open credits", tint = AiMuted)
                                }
                            }
                            item { Text("Chats", color = AiMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 22.dp, top = 16.dp, bottom = 6.dp)) }
                            if (recents.isEmpty()) item { Text("No chats yet. Start one with New chat.", color = AiMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp)) }
                            items(recents) { id ->
                                Text(chatLines(chats, id).firstOrNull().orEmpty(), color = AiText, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).clip(RoundedCornerShape(14.dp))
                                        .aiClickable { openChat(id) }.padding(horizontal = 12.dp, vertical = 11.dp))
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier.clip(RoundedCornerShape(50)).background(AiPanel)
                                    .clickable { openChat() }
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(CreatorIcons.NotePencil, contentDescription = null, tint = AiText, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("New chat", color = AiText, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            }
                            Spacer(Modifier.weight(1f))
                            Box(
                                Modifier.size(44.dp).clip(CircleShape).background(actionColor)
                                    .clickable { panel = "Profile" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(initials, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            if (tinyAsrManagerOpen) Dialog(onDismissRequest = { if (!tinyAsrDownloadBusy) tinyAsrManagerOpen = false }) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                    .background(AiPanel).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("TinyASR offline models", color = AiText, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Text("Choose a language pack to download manually. Models are stored on this device, not in the APK.",
                        color = AiMuted, fontSize = 12.sp)
                    (TinyAsrAssets.languagePacks + mapOf("Voice detection" to "silero_vad.onnx.gz")).forEach { (label, filename) ->
                        val installed = TinyAsrAssets.installed(context, filename)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(label + if (installed) " · Saved" else "", color = AiText,
                                fontSize = 13.sp, modifier = Modifier.weight(1f))
                            androidx.compose.material3.TextButton(
                                enabled = !tinyAsrDownloadBusy,
                                onClick = {
                                    if (installed) {
                                        TinyAsrAssets.delete(context, filename)
                                        if (filename.endsWith(".tzf.gz")) tinyAsrPack = ""
                                        else tinyAsrVadReady = false
                                        tinyAsrDownloadStatus = "Deleted $label"
                                    } else {
                                        tinyAsrDownloadBusy = true
                                        tinyAsrDownloadStatus = "Downloading $label…"
                                        tinyAsrScope.launch {
                                            val result = TinyAsrAssets.download(context, filename) { percent ->
                                                tinyAsrDownloadStatus = "$label: $percent%"
                                            }
                                            result.onSuccess {
                                                if (filename.endsWith(".tzf.gz")) tinyAsrPack = it.name
                                                else tinyAsrVadReady = true
                                                tinyAsrDownloadStatus = "$label downloaded"
                                            }.onFailure { tinyAsrDownloadStatus = it.message ?: "Download failed" }
                                            tinyAsrDownloadBusy = false
                                        }
                                    }
                                }
                            ) { Text(if (installed) "Delete" else "Download", color = AiBlue) }
                        }
                    }
                    Text(tinyAsrDownloadStatus, color = AiMuted, fontSize = 12.sp)
                    Text("Local TinyASR inference requires the native engine. Until installed, Android speech recognition is used.",
                        color = AiMuted, fontSize = 11.sp)
                    androidx.compose.material3.TextButton(onClick = {
                        tinyAsrImport.launch(arrayOf("*/*"))
                    }) { Text("Import model file", color = AiBlue) }
                    androidx.compose.material3.TextButton(onClick = { tinyAsrManagerOpen = false },
                        enabled = !tinyAsrDownloadBusy) { Text("Close", color = AiText) }
                }
            }

            if (voiceRoomOpen) Dialog(onDismissRequest = {
                voiceRoomOpen = false; voiceChatEnabled = false; voiceResume = false
                if (voiceSessionActive) finishVoiceInput(false)
                tts.stop()
            }) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                    .background(if (black) Color(0xFF12151D) else Color(0xFFF4F7FC))
                    .padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Text("Elora Live Voice", color = AiText, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Box(Modifier.size(170.dp).clip(CircleShape).background(Color(0xFF315DB7)),
                        contentAlignment = Alignment.Center) {
                        Box(Modifier.size(if (voiceSessionActive) 124.dp else 106.dp)
                            .clip(CircleShape).background(Color(0xFF8AB5FF)), contentAlignment = Alignment.Center) {
                            Icon(CreatorIcons.Microphone, "Voice microphone", tint = Color.White, modifier = Modifier.size(44.dp))
                        }
                    }
                    Text(if (voiceSessionActive) "Listening…" else if (aiBusy) "Elora is thinking…"
                        else if (voiceResume) "Elora is speaking. Tap Talk to interrupt." else "Tap Talk to speak", color = AiText)
                    if (voicePartial.isNotBlank()) Text(voicePartial, color = AiMuted, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(if (voiceSessionActive) "Send" else "Talk", color = AiBlue,
                            modifier = Modifier.clickable {
                                if (voiceSessionActive) { voiceResume = true; finishVoiceInput(true) }
                                else { tts.stop(); voiceResume = false; requestVoiceInput() }
                            }.padding(14.dp))
                        Text("End", color = AiText, modifier = Modifier.clickable {
                            if (voiceSessionActive) finishVoiceInput(false)
                            voiceRoomOpen = false; voiceChatEnabled = false; voiceResume = false; tts.stop()
                        }.padding(14.dp))
                    }
                }
            }
            if (panel == "AI credits" || panel == "Usage & limits") {
                AiSheet(ai, "AI credits", onDismiss = { panel = "" }) {
                    val credits = creditInfo
                    if (credits == null) {
                        AiCard(ai) {
                            Text(creditError ?: "Loading your credits…", color = AiMuted, fontSize = 14.sp)
                        }
                    } else {
                        val remaining = credits.optInt("total_remaining")
                        val weekly = credits.optInt("weekly_remaining")
                        val limit = credits.optInt("weekly_limit").coerceAtLeast(1)
                        val used = credits.optInt("weekly_used")
                        val bonus = credits.optInt("purchased_remaining")
                        val fraction = (weekly.toFloat() / limit).coerceIn(0f, 1f)
                        val ringColor = if (fraction < .15f) Color(0xFFE5484D) else AiBlue
                        val animated by androidx.compose.animation.core.animateFloatAsState(fraction, androidx.compose.animation.core.tween(700), label = "ring")
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(AiPanel).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                                    val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 11.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                                    drawArc(AiPanelHigh, -90f, 360f, false, style = stroke)
                                    drawArc(ringColor, -90f, 360f * animated, false, style = stroke)
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("$remaining", color = AiText, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                                    Text("credits", color = AiMuted, fontSize = 12.sp)
                                }
                            }
                            Spacer(Modifier.width(18.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(if (remaining <= 0) "No credits left" else if (fraction < .15f) "Running low" else "You're all set", color = AiText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                Text("$weekly of $limit weekly credits left", color = AiMuted, fontSize = 13.sp)
                                Text("Resets Monday, 12:00 AM IST", color = AiMuted, fontSize = 12.sp)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AiStat(ai, "$used", "Used this week", Modifier.weight(1f))
                            AiStat(ai, "$limit", "Weekly limit", Modifier.weight(1f))
                            AiStat(ai, "$bonus", "Bonus balance", Modifier.weight(1f))
                        }
                        if (remaining <= 0) AiNote(ai, "Chat is paused until the next reset. Upgrade for a bigger weekly limit.")
                        AiButton(ai, if (remaining <= 0) "Get more credits" else "Upgrade for more credits") { castDooOpenSubscription?.invoke() }
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AiPanel).padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Bolt, contentDescription = null, tint = AiMuted, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Watch an ad for credits", color = AiMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                Text("Not available yet", color = AiMuted, fontSize = 12.sp)
                            }
                        }
                    }
                    Text("Refresh balance", color = AiBlue, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.align(Alignment.CenterHorizontally).clip(CircleShape).clickable { refreshCredits(force = true) }.padding(horizontal = 16.dp, vertical = 10.dp))
                }
            }
            else if (panel == "Model") AiModelSheet(ai) { panel = "" }
            else if (panel.isNotEmpty()) {
                val value = input.trim()
                val title = when (panel) {
                    "Mode" -> "Choose mode"
                    "Enable Auto?" -> "Turn on Auto"
                    "Delete chat?" -> "Delete this chat"
                    "Usage & limits" -> "Usage and limits"
                    else -> panel
                }
                val back: (() -> Unit)? = when (panel) {
                    "New automation" -> ({ panel = "Automations" })
                    "Delete chat?" -> ({ panel = "Tools" })
                    "Enable Auto?" -> ({ panel = "Mode" })
                    else -> null
                }
                AiSheet(ai, title, onDismiss = { panel = "" }, onBack = back) {
                    @Composable fun action(label: String, icon: ImageVector? = null, subtitle: String? = null, click: () -> Unit) =
                        AiRow(ai, label, subtitle, icon, onClick = click)
                    val hintFor = when (panel) {
                        "New automation" -> "Routine name"
                        "Search chats" -> "Find a message or project"
                        "Projects" -> "Project name"
                        "Memory" -> "Save a personal note"
                        "AI instructions" -> "Set your preferred tone, style and response rules"
                        "Upcoming" -> "Event title"
                        "Connections", "Shared links" -> "https://…"
                        else -> ""
                    }
                    @Composable fun field(minHeight: Int = 52) = AiField(ai, input, { input = it }, hintFor, minHeight)
                    when (panel) {
                        "AI instructions" -> {
                            AiNote(ai, "Set the tone, language and length of replies. Applied to future replies.")
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(AiPanel).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Allow PING to change app settings", color = AiText, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                    Text(if (pingCanEdit) "PING applies your requests right away, without asking" else "PING will only chat, nothing is changed", color = AiMuted, fontSize = 12.sp)
                                }
                                androidx.compose.material3.Switch(checked = pingCanEdit, onCheckedChange = {
                                    pingCanEdit = it; prefs.edit().putBoolean("ping_can_edit", it).apply()
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                })
                            }
                            AiChips {
                                listOf("Friendly", "Direct", "Rude", "Professional").forEach { style ->
                                    AiChip(ai, style) { input = "Respond in a ${style.lowercase()} tone. " + input }
                                }
                            }
                            field(120)
                            AiButton(ai, "Save instructions") {
                                prefs.edit().putString("ai_instructions", value.take(1000)).apply()
                                panel = ""
                                toast = "Instructions saved"
                            }
                        }
                        "Search chats" -> {
                            field()
                            val hits = recents.filter { id -> chatLines(chats, id).any { it.contains(value, true) } }
                            if (hits.isEmpty()) AiNote(ai, "No matching chats")
                            hits.forEach { id -> action(chatLines(chats, id).first { it.contains(value, true) }.take(100), subtitle = null) { openChat(id) } }
                        }
                        "Usage & limits" -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                AiStat(ai, "${recents.size}", "Chats", Modifier.weight(1f))
                                AiStat(ai, "${recents.sumOf { chatLines(chats, it).size }}", "Notes", Modifier.weight(1f))
                                AiStat(ai, "${data.toString().toByteArray().size / 1024} KB", "Saved here", Modifier.weight(1f))
                            }
                            AiNote(ai, "Commands run locally on this phone. No model credits used.")
                        }
                        "Projects" -> {
                            field()
                            if (value.isNotEmpty()) AiButton(ai, "Create project") {
                                openChat(java.util.UUID.randomUUID().toString())
                                selectMode("Notes")
                                draft = "Project • $value"
                                send()
                            }
                            val projects = recents.filter { chatLines(chats, it).firstOrNull()?.startsWith("Project • ") == true }
                            if (projects.isEmpty()) AiNote(ai, "No projects yet. Name one above to start.")
                            projects.forEach { id -> action(chatLines(chats, id).first().removePrefix("Project • "), CreatorIcons.FolderOpen) { openChat(id) } }
                        }
                        "Upcoming" -> {
                            field()
                            action("Schedule in calendar", CreatorIcons.Clock) {
                                launch(Intent(Intent.ACTION_INSERT, android.provider.CalendarContract.Events.CONTENT_URI)
                                    .putExtra(android.provider.CalendarContract.Events.TITLE, value))
                            }
                            action("View calendar", CreatorIcons.Clock) {
                                launch(Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/time/${System.currentTimeMillis()}")))
                            }
                        }
                        "Connections", "Shared links", "Memory" -> {
                            val key = panel
                            val links = key != "Memory"
                            val entries = data.optJSONArray(key) ?: JSONArray()
                            if (key == "Connections") AiNote(ai, "Save shortcuts to your creator services.")
                            field()
                            if (value.isNotEmpty()) AiButton(ai, "Save") {
                                if (links && (!value.startsWith("https://") || Uri.parse(value).host.isNullOrBlank())) {
                                    toast = "Enter a valid HTTPS address"
                                } else {
                                    save { it.put(key, entries.put(value)) }
                                    input = ""
                                }
                            }
                            if (entries.length() == 0) AiNote(ai, if (links) "Nothing saved yet." else "No notes saved yet.")
                            repeat(entries.length()) { index ->
                                val entry = entries.getString(index)
                                AiCard(ai) {
                                    Text(entry, color = ai.text, fontSize = 15.sp, lineHeight = 21.sp)
                                    AiChips {
                                        if (links) {
                                            AiChip(ai, "Open") { launch(Intent(Intent.ACTION_VIEW, Uri.parse(entry))) }
                                            AiChip(ai, "Share") { launch(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, entry), null)) }
                                        } else AiChip(ai, "Insert into draft") {
                                            selectMode("Notes")
                                            draft = "$draft $entry".trim()
                                            drawerOpen = false
                                            panel = ""
                                        }
                                        AiChip(ai, "Remove") { save { it.put(key, entries.apply { remove(index) }) } }
                                    }
                                }
                            }
                        }
                        "Tools" -> {
                            action("New chat", CreatorIcons.NotePencil) { openChat() }
                            action("Automations", CreatorIcons.Lightning) { panel = "Automations" }
                            action("Copy chat", CreatorIcons.Copy) {
                                val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                                clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("New chat", messages.joinToString("\n")))
                                toast = "Chat copied"
                            }
                            if (messages.isNotEmpty()) {
                                action("Share chat text", CreatorIcons.Share) {
                                    launch(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                                        .putExtra(Intent.EXTRA_TEXT, messages.joinToString("\n")), null))
                                }
                                AiRow(ai, "Delete current chat", icon = CreatorIcons.Trash, destructive = true) { panel = "Delete chat?" }
                            }
                        }
                        "Delete chat?" -> {
                            AiNote(ai, "This removes the chat from this phone. You can't undo it.")
                            AiButton(ai, "Delete permanently", destructive = true) {
                                chats.remove(current)
                                draft = ""
                                save { it.put("chats", chats) }
                                openChat()
                            }
                            AiButton(ai, "Cancel", primary = false) { panel = "" }
                        }
                        "Mode" -> {
                            listOf(
                                Triple("Chat", "Ask questions and generate code", CreatorIcons.Sparkle),
                                Triple("Agent", "Review actions before applying them", CreatorIcons.Robot),
                                Triple("Bot", "Run slash commands on this phone", CreatorIcons.TerminalWindow),
                                Triple("Auto", "Run spoken or typed requests immediately", CreatorIcons.Lightning),
                                Triple("Notes", "Write or dictate without running commands", CreatorIcons.NotePencil),
                            ).forEach { (id, hint, icon) ->
                                AiRow(ai, if (id == "Bot") "Command Bot" else id, hint, icon, selected = id == mode, chevron = false) {
                                    if (id == "Auto" && id != mode) panel = "Enable Auto?"
                                    else { selectMode(id); panel = "" }
                                }
                            }
                        }
                        "Enable Auto?" -> {
                            AiNote(ai, "Auto runs supported commands as soon as you tap send or finish speaking. Switch to Agent if you want to review first.")
                            AiButton(ai, "Enable Auto") { selectMode("Auto"); panel = "" }
                            AiButton(ai, "Cancel", primary = false) { panel = "" }
                        }
                        "Review actions" -> pending?.let { (command, plan) ->
                            AiCard(ai) { Text(command, color = ai.muted, fontSize = 14.sp) }
                            plan.forEachIndexed { i, step ->
                                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.Top) {
                                    Box(Modifier.size(26.dp).clip(CircleShape).background(ai.panelHigh), contentAlignment = Alignment.Center) {
                                        Text("${i + 1}", color = ai.blue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Text(step.description, color = ai.text, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.weight(1f).padding(top = 2.dp))
                                }
                            }
                            AiNote(ai, "Allow executes these actions once. Always allow remembers this exact combination of action categories on this device.")
                            AiButton(ai, "Allow") { runPlan(command, plan) }
                            AiButton(ai, "Always allow") {
                                val updated = alwaysAllowedActions + permissionKey(plan)
                                alwaysAllowedActions = updated
                                prefs.edit().putStringSet("ai_always_allowed_actions", updated).apply()
                                runPlan(command, plan)
                            }
                            AiButton(ai, "Decline", primary = false) { pending = null; panel = "" }
                            if (permissionKey(plan) in alwaysAllowedActions) {
                                AiButton(ai, "Revoke always allow", primary = false) {
                                    val updated = alwaysAllowedActions - permissionKey(plan)
                                    alwaysAllowedActions = updated
                                    prefs.edit().putStringSet("ai_always_allowed_actions", updated).apply()
                                }
                            }
                        }
                        "Commands" -> {
                            AiNote(ai, "Tap an example to try it. Use “and” to combine actions and put navigation last. Mic and game levels from 0% to 200% apply to a live stream right away.")
                            action("Open automations", CreatorIcons.Lightning) { panel = "Automations" }
                            (if (bot) CastDooBot.hints("/", routines).map { it.example } else CreatorCommands.examples).forEach { example ->
                                AiRow(ai, example, icon = CreatorIcons.TerminalWindow, chevron = false) {
                                    if (mode == "Notes") selectMode("Agent")
                                    draft = example
                                    drawerOpen = false
                                    panel = ""
                                }
                            }
                        }
                        "Automations" -> {
                            AiNote(ai, "Your approved workflows run only supported CastDoo actions. AI can suggest steps, but never silently changes an enabled routine or controls other apps.")
                            AiButton(ai, "Create automation") { panel = "New automation" }
                            (CreatorCommands.presets + routines).forEach { (name, body) ->
                                AiCard(ai) {
                                    Text(name.replaceFirstChar { it.uppercase() }, color = ai.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    Text(body, color = ai.muted, fontSize = 14.sp, lineHeight = 20.sp)
                                    AiChips {
                                        AiChip(ai, "Run", selected = true) { submit("run $name", true) }
                                        if (name in routines) AiChip(ai, "Remove routine") {
                                            save { it.put("automations", routinesJson.apply { remove(name) }) }
                                        }
                                    }
                                }
                            }
                        }
                        "New automation" -> {
                            var steps by remember { mutableStateOf("") }
                            field()
                            AiNote(ai, "Design a rule-based workflow yourself or describe it in one message. Review every action before saving. Cross-app control and background triggers are not enabled in this release.")
                            val blocks = remember { mutableStateListOf<String>() }
                            blocks.forEachIndexed { index, block ->
                                AiCard(ai) {
                                    Text("${index + 1}. $block", color = AiText)
                                    AiChips {
                                        AiChip(ai, "Remove") { blocks.removeAt(index) }
                                        if (index > 0) AiChip(ai, "Move up") {
                                            val previous = blocks[index - 1]
                                            blocks[index - 1] = block
                                            blocks[index] = previous
                                        }
                                        if (index < blocks.lastIndex) AiChip(ai, "Move down") {
                                            val next = blocks[index + 1]
                                            blocks[index + 1] = block
                                            blocks[index] = next
                                        }
                                    }
                                }
                            }
                            AiChips {
                                AiChip(ai, "+ 720p") { blocks.add("set 720p") }
                                AiChip(ai, "+ 30 fps") { blocks.add("set 30 fps") }
                                AiChip(ai, "+ Studio") { blocks.add("open studio") }
                            }
                            AiField(ai, steps, { steps = it.take(512) }, "Or describe workflow in words", minHeight = 88)
                            val workflow = if (steps.isNotBlank()) steps else blocks.joinToString(" and ")
                            val plan = CastDooBot.plan(workflow, emptyMap())
                            if (workflow.isNotBlank()) AiCard(ai) {
                                Text(plan?.joinToString("\n") { it.description } ?: "Check the command names and order.", color = ai.text, fontSize = 15.sp, lineHeight = 21.sp)
                            }
                            var approved by remember { mutableStateOf(false) }
                            AiChips {
                                AiChip(ai, if (approved) "✓ I approve these steps" else "Review and approve steps", selected = approved) { approved = !approved }
                            }
                            AiButton(ai, "Save approved routine") {
                                val name = value.lowercase()
                                when {
                                    !name.matches(Regex("[\\p{L}\\p{M}0-9]+(?: [\\p{L}\\p{M}0-9]+)*")) || name.length > 36 ->
                                        toast = "Use a short name with letters or numbers"
                                    name in routines || name in CreatorCommands.presets -> toast = "Choose a different name"
                                    plan == null || workflow.trim().removePrefix("/").startsWith("run ", true) -> toast = "Use commands from the list"
                                    !approved -> toast = "Review and approve every step first"
                                    else -> {
                                        save { it.put("automations", routinesJson.put(name, workflow.trim())) }
                                        panel = "Automations"
                                    }
                                }
                            }
                        }
                        "Profile" -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                            Box(Modifier.size(56.dp).clip(CircleShape).background(actionColor), contentAlignment = Alignment.Center) {
                                Text(initials, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(14.dp))
                            Text(CastDooMyProfile.name.ifBlank { "CastDoo" }, color = ai.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

        }
    }
}
