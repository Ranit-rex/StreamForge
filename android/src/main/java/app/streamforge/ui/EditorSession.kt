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
import kotlinx.coroutines.withContext

private data class EditSnapshot(val project: EditProject, val position: Long)

@OptIn(UnstableApi::class)
@Stable
internal class EditorSession(private val context: Context, user: String) {
    private val prefs = context.getSharedPreferences("castdoo_edit_$user", Context.MODE_PRIVATE)
    private val undoStack = mutableStateListOf<EditSnapshot>()
    private val redoStack = mutableStateListOf<EditSnapshot>()
    private val library = context.getSharedPreferences("castdoo_saved_edits_$user", Context.MODE_PRIVATE)
    var savedNames by mutableStateOf(library.all.keys.sorted())
        private set
    private val initial = prefs.getString("timeline", null)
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
        prefs.edit().putString("timeline", project.encode()).apply()
    }
    private fun restore(snapshot: EditSnapshot) {
        pause()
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
        val i = index
        if (i < 0) return
        val start = project.startOf(i)
        val time = if (resetHead) start else position.coerceAtMost(start + clip.length - 1)
        change(project.replace(i, clip), time, continuous)
    }
    fun split() {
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
                "audio" -> {
                    val uri = uris.first()
                    val duration = withContext(Dispatchers.IO) { readEditDuration(context, uri, true) }
                    retain(uri)
                    change(project.copy(audio = EditTrack(uri.toString(), duration)))
                }
                "overlay" -> {
                    val uri = uris.first()
                    retain(uri)
                    current?.let { edit(it.copy(overlay = uri.toString())) }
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
                    if (added.isNotEmpty()) change(project.copy(clips = project.clips + added), project.duration)
                    if (added.size < uris.size) problem = "Some files could not be opened. Choose local video or image files."
                }
            }
        } catch (e: Exception) {
            problem = "Could not import this file. ${e.message.orEmpty()}"
        } finally { loading = false }
    }

    // A CompositionPlayer can only be prepared once. Coalesce slider and text changes.
    suspend fun preview() {
        if (project.clips.isEmpty()) return
        delay(250)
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
            instance.setComposition(project.composition(context, preview = true))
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
