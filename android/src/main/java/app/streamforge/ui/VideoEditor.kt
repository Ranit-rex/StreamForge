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

internal val editAccent = Color(0xFF9AC2FF)
internal val editPanel = Color(0xFF181B20)
internal val editMuted = Color(0xFFB6B9C2)
private val editTools = with(CreatorIcons) { listOf(
    "Edit" to Scissors, "Audio" to Waveform, "Text" to TextT, "Overlay" to Stack,
    "Effects" to MagicWand, "Captions" to ClosedCaptioning, "Canvas" to Crop,
    "Speed" to Speedometer, "Filters" to Palette, "Motion" to Diamond,
    "Adjust" to SlidersHorizontal, "Tracks" to Layout
) }

internal fun editorClock(ms: Long) = String.format(Locale.US, "%02d:%02d.%d", ms / 60000, ms / 1000 % 60, ms / 100 % 10)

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
    var hub by remember { mutableStateOf(true) }
    var full by remember { mutableStateOf(false) }
    fun choose(name:String,id:String=when(name) {
        "Text","Captions"->"text"
        "Audio"->"audio"
        "Overlay"->"overlay"
        else->"main"
    }) {
        session.commit()
        session.isComposing=false
        session.track=id
        tool=name
    }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { pruneEditorCache(context) } }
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
    LaunchedEffect(project, output.running,session.refresh,session.loading,hub) {
        if (!output.running && !session.loading && !hub) session.preview()
    }
    val clips = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if(uris.isEmpty()) session.template=null
        else scope.launch {
            session.importFiles(uris,session.specialPick)
            choose("Edit")
            hub=false
        }
    }
    val document = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { scope.launch { session.importFiles(listOf(it),session.specialPick) } }
    }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri ->
        if (uri != null) output.start(session.project, uri)
    }
    fun pick(kind: String) {
        session.pause()
        if(kind=="clips" && session.template==null && "main" in session.project.options.locked) {
            session.problem="Unlock the video track first."
            return
        }
        session.specialPick=if(kind=="extract") "audio" else kind
        runCatching {
            when(kind) {
                "audio","voice","sfx" -> document.launch(arrayOf("audio/*"))
                "extract" -> document.launch(arrayOf("video/*"))
                "overlay","replace" -> document.launch(arrayOf("image/*","video/*"))
                "backdrop" -> document.launch(arrayOf("image/*"))
                "lut","relink" -> document.launch(arrayOf("*/*"))
                else -> clips.launch(arrayOf("video/*","image/*"))
            }
        }.onFailure { session.template=null;session.problem = "No file picker available." }
    }
    fun leave() {
        when {
            full -> full=false
            session.loading -> session.analysis?.cancel()
            hub -> onBack()
            output.saving -> Unit
            output.running -> dialog = "Cancel export?"
            else -> {session.pause();session.commit();hub=true}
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
    val home=(hub || project.clips.isEmpty()) && !output.running && !session.loading
    MaterialTheme(colorScheme = if(home) lightColorScheme(primary=Color(0xFF126288),surface=Color.White) else darkColorScheme(
        primary = editAccent, onPrimary = Color(0xFF102C50), surface = editPanel,
        surfaceVariant = Color(0xFF272727), onSurface = Color.White, onSurfaceVariant = editMuted
    )) {
        Surface(Modifier.fillMaxSize(), color = if(home) Color.White else Color.Black) {
            BoxWithConstraints(Modifier.fillMaxSize().creatorSafeArea()) {
                val previewHeight = (maxHeight * .42f).coerceAtMost(440.dp)
                Column(Modifier.fillMaxSize()) {
                    if(!full) Row(Modifier.fillMaxWidth().padding(end=12.dp),verticalAlignment=Alignment.CenterVertically) {
                        IconButton(onClick=::leave){Icon(CreatorIcons.ArrowLeft,"Back")}
                        val editing=project.clips.isNotEmpty() && !hub
                        Text(if(editing) "▣  ${project.ratio}  ▾" else "Video Editor",fontWeight=FontWeight.SemiBold,fontSize=16.sp,maxLines=1,
                            overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f).clickable(enabled=editing) { choose("Canvas") })
                        if(!output.running && !session.loading) {
                            if(editing) {
                                IconButton(onClick={session.pause();dialog="Drafts"}) {Icon(CreatorIcons.FolderOpen,"Save draft")}
                                IconButton(onClick={session.pause();dialog="Layers"}) {Icon(CreatorIcons.Stack,"Layer manager")}
                            }
                            if(editing) Button(onClick={session.pause();dialog="Export MP4"},enabled=session.missing.isEmpty(),
                                contentPadding=PaddingValues(horizontal=12.dp),shape=RoundedCornerShape(12.dp)) { Text("${project.resolution}p ↑") }
                        }
                    }
                    if (output.running || session.loading) {
                        Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(when {
                                session.loading -> session.progressLabel.ifEmpty { "Importing clips…" }
                                output.paused -> "Export paused"
                                output.saving -> "Saving MP4…"
                                output.progress > 0 -> "Exporting ${output.progress}%"
                                else -> output.info
                            }, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(16.dp))
                            if (output.progress > 0 && !output.saving)
                                LinearProgressIndicator(progress = { output.progress / 100f }, modifier = Modifier.fillMaxWidth())
                            else LinearProgressIndicator(Modifier.fillMaxWidth())
                            if(session.analysis!=null) TextButton(onClick={session.analysis?.cancel()}) { Text("Cancel") }
                            if (output.running && !output.saving) {
                                if(output.pausable) Button(onClick=output::togglePause){ Text(if(output.paused) "Resume" else "Pause") }
                                Text("Keep CastDoo open while it renders your video.", color = editMuted,
                                    modifier = Modifier.padding(vertical = 16.dp))
                                OutlinedButton(onClick = { dialog = "Cancel export?" }) { Text("Cancel export") }
                            }
                        }
                    } else if(hub || project.clips.isEmpty()) {
                        EditorHub(session,scope,::pick,{dialog="Drafts"}) { hub=false }
                    } else if(session.missing.isNotEmpty()) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp)) {
                            Text("Missing media",fontSize=22.sp,fontWeight=FontWeight.Bold)
                            Text("Choose the original file for each slot. Skip removes its edits from this draft.",color=editMuted)
                            session.missing.forEach { source ->
                                val references=project.clips.mapIndexedNotNull { i,c->if(c.uri==source || c.overlay==source || c.style.lut==source) i+1 else null }
                                Text(if(references.isEmpty()) "Audio or background" else "Clip "+references.joinToString(),modifier=Modifier.padding(top=16.dp))
                                Text(android.net.Uri.parse(source).lastPathSegment ?: source,color=editMuted,maxLines=2)
                                ToolRow {
                                    ToolButton("Relink") {session.relink=source;pick("relink")}
                                    ToolButton("Skip") {session.change(project.skip(source))}
                                }
                            }
                        }
                    } else {
                        if(full) {
                            EditStage(session,"",Modifier.weight(1f).fillMaxWidth())
                            Transport(session,true,{full=false})
                        } else {
                        Column(Modifier.fillMaxWidth().weight(1f)) {
                            EditStage(session,tool,Modifier.fillMaxWidth().height(previewHeight))
                            Transport(session,false,{full=true})
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            ClipStrip(session,{choose("Edit")},{pick("clips")})
                            ToolRow {
                                Spacer(Modifier.width(4.dp))
                                ToolButton("+ Audio"){choose("Audio");pick("audio")}
                                ToolButton("+ Layer"){session.pause();dialog="Layers"}
                                ToolButton("Crop"){choose("Canvas")}
                                ToolButton("Delete",enabled="main" !in project.options.locked){session.change(project.replace(session.index),project.startOf(session.index))}
                            }
                            TrackOverview(session) { id ->
                                when(id) {
                                    "main"->choose("Edit")
                                    "text"->choose("Captions")
                                    "overlay"->choose("Overlay")
                                    else->choose("Audio",id)
                                }
                            }
                            Slider(value=session.position.toFloat(),onValueChange={session.seek(session.snap(it.roundToLong()))},
                                enabled=!session.isComposing,valueRange=0f..project.duration.toFloat(),modifier=Modifier.padding(horizontal=16.dp))
                            EditorTools(session,tool,::pick,scope)
                            }
                        }
                        Row(Modifier.fillMaxWidth().background(editPanel).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
                            editTools.forEach { (name, icon) ->
                                val ink = if (tool == name) editAccent else editMuted
                                Column(Modifier.width(58.dp).clip(RoundedCornerShape(12.dp))
                                    .background(if (tool == name) Color(0xFF272727) else Color.Transparent)
                                    .clickable { choose(name) }.padding(vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(icon, null, tint = ink, modifier = Modifier.size(24.dp))
                                    Text(name, color = ink, fontSize = 11.sp, maxLines=1, fontWeight = if (tool == name) FontWeight.Bold else FontWeight.Normal)
                                }
                            }
                        }
                    }
                }
            }
        }

        }
        if(dialog=="Layers") {
            AlertDialog(onDismissRequest={dialog=""},title={Text("Layers")},text={
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ToolRow {
                        ToolButton("+ Video / photo",enabled="overlay" !in project.options.locked) {dialog="";choose("Overlay");pick("overlay")}
                        ToolButton("+ Text"){dialog="";choose("Text")}
                        ToolButton("+ Voice"){dialog="";choose("Audio","voice")}
                    }
                    ExtraTools(session,"Tracks",::pick,scope)
                }
            },confirmButton={TextButton(onClick={dialog=""}){Text("Done")}})
        } else if (dialog == "Drafts") {
            EditDrafts(session) { dialog = "";hub=false }
        } else if (dialog.isNotBlank()) {
            AlertDialog(onDismissRequest = { dialog = "" }, title = { Text(dialog) },
                text = {
                    when (dialog) {
                        "Export MP4" -> ExportSettings(session,output) {dialog=""}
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
private fun ClipStrip(session: EditorSession, choose:()->Unit,add:()->Unit) {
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
                value = withContext(Dispatchers.IO) { cachedFrame(context, clip) }
            }
            val active = selected == index
            val shape = RoundedCornerShape(8.dp)
            Box(Modifier.width((80 + clip.length / 120f).coerceAtMost(200f).dp).height(64.dp).clip(shape)
                .background(editPanel).border(if (active) 2.dp else 1.dp, if (active) editAccent else Color.DarkGray, shape)
                .clickable(enabled=!session.isComposing) { choose();session.seek(session.project.startOf(index)) }) {
                preview?.let { Image(it.asImageBitmap(), "Clip ${index + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                Text("${index + 1} · ${editorClock(clip.length)}", fontSize = 12.sp, color = Color.White,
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
        item {
            FilledIconButton(onClick=add,modifier=Modifier.padding(vertical=8.dp).size(48.dp),
                shape=RoundedCornerShape(10.dp),colors=IconButtonDefaults.filledIconButtonColors(containerColor=Color.White,contentColor=Color.Black)) {
                Icon(CreatorIcons.Plus,"Append videos or photos")
            }
        }
    }
}

@Composable
private fun Transport(s:EditorSession,full:Boolean,toggle:()->Unit) {
    Box(Modifier.fillMaxWidth().height(58.dp).background(Color(0xFF191B20))) {
        Row(Modifier.align(Alignment.CenterStart)) {
            IconButton(onClick=toggle) { Icon(if(full) CreatorIcons.ArrowsIn else CreatorIcons.ArrowsOut,"Fullscreen") }
            if(!full) IconButton(onClick=s::mark){Icon(CreatorIcons.Flag,"Beat marker")}
        }
        Row(Modifier.align(Alignment.Center)) {
            FilledIconButton(onClick=s::toggle,enabled=s.player!=null,modifier=Modifier.size(46.dp),colors=IconButtonDefaults.filledIconButtonColors(containerColor=Color.White,contentColor=Color.Black)) {
                Icon(if(s.playing) CreatorIcons.Pause else CreatorIcons.Play,if(s.playing) "Pause" else "Play")
            }
            IconButton(onClick={s.seek(0)}) { Icon(Icons.Outlined.Stop,"Stop and rewind") }
        }
        if(!full) Row(Modifier.align(Alignment.CenterEnd)) {
            IconButton(onClick=s::undo,enabled=s.canUndo){Icon(CreatorIcons.ArrowUUpLeft,"Undo")}
            IconButton(onClick=s::redo,enabled=s.canRedo){Icon(CreatorIcons.ArrowUUpRight,"Redo")}
        }
    }
    Text(editorClock(s.position)+" / "+editorClock(s.project.duration),color=editMuted,fontSize=11.sp,modifier=Modifier.fillMaxWidth().background(Color(0xFF191B20)).padding(start=12.dp,bottom=5.dp))
    if(full) Slider(s.position.toFloat(),{s.seek(it.roundToLong())},valueRange=0f..s.project.duration.toFloat())
}
