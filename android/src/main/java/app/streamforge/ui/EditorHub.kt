package app.streamforge.ui

import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import kotlin.math.roundToInt

@Composable
internal fun EditorHub(session:EditorSession, scope:CoroutineScope, pick:(String)->Unit,
                       openDrafts:()->Unit, close:()->Unit) {
    var page by remember { mutableStateOf("Projects") }
    val context=LocalContext.current
    val p=session.project
    var confirm by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<EditTemplate?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical=12.dp), horizontalArrangement=Arrangement.SpaceBetween) {
            listOf("Projects","Templates","Me").forEach { tab ->
                Column(Modifier.clickable { page=tab }.padding(vertical=8.dp)) {
                    Text(tab,fontSize=17.sp,color=if(tab==page) editAccent else editMuted,fontWeight=FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    if(tab==page) Box(Modifier.width(24.dp).height(3.dp).background(editAccent,RoundedCornerShape(4.dp)))
                }
            }
        }
        if(page=="Projects") {
            Button(onClick={
                if(p.clips.isEmpty()) { close();pick("clips") } else confirm="Start a new project?"
            }, modifier=Modifier.fillMaxWidth().height(100.dp),shape=RoundedCornerShape(20.dp)) {
                Icon(CreatorIcons.Plus,null)
                Spacer(Modifier.width(8.dp))
                Text("New project",fontSize=18.sp)
            }
            Text("Drafts",fontWeight=FontWeight.Bold,fontSize=20.sp,modifier=Modifier.padding(top=28.dp,bottom=8.dp))
            if(p.clips.isNotEmpty()) ListItem(
                headlineContent={Text(p.options.title)},supportingContent={Text("Continue editing   ·   ${p.ratio}   ·   ${editorClock(p.duration)}")},
                leadingContent={Icon(CreatorIcons.FilmStrip,null,tint=editAccent)},
                modifier=Modifier.clip(RoundedCornerShape(16.dp)).clickable { close() })
            Text("Your timeline saves automatically on this phone. Keep source files in place.",
                fontSize=14.sp,color=editMuted,modifier=Modifier.padding(vertical=12.dp))
            OutlinedButton(onClick=openDrafts,modifier=Modifier.fillMaxWidth()) {
                Icon(CreatorIcons.FolderOpen,null);Spacer(Modifier.width(8.dp))
                Text("Manage drafts (${session.savedNames.size})")
            }
            session.savedNames.take(12).forEach { name ->
                TextButton(onClick={ session.openCopy(name);close() }) { Text(name) }
            }
        } else if(page=="Templates") {
            var list by remember { mutableStateOf(defaultTemplates) }
            var search by remember { mutableStateOf("") }
            var genre by remember { mutableStateOf("All") }
            var ratio by remember { mutableStateOf("Any") }
            var state by remember { mutableStateOf("Loading catalog…") }
            LaunchedEffect(Unit) {
                try {
                    list=withContext(Dispatchers.IO) { templateList().ifEmpty { defaultTemplates } }
                    state="Pick a layout, then choose your media in order."
                } catch(e:CancellationException) { throw e }
                catch(e:Exception) { state="Showing the templates included on this phone." }
            }
            OutlinedTextField(search,{search=it},singleLine=true,modifier=Modifier.fillMaxWidth(),
                shape=RoundedCornerShape(16.dp),placeholder={Text("Find a template")},
                leadingIcon={Icon(CreatorIcons.MagnifyingGlass,null)})
            ToolRow { (listOf("All")+list.map { it.category }.distinct()).forEach { ToolButton(it,it==genre){genre=it} } }
            ToolRow { (listOf("Any")+list.map { it.ratio }.distinct()).forEach { ToolButton(it,it==ratio){ratio=it} } }
            Text(state,color=editMuted,fontSize=13.sp,modifier=Modifier.padding(vertical=8.dp))
            val filtered=list.filter { (it.name+" "+it.category).contains(search,true) &&
                (genre=="All" || it.category==genre) && (ratio=="Any" || it.ratio==ratio) }
            if(filtered.isEmpty()) Text("No matches. Try another ratio or category.")
            filtered.forEach { item ->
                Row(Modifier.fillMaxWidth().padding(vertical=6.dp).clip(RoundedCornerShape(16.dp)).background(editPanel)
                    .clickable { selected=item;confirm="Use ${item.name}?" }.padding(16.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Icon(if(item.category=="Gaming") CreatorIcons.Lightning else CreatorIcons.Images,null,
                        tint=if(item.category=="Gaming") editAccent else Color(0xFF99E3C7),modifier=Modifier.size(36.dp))
                    Column(Modifier.weight(1f).padding(horizontal=16.dp)) {
                        Text(item.name,fontWeight=FontWeight.Bold)
                        Text("${item.times.size} clips   ·   ${item.filter}   ·   ${item.transition}",fontSize=12.sp,color=editMuted)
                    }
                    Text(item.ratio,color=editAccent)
                }
            }
        } else {
            Text("Private backup",fontWeight=FontWeight.Bold,fontSize=22.sp)
            Text("One online copy per signed-in account. Only the project settings, text and edits are uploaded. Videos, images, recordings and file paths stay on your phone. Relink files after restoring.",
                fontSize=14.sp,lineHeight=21.sp,color=editMuted,modifier=Modifier.padding(vertical=16.dp))
            var name by remember(p.projectId) { mutableStateOf(p.options.title) }
            if(p.clips.isNotEmpty()) {
                OutlinedTextField(name,{name=it.take(64)},singleLine=true,modifier=Modifier.fillMaxWidth(),label={Text("Project name")})
                TextButton(onClick={session.options(p.options.copy(title=name.trim()))},enabled=name.isNotBlank()) { Text("Rename") }
                Button(onClick={confirm="Replace cloud copy?"},modifier=Modifier.fillMaxWidth()){ Text("Back up this project") }
            }
            OutlinedButton(onClick={confirm="Restore cloud copy?"},modifier=Modifier.fillMaxWidth()) { Text("Restore and relink") }
            TextButton(onClick={ confirm="Delete cloud copy?" }){Text("Delete cloud copy",color=Color(0xFFFF9F99))}
        }
    }
    if(confirm.isNotEmpty()) AlertDialog(onDismissRequest={confirm="";selected=null},title={Text(confirm)},text={
        Text(when {
            selected!=null -> "Select exactly ${selected!!.times.size} videos or photos. This opens a new timeline. Save a named draft to keep your current edit."
            confirm.startsWith("Delete") -> "This removes your online backup permanently. Local drafts stay on your phone."
            confirm.startsWith("Replace") -> "Your previous backup will be overwritten. Project text and editing instructions will be uploaded."
            else -> "This replaces the open timeline. Save a named draft first if you want to keep it."
        })
    },dismissButton={TextButton(onClick={confirm="";selected=null}){Text("Cancel")}},confirmButton={
        TextButton(onClick={
            val item=selected
            val task=confirm
            selected=null
            confirm=""
            when {
                item!=null -> scope.launch {
                    session.busy("Opening template…") {
                        session.template=withContext(Dispatchers.IO) { loadTemplate(context,item) }
                        close()
                        pick("clips")
                    }
                }
                task.startsWith("Start") -> { session.specialPick="new";close();pick("new") }
                else -> scope.launch {
                    val method=when { task.startsWith("Restore")->"GET";task.startsWith("Delete")->"DELETE";else->"PUT" }
                    session.busy("Connecting to your backup…") {
                        val restored=withContext(Dispatchers.IO) { cloudEdit(method,p,session.user) }
                        if(restored!=null) { session.change(restored,0);close() }
                        else session.problem=if(method=="DELETE") "Cloud copy deleted" else "Backup saved"
                    }
                }
            }
        }) { Text("Continue") }
    })
}

