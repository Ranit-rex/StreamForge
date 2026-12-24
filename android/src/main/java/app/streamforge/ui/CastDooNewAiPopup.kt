package app.streamforge.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalFocusManager
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.platform.LocalContext
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONArray
import org.json.JSONObject

private const val NewAiName = "CastDoo AI"

private data class NewAiMenuItem(val label: String, val icon: ImageVector)

private val NewAiMenu = listOf(
    NewAiMenuItem("Commands", Icons.Outlined.AutoAwesome),
    NewAiMenuItem("Automations", Icons.Outlined.Bolt),
    NewAiMenuItem("Projects", Icons.Outlined.FolderOpen),
    NewAiMenuItem("Usage & limits", Icons.Outlined.BarChart),
    NewAiMenuItem("Memory", Icons.Outlined.BookmarkBorder),
    NewAiMenuItem("Upcoming", Icons.Outlined.Schedule),
    NewAiMenuItem("Connections", Icons.Outlined.Link),
    NewAiMenuItem("Shared links", Icons.Outlined.Share),
    NewAiMenuItem("Tools", Icons.Outlined.Bolt),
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
    val focus = LocalFocusManager.current
    var mode by remember(prefs) { mutableStateOf(prefs.getString("controlMode", "Agent") ?: "Agent") }
    var pending by remember { mutableStateOf<Pair<String, List<CreatorAction>>?>(null) }
    val routinesJson = data.optJSONObject("automations") ?: JSONObject()
    val routines = routinesJson.keys().asSequence().associateWith { routinesJson.getString(it) }
    fun selectMode(next: String) {
        mode = next
        prefs.edit().putString("controlMode", next).apply()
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
    fun runPlan(command: String, plan: List<CreatorAction>) {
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
            text.lowercase() in setOf("commands", "help", "/help") -> panel = "Commands"
            else -> {
                val plan = CreatorCommands.parse(text, routines)
                when {
                    plan == null -> send(text, "I couldn't match this to a CastDoo command. No changes made. Open Commands for examples or use Notes to save text.", draft.trim() == text)
                    mode == "Auto" || plan.singleOrNull()?.control == CreatorControl.STATUS -> runPlan(text, plan)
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
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let {
            if (mode == "Notes") draft = "$draft $it".trim()
            else submit(it)
        }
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
    LaunchedEffect(current, messages.size) {
        if (messages.isNotEmpty()) listState.scrollToItem(messages.lastIndex)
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
    @Composable fun iconButton(icon: ImageVector, description: String, onClick: () -> Unit) {
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, tint = AiText, modifier = Modifier.size(24.dp))
        }
    }
    @Composable fun option(title: String, action: () -> Unit) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AiPanel)
            .clickable(onClick = action).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = AiText, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Icon(Icons.Outlined.ArrowUpward, null, tint = AiBlue, modifier = Modifier.size(20.dp).rotate(45f))
        }
    }
    Surface(Modifier.fillMaxSize(), color = surface) {
        Box(Modifier.fillMaxSize().creatorSafeArea()) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    iconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onDismiss)
                    iconButton(Icons.Outlined.Menu, "Open menu") { drawerOpen = true }
                    Text(NewAiName, color = AiText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp))
                    iconButton(if (black) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                        if (black) "Use white mode" else "Use black mode") { onBlack(!black) }
                    iconButton(Icons.Outlined.Edit, "New chat") { openChat() }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (messages.isEmpty()) {
                        Column(
                            Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()).padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.AutoAwesome, null, tint = AiBlue, modifier = Modifier.size(32.dp))
                            Text(if (firstName.isEmpty()) "What would you like to do?" else "Hi, $firstName",
                                color = AiText, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold)
                            Text(when (mode) {
                                "Notes" -> "Write a note, dictate it or attach a file. Notes stay on this device."
                                "Auto" -> "Speak or type a command. Auto runs supported actions immediately."
                                else -> "Control CastDoo by voice or text. Review each action before it runs."
                            }, color = AiMuted, fontSize = 14.sp, lineHeight = 20.sp)
                            Spacer(Modifier.height(8.dp))
                            if (mode != "Notes") {
                                option("Show settings") { submit("Show settings") }
                                option("Enable noise cancellation") { submit("Enable noise cancellation") }
                                option("Run studio setup") { submit("Run studio setup") }
                            } else {
                                option("Search saved notes") { panel = "Search chats" }
                                option("Open memory") { panel = "Memory" }
                            }
                        }
                    } else {
                        val results = chats.optJSONObject(current)?.optJSONObject("results")
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            itemsIndexed(messages) { index, m ->
                                val response = results?.has(index.toString()) == true
                                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (response) Alignment.Start else Alignment.End) {
                                    if (response) Text("CastDoo", color = AiBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(bottom = 4.dp))
                                    Text(m, color = AiText, fontSize = 16.sp, lineHeight = 24.sp,
                                        modifier = Modifier.widthIn(max = 312.dp)
                                            .background(if (response) Color.Transparent else AiPanel, RoundedCornerShape(16.dp))
                                            .padding(horizontal = if (response) 0.dp else 16.dp, vertical = 8.dp))
                                    m.lines().filter { line -> line.startsWith("content://") && context.contentResolver.persistedUriPermissions.any { it.isReadPermission && it.uri.toString() == line } }.forEach { ref ->
                                        Text("Open attachment", color = AiBlue, modifier = Modifier.clickable {
                                            launch(Intent(Intent.ACTION_VIEW, Uri.parse(ref)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                                        }.padding(12.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("Agent", "Auto", "Notes").forEach { label ->
                        val chosen = mode == label
                        Text(label, color = if (chosen) AiBlue else AiMuted,
                            fontSize = 14.sp, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(if (chosen) AiPanel else Color.Transparent)
                                .selectable(selected = chosen, onClick = {
                                    if (label == "Auto" && !chosen) panel = "Enable Auto?" else selectMode(label)
                                }).padding(horizontal = 12.dp, vertical = 12.dp))
                    }
                    Text("Commands", color = AiBlue, fontSize = 14.sp,
                        modifier = Modifier.clickable { panel = "Commands" }.padding(12.dp))
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                    .background(AiPanel, RoundedCornerShape(24.dp)).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    iconButton(Icons.Outlined.Add, "Attach a file to a note") {
                        runCatching { file.launch(arrayOf("*/*")) }.onFailure { toast = "File picker unavailable" }
                    }
                    BasicTextField(value = draft, onValueChange = { draft = it },
                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                        textStyle = TextStyle(color = AiText, fontSize = 16.sp, lineHeight = 20.sp),
                        cursorBrush = SolidColor(AiBlue), maxLines = 4,
                        decorationBox = { field ->
                            Box {
                                if (draft.isEmpty()) Text(when (mode) {
                                    "Notes" -> "Write a note"
                                    "Auto" -> "Run command"
                                    else -> "Ask CastDoo"
                                }, color = AiMuted, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                field()
                            }
                        })
                    iconButton(Icons.Outlined.Mic, "Voice input") {
                        runCatching {
                            voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                .putExtra(RecognizerIntent.EXTRA_PROMPT, if (mode == "Auto") "Speak a command to run now" else "Speak to CastDoo"))
                        }.onFailure { toast = "Speech recognition unavailable" }
                    }
                    val canSend = draft.isNotBlank()
                    Box(Modifier.size(48.dp).clip(CircleShape).background(if (canSend) actionColor else AiPanelHigh)
                        .clickable(enabled = canSend) { submit(draft) }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.ArrowUpward, if (mode == "Notes") "Save note" else "Submit command",
                            tint = if (canSend) Color.White else AiMuted)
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
                            iconButton(Icons.Outlined.Search, "Search chats") { panel = "Search chats" }
                        }
                        LazyColumn(Modifier.weight(1f)) {
                            items(NewAiMenu) { item ->
                                Row(Modifier.fillMaxWidth().clickable { panel = item.label }.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Icon(item.icon, contentDescription = null, tint = AiText)
                                    Spacer(Modifier.width(12.dp))
                                    Text(item.label, color = AiText, fontSize = 16.sp)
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
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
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

            if (panel.isNotEmpty()) {
                Dialog(onDismissRequest = { panel = "" }) {
                    Column(
                        Modifier.fillMaxWidth().imePadding().clip(RoundedCornerShape(20.dp))
                            .background(AiPanel).verticalScroll(rememberScrollState()).padding(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            iconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back") { panel = "" }
                            Text(panel, color = AiText, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        }
                        @Composable fun action(label: String, click: () -> Unit) {
                            Text(label, color = AiBlue, fontWeight = FontWeight.Medium, modifier = Modifier.fillMaxWidth()
                                .clickable(onClick = click).padding(12.dp))
                        }
                        val value = input.trim()
                        if (panel in listOf("New automation", "Search chats", "Projects", "Memory", "Upcoming", "Connections", "Shared links")) {
                            val hint = when (panel) {
                                "New automation" -> "Routine name"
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
                                "${recents.size} chats • ${recents.sumOf { lines(it).size }} notes\n${data.toString().toByteArray().size} bytes saved locally\nCommands run locally. No model credits used.",
                                color = AiText
                            )
                            "Projects" -> {
                                if (value.isNotEmpty()) action("Create project") {
                                    openChat(java.util.UUID.randomUUID().toString())
                                    selectMode("Notes")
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
                                        selectMode("Notes")
                                        draft = "$draft $entry".trim()
                                        drawerOpen = false
                                        panel = ""
                                    }
                                    action("Remove") { save { it.put(key, entries.apply { remove(index) }) } }
                                }
                            }
                            "Tools" -> {
                                action("New chat") { openChat() }
                                action("Automations") { panel = "Automations" }
                                action("Copy chat") {
                                    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("New chat", messages.joinToString("\n")))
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
                            "Enable Auto?" -> {
                                Text("Auto runs supported commands immediately when you tap send or finish speaking. Switch to Agent to review first.", color = AiText)
                                action("Enable Auto") { selectMode("Auto"); panel = "" }
                                action("Cancel") { panel = "" }
                            }
                            "Review actions" -> pending?.let { (command, plan) ->
                                Text(command, color = AiMuted, modifier = Modifier.padding(vertical = 8.dp))
                                plan.forEachIndexed { i, step ->
                                    Text("${i + 1}. ${step.description}", color = AiText, modifier = Modifier.padding(vertical = 4.dp))
                                }
                                action("Run now") { runPlan(command, plan) }
                                action("Cancel") { pending = null; panel = "" }
                            }
                            "Commands" -> {
                                Text("Tap an example to try it. Use “and” to combine actions. Put navigation last. Mic and game levels from 0% to 200% apply to a live stream right away.", color = AiMuted)
                                action("Open automations") { panel = "Automations" }
                                CreatorCommands.examples.forEach { example ->
                                    action(example) {
                                        if (mode == "Notes") selectMode("Agent")
                                        draft = example
                                        drawerOpen = false
                                        panel = ""
                                    }
                                }
                            }
                            "Automations" -> {
                                Text("Say “run” and the routine name, or choose one below.", color = AiMuted)
                                action("Create automation") { panel = "New automation" }
                                (CreatorCommands.presets + routines).forEach { (name, body) ->
                                    Text(name.replaceFirstChar { it.uppercase() }, color = AiText, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(top = 12.dp))
                                    Text(body, color = AiMuted, fontSize = 14.sp)
                                    action("Run") { submit("run $name", true) }
                                    if (name in routines) action("Remove routine") {
                                        save { it.put("automations", routinesJson.apply { remove(name) }) }
                                    }
                                }
                            }
                            "New automation" -> {
                                var steps by remember { mutableStateOf("") }
                                Text("Combine supported commands with “and”.", color = AiMuted, modifier = Modifier.padding(vertical = 8.dp))
                                Box(Modifier.fillMaxWidth().background(AiPanelHigh, RoundedCornerShape(12.dp)).padding(12.dp)) {
                                    if (steps.isEmpty()) Text("Set 720p and 30 fps and open studio", color = AiMuted)
                                    BasicTextField(steps, { steps = it.take(512) }, Modifier.fillMaxWidth().heightIn(min = 72.dp),
                                        textStyle = TextStyle(color = AiText, fontSize = 16.sp), cursorBrush = SolidColor(AiBlue))
                                }
                                val plan = CreatorCommands.parse(steps)
                                if (steps.isNotBlank()) {
                                    Text(plan?.joinToString("\n") { it.description } ?: "Check the command names and order.", color = AiText,
                                        modifier = Modifier.padding(vertical = 12.dp))
                                }
                                action("Save routine") {
                                    val name = value.lowercase()
                                    when {
                                        !name.matches(Regex("[\\p{L}\\p{M}0-9]+(?: [\\p{L}\\p{M}0-9]+)*")) || name.length > 36 ->
                                            toast = "Use a short name with letters or numbers"
                                        name in routines || name in CreatorCommands.presets -> toast = "Choose a different name"
                                        plan == null || steps.trim().startsWith("run ", true) -> toast = "Use commands from the list"
                                        else -> {
                                            save { it.put("automations", routinesJson.put(name, steps.trim())) }
                                            panel = "Automations"
                                        }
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
