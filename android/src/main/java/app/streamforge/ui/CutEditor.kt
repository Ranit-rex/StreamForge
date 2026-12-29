package app.streamforge.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class CutPanel { NONE, SPEED, VOLUME, CROP, FILTERS, ADJUST, CANVAS, TEXT_STYLE, STICKERS, OPACITY, TRIM, FX, QUALITY, TRANSITION, ANIM }

/** CastDoo video editor entry point. Shows the project list, then the editor for the opened project. */
@Composable
internal fun CutEditorPanel(user: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf<CutSession?>(null) }
    var projects by remember { mutableStateOf<List<CutProject>>(emptyList()) }
    suspend fun reload() { projects = withContext(Dispatchers.IO) { CutStore.list(context) } }
    LaunchedEffect(session == null) { if (session == null) reload() }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { pruneEditorCache(context) } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            val s = CutSession(context.applicationContext, CutProject())
            session = s
            scope.launch { s.importClips(uris) }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = cutAccent, onPrimary = Color(0xFF0B1B33), surface = cutPanel, onSurface = cutText, background = cutBg)) {
        Surface(Modifier.fillMaxSize(), color = cutBg) {
            Box(Modifier.fillMaxSize().creatorSafeArea()) {
                val s = session
                if (s == null) {
                    CutHome(projects, onBack,
                        onNew = { picker.launch(arrayOf("video/*", "image/*")) },
                        onOpen = { session = CutSession(context.applicationContext, it) },
                        onDelete = { p -> scope.launch { withContext(Dispatchers.IO) { CutStore.delete(context, p.id) }; reload() } },
                        onRename = { p, name -> scope.launch { withContext(Dispatchers.IO) { CutStore.save(context, p.copy(title = name.trim().ifBlank { "Untitled" })) }; reload() } })
                } else {
                    CutEditorScreen(s, onClose = { s.release(); session = null })
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Project list
// ---------------------------------------------------------------------------------------------

@Composable
private fun CutHome(projects: List<CutProject>, onBack: () -> Unit, onNew: () -> Unit, onOpen: (CutProject) -> Unit, onDelete: (CutProject) -> Unit, onRename: (CutProject, String) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<CutProject?>(null) }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = cutText) }
            Text("Video editor", color = cutText, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.fillMaxWidth().height(128.dp).clip(RoundedCornerShape(22.dp)).background(cutAccent).clickable(onClick = onNew),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(Modifier.padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color(0xFF0B1B33)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Add, null, tint = Color.White, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.width(16.dp))
                Column {
                    Text("New project", color = Color(0xFF0B1B33), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("Pick videos or photos to start", color = Color(0xFF0B1B33).copy(alpha = .75f), fontSize = 13.sp)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("Drafts", color = cutMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        if (projects.size > 3) {
            OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("Search drafts") },
                leadingIcon = { Icon(Icons.Outlined.Search, null, tint = cutMuted) },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = cutText, unfocusedTextColor = cutText, cursorColor = cutAccent))
        }
        if (projects.isEmpty()) {
            Text("Your projects save automatically and appear here.", color = cutMuted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(projects.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }, key = { it.id }) { p ->
                val first = p.clips.firstOrNull()
                val thumb by produceState<android.graphics.Bitmap?>(null, p.id, p.updated) {
                    value = first?.let { withContext(Dispatchers.IO) { cutFrame(context, it.uri, it.image, it.trimStart, 160, 160) } }
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(cutPanel).clickable { onOpen(p) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).background(cutPanelHigh)) {
                        thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.title.ifBlank { "Untitled" }, color = cutText, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${cutClock(p.duration)}, ${p.clips.size} clips, ${p.ratio}", color = cutMuted, fontSize = 12.sp)
                        Text(remember(p.updated) { java.text.SimpleDateFormat("d MMM yyyy, h:mm a", java.util.Locale.getDefault()).format(java.util.Date(p.updated)) }, color = cutMuted.copy(alpha = .7f), fontSize = 11.sp)
                    }
                    IconButton(onClick = { renameTarget = p }) { Icon(Icons.Outlined.Edit, "Rename draft", tint = cutMuted) }
                    IconButton(onClick = { onDelete(p) }) { Icon(Icons.Outlined.Delete, "Delete draft", tint = cutMuted) }
                }
            }
        }
    }
    renameTarget?.let { target ->
        var name by remember(target.id) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = cutPanel,
            title = { Text("Rename draft", color = cutText) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = cutText, unfocusedTextColor = cutText, cursorColor = cutAccent)) },
            confirmButton = { TextButton(onClick = { onRename(target, name); renameTarget = null }) { Text("Save", color = cutAccent) } },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel", color = cutMuted) } },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Editor
// ---------------------------------------------------------------------------------------------