@Composable
internal fun ExportSettings(session:EditorSession, output:EditorOutput, close:()->Unit) {
    val p=session.project
    val o=p.options
    val (w,h)=p.frame()
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("$w × $h   ·   ${editorClock(p.duration)}   ·   ~${(p.duration*(o.mbps+.2)/8000).roundToInt().coerceAtLeast(1)} MB")
        ToolRow {
            listOf("Draft" to 720,"Full HD" to 1080,"4K" to 2160).forEach { (name,res) ->
                ToolButton(name,p.resolution==res) { session.change(p.copy(resolution=res,
                    options=o.copy(fps=30,codec="H264",mbps=when(res){720->6;1080->14;else->42}))) }
            }
        }
        Text("Resolution",color=editMuted)
        ToolRow { EditProject.sizes.forEach { size -> ToolButton("${size}p",size==p.resolution){session.change(p.copy(resolution=size))} } }
        Text("Frame rate limit",color=editMuted)
        ToolRow { listOf(24,25,30,45,50,60).forEach { fps->ToolButton("$fps",o.fps==fps){session.options(o.copy(fps=fps))} } }
        ToolRow { listOf("H264","HEVC").forEach { codec-> ToolButton(codec,o.codec==codec){session.options(o.copy(codec=codec))} } }
        Adjust("${o.mbps} Mbps",o.mbps.toFloat(),1f..120f,session) { session.options(o.copy(mbps=it.roundToInt()),true) }
        Text("Lower frame rates are preserved. Choose Draft if your phone struggles to encode.",fontSize=13.sp,color=editMuted)
        if(Build.VERSION.SDK_INT>=29) {
            ToolRow {
                ToolButton("Add to queue") { output.queue(p) }
                if(output.count>0) ToolButton("Render ${output.count}") { close();output.batch=true;output.runQueue() }
            }
            if(output.count>0) Text("Keep the editor open for queued exports.",color=editMuted,fontSize=13.sp)
            output.list().forEachIndexed { i,text ->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(text,Modifier.weight(1f),maxLines=1)
                    IconButton(onClick={output.remove(i)}) { Icon(CreatorIcons.Trash,"Remove from queue") }
                }
            }
        }
    }
}
