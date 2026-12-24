package app.streamforge.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.platform.LocalContext
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONArray
import org.json.JSONObject

private const val NewAiName = "CastDoo AI"

private val AiBlack = Color(0xFF000000)
private val AiPanel = Color(0xFF1C1C1E)
private val AiPanelHigh = Color(0xFF2C2C2E)
private val AiText = Color(0xFFF2F2F7)
private val AiMuted = Color(0xFF8E8E93)
private val AiBlue = Color(0xFF4C8DFF)
private val AiGreen = Color(0xFF2FBF71)

private data class NewAiMessage(val fromUser: Boolean, val text: String)

private data class NewAiMenuItem(val label: String, val icon: ImageVector)

private val NewAiMenu = listOf(
    NewAiMenuItem("Projects", Icons.Outlined.FolderOpen),
    NewAiMenuItem("Usage & limits", Icons.Outlined.BarChart),
    NewAiMenuItem("Memory", Icons.Outlined.BookmarkBorder),
    NewAiMenuItem("Upcoming", Icons.Outlined.Schedule),
    NewAiMenuItem("Connections", Icons.Outlined.Link),
    NewAiMenuItem("Shared links", Icons.Outlined.Share),
    NewAiMenuItem("Tools", Icons.Outlined.Bolt),
)