@OptIn(UnstableApi::class)
@Composable
private fun CutEditorScreen(session: CutSession, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exporter = remember { CutExporter(context.applicationContext, scope) }
    var panel by remember { mutableStateOf(CutPanel.NONE) }
    var editingText by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var ratioMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var full by remember { mutableStateOf(false) }
    var exportSettings by remember { mutableStateOf(CutExportSettings()) }
    val project = session.project

    DisposableEffect(exporter) { onDispose { exporter.cancel() } }
    LaunchedEffect(session.previewRevision, project.ratio, session.epoch) { session.preview() }
    // Players lose their surface when the app goes to the background; rebuild them when we are back.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        var stopped = false
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) { stopped = true; session.suspendPreview() }
            else if (event == androidx.lifecycle.Lifecycle.Event.ON_START && stopped) { stopped = false; session.resumePreview() }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // Like CapCut, the first clip starts out selected so its tools are ready.
    LaunchedEffect(project.clips.isNotEmpty()) {
        if (project.clips.isNotEmpty() && session.selKind == CutSel.NONE) session.select(CutSel.CLIP, project.clips.first().id)
    }
    LaunchedEffect(session.message, exporter.message) {
        val m = session.message.ifEmpty { exporter.message }
        if (m.isNotEmpty()) {
            android.widget.Toast.makeText(context, m, android.widget.Toast.LENGTH_LONG).show()
            session.message = ""
            exporter.message = ""
        }
    }
    BackHandler {
        when {
            exporter.running -> exporter.cancel()
            full -> full = false
            panel != CutPanel.NONE -> { session.commit(); panel = CutPanel.NONE }
            else -> { session.pause(); onClose() }
        }
    }

    val addClips = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch { session.importClips(uris) }
    }
    val addAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { session.importAudio(uri, displayName(context, uri)) }
    }
    val addPhoto = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { session.addOverlayMedia(uri) }
    }
    fun pickClips() { session.pause(); addClips.launch(arrayOf("video/*", "image/*")) }
    fun pickAudio() { session.pause(); addAudio.launch(arrayOf("audio/*")) }
    fun pickPhoto() { session.pause(); addPhoto.launch(arrayOf("video/*", "image/*")) }
    var recorder by remember { mutableStateOf<android.media.MediaRecorder?>(null) }
    var recordFile by remember { mutableStateOf<java.io.File?>(null) }
    var recordFrom by remember { mutableLongStateOf(0L) }
    fun stopRecording() {
        val r = recorder ?: return
        val f = recordFile
        recorder = null
        runCatching { r.stop() }.onFailure { f?.delete(); recordFile = null }
        runCatching { r.release() }
        session.pause()
        if (f != null && recordFile != null && f.length() > 0) scope.launch { session.addRecording(f, recordFrom) }
        recordFile = null
    }
    fun startRecording() {
        runCatching {
            session.pause()
            val dir = java.io.File(context.filesDir, "cut").apply { mkdirs() }
            val f = java.io.File(dir, "voice_${System.nanoTime()}.m4a")
            val r = if (android.os.Build.VERSION.SDK_INT >= 31) android.media.MediaRecorder(context) else android.media.MediaRecorder()
            r.setAudioSource(android.media.MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44100)
            r.setAudioEncodingBitRate(128_000)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
            recorder = r; recordFile = f; recordFrom = session.position
            session.toggle()   // play the video while recording, like CapCut
        }.onFailure { session.message = "Could not start the microphone." }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else session.message = "Allow the microphone to record a voiceover."
    }
    DisposableEffect(Unit) { onDispose { runCatching { recorder?.stop() }; runCatching { recorder?.release() }; recorder = null } }
    val muted = project.clips.isNotEmpty() && project.clips.filter { !it.image }.all { it.volume == 0f }
    val actions = CutTimelineActions(
        addMusic = ::pickAudio,
        addText = { session.addText(); editingText = true },
        addOverlay = { session.pause(); panel = CutPanel.STICKERS },
        addClip = ::pickClips,
        toggleMute = {
            val to = if (muted) 1f else 0f
            session.change(project.copy(clips = project.clips.map { if (it.image) it else it.copy(volume = to) }))
        },
        muted = muted,
    )

    Column(Modifier.fillMaxSize().background(cutBg)) {
        // Top bar
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 0.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { session.pause(); onClose() }, modifier = Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = cutText, modifier = Modifier.size(24.dp)) }
            IconButton(onClick = { showHelp = true }, modifier = Modifier.size(40.dp)) { Icon(Icons.Outlined.HelpOutline, "Help", tint = cutText, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.weight(1f))
            Box {
                Row(Modifier.clip(RoundedCornerShape(50)).clickable { ratioMenu = true }.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.CropSquare, null, tint = cutText, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (project.ratioAuto) "Original" else project.ratio, color = cutText, fontSize = 15.sp)
                    Icon(Icons.Filled.ArrowDropDown, null, tint = cutText)
                }
                DropdownMenu(ratioMenu, { ratioMenu = false }) {
                    cutRatios.forEach { r -> DropdownMenuItem({ Text(r) }, { ratioMenu = false; session.change(project.copy(ratio = r, ratioAuto = false)) }) }
                }
            }
            Spacer(Modifier.weight(1f))
            Box {
                IconButton(onClick = { moreMenu = true }, modifier = Modifier.size(40.dp)) { Icon(Icons.Filled.MoreHoriz, "More", tint = cutText, modifier = Modifier.size(24.dp)) }
                DropdownMenu(moreMenu, { moreMenu = false }) {
                    DropdownMenuItem({ Text("Rename project") }, { moreMenu = false; renaming = true })
                    DropdownMenuItem({ Text("Save draft") }, { moreMenu = false; session.commit(); session.saveNow(); session.message = "Draft saved" })
                }
            }
            Box(
                Modifier.size(width = 46.dp, height = 32.dp).clip(RoundedCornerShape(8.dp)).background(if (project.clips.isEmpty()) cutPanelHigh else cutAccent)
                    .clickable(enabled = project.clips.isNotEmpty()) { session.pause(); showExport = true },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.FileUpload, "Export", tint = Color.White, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(6.dp))
        }

        // Preview
        Box(Modifier.weight(if (full) 1f else .8f).fillMaxWidth().padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            CutPreview(session)
            if (session.loading) CircularProgressIndicator(color = cutAccent)
            IconButton(onClick = { full = !full }, modifier = Modifier.align(Alignment.BottomEnd)) {
                Icon(if (full) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen, "Full screen", tint = cutText, modifier = Modifier.size(30.dp))
            }
        }

        // Transport
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 0.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(cutSeconds(session.position), color = cutText, fontSize = 13.sp)
                Text("  / " + cutSeconds(project.duration), color = cutMuted, fontSize = 13.sp)
            }
            IconButton(onClick = {
                val starts = project.clips.indices.map { project.startOf(it) } + project.markers
                session.seek(starts.filter { it < session.position - 300 }.maxOrNull() ?: 0L)
            }) { Icon(Icons.Filled.SkipPrevious, "Previous clip", tint = cutText, modifier = Modifier.size(28.dp)) }
            IconButton(onClick = { session.toggle() }, enabled = project.clips.isNotEmpty() && session.player != null, modifier = Modifier.size(46.dp)) {
                Icon(if (session.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (session.playing) "Pause" else "Play", tint = cutText, modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = {
                val starts = project.clips.indices.map { project.startOf(it) } + project.markers + project.duration
                session.seek(starts.filter { it > session.position + 300 }.minOrNull()?.let { it.coerceAtMost(project.duration - 1) } ?: project.duration)
            }) { Icon(Icons.Filled.SkipNext, "Next clip", tint = cutText, modifier = Modifier.size(28.dp)) }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { panel = CutPanel.CANVAS }) { Icon(Icons.Outlined.Tune, "Canvas", tint = cutText) }
                IconButton(onClick = { session.undo() }, enabled = session.canUndo) {
                    Icon(Icons.AutoMirrored.Filled.Undo, "Undo", tint = if (session.canUndo) cutText else cutMuted.copy(alpha = .4f))
                }
                IconButton(onClick = { session.redo() }, enabled = session.canRedo) {
                    Icon(Icons.AutoMirrored.Filled.Redo, "Redo", tint = if (session.canRedo) cutText else cutMuted.copy(alpha = .4f))
                }
            }
        }

        if (!full) {
            // Timeline
            Box(Modifier.weight(1.2f).fillMaxWidth().heightIn(min = 200.dp)) {
                if (project.clips.isEmpty()) {
                    Box(Modifier.fillMaxSize().clickable { pickClips() }, contentAlignment = Alignment.Center) {
                        Text("Tap to add a video or photo", color = cutMuted, fontSize = 15.sp)
                    }
                } else CutTimeline(session, actions, Modifier.fillMaxSize())
            }
            // Tools
            Box(Modifier.fillMaxWidth().navigationBarsPadding()) {
                if (recorder != null) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(Color.Red))
                        Spacer(Modifier.width(10.dp))
                        Text("Recording voiceover…", color = cutText, modifier = Modifier.weight(1f))
                        Box(Modifier.clip(RoundedCornerShape(50)).background(Color.Red).clickable { stopRecording() }.padding(horizontal = 22.dp, vertical = 10.dp)) {
                            Text("Stop", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                } else if (panel == CutPanel.NONE) {
                    ToolBar(session, addClips = ::pickClips, addAudio = ::pickAudio, addPhoto = ::pickPhoto, open = { panel = it },
                        editText = { editingText = true }, addText = { session.addText(); editingText = true },
                        record = {
                            if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) startRecording()
                            else micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                        })
                } else {
                    ToolPanel(session, panel, exportSettings, { exportSettings = it }, pickPhoto = ::pickPhoto, close = { session.commit(); panel = CutPanel.NONE })
                }
            }
        } else Spacer(Modifier.navigationBarsPadding())
    }

    if (editingText) {
        val layer = session.selectedLayer
        if (layer != null) TextDialog(layer.text, onDone = { text ->
            editingText = false
            session.updateLayer(layer.id) { it.copy(text = text.ifBlank { it.text }) }
        }, onCancel = { editingText = false }) else editingText = false
    }
    if (renaming) RenameDialog(project.title, onDone = { name -> renaming = false; session.change(project.copy(title = name.ifBlank { project.title })) }, onCancel = { renaming = false })
    if (showHelp) AlertDialog(
        onDismissRequest = { showHelp = false }, containerColor = Color(0xFF24262C),
        title = { Text("Touch controls", color = cutText) },
        text = {
            Text("• Drag the timeline left or right to scrub; pinch to zoom.\n• Tap a clip, text, sticker or sound to select it, then drag its ends to trim.\n• With a text, sticker or photo selected, drag, pinch and twist on the preview to move, resize and rotate it.\n• Long-press a clip to reorder it, or a text/sticker/sound to move it in time.\n• Two fingers on the preview move and zoom the selected video clip.\n• Cut left / Cut right remove everything before or after the playhead.\n• Tap an empty area of the timeline to see the main tools.", color = cutMuted, fontSize = 14.sp)
        },
        confirmButton = { TextButton({ showHelp = false }) { Text("Got it") } },
    )
    if (showExport || exporter.running || exporter.completed != null) {
        ExportDialog(session, exporter, exportSettings, { exportSettings = it }, onDismiss = { showExport = false; exporter.completed = null })
    }
}

