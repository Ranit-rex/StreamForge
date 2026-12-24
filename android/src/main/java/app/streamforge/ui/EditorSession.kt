package app.streamforge.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.*
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.CompositionPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private val draftLock = Any()
private data class EditSnapshot(val project: EditProject, val position: Long)

@OptIn(UnstableApi::class)
@Stable
internal class EditorSession(private val context: Context, val user: String) {
    private val prefs = context.getSharedPreferences("castdoo_edit_$user", Context.MODE_PRIVATE)
    private val undoStack = mutableStateListOf<EditSnapshot>()
    private val redoStack = mutableStateListOf<EditSnapshot>()
    private val library = context.getSharedPreferences("castdoo_saved_edits_$user", Context.MODE_PRIVATE)
    var savedNames by mutableStateOf(library.all.keys.sorted())
        private set
    private val journal=android.util.AtomicFile(java.io.File(context.filesDir, "timeline_"+assetHash(user.toByteArray())+".json"))
    private val initial = runCatching { journal.readFully().toString(Charsets.UTF_8) }.getOrNull() ?: prefs.getString("timeline", null)
    private val io=kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob()+Dispatchers.IO)
    private var writer:kotlinx.coroutines.Job?=null
    var missing by mutableStateOf(emptyList<String>())
    var progressLabel by mutableStateOf("")
    var refresh by mutableIntStateOf(0)
    var template by mutableStateOf<EditTemplate?>(null)
    var relink by mutableStateOf("")
    var specialPick by mutableStateOf("clips")
    var track by mutableStateOf("main")
    var guides by mutableStateOf(false)
    var isComposing by mutableStateOf(false)
    var analysis by mutableStateOf<kotlinx.coroutines.Job?>(null)
    var studioError by mutableStateOf("")
    val locked get() = track in project.options.locked
    fun lockNotice():Boolean {
        if(locked) problem="Unlock the selected track to edit it."
        return locked
    }
    fun options(o:EditOptions, continuous:Boolean=false) { change(project.copy(options=o),continuous=continuous) }
    fun style(s:ClipStyle, continuous:Boolean=false) { current?.let { edit(it.copy(style=s),continuous) } }
    fun localTime()=position-project.startOf(index.coerceAtLeast(0))
    fun mark() {
        val marks=project.options.markers
        val near=marks.firstOrNull { kotlin.math.abs(it-position)<80 }
        options(project.options.copy(markers=if(near!=null) marks-near else (marks+position).sorted()))
    }
    fun snap(ms:Long):Long {
        val candidates=project.options.markers+project.clips.indices.map { project.startOf(it) }
        return candidates.minByOrNull { kotlin.math.abs(ms-it) }?.takeIf { kotlin.math.abs(ms-it)<=80 } ?: ms
    }
    fun freeze() {
        val c=current ?: return
        if(c.image || lockNotice()) return
        val t=localTime()
        val point=c.timeMap(t,true)
        val source=if(c.style.reverse) c.end-1-point else c.start+point
        val frozen=c.copy(start=0,end=3000,duration=3000,speed=1f,volume=0f,id=java.util.UUID.randomUUID().toString(),
            style=c.style.copy(freezeAt=source.coerceIn(0L,c.duration-1),reverse=false,rates=emptyList(),keys=listOf(c.style.at(t).copy(ms=0))))
        val pair=c.split(t)
        val list=if(pair!=null) listOf(pair.first(),frozen,pair.last()) else if(t<c.length/2) listOf(frozen,c) else listOf(c,frozen)
        change(project.replace(index,*list.toTypedArray()))
    }

    suspend fun busy(label:String, block:suspend ()->Unit) {
        if(loading) return
        pause()
        loading=true
        progressLabel=label
        analysis=kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
        try { block() }
        catch(cancel:kotlinx.coroutines.CancellationException) { throw cancel }
        catch(e:Exception) { problem=e.message ?: "Unable to complete this action" }
        finally { loading=false;progressLabel="";analysis=null;refresh++ }
    }
    var project by mutableStateOf(initial?.let { runCatching { EditProject.decode(it) }.getOrNull() } ?: EditProject())
        private set
    var position by mutableLongStateOf(0L)
        private set
    val index get() = project.at(position)
    val current get() = project.clips.getOrNull(index)
    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()
    var player by mutableStateOf<CompositionPlayer?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var problem by mutableStateOf("")
    private var pending: EditSnapshot? = null

    fun saveCopy(name: String) {
        if (name.isBlank() || name in savedNames || project.clips.isEmpty()) return
        commit()
        library.edit().putString(name, project.encode()).apply()
        savedNames = (savedNames + name).sorted()
    }

    fun draft(name:String)=runCatching { EditProject.decode(library.getString(name,null).orEmpty()) }.getOrNull()

    private fun archive(next:EditProject) {
        if(project.clips.isEmpty() || next.projectId==project.projectId) return
        val label=project.options.title+" · "+project.projectId.take(8)
        library.edit().putString(label,project.encode()).apply()
        savedNames=(listOf(label)+savedNames).distinct()
    }

    fun openCopy(name: String) {
        val copy = runCatching { EditProject.decode(library.getString(name, null).orEmpty()) }.getOrNull()
        if (copy == null) problem = "This draft could not be read."
        else change(copy, 0L)
    }

    fun removeCopy(name: String) {
        library.edit().remove(name).apply()
        savedNames = savedNames - name
    }

    private fun snapshot() = EditSnapshot(project, position)
    private fun save() {
        val value=project
        // Keep the previous document readable throughout an interrupted autosave.
        writer?.cancel()
        writer=io.launch {
            val bytes=value.encode().toByteArray()
            synchronized(draftLock) {
                if(!isActive) return@synchronized
                try {
                    val out=journal.startWrite()
                    try { out.write(bytes); journal.finishWrite(out) }
                    catch(e:Exception) { journal.failWrite(out);throw e }
                } catch(e:Exception) { prefs.edit().putString("timeline",bytes.toString(Charsets.UTF_8)).apply() }
            }
        }
    }
    private fun restore(snapshot: EditSnapshot) {
        pause()
        archive(snapshot.project)
        project = snapshot.project
        position = snapshot.position.coerceIn(0L, (project.duration - 1).coerceAtLeast(0))
        save()
    }

    fun seek(time: Long) {
        pause()
        position = time.coerceIn(0L, (project.duration - 1).coerceAtLeast(0))
        player?.seekTo(position)
    }

    fun pause() {
        player?.pause()
        playing = false
    }

    fun toggle() {
        val p = player ?: return
        if (p.playWhenReady && p.playbackState != Player.STATE_ENDED) pause()
        else {
            if (p.playbackState == Player.STATE_ENDED || position >= project.duration - 1) p.seekTo(0)
            p.play()
        }
    }

    fun change(next: EditProject, time: Long = position, continuous: Boolean = false) {
        if (next == project) return
        if (pending == null) pending = snapshot()
        pause()
        archive(next)
        project = next
        position = time.coerceIn(0L, (project.duration - 1).coerceAtLeast(0))
        if (!continuous) commit()
    }

    fun commit() {
        val previous = pending ?: return
        pending = null
        if (previous.project == project) return
        undoStack.add(previous)
        if (undoStack.size > 50) undoStack.removeAt(0)
        redoStack.clear()
        save()
    }

    fun undo() {
        commit()
        if (canUndo) {
            redoStack.add(snapshot())
            restore(undoStack.removeAt(undoStack.lastIndex))
        }
    }
    fun redo() {
        if (canRedo) {
            undoStack.add(snapshot())
            restore(redoStack.removeAt(redoStack.lastIndex))
        }
    }

    fun edit(clip: EditClip, continuous: Boolean = false, resetHead: Boolean = false) {
        if(lockNotice()) return
        val i = index
        if (i < 0) return
        val start = project.startOf(i)
        val time = if (resetHead) start else position.coerceAtMost(start + clip.length - 1)
        val before=project.clips[i]
        val changed=if(before.start!=clip.start || before.end!=clip.end) {
            val from=before.timeMap((clip.start-before.start).coerceAtLeast(0),false)
            val to=before.timeMap((clip.end-before.start).coerceAtLeast(1),false)
            clip.copy(style=clip.style.portion(from,to).copy(rates=emptyList()))
        } else clip
        change(project.replace(i, changed), time.coerceAtMost(start+changed.length-1), continuous)
    }
    fun split() {
        if ("main" in project.options.locked) { problem="Unlock the video track first";return }
        val i = index
        val parts = current?.split(position - project.startOf(i))
        if (parts == null) problem = "Move the playhead at least 0.1 seconds from each edge."
        else change(project.replace(i, *parts.toTypedArray()))
    }

    fun move(delta: Int) {
        val i = index + delta
        if (i !in project.clips.indices) return
        val next = project.move(index, i)
        change(next, next.startOf(i))
    }

    suspend fun importFiles(uris: List<Uri>, kind: String) {
        if (uris.isEmpty() || loading) return
        pause()
        loading = true
        try {
            fun retain(uri: Uri) {
                runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
            when (kind) {
                "replace","relink","lut","backdrop" -> {
                    val u=uris.first()
                    retain(u)
                    val path=u.toString()
                    when(kind) {
                        "relink" -> {
                            if(project.clips.any { it.uri==relink && !it.image }) {
                                val length=withContext(Dispatchers.IO) { readEditDuration(context,u) }
                                require(project.clips.filter { it.uri==relink }.all { it.end<=length || it.style.freezeAt>=0 }) { "Choose a source long enough for all trimmed clips" }
                            }
                            change(project.remap { if(it==relink) path else it })
                        }
                        "lut" -> {
                            withContext(Dispatchers.IO) { readCube(context,u) }
                            current?.let { style(it.style.copy(lut=path)) }
                        }
                        "backdrop" -> options(project.options.copy(background="Image",backgroundUri=path))
                        else -> {
                            val c=current ?: return
                            val image=context.contentResolver.getType(u)?.startsWith("image/")==true
                            val length=if(image) c.length else withContext(Dispatchers.IO) { readEditDuration(context,u) }
                            edit(c.copy(uri=path,image=image,duration=length,start=0,end=minOf(c.end-c.start,length),
                                style=c.style.copy(freezeAt=-1,reverse=false,rates=emptyList())),resetHead=true)
                        }
                    }
                }
                "voice","sfx","audio" -> {
                    val uri = uris.first()
                    val duration = withContext(Dispatchers.IO) { readEditDuration(context, uri, true) }
                    retain(uri)
                    val item=EditTrack(uri.toString(),duration,gain=if(kind=="audio") .4f else 1f,place=if(kind=="audio") 0L else position)
                    when(kind) {
                        "voice" -> options(project.options.copy(voice=item))
                        "sfx" -> options(project.options.copy(sfx=item))
                        else -> change(project.copy(audio=item))
                    }
                }
                "overlay" -> {
                    val uri = uris.first()
                    retain(uri)
                    val video=context.contentResolver.getType(uri)?.startsWith("video/")==true
                    val ms=if(video) withContext(Dispatchers.IO) { readEditDuration(context,uri) } else 0L
                    current?.let { edit(it.copy(overlay=uri.toString(),style=it.style.copy(pipVideo=video,pipLength=ms))) }
                }
                else -> {
                    val added = withContext(Dispatchers.IO) {
                        uris.mapNotNull { uri ->
                            runCatching {
                                val image = context.contentResolver.getType(uri)?.startsWith("image/") == true
                                val duration = if (image) 3000L else readEditDuration(context, uri)
                                retain(uri)
                                EditClip(uri.toString(), duration, image = image)
                            }.getOrNull()
                        }
                    }
                    val templateToApply=template
                    template=null
                    if(templateToApply!=null) change(templateToApply.apply(added),0L)
                    else if (added.isNotEmpty()) {
                        val base=if(kind=="new") EditProject() else project
                        val portrait=if(base.clips.isEmpty() && !added.first().image) withContext(Dispatchers.IO) {
                            runCatching { inspectSource(context,Uri.parse(added.first().uri)).portrait }.getOrDefault(false)
                        } else false
                        change(base.copy(clips=base.clips+added,ratio=if(portrait) "9:16" else base.ratio), base.duration)
                    }
                    if (added.size < uris.size) problem = "Some files could not be opened. Choose local video or image files."
                }
            }
        } catch (e: Exception) {
            problem = "Could not import this file. ${e.message.orEmpty()}"
        } finally { loading = false }
    }

    // A CompositionPlayer can only be prepared once. Coalesce slider and text changes.
    suspend fun preview() {
        if (project.clips.isEmpty()) { missing=emptyList();return }
        delay(250)
        val snapshot=project
        missing=withContext(Dispatchers.IO) { snapshot.missing(context) }
        if(missing.isNotEmpty()) return
        val instance = runCatching { CompositionPlayer.Builder(context).build() }.getOrElse {
            problem = "Could not start preview on this device."
            return
        }
        try {
            instance.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    problem = "Preview unavailable. Check access to the clip or remove the last effect."
                    playing = false
                }
            })
            val composition=withContext(Dispatchers.IO) { snapshot.composition(context, preview=true) }
            instance.setComposition(composition)
            player = instance
            instance.prepare()
            if (position > 0) instance.seekTo(position)
            while (true) {
                delay(80)
                playing = instance.playWhenReady && instance.playbackState != Player.STATE_ENDED
                if (instance.isPlaying || instance.playbackState == Player.STATE_ENDED)
                    position = instance.currentPosition.coerceIn(0L, (project.duration - 1).coerceAtLeast(0L))
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (e: Exception) {
            problem = "Preview unavailable. ${e.message.orEmpty()}"
        } finally {
            if (player === instance) {
                player = null
                playing = false
            }
            runCatching { instance.release() }
        }
    }
}