@Composable
internal fun CastDooNewAiPopup(onDismiss: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val firstName = remember { CastDooMyProfile.name.trim().substringBefore(' ') }
    val initials = remember {
        CastDooMyProfile.name.trim().split(' ').filter { it.isNotBlank() }.take(2)
            .joinToString("") { it.take(1).uppercase() }.ifBlank { "CD" }
    }
    val context = LocalContext.current
    val uid = FirebaseAuth.getInstance().currentUser?.uid
    val prefs = remember(uid) { context.getSharedPreferences("creator_notes_${uid ?: "guest"}", 0) }
    var data by remember(prefs) { mutableStateOf(JSONObject(prefs.getString("workspace", "{}") ?: "{}")) }
    var current by remember(prefs) { mutableStateOf(data.optString("active")) }
    var draft by remember(prefs) { mutableStateOf(data.optString("draft")) }
    var drawerOpen by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf("") }
    var input by remember(panel) { mutableStateOf("") }
    var toast by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val chats = data.optJSONObject("chats") ?: JSONObject()
    val recents = chats.keys().asSequence().sortedByDescending { chats.getJSONObject(it).optLong("time") }.toList()
    fun lines(id: String): List<String> {
        val array = chats.optJSONObject(id)?.optJSONArray("notes") ?: return emptyList()
        return List(array.length()) { array.getString(it) }
    }
    val messages = lines(current)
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
        val drafts = data.optJSONObject("drafts") ?: JSONObject()
        drafts.put(current, draft)
        data.put("drafts", drafts)
        current = id
        draft = drafts.optString(id)
        drawerOpen = false
        panel = ""
        save {}
    }
    fun send() {
        val note = draft.trim()
        if (note.isEmpty()) return
        if (current.isEmpty()) {
            data.optJSONObject("drafts")?.remove("")
            current = java.util.UUID.randomUUID().toString()
        }
        val chat = chats.optJSONObject(current) ?: JSONObject()
        val notes = chat.optJSONArray("notes") ?: JSONArray()
        draft = ""
        save { it.put("chats", chats.put(current, chat.put("notes", notes.put(note)).put("time", System.currentTimeMillis()))) }
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    fun launch(intent: Intent) {
        try { context.startActivity(intent) }
        catch (_: Exception) { toast = "No compatible app available" }
    }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let {
            draft = "$draft $it".trim()
        }
    }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            draft = "$draft\n$uri".trim()
        }.onFailure { toast = "Could not keep access to this file" }
    }
    LaunchedEffect(toast) {
        if (toast != null) {
            android.widget.Toast.makeText(context, toast, android.widget.Toast.LENGTH_SHORT).show()
            toast = null
        }
    }
    LaunchedEffect(current, messages.size) {
        if (messages.isNotEmpty()) listState.scrollToItem(messages.lastIndex)
    }

    Dialog(
        onDismissRequest = { if (drawerOpen) drawerOpen = false else onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(Modifier.fillMaxSize(), color = AiBlack) {
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(bottom = 10.dp)) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onDismiss)
                        RoundIconButton(Icons.Outlined.Menu, "Open menu") { drawerOpen = true }
                        Text(NewAiName, color = AiText, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        RoundIconButton(Icons.Outlined.BarChart, "Usage & limits") { panel = "Usage & limits" }
                    }

                    // Conversation / greeting
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (messages.isEmpty()) {
                            val who = if (firstName.isBlank()) "Hey there." else "Hey, $firstName."
                            Text(
                                "$who\nWhat are we working on?",
                                modifier = Modifier.align(Alignment.Center).padding(horizontal = 36.dp),
                                color = AiMuted,
                                fontSize = 24.sp,
                                lineHeight = 31.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                            )
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(messages) { m ->
                                    MessageBubble(NewAiMessage(true, m))
                                    m.lines().filter { line -> line.startsWith("content://") && context.contentResolver.persistedUriPermissions.any { it.isReadPermission && it.uri.toString() == line } }.forEach { ref ->
                                        Text("Open attachment", color = AiBlue, modifier = Modifier.clickable {
                                            launch(Intent(Intent.ACTION_VIEW, Uri.parse(ref)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                                        }.padding(10.dp))
                                    }
                                }
                            }
                        }
                    }

                    // Composer
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 6.dp)) {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(AiPanel)
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Box(
                                Modifier.size(40.dp).clip(CircleShape).background(AiPanelHigh)
                                    .clickable { runCatching { file.launch(arrayOf("*/*")) }.onFailure { toast = "File picker unavailable" } },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "Add", tint = AiText, modifier = Modifier.size(22.dp))
                            }
                            Box(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 9.dp)) {
                                if (draft.isEmpty()) {
                                    Text("Write a note", color = AiMuted, fontSize = 16.sp)
                                }
                                BasicTextField(
                                    value = draft,
                                    onValueChange = { draft = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    textStyle = TextStyle(color = AiText, fontSize = 16.sp),
                                    cursorBrush = SolidColor(AiBlue),
                                    maxLines = 5,
                                )
                            }
                            Box(
                                Modifier.size(40.dp).clip(CircleShape).clickable { panel = "Reasoning" },
                                contentAlignment = Alignment.Center,
                            ) { GaugeGlyph() }
                            Box(
                                Modifier.size(40.dp).clip(CircleShape).clickable { runCatching {
                                        voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
                                    }.onFailure { toast = "Speech recognition unavailable" } },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.Mic, contentDescription = "Voice", tint = AiText, modifier = Modifier.size(22.dp))
                            }
                            val canSend = draft.isNotBlank()
                            Box(
                                Modifier.padding(start = 2.dp).size(40.dp).clip(CircleShape)
                                    .background(if (canSend) Color.White else AiPanelHigh)
                                    .clickable(enabled = canSend) { send() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Outlined.ArrowUpward,
                                    contentDescription = "Save note",
                                    tint = if (canSend) AiBlack else AiMuted,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        Text(
                            "AI is off • Notes stay on this device",
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            color = AiMuted.copy(alpha = 0.7f),
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                        )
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
                            Modifier.width(maxWidth * 0.82f).fillMaxHeight().background(AiBlack)
                                .padding(top = 12.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(NewAiName, color = AiText, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                RoundIconButton(Icons.Outlined.Search, "Search chats") { panel = "Search chats" }
                            }
                            LazyColumn(Modifier.weight(1f)) {
                                items(NewAiMenu) { item ->
                                    Row(Modifier.fillMaxWidth().clickable { panel = item.label }.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Icon(item.icon, contentDescription = null, tint = AiText)
                                        Spacer(Modifier.width(12.dp))
                                        Text(item.label, color = AiText, fontSize = 17.sp)
                                    }
                                }
                                item { Text("Recents", color = AiMuted, modifier = Modifier.padding(14.dp)) }
                                items(recents) { id ->
                                    Text(lines(id).firstOrNull().orEmpty(), color = AiText, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth().clickable { openChat(id) }.padding(14.dp))
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    Modifier.clip(RoundedCornerShape(50)).background(AiPanel)
                                        .clickable { openChat() }
                                        .padding(horizontal = 20.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Outlined.Edit, contentDescription = null, tint = AiText, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Chat", color = AiText, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                }
                                Spacer(Modifier.weight(1f))
                                Box(
                                    Modifier.size(44.dp).clip(CircleShape).background(AiGreen)
                                        .clickable { panel = "Profile" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(initials, color = AiBlack, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                if (panel.isNotEmpty()) {
                    Dialog(onDismissRequest = { panel = "" }) {
                        Column(
                            Modifier.fillMaxWidth().imePadding().clip(RoundedCornerShape(20.dp))
                                .background(AiPanel).verticalScroll(rememberScrollState()).padding(16.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back") { panel = "" }
                                Text(panel, color = AiText, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            }
                            @Composable fun action(label: String, click: () -> Unit) {
                                Text(label, color = AiText, modifier = Modifier.fillMaxWidth()
                                    .clickable(onClick = click).padding(12.dp))
                            }
                            val value = input.trim()
                            if (panel in listOf("Search chats", "Projects", "Memory", "Upcoming", "Connections", "Shared links")) {
                                val hint = when (panel) {
                                    "Search chats" -> "Find a message or project"
                                    "Projects" -> "Project name"
                                    "Memory" -> "Save a personal note"
                                    "Upcoming" -> "Event title"
                                    "Connections", "Shared links" -> "https://…"
                                    else -> ""
                                }
                                Box(Modifier.fillMaxWidth().background(AiPanelHigh, RoundedCornerShape(12.dp)).padding(12.dp)) {
                                    if (input.isEmpty()) Text(hint, color = AiMuted)
                                    BasicTextField(input, { input = it }, Modifier.fillMaxWidth(),
                                        textStyle = TextStyle(color = AiText, fontSize = 16.sp), cursorBrush = SolidColor(AiBlue))
                                }
                            }
                            when (panel) {
                                "Search chats" -> {
                                    val hits = recents.filter { id -> lines(id).any { it.contains(value, true) } }
                                    if (hits.isEmpty()) Text("No matching chats", color = AiMuted)
                                    hits.forEach { id -> action(lines(id).first { it.contains(value, true) }.take(100)) { openChat(id) } }
                                }
                                "Usage & limits" -> Text(
                                    "${recents.size} chats • ${recents.sumOf { lines(it).size }} notes\n${data.toString().toByteArray().size} bytes saved locally\nAI is off. No model credits used.",
                                    color = AiText
                                )
                                "Projects" -> {
                                    if (value.isNotEmpty()) action("Create project") {
                                        openChat(java.util.UUID.randomUUID().toString())
                                        draft = "Project • $value"
                                        send()
                                    }
                                    recents.filter { lines(it).firstOrNull()?.startsWith("Project • ") == true }.forEach { id ->
                                        action(lines(id).first()) { openChat(id) }
                                    }
                                }
                                "Upcoming" -> {
                                    action("Schedule in calendar") {
                                        launch(Intent(Intent.ACTION_INSERT, android.provider.CalendarContract.Events.CONTENT_URI)
                                            .putExtra(android.provider.CalendarContract.Events.TITLE, value))
                                    }
                                    action("View calendar") {
                                        launch(Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/time/${System.currentTimeMillis()}")))
                                    }
                                }
                                "Connections", "Shared links", "Memory" -> {
                                    val key = panel
                                    val links = key != "Memory"
                                    val entries = data.optJSONArray(key) ?: JSONArray()
                                    if (key == "Connections") Text("Save shortcuts to your creator services.", color = AiMuted)
                                    if (value.isNotEmpty()) action("Save") {
                                        if (links && (!value.startsWith("https://") || Uri.parse(value).host.isNullOrBlank())) {
                                            toast = "Enter a valid HTTPS address"
                                        } else {
                                            save { it.put(key, entries.put(value)) }
                                            input = ""
                                        }
                                    }
                                    repeat(entries.length()) { index ->
                                        val entry = entries.getString(index)
                                        Text(entry, color = AiText, modifier = Modifier.padding(top = 12.dp))
                                        if (links) {
                                            action("Open") { launch(Intent(Intent.ACTION_VIEW, Uri.parse(entry))) }
                                            action("Share") { launch(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, entry), null)) }
                                        } else action("Insert into draft") {
                                            draft = "$draft $entry".trim()
                                            drawerOpen = false
                                            panel = ""
                                        }
                                        action("Remove") { save { it.put(key, entries.apply { remove(index) }) } }
                                    }
                                }
                                "Tools" -> {
                                    action("New chat") { openChat() }
                                    action("Copy chat") {
                                        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                                        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Chat", messages.joinToString("\n")))
                                        toast = "Chat copied"
                                    }
                                    if (messages.isNotEmpty()) {
                                        action("Share chat text") {
                                            launch(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                                                .putExtra(Intent.EXTRA_TEXT, messages.joinToString("\n")), null))
                                        }
                                        action("Delete current chat") { panel = "Delete chat?" }
                                    }
                                }
                                "Delete chat?" -> action("Delete permanently") {
                                    chats.remove(current)
                                    draft = ""
                                    save { it.put("chats", chats) }
                                    openChat()
                                }
                                "Reasoning" -> {
                                    Text("Saved preference only. AI is off.", color = AiMuted)
                                    listOf("Quick", "Balanced", "Deep").forEach { mode ->
                                        action(if (mode == data.optString("mode", "Balanced")) "✓ $mode" else mode) {
                                            save { it.put("mode", mode) }
                                            panel = ""
                                        }
                                    }
                                }
                                "Profile" -> Text(CastDooMyProfile.name.ifBlank { "CastDoo" }, color = AiText)
                            }
                        }
                    }
                }

            }
        }
    }
}

@Composable
private fun RoundIconButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(AiPanel).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = AiText, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun GaugeGlyph() {
    Canvas(Modifier.size(22.dp)) {
        val stroke = 2.5.dp.toPx()
        val inset = stroke / 2
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawArc(AiMuted, 150f, 240f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        drawArc(AiBlue, 150f, 130f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

@Composable
private fun MessageBubble(m: NewAiMessage) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start) {
        Box(
            Modifier.fillMaxWidth(0.82f),
            contentAlignment = if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Surface(
                color = if (m.fromUser) AiPanelHigh else Color.Transparent,
                shape = RoundedCornerShape(20.dp),
                border = if (m.fromUser) null else BorderStroke(1.dp, AiPanel),
            ) {
                Text(m.text, color = AiText, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
            }
        }
    }
}