private fun displayName(context: android.content.Context, uri: Uri): String = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()?.substringBeforeLast('.')?.take(28) ?: "Audio"

// ---------------------------------------------------------------------------------------------
// Preview with live layers and touch transforms
// ---------------------------------------------------------------------------------------------

private fun Modifier.centerAt(cx: Float, cy: Float, maxW: Int) = layout { m, c ->
    val p = m.measure(Constraints(maxWidth = max(1, maxW)))
    layout(c.maxWidth, c.maxHeight) { p.place((cx - p.width / 2f).roundToInt(), (cy - p.height / 2f).roundToInt()) }
}

/** In-flight gesture on the preview, applied by graphicsLayer only: nothing recomposes while the finger moves. */
@Stable
private class LiveDelta {
    var x by mutableFloatStateOf(0f)      // fraction of canvas width
    var y by mutableFloatStateOf(0f)      // fraction of canvas height
    var z by mutableFloatStateOf(1f)      // scale multiplier
    var r by mutableFloatStateOf(0f)      // rotation in degrees
    var snapX by mutableStateOf(false)    // centred horizontally: show the guide line
    var snapY by mutableStateOf(false)
    val sizes = mutableStateMapOf<String, androidx.compose.ui.unit.IntSize>()   // measured layer content size (px, before scaling)
    fun clear() { x = 0f; y = 0f; z = 1f; r = 0f; snapX = false; snapY = false }
}

