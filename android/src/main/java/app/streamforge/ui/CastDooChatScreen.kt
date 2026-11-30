package app.streamforge.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One message in the test chat. Nothing here is sent to a server yet. */
private data class ChatLine(val id: Long, val mine: Boolean, val text: String, val at: Long, val reaction: String = "", val read: Boolean = false)

private class ChatThread(val name: String, seed: List<ChatLine>) {
    val lines = mutableStateListOf<ChatLine>().apply { addAll(seed) }
    var unread by mutableStateOf(seed.count { !it.mine }.coerceAtMost(2))
    var typing by mutableStateOf(false)
    val last: ChatLine? get() = lines.lastOrNull()
}

private val SAMPLE_REPLIES = listOf("Haha nice", "Going live in 10, join in?", "Send me the scene when it's ready", "On my way", "Sounds good")
private val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "🔥")

private fun clock(ms: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

/** Full-screen preview of the chat experience. Messages stay in memory for now (test only). */
@Composable
fun CastDooChatDialog(friendNames: List<String>, onClose: () -> Unit) {
    val now = remember { System.currentTimeMillis() }
    val threads = remember {
        val names = friendNames.distinct().ifEmpty { listOf("Aria", "Kai", "Mira") }
        names.mapIndexed { i, n ->
            ChatThread(n, listOf(
                ChatLine(i * 10L + 1, false, "Hey! Ready for the stream tonight?", now - (90 - i * 7) * 60_000L),
                ChatLine(i * 10L + 2, true, "Yes, testing my new scene", now - (80 - i * 7) * 60_000L, read = true),
                ChatLine(i * 10L + 3, false, SAMPLE_REPLIES[i % SAMPLE_REPLIES.size], now - (12 - i) * 60_000L)
            ))
        }
    }
    var open by remember { mutableStateOf<ChatThread?>(null) }
    Dialog(onDismissRequest = { if (open != null) open = null else onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = CastDooPalette.LightBackground) {
            Box(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                val thread = open
                if (thread == null) ChatList(threads, onClose) { it.unread = 0; open = it }
                else ChatRoom(thread) { open = null }
            }
        }
    }
}

@Composable
private fun Avatar(name: String, size: Int) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
        Text(name.firstOrNull()?.uppercase() ?: "C", color = CastDooPalette.Accent, fontSize = (size * 0.4f).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ChatList(threads: List<ChatThread>, onClose: () -> Unit, onOpen: (ChatThread) -> Unit) {
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Chats", color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Preview only. Messages are not sent yet.", color = CastDooPalette.Muted, fontSize = 11.sp)
            }
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Close chats", tint = CastDooPalette.Text) }
        }
        Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(50), border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = CastDooPalette.Muted, modifier = Modifier.size(18.dp))
                BasicTextField(query, { query = it.take(30) }, singleLine = true, modifier = Modifier.weight(1f),
                    textStyle = TextStyle(color = CastDooPalette.Text, fontSize = 14.sp),
                    decorationBox = { inner -> Box { if (query.isEmpty()) Text("Search chats", color = CastDooPalette.Muted, fontSize = 14.sp); inner() } })
            }
        }
        Spacer(Modifier.height(8.dp))
        val shown = threads.filter { it.name.contains(query.trim(), ignoreCase = true) }
        if (shown.isEmpty()) Text("No chats match.", color = CastDooPalette.Muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp))
        LazyColumn {
            items(shown, key = { it.name }) { t ->
                Row(
                    Modifier.fillMaxWidth().castDooPress(cue = CastDooCue.Select) { onOpen(t) }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Avatar(t.name, 50)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(t.name, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(
                            if (t.typing) "typing…" else (if (t.last?.mine == true) "You: " else "") + (t.last?.text ?: ""),
                            color = if (t.unread > 0) CastDooPalette.Text else CastDooPalette.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = if (t.unread > 0) FontWeight.Medium else FontWeight.Normal
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(t.last?.let { clock(it.at) } ?: "", color = CastDooPalette.Muted, fontSize = 11.sp)
                        if (t.unread > 0) Surface(color = CastDooPalette.AccentPink, shape = CircleShape) {
                            Text("${t.unread}", Modifier.padding(horizontal = 7.dp, vertical = 2.dp), color = CastDooPalette.Ink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(start = 62.dp), color = CastDooPalette.Rule)
            }
        }
    }
}

@Composable
private fun ChatRoom(thread: ChatThread, onBack: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var reactTarget by remember { mutableStateOf<Long?>(null) }
    val listState = rememberLazyListState()
    var counter by remember { mutableStateOf(1000L) }
    var replyTrigger by remember { mutableStateOf(0) }

    LaunchedEffect(thread.lines.size, thread.typing) {
        if (thread.lines.isNotEmpty()) listState.animateScrollToItem(thread.lines.lastIndex)
    }
    LaunchedEffect(replyTrigger) {
        if (replyTrigger == 0) return@LaunchedEffect
        thread.typing = true
        delay(1300)
        thread.typing = false
        thread.lines.indices.forEach { i -> if (thread.lines[i].mine && !thread.lines[i].read) thread.lines[i] = thread.lines[i].copy(read = true) }
        thread.lines += ChatLine(++counter, false, SAMPLE_REPLIES[(replyTrigger + thread.name.length) % SAMPLE_REPLIES.size], System.currentTimeMillis())
    }

    Column(Modifier.fillMaxSize()) {
        Surface(color = CastDooPalette.Surface, shadowElevation = 1.dp) {
            Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back to chats", tint = CastDooPalette.Text) }
                Avatar(thread.name, 38)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(thread.name, color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(if (thread.typing) "typing…" else "Online", color = if (thread.typing) CastDooPalette.Accent else CastDooPalette.Success, fontSize = 12.sp)
                }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Text("Today", color = CastDooPalette.Muted, fontSize = 11.sp, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            items(thread.lines, key = { it.id }) { m ->
                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
                    Surface(
                        color = if (m.mine) CastDooPalette.Accent else CastDooPalette.Surface,
                        shape = if (m.mine) RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp) else RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp),
                        border = if (m.mine) null else BorderStroke(1.dp, CastDooPalette.Rule),
                        modifier = Modifier.widthIn(max = 290.dp).pointerInput(m.id) {
                            detectTapGestures(onLongPress = { reactTarget = if (reactTarget == m.id) null else m.id })
                        }
                    ) {
                        Column(Modifier.padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 5.dp)) {
                            Text(m.text, color = if (m.mine) CastDooPalette.LightSurface else CastDooPalette.Text, fontSize = 14.sp, lineHeight = 20.sp)
                            Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(clock(m.at), color = if (m.mine) CastDooPalette.LightSurface.copy(alpha = .8f) else CastDooPalette.Muted, fontSize = 10.sp)
                                if (m.mine) Text(if (m.read) "✓✓" else "✓", color = CastDooPalette.LightSurface.copy(alpha = .8f), fontSize = 10.sp)
                            }
                        }
                    }
                    if (m.reaction.isNotEmpty()) Surface(color = CastDooPalette.Surface, shape = CircleShape, border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.offset(y = (-6).dp)) {
                        Text(m.reaction, Modifier.padding(horizontal = 6.dp, vertical = 1.dp), fontSize = 12.sp)
                    }
                    if (reactTarget == m.id) Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(50), border = BorderStroke(1.dp, CastDooPalette.Rule), shadowElevation = 3.dp) {
                        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
                            QUICK_REACTIONS.forEach { e ->
                                Text(e, fontSize = 20.sp, modifier = Modifier.castDooPress(cue = CastDooCue.Select) {
                                    val i = thread.lines.indexOfFirst { it.id == m.id }
                                    if (i >= 0) thread.lines[i] = thread.lines[i].copy(reaction = if (thread.lines[i].reaction == e) "" else e)
                                    reactTarget = null
                                }.padding(horizontal = 7.dp, vertical = 5.dp))
                            }
                        }
                    }
                }
            }
            if (thread.typing) item {
                Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, CastDooPalette.Rule)) {
                    Text("typing…", Modifier.padding(horizontal = 14.dp, vertical = 8.dp), color = CastDooPalette.Muted, fontSize = 13.sp)
                }
            }
        }
        Surface(Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 8.dp, top = 4.dp), color = CastDooPalette.Surface, shape = RoundedCornerShape(26.dp), border = BorderStroke(1.dp, CastDooPalette.Rule)) {
            Row(Modifier.defaultMinSize(minHeight = 50.dp).padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { }, enabled = false) { Icon(Icons.Outlined.AttachFile, contentDescription = "Attach (coming soon)", tint = CastDooPalette.Muted) }
                BasicTextField(
                    value = text, onValueChange = { text = it.take(500) }, modifier = Modifier.weight(1f).padding(vertical = 8.dp), maxLines = 4,
                    textStyle = TextStyle(color = CastDooPalette.Text, fontSize = 14.sp, lineHeight = 19.sp),
                    cursorBrush = Brush.verticalGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink)),
                    decorationBox = { inner -> Box { if (text.isEmpty()) Text("Message ${thread.name}", color = CastDooPalette.Muted, fontSize = 14.sp); inner() } }
                )
                val ready = text.isNotBlank()
                Surface(
                    onClick = {
                        thread.lines += ChatLine(++counter, true, text.trim(), System.currentTimeMillis())
                        text = ""
                        replyTrigger++
                    },
                    enabled = ready, color = if (ready) CastDooPalette.Accent else CastDooPalette.SurfaceRaised, shape = CircleShape
                ) {
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Send, contentDescription = "Send message", tint = if (ready) CastDooPalette.LightSurface else CastDooPalette.Muted, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}
