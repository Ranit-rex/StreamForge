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
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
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

private enum class CutPanel { NONE, SPEED, VOLUME, CROP, FILTERS, ADJUST, CANVAS, TEXT_STYLE, STICKERS, OPACITY }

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
                        onDelete = { p -> scope.launch { withContext(Dispatchers.IO) { CutStore.delete(context, p.id) }; reload() } })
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
private fun CutHome(projects: List<CutProject>, onBack: () -> Unit, onNew: () -> Unit, onOpen: (CutProject) -> Unit, onDelete: (CutProject) -> Unit) {
    val context = LocalContext.current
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
        if (projects.isEmpty()) {
            Text("Your projects save automatically and appear here.", color = cutMuted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(projects, key = { it.id }) { p ->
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
                        Text("${cutClock(p.duration)} · ${p.clips.size} clips · ${p.ratio}", color = cutMuted, fontSize = 12.sp)
                    }
                    IconButton(onClick = { onDelete(p) }) { Icon(Icons.Outlined.Delete, "Delete draft", tint = cutMuted) }
                }
            }
        }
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
    var exportSettings by remember { mutableStateOf(CutExportSettings()) }
    val project = session.project

    DisposableEffect(exporter) { onDispose { exporter.cancel() } }
    LaunchedEffect(project.clips, project.ratio) { session.preview() }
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
            panel != CutPanel.NONE -> { session.commit(); panel = CutPanel.NONE }
            session.selKind != CutSel.NONE -> session.select(CutSel.NONE)
            else -> onClose()
        }
    }

    val addClips = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch { session.importClips(uris) }
    }
    val addAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { session.importAudio(uri, displayName(context, uri)) }
    }
    val addPhoto = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) session.addImageLayer(uri)
    }

    Column(Modifier.fillMaxSize()) {
        // Top bar
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { session.pause(); onClose() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = cutText) }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { session.undo() }, enabled = session.canUndo) {
                Icon(Icons.AutoMirrored.Filled.Undo, "Undo", tint = if (session.canUndo) cutText else cutMuted.copy(alpha = .4f))
            }
            IconButton(onClick = { session.redo() }, enabled = session.canRedo) {
                Icon(Icons.AutoMirrored.Filled.Redo, "Redo", tint = if (session.canRedo) cutText else cutMuted.copy(alpha = .4f))
            }
            Spacer(Modifier.width(4.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(if (project.clips.isEmpty()) cutPanelHigh else cutAccent)
                    .clickable(enabled = project.clips.isNotEmpty()) { session.pause(); showExport = true }
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            ) { Text("Export", color = if (project.clips.isEmpty()) cutMuted else Color(0xFF0B1B33), fontWeight = FontWeight.Bold, fontSize = 14.sp) }
            Spacer(Modifier.width(8.dp))
        }

        // Preview
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            CutPreview(session)
            if (session.loading) CircularProgressIndicator(color = cutAccent)
        }

        // Transport
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(cutClockFine(session.position) + " / " + cutClockFine(project.duration), color = cutMuted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = { session.toggle() }, enabled = project.clips.isNotEmpty() && session.player != null) {
                Icon(if (session.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (session.playing) "Pause" else "Play", tint = cutText, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(width = 40.dp, height = 1.dp))
        }

        // Timeline
        Box(Modifier.fillMaxWidth().height(196.dp).background(cutBg)) {
            if (project.clips.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Add a clip to start", color = cutMuted)
                }
            } else CutTimeline(session, Modifier.fillMaxSize().padding(horizontal = 0.dp))
            // Add-clip button sits at the right end, like CapCut.
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 22.dp, end = 8.dp).size(40.dp).clip(RoundedCornerShape(10.dp))
                    .background(Color.White).clickable { session.pause(); addClips.launch(arrayOf("video/*", "image/*")) },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Add, "Add clip", tint = Color.Black) }
        }

        // Tools
        Surface(color = cutPanel, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.navigationBarsPadding()) {
                if (panel == CutPanel.NONE) {
                    ToolBar(session, addClips = { addClips.launch(arrayOf("video/*", "image/*")) }, addAudio = { addAudio.launch(arrayOf("audio/*")) },
                        addPhoto = { addPhoto.launch(arrayOf("image/*")) }, open = { panel = it }, editText = { editingText = true },
                        addText = { session.addText(); editingText = true })
                } else {
                    ToolPanel(session, panel, close = { session.commit(); panel = CutPanel.NONE })
                }
            }
        }
    }

    if (editingText) {
        val layer = session.selectedLayer
        if (layer != null) TextDialog(layer.text, onDone = { text ->
            editingText = false
            session.updateLayer(layer.id) { it.copy(text = text.ifBlank { it.text }) }
        }, onCancel = { editingText = false }) else editingText = false
    }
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