@OptIn(UnstableApi::class)
@Composable
private fun CutPreview(session: CutSession) {
    val project = session.project
    val density = LocalDensity.current
    val live = remember { LiveDelta() }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (maxWidth <= 0.dp || maxHeight <= 0.dp) return@BoxWithConstraints
        val ratio = project.ratioValue
        val boxW = if (maxWidth / maxHeight > ratio) maxHeight * ratio else maxWidth
        val boxH = if (maxWidth / maxHeight > ratio) maxHeight else maxWidth / ratio
        val wPx = with(density) { boxW.toPx() }
        val hPx = with(density) { boxH.toPx() }
        Box(
            Modifier.size(boxW, boxH).clipToBounds().background(Color.Black)
                .pointerInput(session.selKind, session.selId, wPx, hPx) {
                    // Corner handles of the selected layer: bottom-right scales and rotates, top-left deletes.
                    if (session.selKind != CutSel.LAYER) return@pointerInput
                    val reach = 24.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val l = session.selectedLayer
                        if (l == null || session.position < l.start || session.position >= l.end) return@awaitEachGesture
                        val pose = l.poseAt(session.position)
                        val size = live.sizes[l.id] ?: return@awaitEachGesture
                        val centre = Offset(pose.x * wPx, pose.y * hPx)
                        val grip = layerCorner(l, pose, size, live, wPx, hPx, 1f, 1f)
                        val del = layerCorner(l, pose, size, live, wPx, hPx, -1f, -1f)
                        if ((down.position - del).getDistance() <= reach) {
                            down.consume()
                            do { val ev = awaitPointerEvent(PointerEventPass.Initial); ev.changes.forEach { it.consume() } } while (ev.changes.any { it.pressed })
                            session.delete()
                        } else if ((down.position - grip).getDistance() <= reach) {
                            down.consume()
                            live.clear()
                            var last = down.position
                            do {
                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                val ch = ev.changes.first()
                                val v0 = last - centre; val v1 = ch.position - centre
                                if (v0.getDistance() > 4f && v1.getDistance() > 4f) {
                                    live.z = (live.z * v1.getDistance() / v0.getDistance()).coerceIn(.1f, 10f)
                                    live.r += Math.toDegrees((kotlin.math.atan2(v1.y, v1.x) - kotlin.math.atan2(v0.y, v0.x)).toDouble()).toFloat()
                                }
                                last = ch.position
                                ev.changes.forEach { it.consume() }
                            } while (ev.changes.any { it.pressed })
                            session.transformLayer(l.id, 0f, 0f, live.z, live.r)
                            session.commit()
                            live.clear()
                        }
                    }
                }
                .pointerInput(wPx, hPx) {
                    detectTapGestures(onTap = { at ->
                        val hit = session.project.layers.lastOrNull { l ->
                            session.position >= l.start && session.position < l.end && layerHit(l, l.poseAt(session.position), at, wPx, hPx)
                        }
                        if (hit != null) session.select(CutSel.LAYER, hit.id)
                        else if (session.selKind == CutSel.LAYER) session.select(CutSel.NONE)
                        else session.toggle()
                    })
                }
                .pointerInput(session.selKind, session.selId) {
                    // Drag, pinch and rotate move a selected layer anywhere on the canvas; two fingers move a selected clip.
                    if (session.selKind != CutSel.LAYER && session.selKind != CutSel.CLIP) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown()
                        var moved = false
                        live.clear()
                        var rawX = 0f; var rawY = 0f
                        val baseX: Float; val baseY: Float
                        if (session.selKind == CutSel.LAYER) {
                            val pose = session.selectedLayer?.poseAt(session.position)
                            baseX = pose?.x ?: .5f; baseY = pose?.y ?: .5f
                        } else {
                            val c = session.selectedClip
                            baseX = .5f + (c?.tx ?: 0f); baseY = .5f - (c?.ty ?: 0f)
                        }
                        do {
                            val ev = awaitPointerEvent()
                            val zoom = ev.calculateZoom(); val rot = ev.calculateRotation(); val pan = ev.calculatePan()
                            if (zoom != 1f || rot != 0f || pan != Offset.Zero) {
                                // Only the lightweight overlay state changes while dragging; the project is edited once, on release.
                                rawX += pan.x / wPx; rawY += pan.y / hPx
                                // Stick to the canvas centre lines when close, like other editors.
                                live.snapX = kotlin.math.abs(baseX + rawX - .5f) < .012f
                                live.snapY = kotlin.math.abs(baseY + rawY - .5f) < .012f
                                live.x = if (live.snapX) .5f - baseX else rawX
                                live.y = if (live.snapY) .5f - baseY else rawY
                                live.z = (live.z * zoom).coerceIn(.1f, 10f)
                                if (session.selKind == CutSel.LAYER) live.r += rot
                                moved = true
                                ev.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (ev.changes.any { it.pressed })
                        if (moved) {
                            if (session.selKind == CutSel.LAYER) session.transformLayer(session.selId, live.x, live.y, live.z, live.r)
                            else session.transformClip(session.selId, live.x, live.y, live.z)
                            session.commit()
                            live.clear()
                        }
                    }
                },
        ) {
            if (project.clips.isEmpty()) {
                Text("Add a clip to start", color = cutMuted, modifier = Modifier.align(Alignment.Center))
            } else {
                // Apply the drag delta immediately on the already-decoded preview.
                // The expensive Media3 composition is rebuilt only once after gesture commit.
                val liveClip = project.clips.getOrNull(project.clipAt(session.position))
                AndroidView(
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        val on = session.selKind == CutSel.CLIP
                        val z = if (on) live.z else 1f
                        scaleX = (liveClip?.zoom ?: 1f) * z
                        scaleY = (liveClip?.zoom ?: 1f) * z
                        translationX = (liveClip?.tx ?: 0f) * wPx + if (on) live.x * wPx else 0f
                        translationY = -(liveClip?.ty ?: 0f) * hPx + if (on) live.y * hPx else 0f
                    },
                    factory = { ctx -> PlayerView(ctx).apply { useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT; setShutterBackgroundColor(android.graphics.Color.BLACK); setKeepContentOnPlayerReset(true) } },
                    update = { it.player = session.player },
                )
            }
            run {
                val shown = project.clips.getOrNull(project.clipAt(session.position))
                val a = shown?.shownAspect ?: 0f
                if (project.bg != "Black" && shown != null && a > 0f && !shown.fill && !shown.moved && kotlin.math.abs(a - ratio) > 0.01f) {
                    val spec = cutBackground(project.bg)
                    Canvas(Modifier.fillMaxSize()) {
                        val brush = androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(spec.top), Color(spec.bottom)))
                        val frame = size.width / size.height
                        if (a > frame) {
                            val bar = (size.height - size.width / a) / 2f
                            clipRect(0f, 0f, size.width, bar) { drawRect(brush) }
                            clipRect(0f, size.height - bar, size.width, size.height) { drawRect(brush) }
                        } else {
                            val bar = (size.width - size.height * a) / 2f
                            clipRect(0f, 0f, bar, size.height) { drawRect(brush) }
                            clipRect(size.width - bar, 0f, size.width, size.height) { drawRect(brush) }
                        }
                    }
                }
            }
            // Selection guides stay on top of the player surface, like the editor reference.
            val activeClip = project.clips.getOrNull(project.clipAt(session.position))
            if (activeClip != null && session.selKind == CutSel.CLIP && session.selId == activeClip.id) {
                val aspect = activeClip.shownAspect.takeIf { it > 0f } ?: ratio
                val guideW = if (aspect > ratio) boxW else boxH * aspect
                val guideH = if (aspect > ratio) boxW / aspect else boxH
                Box(
                    Modifier.align(Alignment.Center)
                        .offset(x = boxW * activeClip.tx, y = -boxH * activeClip.ty)
                        .size(guideW * activeClip.zoom, guideH * activeClip.zoom)
                        .graphicsLayer { scaleX = live.z; scaleY = live.z; translationX = live.x * wPx; translationY = live.y * hPx }
                        .border(2.dp, cutYellow, RoundedCornerShape(2.dp)),
                ) {
                    // Each corner is an actual resize target, not just a decorative marker.
                    // Project pointer movement onto the outward diagonal for stable, smooth scaling.
                    listOf(
                        Alignment.TopStart to Offset(-1f, -1f),
                        Alignment.TopEnd to Offset(1f, -1f),
                        Alignment.BottomStart to Offset(-1f, 1f),
                        Alignment.BottomEnd to Offset(1f, 1f),
                    ).forEach { (corner, direction) ->
                        Box(
                            Modifier.align(corner).size(28.dp)
                                .pointerInput(activeClip.id, corner, wPx, hPx) {
                                    detectDragGestures(
                                        onDragStart = { live.clear() },
                                        onDragEnd = { session.transformClip(activeClip.id, 0f, 0f, live.z); session.commit(); live.clear() },
                                        onDragCancel = { live.clear() },
                                    ) { change, delta ->
                                        change.consume()
                                        val baseW = if (aspect > ratio) wPx else hPx * aspect
                                        val baseH = if (aspect > ratio) wPx / aspect else hPx
                                        val diagonal = kotlin.math.sqrt(baseW * baseW + baseH * baseH).coerceAtLeast(1f)
                                        val projected = (delta.x * direction.x * baseW + delta.y * direction.y * baseH) / diagonal
                                        val total = ((session.project.clips.firstOrNull { it.id == activeClip.id }?.zoom ?: 1f) * live.z).coerceAtLeast(.2f)
                                        live.z = (live.z * (1f + projected / (diagonal * total)).coerceIn(.7f, 1.3f)).coerceIn(.1f, 10f)
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(10.dp).background(cutYellow, CircleShape))
                        }
                    }
                }
            }
            project.layers.forEach { l ->
                if (session.position >= l.start && session.position < l.end) {
                    LayerView(session, l, selected = session.selKind == CutSel.LAYER && session.selId == l.id, wPx = wPx, hPx = hPx, live = live)
                }
            }
            session.selectedLayer?.takeIf { !session.playing && session.position >= it.start && session.position < it.end }?.let { l ->
                val gripPx = with(density) { 13.dp.roundToPx() }
                fun at(sx: Float, sy: Float): IntOffset {
                    val size = live.sizes[l.id] ?: return IntOffset(-1000, -1000)
                    val o = layerCorner(l, l.poseAt(session.position), size, live, wPx, hPx, sx, sy)
                    return IntOffset(o.x.roundToInt() - gripPx, o.y.roundToInt() - gripPx)
                }
                Box(Modifier.offset { at(-1f, -1f) }.size(26.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Close, "Delete layer", tint = Color.Black, modifier = Modifier.size(16.dp))
                }
                Box(Modifier.offset { at(1f, 1f) }.size(26.dp).clip(CircleShape).background(cutAccent), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.OpenInFull, "Resize and rotate", tint = Color.White, modifier = Modifier.size(15.dp))
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                if (live.snapX) drawLine(cutYellow, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), 1.5.dp.toPx())
                if (live.snapY) drawLine(cutYellow, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 1.5.dp.toPx())
                if (session.grid) {
                    val line = Color(0xCCFFFFFF); val shade = Color(0x99000000)
                    val w = 1.5.dp.toPx()
                    for (i in 1..2) {
                        val x = size.width * i / 3f; val y = size.height * i / 3f
                        drawLine(shade, Offset(x + w, 0f), Offset(x + w, size.height), w)
                        drawLine(line, Offset(x, 0f), Offset(x, size.height), w)
                        drawLine(shade, Offset(0f, y + w), Offset(size.width, y + w), w)
                        drawLine(line, Offset(0f, y), Offset(size.width, y), w)
                    }
                    // Title-safe (90%) and action-safe (95%) areas.
                    val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(14f, 10f))
                    for ((inset, col) in listOf(.05f to Color(0xCCFFC857), .1f to Color(0xCC5EEAD4))) {
                        drawRect(col, Offset(size.width * inset, size.height * inset), androidx.compose.ui.geometry.Size(size.width * (1 - 2 * inset), size.height * (1 - 2 * inset)),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx(), pathEffect = dash))
                    }
                }
            }
        }
    }
}

