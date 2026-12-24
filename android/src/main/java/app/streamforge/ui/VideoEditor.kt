package app.streamforge.ui

import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToLong

private val editAccent = Color(0xFF9AC2FF)
private val editPanel = Color(0xFF181818)
private val editMuted = Color(0xFFB6B9C2)
private val editTools = listOf(
    "Edit" to Icons.Outlined.ContentCut, "Canvas" to Icons.Outlined.AspectRatio,
    "Audio" to Icons.Outlined.GraphicEq, "Text" to Icons.Outlined.Title,
    "Overlay" to Icons.Outlined.Layers, "Speed" to Icons.Outlined.Speed,
    "Filters" to Icons.Outlined.AutoAwesome, "Adjust" to Icons.Outlined.Tune,
    "Motion" to Icons.Outlined.Animation
)

private fun clock(ms: Long) = String.format(Locale.US, "%02d:%02d.%d", ms / 60000, ms / 1000 % 60, ms / 100 % 10)

@OptIn(UnstableApi::class)
@Composable
internal fun VideoEditorPanel(user: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = remember(user) { EditorSession(context.applicationContext, user) }
    val output = rememberEditorOutput()
    val project = session.project
    var tool by remember { mutableStateOf("Edit") }
    var dialog by remember { mutableStateOf("") }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, session) {
        val watcher = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                session.pause()
                session.commit()
            }
        }
        owner.lifecycle.addObserver(watcher)
        onDispose {
            owner.lifecycle.removeObserver(watcher)
            session.commit()
        }
    }
    LaunchedEffect(project, output.running) {
        if (!output.running) session.preview()
    }
    val clips = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch { session.importFiles(uris, "clips") }
    }
    val audio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { scope.launch { session.importFiles(listOf(it), "audio") } }
    }
    val overlay = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { scope.launch { session.importFiles(listOf(it), "overlay") } }
    }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri ->
        if (uri != null) output.start(session.project, uri)
    }
    fun pick(kind: String) {
        session.pause()
        runCatching {
            when (kind) {
                "audio" -> audio.launch(arrayOf("audio/*"))
                "extract" -> audio.launch(arrayOf("video/*"))
                "overlay" -> overlay.launch(arrayOf("image/*"))
                else -> clips.launch(arrayOf("video/*", "image/*"))
            }
        }.onFailure { session.problem = "No file picker available." }
    }
    fun leave() {
        when {
            output.saving -> Unit
            output.running -> dialog = "Cancel export?"
            else -> onBack()
        }
    }
    BackHandler { leave() }
    LaunchedEffect(session.problem, output.message) {
        val message = session.problem.ifEmpty { output.message }
        if (message.isNotEmpty()) {
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
            session.problem = ""
            output.message = ""
        }
    }
    MaterialTheme(colorScheme = darkColorScheme(
        primary = editAccent, onPrimary = Color(0xFF102C50), surface = editPanel,
        surfaceVariant = Color(0xFF272727), onSurface = Color.White, onSurfaceVariant = editMuted
    )) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            BoxWithConstraints(Modifier.fillMaxSize().creatorSafeArea()) {
                val previewHeight = (maxHeight * .36f).coerceIn(164.dp, 420.dp)
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = ::leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                        Text(if (project.clips.isEmpty()) "Video Editor" else "Edit", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (!output.running && !session.loading) {
                            IconButton(onClick = { session.pause(); dialog = "Drafts" }) { Icon(Icons.Outlined.FolderOpen, "Saved drafts") }
                            IconButton(onClick = session::undo, enabled = session.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
                            IconButton(onClick = session::redo, enabled = session.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
                            if (project.clips.isNotEmpty()) Button(
                                onClick = { session.pause(); dialog = "Export MP4" },
                                contentPadding = PaddingValues(horizontal = 16.dp), shape = RoundedCornerShape(12.dp)
                            ) { Text("Export") }
                        }
                    }
                    if (output.running || session.loading) {
                        Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(when {
                                session.loading -> "Importing clips…"
                                output.saving -> "Saving MP4…"
                                output.progress > 0 -> "Exporting ${output.progress}%"
                                else -> "Preparing export…"
                            }, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(16.dp))
                            if (output.progress > 0 && !output.saving)
                                LinearProgressIndicator(progress = { output.progress / 100f }, modifier = Modifier.fillMaxWidth())
                            else LinearProgressIndicator(Modifier.fillMaxWidth())
                            if (output.running && !output.saving) {
                                Text("Keep CastDoo open while it renders your video.", color = editMuted,
                                    modifier = Modifier.padding(vertical = 16.dp))
                                OutlinedButton(onClick = { dialog = "Cancel export?" }) { Text("Cancel export") }
                            }
                        }
                    } else if (project.clips.isEmpty()) {
                        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(24.dp),
                            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Outlined.VideoLibrary, null, tint = editAccent, modifier = Modifier.size(48.dp))
                            Spacer(Modifier.height(16.dp))
                            Text("Start a new edit", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Text("Choose videos and photos for your timeline. CastDoo saves your draft on this device.",
                                color = editMuted, lineHeight = 20.sp, fontSize = 14.sp, modifier = Modifier.padding(vertical = 16.dp))
                            if (session.savedNames.isNotEmpty()) TextButton(onClick = { dialog = "Drafts" }) {
                                Text("My drafts (${session.savedNames.size})")
                            }
                            Button(onClick = { pick("clips") }, modifier = Modifier.fillMaxWidth().height(48.dp),
                                shape = RoundedCornerShape(16.dp)) { Text("Add videos and photos") }
                        }
                    } else {
                        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                            Box(Modifier.fillMaxWidth().height(previewHeight).background(Color.Black), contentAlignment = Alignment.Center) {
                                AndroidView(
                                    factory = { PlayerView(it).apply { useController = false } },
                                    update = { it.player = session.player },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${clock(session.position)}  /  ${clock(project.duration)}", fontSize = 12.sp, color = editMuted,
                                    modifier = Modifier.weight(1f))
                                IconButton(onClick = session::toggle, enabled = session.player != null) {
                                    Icon(if (session.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                        if (session.playing) "Pause" else "Play")
                                }
                                IconButton(onClick = session::split) { Icon(Icons.Outlined.ContentCut, "Split at playhead") }
                                IconButton(onClick = { pick("clips") }) { Icon(Icons.Outlined.Add, "Add clips") }
                                IconButton(onClick = { session.pause(); dialog = "Clear timeline?" }) {
                                    Icon(Icons.Outlined.DeleteSweep, "Clear timeline")
                                }
                            }
                            ClipStrip(session)
                            Slider(value = session.position.toFloat(), onValueChange = { session.seek(it.roundToLong()) },
                                valueRange = 0f..project.duration.toFloat(), modifier = Modifier.padding(horizontal = 16.dp))
                            EditorTools(session, tool, ::pick)
                        }
                        Row(Modifier.fillMaxWidth().background(editPanel).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
                            editTools.forEach { (name, icon) ->
                                val ink = if (tool == name) editAccent else editMuted
                                Column(Modifier.width(72.dp).clip(RoundedCornerShape(12.dp))
                                    .background(if (tool == name) Color(0xFF272727) else Color.Transparent)
                                    .clickable { session.commit(); tool = name }.padding(vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(icon, null, tint = ink, modifier = Modifier.size(24.dp))
                                    Text(name, color = ink, fontSize = 12.sp, fontWeight = if (tool == name) FontWeight.Bold else FontWeight.Normal)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (dialog == "Drafts") {
            EditDrafts(session) { dialog = "" }
        } else if (dialog.isNotBlank()) {
            AlertDialog(onDismissRequest = { dialog = "" }, title = { Text(dialog) },
                text = {
                    when (dialog) {
                        "Export MP4" -> Column {
                            val (w, h) = project.frame()
                            Text("$w × $h   ·   ${clock(project.duration)}   ·   H.264")
                            Text("Resolution", modifier = Modifier.padding(top = 16.dp))
                            ToolRow {
                                EditProject.sizes.forEach { size ->
                                    ToolButton(if (size == 2160) "4K" else "${size}p", size == project.resolution) {
                                        session.change(project.copy(resolution = size))
                                    }
                                }
                            }
                            Text("High resolutions depend on your phone’s encoder. Source files stay unchanged.", color = editMuted, fontSize = 14.sp)
                        }
                        "Clear timeline?" -> Text("Remove the clips and audio from this draft? Your source files stay on your device.")
                        else -> Text("The unfinished export will be discarded. Your draft will stay saved.")
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        when (dialog) {
                            "Export MP4" -> {
                                session.commit()
                                if (android.os.Build.VERSION.SDK_INT >= 29) output.start(project)
                                else runCatching { saveAs.launch("CastDoo_Edit_${System.currentTimeMillis()}.mp4") }
                                    .onFailure { session.problem = "No file picker available" }
                            }
                            "Clear timeline?" -> session.change(EditProject(), 0)
                            else -> output.cancel()
                        }
                        dialog = ""
                    }) { Text(when (dialog) { "Export MP4" -> "Export"; "Clear timeline?" -> "Clear"; else -> "Cancel export" }) }
                }, dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Back") } })
        }
        output.completed?.let { uri ->
            fun open(intent: Intent) {
                runCatching { context.startActivity(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                    .onFailure { session.problem = "No compatible app found" }
            }
            AlertDialog(onDismissRequest = { output.completed = null }, title = { Text("Video saved") },
                text = { Text("Your MP4 is ready. You can keep editing the draft.") },
                confirmButton = { TextButton(onClick = { output.completed = null }) { Text("Done") } },
                dismissButton = {
                    Row {
                        TextButton(onClick = { open(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")) }) { Text("Play") }
                        TextButton(onClick = {
                            open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4")
                                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
                        }) { Text("Share") }
                    }
                })
        }
    }
}

@Composable
private fun ClipStrip(session: EditorSession) {
    val context = LocalContext.current
    val state = rememberLazyListState()
    val selected = session.index
    LaunchedEffect(selected) {
        if (selected >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == selected })
            state.scrollToItem(selected)
    }
    LazyRow(Modifier.fillMaxWidth(), state = state, contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(session.project.clips) { index, clip ->
            val preview by produceState<Bitmap?>(null, clip.uri, clip.start) {
                value = null
                kotlinx.coroutines.delay(150)
                value = withContext(Dispatchers.IO) { editThumbnail(context, clip) }
            }
            val active = selected == index
            val shape = RoundedCornerShape(8.dp)
            Box(Modifier.width((80 + clip.length / 120f).coerceAtMost(200f).dp).height(64.dp).clip(shape)
                .background(editPanel).border(if (active) 2.dp else 1.dp, if (active) editAccent else Color.DarkGray, shape)
                .clickable { session.seek(session.project.startOf(index)) }) {
                preview?.let { Image(it.asImageBitmap(), "Clip ${index + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                Text("${index + 1} · ${clock(clip.length)}", fontSize = 12.sp, color = Color.White,
                    modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)
                        .background(Color.Black.copy(alpha = .8f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp))
                if (active) {
                    val fraction = (session.position - session.project.startOf(index)).toFloat() / clip.length
                    Canvas(Modifier.fillMaxSize()) {
                        val x = size.width * fraction.coerceIn(0f, 1f)
                        drawLine(Color.White, androidx.compose.ui.geometry.Offset(x, 0f),
                            androidx.compose.ui.geometry.Offset(x, size.height), strokeWidth = 2.dp.toPx())
                    }
                }
            }
        }
    }
}