@OptIn(UnstableApi::class)
@Composable
private fun CutPreview(session: CutSession) {
    val project = session.project
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val ratio = project.ratioValue
        val boxW = if (maxWidth / maxHeight > ratio) maxHeight * ratio else maxWidth
        val boxH = if (maxWidth / maxHeight > ratio) maxHeight else maxWidth / ratio
        val wPx = with(density) { boxW.toPx() }
        val hPx = with(density) { boxH.toPx() }
        Box(
            Modifier.size(boxW, boxH).background(Color.Black)
                .pointerInput(wPx, hPx) {
                    detectTapGestures(onTap = { at ->
                        val hit = session.project.layers.lastOrNull { l ->
                            session.position >= l.start && session.position < l.end && layerHit(l, at, wPx, hPx)
                        }
                        if (hit != null) session.select(CutSel.LAYER, hit.id)
                        else if (session.selKind == CutSel.LAYER) session.select(CutSel.NONE)
                        else session.toggle()
                    })
                }
                .pointerInput(session.selKind, session.selId) {
                    // Drag, pinch and rotate move the selected layer anywhere on the canvas.
                    if (session.selKind != CutSel.LAYER) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown()
                        var moved = false
                        do {
                            val ev = awaitPointerEvent()
                            val zoom = ev.calculateZoom(); val rot = ev.calculateRotation(); val pan = ev.calculatePan()
                            if (zoom != 1f || rot != 0f || pan != Offset.Zero) {
                                val id = session.selId
                                session.updateLayer(id, continuous = true) { l ->
                                    l.copy(
                                        x = (l.x + pan.x / wPx).coerceIn(0f, 1f),
                                        y = (l.y + pan.y / hPx).coerceIn(0f, 1f),
                                        size = (l.size * zoom).coerceIn(.02f, if (l.kind == LayerKind.IMAGE) 1.5f else .6f),
                                        rotation = l.rotation + rot,
                                    )
                                }
                                moved = true
                                ev.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (ev.changes.any { it.pressed })
                        if (moved) session.commit()
                    }
                },
        ) {
            if (project.clips.isEmpty()) {
                Text("Add a clip to start", color = cutMuted, modifier = Modifier.align(Alignment.Center))
            } else {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx -> PlayerView(ctx).apply { useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT; setShutterBackgroundColor(android.graphics.Color.BLACK); setKeepContentOnPlayerReset(true) } },
                    update = { it.player = session.player },
                )
            }
            project.layers.forEach { l ->
                if (session.position >= l.start && session.position < l.end) {
                    LayerView(l, selected = session.selKind == CutSel.LAYER && session.selId == l.id, wPx = wPx, hPx = hPx)
                }
            }
        }
    }
}

private fun androidx.compose.ui.input.pointer.PointerInputChange.positionChanged() = position != previousPosition

private fun layerHit(l: CutLayer, at: Offset, w: Float, h: Float): Boolean {
    val cx = l.x * w; val cy = l.y * h
    val halfW: Float; val halfH: Float
    when (l.kind) {
        LayerKind.IMAGE -> { halfW = l.size * w / 2; halfH = halfW }
        LayerKind.STICKER -> { halfW = l.size * h * .8f; halfH = halfW }
        LayerKind.TEXT -> { halfW = max(l.size * h * .6f * max(1, l.text.lines().maxOf { it.length }) / 2f, l.size * h); halfH = l.size * h * .7f * l.text.lines().size }
    }
    val pad = 24f
    return kotlin.math.abs(at.x - cx) <= halfW + pad && kotlin.math.abs(at.y - cy) <= halfH + pad
}