/** Canvas position (px) of a layer's corner: sx/sy are -1 or 1; includes rotation, scale and any gesture in progress. */
private fun layerCorner(l: CutLayer, pose: CutPose, size: androidx.compose.ui.unit.IntSize, live: LiveDelta, w: Float, h: Float, sx: Float, sy: Float): Offset {
    val s = pose.scale * live.z
    val dx = sx * size.width / 2f * s; val dy = sy * size.height / 2f * s
    val a = Math.toRadians((l.rotation + live.r).toDouble())
    val cx = (pose.x + live.x) * w; val cy = (pose.y + live.y) * h
    return Offset(cx + (dx * kotlin.math.cos(a) - dy * kotlin.math.sin(a)).toFloat(), cy + (dx * kotlin.math.sin(a) + dy * kotlin.math.cos(a)).toFloat())
}

private fun androidx.compose.ui.input.pointer.PointerInputChange.positionChanged() = position != previousPosition

private fun layerHit(l: CutLayer, pose: CutPose, at: Offset, w: Float, h: Float): Boolean {
    val cx = pose.x * w; val cy = pose.y * h
    val halfW: Float; val halfH: Float
    when (l.kind) {
        LayerKind.IMAGE -> { halfW = l.size * w * pose.scale / 2; halfH = halfW }
        LayerKind.VIDEO -> { halfW = l.size * w * pose.scale / 2; halfH = halfW / l.aspect }
        LayerKind.STICKER -> { halfW = l.size * h * .8f * pose.scale; halfH = halfW }
        LayerKind.TEXT -> { halfW = max(l.size * h * .6f * max(1, l.text.lines().maxOf { it.length }) / 2f, l.size * h) * pose.scale; halfH = l.size * h * .7f * l.text.lines().size * pose.scale }
    }
    val pad = 24f
    return kotlin.math.abs(at.x - cx) <= halfW + pad && kotlin.math.abs(at.y - cy) <= halfH + pad
}

@OptIn(UnstableApi::class)
@Composable
private fun LayerView(session: CutSession, l: CutLayer, selected: Boolean, wPx: Float, hPx: Float, live: LiveDelta) {
    val density = LocalDensity.current
    val pose = l.poseAt(session.position)
    val frame = if (selected) Modifier.border(1.dp, Color.White, RoundedCornerShape(4.dp)).padding(4.dp) else Modifier
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            if (selected) {
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(pose.x, pose.y)
                translationX = live.x * wPx; translationY = live.y * hPx
                scaleX = live.z; scaleY = live.z; rotationZ = live.r
            }
        },
    ) {
    Box(Modifier.fillMaxSize().centerAt(pose.x * wPx, pose.y * hPx, (wPx * .9f).toInt())) {
        Box(Modifier.graphicsLayer { rotationZ = l.rotation; alpha = pose.alpha; scaleX = pose.scale; scaleY = pose.scale }.then(frame).onSizeChanged { live.sizes[l.id] = it }) {
            when (l.kind) {
                LayerKind.IMAGE -> AsyncImage(l.uri, null, Modifier.width(with(density) { (l.size * wPx).toDp() }), contentScale = ContentScale.FillWidth)
                LayerKind.VIDEO -> {
                    val player = session.overlayPlayers[l.id]
                    Box(Modifier.width(with(density) { (l.size * wPx).toDp() }).aspectRatio(l.aspect).background(Color.Black)) {
                        if (player != null) AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx -> PlayerView(ctx).apply { useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM } },
                            update = { it.player = player },
                        )
                    }
                }
                else -> {
                    val fontSp = with(density) { (l.size * hPx).toSp() }
                    val base = TextStyle(
                        color = Color(l.color), fontSize = fontSp, textAlign = TextAlign.Center,
                        fontFamily = FontFamily(android.graphics.Typeface.create(cutFontName(l.font), android.graphics.Typeface.NORMAL)),
                        fontWeight = if (l.bold && l.kind == LayerKind.TEXT) FontWeight.Bold else FontWeight.Normal,
                        shadow = if (l.outline && l.kind == LayerKind.TEXT) androidx.compose.ui.graphics.Shadow(Color.Black, Offset(0f, 0f), 10f) else null,
                    )
                    val pad = with(density) { (l.size * hPx * .3f).toDp() }
                    Text(
                        l.text.ifBlank { " " }, style = base,
                        modifier = if (l.box && l.kind == LayerKind.TEXT) Modifier.background(Color.Black.copy(alpha = .7f), RoundedCornerShape(pad)).padding(horizontal = pad, vertical = pad / 2) else Modifier,
                    )
                }
            }
        }
    }
    }
}

// ---------------------------------------------------------------------------------------------
// Bottom toolbar and panels
// ---------------------------------------------------------------------------------------------

@Composable
private fun ToolButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val tint = if (enabled) Color(0xFFE6E8EF) else cutMuted.copy(alpha = .4f)
    Column(
        Modifier.width(66.dp).clickable(enabled = enabled, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, color = tint, fontSize = 11.sp, maxLines = 1, textAlign = TextAlign.Center)
    }
}

@Composable
private fun BarDivider() {
    Box(Modifier.padding(vertical = 16.dp, horizontal = 4.dp).width(1.dp).height(28.dp).background(cutPanelHigh))
}

