package app.streamforge.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private const val PLAYOVIA_AI_CHAT_URL = "https://streamforge-cloudflare-voice.mranit66.workers.dev/api/ai/chat"
private const val NOTICE = "Notice"

private enum class AiTab(val label: String) { Chat("Chat"), Agent("Agent"), Options("Options"), Tools("Tools"), Schedule("Schedule"), History("History") }

private val SCENE_PROMPT = "Design a stream scene for: %s\n" +
    "Reply with ONLY one JSON object, no prose: {\"name\":\"short name\",\"layers\":[{\"kind\":\"background|text|timer|camera|screen|frame\"," +
    "\"text\":\"label\",\"x\":0.1,\"y\":0.1,\"w\":0.3,\"h\":0.2,\"color\":\"#FFFFFF\"}]}. " +
    "x,y,w,h are fractions of the canvas (0 to 1). Use at most 6 layers."

private val REMINDER_CHOICES = listOf("15 min" to 15L * 60_000L, "1 hour" to 3_600_000L, "3 hours" to 3L * 3_600_000L, "Tomorrow" to 86_400_000L)

@Composable
fun PlayoviaAiPage(onBack: () -> Unit, appContext: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val deviceId = remember {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
    }
    val savedChats = remember { CastDooAiStore.loadChats(context) }
    val savedId = remember { CastDooAiStore.currentChatId(context) }
    val restored = remember { savedChats.firstOrNull { it.id == savedId } }
    var chatId by remember { mutableStateOf(restored?.id ?: savedId ?: UUID.randomUUID().toString()) }
    var messages by remember { mutableStateOf(restored?.messages ?: listOf<AiMsg>()) }
    var chats by remember { mutableStateOf(savedChats) }
    var reminders by remember { mutableStateOf(CastDooAiStore.loadReminders(context)) }
    var tab by remember { mutableStateOf(AiTab.Chat) }
    var prompt by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var selectedKey by remember { mutableStateOf("auto") }
    var pendingImage by remember { mutableStateOf<String?>(null) }
    var pendingMime by remember { mutableStateOf<String?>(null) }
    var imageError by remember { mutableStateOf<String?>(null) }
    var sceneIdea by remember { mutableStateOf("") }
    var customKeyOpen by remember { mutableStateOf(false) }
    var reminderTitle by remember { mutableStateOf("") }
    var reminderChoice by remember { mutableStateOf(1) }
    var reminderCustom by remember { mutableStateOf("") }
    var historyQuery by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<AiChat?>(null) }
    val listState = rememberLazyListState()

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val mime = context.contentResolver.getType(uri)?.lowercase()
                    require(mime == "image/jpeg" || mime == "image/png" || mime == "image/webp") { "Choose a JPG, PNG, or WebP image." }
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Could not read this image.")
                    require(bytes.size <= 1_700_000) { "Image is too large. Choose an image under 1.7 MB." }
                    Base64.encodeToString(bytes, Base64.NO_WRAP) to mime!!
                }
            }.onSuccess { pendingImage = it.first; pendingMime = it.second; imageError = null }
                .onFailure { imageError = it.message ?: "Could not attach image." }
        }
    }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    fun persist() {
        CastDooAiStore.setCurrentChatId(context, chatId)
        val saved = messages.filter { it.who != NOTICE }
        val pinned = chats.firstOrNull { it.id == chatId }?.pinned == true
        chats = upsertAiChat(chats, AiChat(chatId, aiChatTitle(saved), System.currentTimeMillis(), pinned, saved))
        CastDooAiStore.saveChats(context, chats)
    }

    fun newChat() {
        chatId = UUID.randomUUID().toString()
        CastDooAiStore.setCurrentChatId(context, chatId)
        messages = emptyList()
        prompt = ""
        pendingImage = null
        pendingMime = null
        tab = AiTab.Chat
    }

    fun shareText(text: String) {
        val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
        runCatching { context.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun addSceneToStudio(text: String) {
        val scene = parseAiScene(text)
        if (scene == null) { toast("No scene found in this reply"); return }
        val prefs = context.getSharedPreferences("streamforge_studio", Context.MODE_PRIVATE)
        val current = decodeScenes(prefs.getString("scenes", null)).scenes.ifEmpty { defaultScenes() }
        if (!canAddScene(current)) { toast("Scene limit reached. Delete one in Scenes first."); return }
        val next = sanitizeScenes(appendScene(current, scene))
        prefs.edit().putString("scenes", encodeScenes(next)).commit()
        CastDooFeedback.perform(context, CastDooCue.Success)
        toast("Added to your scenes")
    }

    /** Sends one turn, keeps it in the local chat, and returns the reply (null on failure). */
    suspend fun ask(shown: String, message: String, image: String? = null, mime: String? = null): String? {
        val history = messages.filter { it.who != NOTICE }
        messages = messages + AiMsg("user", shown, System.currentTimeMillis())
        sending = true
        return try {
            val result = requestPlayoviaAi(context, deviceId, chatId, appContext, history, message, selectedKey, image, mime)
            messages = messages + AiMsg("assistant", result.first, System.currentTimeMillis(), result.second)
            persist()
            CastDooFeedback.perform(context, CastDooCue.Success)
            result.first
        } catch (error: Exception) {
            messages = messages + AiMsg("assistant", error.message ?: "Playovia AI is unavailable. Try again.", System.currentTimeMillis(), NOTICE)
            persist()
            null
        } finally {
            sending = false
        }
    }

    fun send() {
        val text = prompt.trim()
        if ((text.isEmpty() && pendingImage == null) || sending) return
        val image = pendingImage
        val mime = pendingMime
        prompt = ""
        pendingImage = null
        pendingMime = null
        imageError = null
        scope.launch {
            ask((if (image != null) "Image attached\n" else "") + text.ifBlank { "Please look at this image." },
                text.ifBlank { "Please analyse the attached image." }, image, mime)
        }
    }

    fun runWorkflow(flow: AiWorkflow) {
        if (sending) return
        newChat()
        scope.launch {
            for ((i, step) in flow.steps.withIndex()) {
                progress = "${flow.title}: step ${i + 1} of ${flow.steps.size}"
                if (ask(step, step) == null) break
            }
            progress = ""
        }
    }

    fun buildScene() {
        val idea = sceneIdea.trim()
        if (idea.isEmpty() || sending) return
        sceneIdea = ""
        newChat()
        scope.launch {
            progress = "Building your scene"
            ask("Build a scene: $idea", SCENE_PROMPT.format(idea.take(300)))
            progress = ""
        }
    }

    fun addReminder() {
        val title = reminderTitle.trim()
        if (title.isEmpty()) { toast("Add a title first"); return }
        val now = System.currentTimeMillis()
        val at = parseReminderOffset(reminderCustom, now) ?: (now + REMINDER_CHOICES[reminderChoice].second)
        if (pendingReminders(reminders, now).size >= AI_MAX_REMINDERS) { toast("Reminder list is full"); return }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val item = AiReminder(nextReminderId(reminders, now), title.take(80), at)
        reminders = (reminders + item).sortedBy { it.atMillis }
        CastDooAiStore.saveReminders(context, reminders)
        CastDooReminders.schedule(context, item)
        reminderTitle = ""
        reminderCustom = ""
        CastDooFeedback.perform(context, CastDooCue.Success)
        toast("Reminder set")
    }

    LaunchedEffect(messages.size, sending) {
        if (tab == AiTab.Chat && messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex + if (sending) 1 else 0)
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete this chat?") },
            text = { Text("“${target.title}” will be removed from this phone. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    chats = deleteAiChat(chats, target.id)
                    CastDooAiStore.saveChats(context, chats)
                    if (target.id == chatId) newChat()
                    deleteTarget = null
                }) { Text("Delete", color = CastDooPalette.Danger) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Keep") } }
        )
    }

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(CastDooPalette.PinkTint.copy(alpha = .6f), CastDooPalette.LightBackground, CastDooPalette.BlueTint.copy(alpha = .55f)))).padding(horizontal = 16.dp)) {
        // Header
        Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(onClick = onBack, color = CastDooPalette.Surface, shape = CircleShape, border = BorderStroke(1.dp, CastDooPalette.Rule)) {
                Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = CastDooPalette.Text, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(10.dp))
            AiOrb(34)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Playovia AI", color = CastDooPalette.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(if (sending) (progress.ifBlank { "Thinking…" }) else "Knows your live stream settings", color = CastDooPalette.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(50), border = BorderStroke(1.dp, CastDooPalette.Rule)) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Auto", color = CastDooPalette.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
            IconButton(onClick = { newChat() }, enabled = !sending) {
                Icon(Icons.Outlined.Add, contentDescription = "New chat", tint = CastDooPalette.Accent)
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                AiTab.Agent -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Spacer(Modifier.height(18.dp))
                    AiOrb(78)
                    Text("CastDoo Agent", color = CastDooPalette.Text, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text("Your personal creator assistant", color = CastDooPalette.Muted, fontSize = 13.sp)
                    AiCard {
                        Text("Agent workspace", color = CastDooPalette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text("Plan tasks, prepare emails and organize creator workflows in one place. Connected actions and scheduled execution will be enabled after account permissions and a secure task runner are ready.", color = CastDooPalette.Muted, fontSize = 13.sp, lineHeight = 19.sp)
                        AiButton("Draft a task with AI") {
                            prompt = "Help me plan a task. Ask for the recipient, action, date and time, then prepare a confirmation checklist. Do not claim any action was executed."
                            tab = AiTab.Chat
                        }
                    }
                    AiCard {
                        Text("Floating agent", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text("A compact draggable assistant that can stay above CastDoo. System-wide overlay requires Android permission and will be added with the agent execution service.", color = CastDooPalette.Muted, fontSize = 13.sp)
                        Text("Design preview · Not active yet", color = CastDooPalette.Accent, fontSize = 12.sp)
                    }
                    AiCard {
                        Text("Upcoming capabilities", color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("Scheduled reminders  •  Email drafts and sending with approval  •  Multi-step workflows  •  Task history", color = CastDooPalette.Muted, fontSize = 13.sp, lineHeight = 20.sp)
                    }
                }
                AiTab.Options -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AiCard {
                        Text("AI options", color = CastDooPalette.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text("Manage AI tools and your saved work.", color = CastDooPalette.Muted, fontSize = 13.sp)
                    }
                    AiCard {
                        AiButton("Tools and workflows", filled = false) { tab = AiTab.Tools }
                        AiButton("Schedules and reminders", filled = false) { tab = AiTab.Schedule }
                        AiButton("Chat history", filled = false) { tab = AiTab.History }
                    }
                }
                AiTab.Chat -> {
                    if (messages.isEmpty()) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
                            AiOrb(56)
                            Spacer(Modifier.height(14.dp))
                            Text("What are we making?", color = CastDooPalette.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            Text("Ask anything, or pick a quick start.", color = CastDooPalette.Muted, fontSize = 14.sp)
                            Spacer(Modifier.height(16.dp))
                            listOf(
                                Triple("Check my stream settings", "Reads your live bitrate and fps", CastDooPalette.BlueTint),
                                Triple("Write a stream title", "Three short options", CastDooPalette.PinkTint),
                                Triple("Plan a stream schedule", "A simple week to start with", CastDooPalette.LavenderTint)
                            ).forEachIndexed { i, (label, hint, tint) ->
                                val text = listOf(
                                    "Check my live settings from the app context and tell me what to fix.",
                                    "Write 3 short, catchy titles for my next stream.",
                                    "Plan a simple weekly streaming schedule for a small channel."
                                )[i]
                                Surface(
                                    color = tint, shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).castDooPress(cue = CastDooCue.Select) {
                                        if (!sending) scope.launch { ask(label, text) }
                                    }
                                ) {
                                    Column(Modifier.padding(horizontal = 16.dp, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(label, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                        Text(hint, color = CastDooPalette.Muted, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
                            items(messages) { m ->
                                AiBubble(
                                    m,
                                    hasScene = m.role == "assistant" && m.who != NOTICE && parseAiScene(m.text) != null,
                                    onCopy = { clipboard.setText(AnnotatedString(m.text)); toast("Copied") },
                                    onShare = { shareText(m.text) },
                                    onAddScene = { addSceneToStudio(m.text) }
                                )
                            }
                            if (sending) item { Text(progress.ifBlank { "Thinking…" }, color = CastDooPalette.Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp)) }
                        }
                    }
                }
                AiTab.Tools -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AiCard {
                        Text("Scene builder", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text("Describe a scene. The AI lays out text, timers and camera spots, and you add it to Scenes in one tap.", color = CastDooPalette.Muted, fontSize = 13.sp, lineHeight = 18.sp)
                        AiField(sceneIdea, { sceneIdea = it.take(200) }, "e.g. starting soon with a countdown")
                        AiButton(if (sending) "Working…" else "Build scene", enabled = sceneIdea.isNotBlank() && !sending) { buildScene() }
                    }
                    Text("Auto work", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
                    Text("Runs several steps in a row and saves the result as a chat.", color = CastDooPalette.Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
                    AI_WORKFLOWS.forEach { flow ->
                        AiCard {
                            Text(flow.title, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text("${flow.summary} ${flow.steps.size} steps.", color = CastDooPalette.Muted, fontSize = 13.sp, lineHeight = 18.sp)
                            AiButton("Run", enabled = !sending, filled = false) { runWorkflow(flow) }
                        }
                    }
                    AiCard {
                        Row(Modifier.fillMaxWidth().clickable { customKeyOpen = !customKeyOpen }, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Use your own API key", color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text("Chat with another provider. The key stays on this phone.", color = CastDooPalette.Muted, fontSize = 13.sp)
                            }
                            Text(if (customKeyOpen) "Hide" else "Open", color = CastDooPalette.Accent, fontSize = 13.sp)
                        }
                        AnimatedVisibility(customKeyOpen) { AiAssistantPanel() }
                    }
                }
                AiTab.Schedule -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AiCard {
                        Text("New reminder", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        AiField(reminderTitle, { reminderTitle = it.take(80) }, "e.g. Go live on YouTube")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            REMINDER_CHOICES.forEachIndexed { i, (label, _) ->
                                val on = reminderChoice == i && reminderCustom.isBlank()
                                Surface(
                                    color = if (on) CastDooPalette.Accent else CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(50),
                                    modifier = Modifier.castDooPress(cue = CastDooCue.Select) { reminderChoice = i; reminderCustom = "" }
                                ) { Text(label, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = if (on) CastDooPalette.LightSurface else CastDooPalette.Text, fontSize = 12.sp) }
                            }
                        }
                        AiField(reminderCustom, { reminderCustom = it.take(24) }, "Or type: in 45 minutes")
                        AiButton("Set reminder", enabled = reminderTitle.isNotBlank()) { addReminder() }
                        Text("Reminders show as a notification. They can arrive a few minutes late when the phone is idle.", color = CastDooPalette.Muted, fontSize = 12.sp, lineHeight = 17.sp)
                    }
                    val now = System.currentTimeMillis()
                    val upcoming = pendingReminders(reminders, now)
                    val past = reminders.filter { it !in upcoming }.sortedByDescending { it.atMillis }.take(5)
                    if (upcoming.isEmpty()) {
                        Text("No upcoming reminders.", color = CastDooPalette.Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
                    }
                    (upcoming + past).forEach { r ->
                        val isPast = r in past
                        AiCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.title, color = if (isPast) CastDooPalette.Muted else CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2)
                                    Text((if (isPast) "Done · " else "") + SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).format(Date(r.atMillis)), color = CastDooPalette.Muted, fontSize = 12.sp)
                                }
                                IconButton(onClick = {
                                    CastDooReminders.cancel(context, r)
                                    reminders = reminders.filter { it.id != r.id }
                                    CastDooAiStore.saveReminders(context, reminders)
                                }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete reminder", tint = CastDooPalette.Muted) }
                            }
                        }
                    }
                    AiButton("Ask AI for a weekly stream plan", enabled = !sending, filled = false) {
                        newChat()
                        scope.launch { ask("Plan my weekly stream schedule", "Plan a simple weekly streaming schedule for me with start times, and say what to prepare before each stream.") }
                    }
                }
                AiTab.History -> Column(Modifier.fillMaxSize()) {
                    AiField(historyQuery, { historyQuery = it.take(40) }, "Search your chats", leading = { Icon(Icons.Outlined.Search, contentDescription = null, tint = CastDooPalette.Muted, modifier = Modifier.size(18.dp)) })
                    Spacer(Modifier.height(8.dp))
                    val shown = searchAiChats(chats, historyQuery)
                    if (shown.isEmpty()) {
                        Text(if (chats.isEmpty()) "Your chats are saved on this phone. Start one in the Chat tab." else "No chats match “${historyQuery.trim()}”.", color = CastDooPalette.Muted, fontSize = 13.sp, modifier = Modifier.padding(4.dp))
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
                        items(shown, key = { it.id }) { c ->
                            Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, CastDooPalette.Rule),
                                modifier = Modifier.fillMaxWidth().castDooPress(cue = CastDooCue.Select) {
                                    if (!sending) { chatId = c.id; CastDooAiStore.setCurrentChatId(context, c.id); messages = c.messages; tab = AiTab.Chat }
                                }) {
                                Row(Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(c.title, color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${c.messages.size} messages · " + SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(c.updatedAt)), color = CastDooPalette.Muted, fontSize = 12.sp)
                                    }
                                    IconButton(onClick = {
                                        chats = sortAiChats(chats.map { if (it.id == c.id) it.copy(pinned = !it.pinned) else it })
                                        CastDooAiStore.saveChats(context, chats)
                                    }) { Icon(Icons.Outlined.PushPin, contentDescription = if (c.pinned) "Unpin chat" else "Pin chat", tint = if (c.pinned) CastDooPalette.Accent else CastDooPalette.Muted, modifier = Modifier.size(19.dp)) }
                                    IconButton(onClick = { shareText(aiChatAsText(c)) }) { Icon(Icons.Outlined.Share, contentDescription = "Share chat", tint = CastDooPalette.Muted, modifier = Modifier.size(19.dp)) }
                                    IconButton(onClick = { deleteTarget = c }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete chat", tint = CastDooPalette.Muted, modifier = Modifier.size(19.dp)) }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (tab == AiTab.Chat) {
            if (pendingImage != null || imageError != null) {
                Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(imageError ?: "Image attached", color = if (imageError != null) CastDooPalette.Danger else CastDooPalette.Text, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { pendingImage = null; pendingMime = null; imageError = null }) { Text("Remove", fontSize = 12.sp) }
                }
            }
            Surface(Modifier.fillMaxWidth().padding(bottom = 10.dp), color = CastDooPalette.Surface, shape = RoundedCornerShape(28.dp), border = BorderStroke(1.dp, CastDooPalette.Rule)) {
                Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { imagePicker.launch("image/*") }, enabled = !sending) {
                        Icon(Icons.Outlined.AttachFile, contentDescription = "Attach image", tint = CastDooPalette.Muted)
                    }
                    BasicTextField(
                        value = prompt, onValueChange = { prompt = it.take(1200) },
                        modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                        textStyle = TextStyle(color = CastDooPalette.Text, fontSize = 14.sp, lineHeight = 19.sp),
                        cursorBrush = Brush.verticalGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink)),
                        keyboardOptions = KeyboardOptions(), maxLines = 4,
                        decorationBox = { inner -> Box { if (prompt.isEmpty()) Text("Message Playovia AI", color = CastDooPalette.Muted, fontSize = 14.sp); inner() } }
                    )
                    val ready = (prompt.isNotBlank() || pendingImage != null) && !sending
                    Surface(onClick = { send() }, enabled = ready, color = Color.Transparent, shape = CircleShape) {
                        Box(
                            Modifier.size(40.dp).background(if (ready) Brush.linearGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentAlt)) else Brush.linearGradient(listOf(CastDooPalette.SurfaceRaised, CastDooPalette.SurfaceRaised)), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (sending) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = CastDooPalette.Accent)
                            else Icon(Icons.Default.Send, contentDescription = "Send message", tint = if (ready) CastDooPalette.LightSurface else CastDooPalette.Muted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
        // Bottom navigation stays below the message composer, matching the three-icon reference.
        Surface(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            color = CastDooPalette.SurfaceRaised,
            shape = RoundedCornerShape(30.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(AiTab.Chat, AiTab.Agent, AiTab.Options).forEach { item ->
                    val selected = tab == item || (item == AiTab.Options && tab in listOf(AiTab.Tools, AiTab.Schedule, AiTab.History))
                    Surface(
                        onClick = { tab = item },
                        color = if (selected) CastDooPalette.LightSurface else Color.Transparent,
                        shape = RoundedCornerShape(23.dp),
                        modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
                    ) {
                        Column(
                            Modifier.padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = when(item) {
                                    AiTab.Chat -> Icons.Default.Home
                                    AiTab.Agent -> Icons.Outlined.AutoAwesome
                                    else -> Icons.Outlined.GridView
                                },
                                contentDescription = item.label,
                                tint = if(selected) CastDooPalette.Accent else CastDooPalette.Muted,
                                modifier = Modifier.size(23.dp)
                            )
                            Text(item.label, color = if(selected) CastDooPalette.Text else CastDooPalette.Muted, fontSize = 10.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun AiField(value: String, onChange: (String) -> Unit, hint: String, leading: (@Composable () -> Unit)? = null) {
    Surface(color = CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            leading?.invoke()
            BasicTextField(
                value = value, onValueChange = onChange, singleLine = true, modifier = Modifier.weight(1f),
                textStyle = TextStyle(color = CastDooPalette.Text, fontSize = 14.sp),
                cursorBrush = Brush.verticalGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink)),
                decorationBox = { inner -> Box { if (value.isEmpty()) Text(hint, color = CastDooPalette.Muted, fontSize = 14.sp); inner() } }
            )
        }
    }
}

@Composable
private fun AiButton(label: String, enabled: Boolean = true, filled: Boolean = true, onClick: () -> Unit) {
    Surface(
        color = if (filled) (if (enabled) CastDooPalette.Accent else CastDooPalette.SurfaceRaised) else Color.Transparent,
        shape = RoundedCornerShape(50),
        border = if (filled) null else BorderStroke(1.dp, if (enabled) CastDooPalette.Accent else CastDooPalette.Rule),
        modifier = Modifier.fillMaxWidth().castDooPress(enabled = enabled, cue = CastDooCue.Tap, onClick = onClick)
    ) {
        Box(Modifier.padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                color = if (filled && enabled) CastDooPalette.LightSurface else if (enabled) CastDooPalette.Accent else CastDooPalette.Muted)
        }
    }
}

@Composable
private fun AiBubble(m: AiMsg, hasScene: Boolean, onCopy: () -> Unit, onShare: () -> Unit, onAddScene: () -> Unit) {
    if (m.role == "user") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(Modifier.widthIn(max = 300.dp).background(Brush.linearGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentAlt)), RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp))) {
                Text(m.text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = CastDooPalette.LightSurface, fontSize = 14.sp, lineHeight = 20.sp)
            }
        }
        return
    }
    val notice = m.who == NOTICE
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
    if (!notice) AiOrb(26) else Spacer(Modifier.width(26.dp))
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (!notice) Text(m.who, color = CastDooPalette.Muted, fontSize = 11.sp, modifier = Modifier.padding(start = 4.dp))
        Surface(
            color = if (notice) CastDooPalette.WarningSurface else CastDooPalette.Surface,
            shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp),
            border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Text(m.text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = CastDooPalette.Text, fontSize = 14.sp, lineHeight = 21.sp)
        }
        if (!notice) Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCopy, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp), modifier = Modifier.height(30.dp)) { Text("Copy", fontSize = 12.sp, color = CastDooPalette.Muted) }
            TextButton(onClick = onShare, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp), modifier = Modifier.height(30.dp)) { Text("Share", fontSize = 12.sp, color = CastDooPalette.Muted) }
            if (hasScene) TextButton(onClick = onAddScene, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp), modifier = Modifier.height(30.dp)) { Text("Add to scenes", fontSize = 12.sp, color = CastDooPalette.Accent, fontWeight = FontWeight.SemiBold) }
        }
    }
    }
}

@Composable
private fun AiOrb(size: Int) {
    Box(
        Modifier.size(size.dp).background(Brush.linearGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink)), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size((size * 0.34f).dp).background(CastDooPalette.LightSurface.copy(alpha = .9f), CircleShape))
    }
}

private suspend fun requestPlayoviaAi(
    context: Context,
    deviceId: String,
    chatId: String,
    appContext: String,
    history: List<AiMsg>,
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
