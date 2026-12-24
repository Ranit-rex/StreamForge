package app.streamforge.ui

import android.os.Build
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
    val editMuted=Color(0xFF586372)
    val editPanel=Color(0xFFF2F5F8)
    val editAccent=Color(0xFF08698B)
    var query by remember {mutableStateOf("")}
    var searchOpen by remember {mutableStateOf(false)}
    Column(Modifier.fillMaxSize()) {
      Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal=16.dp)) {
        if(page=="Projects") {
            Row(Modifier.fillMaxWidth().padding(vertical=12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf("Search" to CreatorIcons.MagnifyingGlass,"Drafts" to CreatorIcons.FolderOpen,
                    "Templates" to CreatorIcons.Layout,"Backup" to CreatorIcons.User).forEach { (name,icon)->
                    Column(Modifier.weight(1f).clickable {
                        when(name) {
                            "Search" -> {searchOpen=!searchOpen;query=""}
                            "Drafts" -> openDrafts()
                            "Templates" -> page=name
                            else -> page="Me"
                        }
                    },horizontalAlignment=Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height(52.dp).background(editPanel,RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center) {
                            Icon(icon,null)
                        }
                        Text(name,fontSize=12.sp)
                    }
                }
            }
            if(searchOpen) OutlinedTextField(query,{query=it},singleLine=true,placeholder={Text("Search projects")},modifier=Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().padding(vertical=12.dp).height(108.dp).clip(RoundedCornerShape(16.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF52DFEF),Color(0xFFBAF2FF),Color(0xFF72B8FF))))
                .clickable {pick("new")},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
                Icon(CreatorIcons.Plus,"Create project")
                Spacer(Modifier.width(8.dp))
                Text("New project",fontSize=18.sp,fontWeight=FontWeight.Bold)
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Projects",fontSize=19.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                TextButton(onClick=openDrafts){Text("Manage")}
            }
            if(p.clips.isNotEmpty() && p.options.title.contains(query,true))
                ProjectEntry(p,p.options.title,"Current draft"){close()}
            if(p.clips.isEmpty() && session.savedNames.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(vertical=64.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Icon(CreatorIcons.FilmStrip,null,tint=editMuted,modifier=Modifier.size(36.dp))
                    Text("Your projects will appear here",color=editMuted)
                }
            }
            session.savedNames.filter { it.contains(query,true) }.forEach { name ->
                key(name) {
                    val draft by produceState<EditProject?>(null,name,p.projectId) {
                        value=withContext(Dispatchers.IO){session.draft(name)}
                    }
                    draft?.let { d ->
                        if(d.projectId!=p.projectId || !name.endsWith(" · "+p.projectId.take(8)))
                            ProjectEntry(d,name,"Saved"){session.openCopy(name);close()}
                    }
                }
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
      NavigationBar(containerColor=Color.White,windowInsets=WindowInsets(0,0,0,0)) {
          listOf("Projects" to CreatorIcons.Scissors,"Templates" to CreatorIcons.Layout,"Me" to CreatorIcons.User).forEach { (tab,icon)->
              NavigationBarItem(selected=tab==page,onClick={page=tab},icon={Icon(icon,null)},label={Text(tab)})
          }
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

@Composable
private fun ProjectEntry(p:EditProject,name:String,status:String,open:()->Unit) {
    val context=LocalContext.current
    val c=p.clips.firstOrNull() ?:return
    val image by produceState<android.graphics.Bitmap?>(null,c.uri,c.start) {
        value=withContext(Dispatchers.IO){runCatching {cachedFrame(context,c)}.getOrNull()}
    }
    Row(Modifier.fillMaxWidth().clickable(onClick=open).padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(76.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFEFF3F6)),contentAlignment=Alignment.Center) {
            image?.let { Image(it.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop) }
                ?: Icon(CreatorIcons.FilmStrip,null)
        }
        Column(Modifier.weight(1f).padding(horizontal=14.dp)) {
            Text(name,fontWeight=FontWeight.SemiBold,maxLines=2)
            Text(status+"   ·   "+editorClock(p.duration)+"   ·   "+p.ratio,fontSize=12.sp,color=Color(0xFF586372))
        }
        Icon(CreatorIcons.Play,"Open project")
    }
}