@Composable
private fun ToolBar(
    session: CutSession, addClips: () -> Unit, addAudio: () -> Unit, addPhoto: () -> Unit,
    open: (CutPanel) -> Unit, editText: () -> Unit, addText: () -> Unit, record: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp)) {
        when (session.selKind) {
            CutSel.NONE -> {
                ToolButton(Icons.Outlined.VideoLibrary, "Add clip", onClick = addClips)
                ToolButton(Icons.Outlined.MusicNote, "Audio", onClick = addAudio)
                ToolButton(Icons.Outlined.Mic, "Voice", onClick = record)
                ToolButton(Icons.Outlined.TextFields, "Text", onClick = addText)
                ToolButton(Icons.Outlined.EmojiEmotions, "Stickers") { open(CutPanel.STICKERS) }
                ToolButton(Icons.Outlined.AddPhotoAlternate, "Overlay", onClick = addPhoto)
                ToolButton(Icons.Outlined.AspectRatio, "Canvas") { open(CutPanel.CANVAS) }
                ToolButton(Icons.Outlined.Bookmark, "Marker") { session.toggleMarker() }
                ToolButton(Icons.Outlined.GridOn, if (session.grid) "Grid on" else "Grid") { session.grid = !session.grid }
                BarDivider()
                ToolButton(Icons.Outlined.HighQuality, "Quality") { open(CutPanel.QUALITY) }
            }
            CutSel.CLIP -> {
                val c = session.selectedClip
                ToolButton(Icons.Outlined.ColorLens, "Filter") { open(CutPanel.FILTERS) }
                ToolButton(Icons.Outlined.AutoAwesome, "FX") { open(CutPanel.FX) }
                ToolButton(Icons.Outlined.ContentCut, "Split") { session.split() }
                ToolButton(Icons.Outlined.KeyboardDoubleArrowLeft, "Cut left") { session.cutSide(true) }
                ToolButton(Icons.Outlined.KeyboardDoubleArrowRight, "Cut right") { session.cutSide(false) }
                BarDivider()
                ToolButton(Icons.Outlined.Speed, "Speed", enabled = c?.image == false) { open(CutPanel.SPEED) }
                ToolButton(Icons.Outlined.VolumeUp, "Volume", enabled = c?.image == false) { open(CutPanel.VOLUME) }
                ToolButton(Icons.Outlined.Crop, "Crop") { open(CutPanel.CROP) }
                ToolButton(Icons.Outlined.Tune, "Adjust") { open(CutPanel.ADJUST) }
                ToolButton(Icons.Outlined.SwapHoriz, if (c?.transition == "None" || c == null) "Transition" else c.transition) { open(CutPanel.TRANSITION) }
                if (c?.moved == true) ToolButton(Icons.Outlined.RestartAlt, "Reset") { c.let { x -> session.updateClip(x.id) { it.copy(tx = 0f, ty = 0f, zoom = 1f) } } }
                ToolButton(Icons.Outlined.Rotate90DegreesCw, "Rotate") { c?.let { x -> session.updateClip(x.id) { it.copy(rotation = (it.rotation + 90) % 360) } } }
                ToolButton(Icons.Outlined.Flip, "Mirror") { c?.let { x -> session.updateClip(x.id) { it.copy(mirror = !it.mirror) } } }
                ToolButton(Icons.Outlined.Flip, "Flip") { c?.let { x -> session.updateClip(x.id) { it.copy(flipV = !it.flipV) } } }
                ToolButton(Icons.Outlined.FitScreen, if (c?.fill == true) "Fit" else "Fill") { c?.let { x -> session.updateClip(x.id) { it.copy(fill = !it.fill) } } }
                ToolButton(Icons.Outlined.Gradient, if (c?.fade == true) "Fade on" else "Fade") { c?.let { x -> session.updateClip(x.id) { it.copy(fade = !it.fade) } } }
                ToolButton(Icons.Outlined.AcUnit, "Freeze", enabled = c?.image == false) { scope.launch { session.freezeFrame() } }
                ToolButton(Icons.Outlined.GraphicEq, "Extract", enabled = c?.image == false) { c?.let { x -> scope.launch { session.extractAudio(x) } } }
                ToolButton(Icons.Outlined.ContentCopy, "Duplicate") { session.duplicate() }
                ToolButton(Icons.Outlined.Delete, "Delete") { session.delete() }
                BarDivider()
                ToolButton(Icons.Outlined.HighQuality, "Quality") { open(CutPanel.QUALITY) }
            }
            CutSel.LAYER -> {
                val l = session.selectedLayer
                ToolButton(Icons.Outlined.TextFields, "Edit", enabled = l?.kind == LayerKind.TEXT || l?.kind == LayerKind.STICKER, onClick = editText)
                ToolButton(Icons.Outlined.Palette, "Style", enabled = l?.kind == LayerKind.TEXT) { open(CutPanel.TEXT_STYLE) }
                ToolButton(Icons.Outlined.Tune, "Opacity") { open(CutPanel.OPACITY) }
                ToolButton(Icons.Outlined.Timeline, "Keyframe") { session.addKeyframe() }
                if (l?.keys?.isNotEmpty() == true) ToolButton(Icons.Outlined.Close, "Clear keys") { session.clearKeyframes() }
                ToolButton(Icons.Outlined.Animation, "Animation") { open(CutPanel.ANIM) }
                ToolButton(Icons.Outlined.ContentCut, "Split") { session.split() }
                ToolButton(Icons.Outlined.KeyboardDoubleArrowLeft, "Cut left") { session.cutSide(true) }
                ToolButton(Icons.Outlined.KeyboardDoubleArrowRight, "Cut right") { session.cutSide(false) }
                ToolButton(Icons.Outlined.KeyboardArrowUp, "Move up") { session.reorderLayer(1) }
                ToolButton(Icons.Outlined.KeyboardArrowDown, "Move down") { session.reorderLayer(-1) }
                ToolButton(Icons.Outlined.VerticalAlignTop, "To top") { session.reorderLayer(2) }
                ToolButton(Icons.Outlined.VerticalAlignBottom, "To bottom") { session.reorderLayer(-2) }
                ToolButton(Icons.Outlined.ContentCopy, "Duplicate") { session.duplicate() }
                ToolButton(Icons.Outlined.Delete, "Delete") { session.delete() }
            }
            CutSel.AUDIO -> {
                val a = session.selectedAudio
                ToolButton(Icons.Outlined.VolumeUp, "Volume") { open(CutPanel.VOLUME) }
                ToolButton(Icons.Outlined.Gradient, if (a?.fadeIn == true) "Fade in ✓" else "Fade in") { a?.let { x -> session.updateAudio(x.id) { it.copy(fadeIn = !it.fadeIn) } } }
                ToolButton(Icons.Outlined.Gradient, if (a?.fadeOut == true) "Fade out ✓" else "Fade out") { a?.let { x -> session.updateAudio(x.id) { it.copy(fadeOut = !it.fadeOut) } } }
                ToolButton(Icons.Outlined.ContentCut, "Split") { session.split() }
                ToolButton(Icons.Outlined.KeyboardDoubleArrowLeft, "Cut left") { session.cutSide(true) }
                ToolButton(Icons.Outlined.KeyboardDoubleArrowRight, "Cut right") { session.cutSide(false) }
                ToolButton(Icons.Outlined.ContentCopy, "Duplicate") { session.duplicate() }
                ToolButton(Icons.Outlined.Delete, "Delete") { session.delete() }
            }
        }
    }
}