@Composable
private fun LayerView(l: CutLayer, selected: Boolean, wPx: Float, hPx: Float) {
    val density = LocalDensity.current
    val frame = if (selected) Modifier.border(1.dp, Color.White, RoundedCornerShape(4.dp)).padding(4.dp) else Modifier
    Box(Modifier.fillMaxSize().centerAt(l.x * wPx, l.y * hPx, (wPx * .9f).toInt())) {
        Box(Modifier.graphicsLayer { rotationZ = l.rotation; alpha = l.opacity }.then(frame)) {
            when (l.kind) {
                LayerKind.IMAGE -> AsyncImage(l.uri, null, Modifier.width(with(density) { (l.size * wPx).toDp() }), contentScale = ContentScale.FillWidth)
                else -> {
                    val fontSp = with(density) { (l.size * hPx).toSp() }
                    val base = TextStyle(
                        color = Color(l.color), fontSize = fontSp, textAlign = TextAlign.Center,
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

// ---------------------------------------------------------------------------------------------
// Bottom toolbar and panels
// ---------------------------------------------------------------------------------------------

@Composable
private fun ToolButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        Modifier.width(68.dp).clickable(enabled = enabled, onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = if (enabled) cutText else cutMuted.copy(alpha = .4f), modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = if (enabled) cutText else cutMuted.copy(alpha = .4f), fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun ToolBar(
    session: CutSession, addClips: () -> Unit, addAudio: () -> Unit, addPhoto: () -> Unit,
    open: (CutPanel) -> Unit, editText: () -> Unit, addText: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp)) {
        if (session.selKind != CutSel.NONE) {
            ToolButton(Icons.AutoMirrored.Filled.ArrowBack, "Back") { session.select(CutSel.NONE) }
        }
        when (session.selKind) {
            CutSel.NONE -> {
                ToolButton(Icons.Outlined.VideoLibrary, "Add clip", onClick = addClips)
                ToolButton(Icons.Outlined.MusicNote, "Audio", onClick = addAudio)
                ToolButton(Icons.Outlined.TextFields, "Text", onClick = addText)
                ToolButton(Icons.Outlined.EmojiEmotions, "Stickers") { open(CutPanel.STICKERS) }
                ToolButton(Icons.Outlined.AddPhotoAlternate, "Overlay", onClick = addPhoto)
                ToolButton(Icons.Outlined.AspectRatio, "Canvas") { open(CutPanel.CANVAS) }
            }
            CutSel.CLIP -> {
                val c = session.selectedClip
                ToolButton(Icons.Outlined.ContentCut, "Split") { session.split() }
                ToolButton(Icons.Outlined.Speed, "Speed", enabled = c?.image == false) { open(CutPanel.SPEED) }
                ToolButton(Icons.Outlined.VolumeUp, "Volume", enabled = c?.image == false) { open(CutPanel.VOLUME) }
                ToolButton(Icons.Outlined.Crop, "Crop") { open(CutPanel.CROP) }
                ToolButton(Icons.Outlined.Rotate90DegreesCw, "Rotate") { c?.let { x -> session.updateClip(x.id) { it.copy(rotation = (it.rotation + 90) % 360) } } }
                ToolButton(Icons.Outlined.Flip, "Mirror") { c?.let { x -> session.updateClip(x.id) { it.copy(mirror = !it.mirror) } } }
                ToolButton(Icons.Outlined.FitScreen, if (c?.fill == true) "Fit" else "Fill") { c?.let { x -> session.updateClip(x.id) { it.copy(fill = !it.fill) } } }
                ToolButton(Icons.Outlined.Palette, "Filters") { open(CutPanel.FILTERS) }
                ToolButton(Icons.Outlined.Tune, "Adjust") { open(CutPanel.ADJUST) }
                ToolButton(Icons.Outlined.AutoAwesome, if (c?.fade == true) "Fade off" else "Fade") { c?.let { x -> session.updateClip(x.id) { it.copy(fade = !it.fade) } } }
                ToolButton(Icons.Outlined.GraphicEq, "Extract audio", enabled = c?.image == false) { c?.let { x -> scope.launch { session.extractAudio(x) } } }
                ToolButton(Icons.Outlined.ContentCopy, "Duplicate") { session.duplicate() }
                ToolButton(Icons.Outlined.Delete, "Delete") { session.delete() }
            }
            CutSel.LAYER -> {
                val l = session.selectedLayer
                ToolButton(Icons.Outlined.TextFields, "Edit", enabled = l?.kind != LayerKind.IMAGE && l?.kind != null, onClick = editText)
                ToolButton(Icons.Outlined.Palette, "Style", enabled = l?.kind == LayerKind.TEXT) { open(CutPanel.TEXT_STYLE) }
                ToolButton(Icons.Outlined.Tune, "Opacity") { open(CutPanel.OPACITY) }
                ToolButton(Icons.Outlined.ContentCut, "Split") { session.split() }
                ToolButton(Icons.Outlined.ContentCopy, "Duplicate") { session.duplicate() }
                ToolButton(Icons.Outlined.Delete, "Delete") { session.delete() }
            }
            CutSel.AUDIO -> {
                val a = session.selectedAudio
                ToolButton(Icons.Outlined.VolumeUp, "Volume") { open(CutPanel.VOLUME) }
                ToolButton(Icons.Outlined.AutoAwesome, if (a?.fadeIn == true) "Fade in ✓" else "Fade in") { a?.let { x -> session.updateAudio(x.id) { it.copy(fadeIn = !it.fadeIn) } } }
                ToolButton(Icons.Outlined.AutoAwesome, if (a?.fadeOut == true) "Fade out ✓" else "Fade out") { a?.let { x -> session.updateAudio(x.id) { it.copy(fadeOut = !it.fadeOut) } } }
                ToolButton(Icons.Outlined.ContentCut, "Split") { session.split() }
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
private fun ToolPanel(session: CutSession, panel: CutPanel, close: () -> Unit) {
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
        } else close()
        CutPanel.ADJUST -> if (clip != null) PanelFrame("Adjust", close) {
            LabeledSlider("Brightness", clip.brightness, -.5f..0.5f, "${(clip.brightness * 200).roundToInt()}", { v -> session.updateClip(clip.id, true) { it.copy(brightness = v) } }, { session.commit() })
            LabeledSlider("Contrast", clip.contrast, -.5f..0.5f, "${(clip.contrast * 200).roundToInt()}", { v -> session.updateClip(clip.id, true) { it.copy(contrast = v) } }, { session.commit() })
            LabeledSlider("Saturation", clip.saturation, -100f..100f, "${clip.saturation.roundToInt()}", { v -> session.updateClip(clip.id, true) { it.copy(saturation = v) } }, { session.commit() })
            Chip("Reset", false) { session.updateClip(clip.id) { it.copy(brightness = 0f, contrast = 0f, saturation = 0f, filter = "None") } }
        } else close()
        CutPanel.CANVAS -> PanelFrame("Canvas", close) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                cutRatios.forEach { r -> Chip(r, session.project.ratio == r) { session.change(session.project.copy(ratio = r)) } }
            }
            Text("Use Fit or Fill on a clip to choose how it sits inside the canvas.", color = cutMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
        CutPanel.TEXT_STYLE -> if (layer != null) PanelFrame("Text style", close) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                cutTextColors.forEach { col ->
                    Box(Modifier.size(32.dp).clip(CircleShape).background(Color(col))
                        .border(if (layer.color == col) 3.dp else 1.dp, if (layer.color == col) cutAccent else cutMuted, CircleShape)
                        .clickable { session.updateLayer(layer.id) { it.copy(color = col) } })
                }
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
            LazyVerticalGrid(GridCells.Fixed(8), Modifier.height(150.dp)) {
                items(cutStickers) { e ->
                    Box(Modifier.aspectRatio(1f).clickable { session.addSticker(e); close() }, contentAlignment = Alignment.Center) {
                        Text(e, fontSize = 26.sp)
                    }
                }
            }
        }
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
        containerColor = cutPanel,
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
private fun ExportDialog(session: CutSession, exporter: CutExporter, settings: CutExportSettings, change: (CutExportSettings) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!exporter.running) onDismiss() },
        containerColor = cutPanel,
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
                        Text("Resolution", color = cutMuted, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(480, 720, 1080).forEach { Chip("${it}p", settings.shortEdge == it) { change(settings.copy(shortEdge = it)) } }
                        }
                        Text("Frame rate", color = cutMuted, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(24, 30, 60).forEach { Chip("$it fps", settings.fps == it) { change(settings.copy(fps = it)) } }
                        }
                        val (w, h) = session.project.frame(settings.shortEdge)
                        Text("${w}×$h · ${cutClock(session.project.duration)}", color = cutMuted, fontSize = 12.sp)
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