@Composable
private fun PanelFrame(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(title, color = cutText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = close) { Icon(Icons.Outlined.Check, "Done", tint = cutAccent) }
        }
        content()
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, text: String, onChange: (Float) -> Unit, onDone: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = cutMuted, fontSize = 12.sp, modifier = Modifier.width(76.dp))
        Slider(value.coerceIn(range.start, range.endInclusive), onChange, Modifier.weight(1f), valueRange = range, onValueChangeFinished = onDone,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = cutAccent, inactiveTrackColor = cutPanelHigh))
        Text(text, color = cutText, fontSize = 12.sp, modifier = Modifier.width(48.dp), textAlign = TextAlign.End)
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) cutAccent else cutPanelHigh).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) { Text(text, color = if (selected) Color(0xFF0B1B33) else cutText, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
}

@Composable
private fun ToolPanel(session: CutSession, panel: CutPanel, quality: CutExportSettings, setQuality: (CutExportSettings) -> Unit, pickPhoto: () -> Unit, close: () -> Unit) {
    val clip = session.selectedClip
    val layer = session.selectedLayer
    val audio = session.selectedAudio
    when (panel) {
        CutPanel.SPEED -> if (clip != null) PanelFrame("Speed", close) {
            LabeledSlider("Speed", clip.speed, .25f..4f, trimFloat(clip.speed) + "x",
                { v -> session.updateClip(clip.id, true) { it.copy(speed = ((v * 20).roundToInt() / 20f)) } }, { session.commit() })
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(.25f, .5f, 1f, 1.5f, 2f, 3f, 4f).forEach { s -> Chip(trimFloat(s) + "x", clip.speed == s) { session.updateClip(clip.id) { it.copy(speed = s) } } }
            }
        } else close()
        CutPanel.VOLUME -> {
            if (clip != null) PanelFrame("Volume", close) {
                LabeledSlider("Volume", clip.volume, 0f..2f, "${(clip.volume * 100).roundToInt()}%",
                    { v -> session.updateClip(clip.id, true) { it.copy(volume = v) } }, { session.commit() })
            } else if (audio != null) PanelFrame("Volume", close) {
                LabeledSlider("Volume", audio.volume, 0f..1f, "${(audio.volume * 100).roundToInt()}%",
                    { v -> session.updateAudio(audio.id, true) { it.copy(volume = v) } }, { session.commit() })
            } else close()
        }
        CutPanel.CROP -> if (clip != null) CropPanel(session, clip, close) else close()
        CutPanel.FILTERS -> if (clip != null) PanelFrame("Filters", close) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                cutFilters.forEach { f -> Chip(f, clip.filter == f) { session.updateClip(clip.id) { it.copy(filter = f) } } }
            }
            if (clip.filter != "None") LabeledSlider("Strength", clip.filterAmount, 0f..1f, "${(clip.filterAmount * 100).roundToInt()}%",
                { v -> session.updateClip(clip.id, true) { it.copy(filterAmount = v) } }, { session.commit() })
        } else close()
        CutPanel.ADJUST -> if (clip != null) PanelFrame("Adjust", close) {
            LabeledSlider("Brightness", clip.brightness, -.5f..0.5f, "${(clip.brightness * 200).roundToInt()}", { v -> session.updateClip(clip.id, true) { it.copy(brightness = v) } }, { session.commit() })
            LabeledSlider("Contrast", clip.contrast, -.5f..0.5f, "${(clip.contrast * 200).roundToInt()}", { v -> session.updateClip(clip.id, true) { it.copy(contrast = v) } }, { session.commit() })
            LabeledSlider("Saturation", clip.saturation, -100f..100f, "${clip.saturation.roundToInt()}", { v -> session.updateClip(clip.id, true) { it.copy(saturation = v) } }, { session.commit() })
            LabeledSlider("Hue", clip.hue, -180f..180f, "${clip.hue.roundToInt()}", { v -> session.updateClip(clip.id, true) { it.copy(hue = v) } }, { session.commit() })
            LabeledSlider("Temperature", clip.temp, -1f..1f, "${(clip.temp * 100).roundToInt()}", { v -> session.updateClip(clip.id, true) { it.copy(temp = v) } }, { session.commit() })
            LabeledSlider("Tint", clip.tint, -1f..1f, "${(clip.tint * 100).roundToInt()}", { v -> session.updateClip(clip.id, true) { it.copy(tint = v) } }, { session.commit() })
            LabeledSlider("Vignette", clip.vignette, 0f..1f, "${(clip.vignette * 100).roundToInt()}", { v -> session.updateClip(clip.id, true) { it.copy(vignette = v) } }, { session.commit() })
            Chip("Reset", false) { session.updateClip(clip.id) { it.copy(brightness = 0f, contrast = 0f, saturation = 0f, hue = 0f, temp = 0f, tint = 0f, vignette = 0f, filter = "None") } }
        } else close()
        CutPanel.CANVAS -> PanelFrame("Canvas", close) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                cutRatios.forEach { r -> Chip(r, session.project.ratio == r) { session.change(session.project.copy(ratio = r, ratioAuto = false)) } }
            }
            Text("Background", color = cutMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                cutBackgrounds.forEach { b ->
                    val on = session.project.bg == b.id
                    Box(
                        Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(b.top), Color(b.bottom))))
                            .border(if (on) 3.dp else 1.dp, if (on) cutAccent else cutMuted, RoundedCornerShape(10.dp))
                            .clickable { session.change(session.project.copy(bg = b.id)) },
                    )
                }
            }
            Text("Shows around a clip that does not fill the frame. Use Fill on a clip to crop it to the frame.", color = cutMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
        }
        CutPanel.TEXT_STYLE -> if (layer != null) PanelFrame("Text style", close) {
            Text("Looks", color = cutMuted, fontSize = 12.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                cutTextTemplates.forEach { t ->
                    Chip(t.name, false) { session.updateLayer(layer.id) { it.copy(color = t.color, bold = t.bold, outline = t.outline, box = t.box, font = t.font, size = t.size) } }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                cutTextColors.forEach { col ->
                    Box(Modifier.size(32.dp).clip(CircleShape).background(Color(col))
                        .border(if (layer.color == col) 3.dp else 1.dp, if (layer.color == col) cutAccent else cutMuted, CircleShape)
                        .clickable { session.updateLayer(layer.id) { it.copy(color = col) } })
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                cutFonts.forEach { f -> Chip(f, layer.font == f) { session.updateLayer(layer.id) { it.copy(font = f) } } }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Bold", layer.bold) { session.updateLayer(layer.id) { it.copy(bold = !it.bold) } }
                Chip("Outline", layer.outline) { session.updateLayer(layer.id) { it.copy(outline = !it.outline) } }
                Chip("Box", layer.box) { session.updateLayer(layer.id) { it.copy(box = !it.box) } }
            }
            LabeledSlider("Size", layer.size, .03f..0.3f, "${(layer.size * 100).roundToInt()}", { v -> session.updateLayer(layer.id, true) { it.copy(size = v) } }, { session.commit() })
        } else close()
        CutPanel.OPACITY -> if (layer != null) PanelFrame("Opacity", close) {
            LabeledSlider("Opacity", layer.opacity, .05f..1f, "${(layer.opacity * 100).roundToInt()}%", { v -> session.updateLayer(layer.id, true) { it.copy(opacity = v) } }, { session.commit() })
        } else close()
        CutPanel.STICKERS -> PanelFrame("Stickers", close) {
            Chip("Add a video or photo overlay", false) { close(); pickPhoto() }
            Spacer(Modifier.height(6.dp))
            LazyVerticalGrid(GridCells.Fixed(8), Modifier.height(190.dp)) {
                items(cutStickers) { e ->
                    Box(Modifier.aspectRatio(1f).clickable { session.addSticker(e); close() }, contentAlignment = Alignment.Center) {
                        Text(e, fontSize = 26.sp)
                    }
                }
            }
        }
        CutPanel.TRIM -> if (clip != null && !clip.image) PanelFrame("Trim", close) {
            var range by remember(clip.id) { mutableStateOf(clip.trimStart.toFloat()..clip.trimEnd.toFloat()) }
            RangeSlider(
                value = range,
                onValueChange = { r ->
                    val minGap = 200f * clip.speed
                    val fixed = if (r.endInclusive - r.start < minGap) range else r
                    range = fixed
                    session.updateClip(clip.id, true) { it.copy(trimStart = fixed.start.toLong(), trimEnd = fixed.endInclusive.toLong()) }
                },
                valueRange = 0f..clip.sourceMs.toFloat(),
                onValueChangeFinished = { session.commit() },
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = cutYellow, inactiveTrackColor = cutPanelHigh),
            )
            Text("${cutSeconds(clip.trimStart)}s – ${cutSeconds(clip.trimEnd)}s  ·  length ${cutSeconds(clip.length)}s", color = cutMuted, fontSize = 12.sp)
        } else close()
        CutPanel.FX -> if (clip != null) PanelFrame("FX", close) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                cutFx.forEach { f -> Chip(f, clip.fx == f) { session.updateClip(clip.id) { it.copy(fx = f) } } }
            }
        } else close()
        CutPanel.QUALITY -> PanelFrame("Video quality", close) {
            Text("Used when you export. The preview always plays at 720p.", color = cutMuted, fontSize = 12.sp)
            ExportChoices(session.project, quality, setQuality)
        }
        CutPanel.TRANSITION -> if (clip != null) PanelFrame("Transition", close) {
            Text("Plays between this clip and the next one.", color = cutMuted, fontSize = 12.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                cutTransitions.forEach { t -> Chip(t, clip.transition == t) { session.updateClip(clip.id) { it.copy(transition = t) } } }
            }
        } else close()
        CutPanel.ANIM -> if (layer != null) PanelFrame("Animation", close) {
            Text("In", color = cutMuted, fontSize = 12.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                cutAnims.forEach { a -> Chip(a, layer.animIn == a) { session.updateLayer(layer.id) { it.copy(animIn = a) } } }
            }
            Text("Out", color = cutMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                cutAnims.forEach { a -> Chip(a, layer.animOut == a) { session.updateLayer(layer.id) { it.copy(animOut = a) } } }
            }
        } else close()
        CutPanel.NONE -> {}
    }
}

@Composable
private fun CropPanel(session: CutSession, clip: CutClip, close: () -> Unit) {
    val context = LocalContext.current
    // Displayed aspect of the source (after rotation), used to turn presets into edge fractions.
    val aspect by produceState(16f / 9f, clip.uri, clip.rotation) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (clip.image) {
                    val b = loadEditImage(context, Uri.parse(clip.uri), 256)
                    b.width.toFloat() / b.height
                } else {
                    val p = inspectSource(context, Uri.parse(clip.uri))
                    val turned = p.rotation % 180 != 0
                    (if (turned) p.height.toFloat() / p.width else p.width.toFloat() / p.height)
                }
            }.getOrDefault(16f / 9f).let { if (clip.rotation % 180 != 0) 1f / it else it }
        }
    }
    fun preset(target: Float) {
        // Centre crop to the target aspect ratio.
        val cur = aspect
        var l = 0f; var t = 0f
        if (target < cur) l = (1f - target / cur) / 2f else t = (1f - cur / target) / 2f
        session.updateClip(clip.id) { it.copy(cropL = l, cropR = l, cropT = t, cropB = t) }
    }
    PanelFrame("Crop", close) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Free", !clip.cropped) { session.updateClip(clip.id) { it.copy(cropL = 0f, cropR = 0f, cropT = 0f, cropB = 0f) } }
            listOf("1:1" to 1f, "9:16" to 9f / 16f, "16:9" to 16f / 9f, "4:5" to .8f, "3:4" to .75f, "4:3" to 4f / 3f).forEach { (n, v) -> Chip(n, false) { preset(v) } }
        }
        LabeledSlider("Left", clip.cropL, 0f..0.8f, "${(clip.cropL * 100).roundToInt()}%", { v -> session.updateClip(clip.id, true) { it.copy(cropL = min(v, 0.9f - it.cropR)) } }, { session.commit() })
        LabeledSlider("Right", clip.cropR, 0f..0.8f, "${(clip.cropR * 100).roundToInt()}%", { v -> session.updateClip(clip.id, true) { it.copy(cropR = min(v, 0.9f - it.cropL)) } }, { session.commit() })
        LabeledSlider("Top", clip.cropT, 0f..0.8f, "${(clip.cropT * 100).roundToInt()}%", { v -> session.updateClip(clip.id, true) { it.copy(cropT = min(v, 0.9f - it.cropB)) } }, { session.commit() })
        LabeledSlider("Bottom", clip.cropB, 0f..0.8f, "${(clip.cropB * 100).roundToInt()}%", { v -> session.updateClip(clip.id, true) { it.copy(cropB = min(v, 0.9f - it.cropT)) } }, { session.commit() })
    }
}

// ---------------------------------------------------------------------------------------------
// Dialogs
// ---------------------------------------------------------------------------------------------

@Composable
private fun TextDialog(initial: String, onDone: (String) -> Unit, onCancel: () -> Unit) {
    var value by remember { mutableStateOf(if (initial == "Tap to edit") "" else initial) }
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = Color(0xFF24262C),
        title = { Text("Text", color = cutText) },
        text = {
            OutlinedTextField(value, { value = it }, placeholder = { Text("Type something") }, minLines = 1, maxLines = 4,
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = cutText, unfocusedTextColor = cutText, cursorColor = cutAccent))
        },
        confirmButton = { TextButton({ onDone(value) }) { Text("Done") } },
        dismissButton = { TextButton(onCancel) { Text("Cancel", color = cutMuted) } },
    )
}

@Composable
private fun RenameDialog(initial: String, onDone: (String) -> Unit, onCancel: () -> Unit) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onCancel, containerColor = Color(0xFF24262C),
        title = { Text("Rename project", color = cutText) },
        text = { OutlinedTextField(value, { value = it }, singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedTextColor = cutText, unfocusedTextColor = cutText, cursorColor = cutAccent)) },
        confirmButton = { TextButton({ onDone(value.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onCancel) { Text("Cancel", color = cutMuted) } },
    )
}

/** Resolution, frame rate, quality and codec, with the size the file will roughly be. */
@Composable
private fun ExportChoices(project: CutProject, settings: CutExportSettings, change: (CutExportSettings) -> Unit) {
    Text("Resolution", color = cutMuted, fontSize = 12.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(480 to "480p", 720 to "720p", 1080 to "1080p", 1440 to "2K", 2160 to "4K").forEach { (edge, label) ->
            Chip(label, settings.shortEdge == edge) { change(settings.copy(shortEdge = edge)) }
        }
    }
    Text("Quality", color = cutMuted, fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Standard", "High", "Max").forEachIndexed { i, label -> Chip(label, settings.quality == i) { change(settings.copy(quality = i)) } }
    }
    Text("Frame rate", color = cutMuted, fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(24, 30, 60).forEach { Chip("$it fps", settings.fps == it) { change(settings.copy(fps = it)) } }
    }
    Text("Format", color = cutMuted, fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("H.264 (works everywhere)", !settings.hevc) { change(settings.copy(hevc = false)) }
        Chip("HEVC (smaller)", settings.hevc) { change(settings.copy(hevc = true)) }
    }
    val (w, h) = project.frame(settings.shortEdge)
    val megabytes = settings.bitrate(w, h) / 8.0 * project.duration / 1000.0 / 1_000_000.0
    Text("${w}×$h · ${cutClock(project.duration)} · about ${if (megabytes < 10) "%.1f".format(java.util.Locale.US, megabytes) else megabytes.roundToInt().toString()} MB", color = cutMuted, fontSize = 12.sp)
    Text("Preview is shown at 720p; the export uses the resolution you pick here. HEVC makes smaller files and needs a newer player; H.264 plays everywhere.", color = cutMuted.copy(alpha = .8f), fontSize = 11.sp, lineHeight = 15.sp)
}

@Composable
private fun ExportDialog(session: CutSession, exporter: CutExporter, settings: CutExportSettings, change: (CutExportSettings) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!exporter.running) onDismiss() },
        containerColor = Color(0xFF24262C),
        title = { Text(if (exporter.completed != null) "Saved" else "Export video", color = cutText) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    exporter.running -> {
                        Text(exporter.info, color = cutMuted)
                        LinearProgressIndicator(progress = { exporter.progress / 100f }, Modifier.fillMaxWidth(), color = cutAccent)
                        Text("${exporter.progress}%", color = cutText)
                    }
                    exporter.completed != null -> Text("Your video is in Movies/CastDoo.", color = cutText)
                    else -> {
                        ExportChoices(session.project, settings, change)
                    }
                }
            }
        },
        confirmButton = {
            when {
                exporter.running -> TextButton({ exporter.cancel() }) { Text("Cancel export") }
                exporter.completed != null -> TextButton(onDismiss) { Text("Done") }
                else -> TextButton({ exporter.start(session.project, settings) }) { Text("Export") }
            }
        },
        dismissButton = { if (!exporter.running && exporter.completed == null) TextButton(onDismiss) { Text("Close", color = cutMuted) } },
    )
}
