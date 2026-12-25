package app.streamforge.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.CompositionPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal enum class CutSel { NONE, CLIP, LAYER, AUDIO }

/** Saved projects live in files/cut/<id>.json. */
internal object CutStore {
    private fun dir(context: Context) = File(context.filesDir, "cut").apply { mkdirs() }
    fun list(context: Context): List<CutProject> = dir(context).listFiles { f -> f.extension == "json" }.orEmpty()
        .mapNotNull { runCatching { CutProject.decode(it.readText()) }.getOrNull() }
        .sortedByDescending { it.updated }
    fun save(context: Context, p: CutProject) {
        val target = File(dir(context), p.id + ".json")
        val tmp = File(dir(context), p.id + ".part")
        tmp.writeText(p.encode())
        if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
    }
    fun delete(context: Context, id: String) { File(dir(context), "$id.json").delete() }
}

@OptIn(UnstableApi::class)
@Stable
internal class CutSession(private val context: Context, initial: CutProject) {
    var project by mutableStateOf(initial)
        private set
    var position by mutableLongStateOf(0L)
        private set
    var playing by mutableStateOf(false)
        private set
    var player by mutableStateOf<CompositionPlayer?>(null)
        private set
    var loading by mutableStateOf(false)
    var message by mutableStateOf("")
    var selKind by mutableStateOf(CutSel.NONE)
        private set
    var selId by mutableStateOf("")
        private set

    private val undoStack = mutableStateListOf<CutProject>()
    private val redoStack = mutableStateListOf<CutProject>()
    private var pending: CutProject? = null
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var writer: Job? = null
    private val music = mutableMapOf<String, ExoPlayer>()

    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()
    val selectedClip get() = if (selKind == CutSel.CLIP) project.clips.firstOrNull { it.id == selId } else null
    val selectedLayer get() = if (selKind == CutSel.LAYER) project.layers.firstOrNull { it.id == selId } else null
    val selectedAudio get() = if (selKind == CutSel.AUDIO) project.audios.firstOrNull { it.id == selId } else null

    fun select(kind: CutSel, id: String = "") {
        selKind = kind
        selId = if (kind == CutSel.NONE) "" else id
    }

    // ---- history -------------------------------------------------------------------------------
    fun change(next: CutProject, continuous: Boolean = false) {
        if (next == project) return
        if (pending == null) pending = project
        project = next.copy(updated = System.currentTimeMillis())
        position = position.coerceIn(0L, max(0L, project.duration - 1))
        if (!continuous) commit()
    }

    fun commit() {
        val before = pending ?: return
        pending = null
        if (before == project) return
        undoStack.add(before)
        if (undoStack.size > 60) undoStack.removeAt(0)
        redoStack.clear()
        save()
    }

    fun undo() {
        commit()
        if (!canUndo) return
        redoStack.add(project)
        project = undoStack.removeAt(undoStack.lastIndex)
        afterRestore()
    }

    fun redo() {
        if (!canRedo) return
        undoStack.add(project)
        project = redoStack.removeAt(redoStack.lastIndex)
        afterRestore()
    }

    private fun afterRestore() {
        pause()
        position = position.coerceIn(0L, max(0L, project.duration - 1))
        val still = when (selKind) {
            CutSel.CLIP -> project.clips.any { it.id == selId }
            CutSel.LAYER -> project.layers.any { it.id == selId }
            CutSel.AUDIO -> project.audios.any { it.id == selId }
            CutSel.NONE -> true
        }
        if (!still) select(CutSel.NONE)
        save()
    }

    /** Write the draft immediately (used by "Save draft"). */
    fun saveNow() { runCatching { CutStore.save(context, project) } }

    private fun save() {
        val snapshot = project
        writer?.cancel()
        writer = io.launch { if (isActive) runCatching { CutStore.save(context, snapshot) } }
    }

    // ---- playback ------------------------------------------------------------------------------
    fun seek(ms: Long) {
        pause()
        position = ms.coerceIn(0L, max(0L, project.duration - 1))
        player?.seekTo(position)
    }

    fun pause() {
        player?.pause()
        playing = false
        music.values.forEach { it.pause() }
    }

    fun toggle() {
        val p = player ?: return
        if (p.playWhenReady && p.playbackState != Player.STATE_ENDED) { pause(); return }
        if (p.playbackState == Player.STATE_ENDED || position >= project.duration - 1) { p.seekTo(0); position = 0 }
        p.play()
        playing = true
    }

    private fun syncMusic() {
        val ids = project.audios.map { it.id }.toSet()
        music.keys.filter { it !in ids }.forEach { music.remove(it)?.release() }
        for (a in project.audios) {
            val offset = position - a.start
            val active = playing && offset in 0 until a.length
            val exo = music[a.id]
            if (!active) { exo?.pause(); continue }
            val p = exo ?: ExoPlayer.Builder(context).build().also {
                it.setMediaItem(MediaItem.fromUri(a.uri))
                it.prepare()
                music[a.id] = it
            }
            val want = a.trimStart + offset
            p.volume = a.volume.coerceIn(0f, 1f)
            if (!p.isPlaying || abs(p.currentPosition - want) > 350) p.seekTo(want)
            p.playWhenReady = true
        }
    }

    /** Rebuilds the preview whenever the main track or canvas changes, then follows the playhead. */
    suspend fun preview() {
        if (project.clips.isEmpty()) return
        delay(250)
        val snapshot = project
        val instance = runCatching { CompositionPlayer.Builder(context).build() }.getOrElse {
            message = "Could not start preview on this device."
            return
        }
        var handedOver = false
        try {
            instance.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    message = "Preview unavailable. Check access to the clip or remove the last effect."
                    playing = false
                }
            })
            val composition = withContext(Dispatchers.IO) { snapshot.composition(context, 480, 30, export = false) }
            instance.setComposition(composition)
            instance.prepare()
            if (position > 0) instance.seekTo(position)
            val old = player
            player = instance
            handedOver = true
            if (playing) instance.play()
            runCatching { old?.release() }
            while (true) {
                delay(60)
                val live = instance.playWhenReady && instance.playbackState != Player.STATE_ENDED
                if (playing && !live) playing = false
                if (instance.isPlaying || instance.playbackState == Player.STATE_ENDED)
                    position = instance.currentPosition.coerceIn(0L, max(0L, project.duration - 1))
                if (instance.playbackState == Player.STATE_ENDED) playing = false
                syncMusic()
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            message = "Preview unavailable. ${e.message.orEmpty()}"
        } finally {
            // A newer preview takes over (and releases) a handed-over player; an unused one is released here.
            if (!handedOver) runCatching { instance.release() }
        }
    }

    fun release() {
        commit()
        pause()
        runCatching { player?.release() }
        player = null
        music.values.forEach { runCatching { it.release() } }
        music.clear()
        runCatching { CutStore.save(context, project) }
    }

    // ---- importing -----------------------------------------------------------------------------
    private fun retain(uri: Uri) {
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    suspend fun importClips(uris: List<Uri>) {
        if (uris.isEmpty()) return
        loading = true
        try {
            val added = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    runCatching {
                        val image = context.contentResolver.getType(uri)?.startsWith("image/") == true
                        val ms = if (image) 3000L else readEditDuration(context, uri)
                        retain(uri)
                        CutClip(uri = uri.toString(), image = image, sourceMs = ms)
                    }.getOrNull()
                }
            }
            if (added.isEmpty()) { message = "Those files could not be opened. Choose local videos or photos."; return }
            var next = project.copy(clips = project.clips + added)
            if (project.clips.isEmpty()) {
                val first = added.first()
                if (!first.image) {
                    val portrait = withContext(Dispatchers.IO) { runCatching { inspectSource(context, Uri.parse(first.uri)).portrait }.getOrDefault(true) }
                    next = next.copy(ratio = if (portrait) "9:16" else "16:9")
                } else next = next.copy(ratio = "9:16")
            }
            change(next)
            if (added.size < uris.size) message = "Some files could not be opened."
        } finally { loading = false }
    }

    suspend fun importAudio(uri: Uri, name: String) {
        loading = true
        try {
            val ms = withContext(Dispatchers.IO) { readEditDuration(context, uri, audio = true) }
            retain(uri)
            val item = CutAudio(uri = uri.toString(), name = name, sourceMs = ms, start = position.coerceAtMost(max(0, project.duration - 500)), volume = 1f)
            change(project.copy(audios = project.audios + item))
            select(CutSel.AUDIO, item.id)
        } catch (e: Exception) {
            message = "Could not use this audio file. ${e.message.orEmpty()}"
        } finally { loading = false }
    }

    /** Pull the sound out of a video as a separate audio item. */
    suspend fun extractAudio(clip: CutClip) {
        if (clip.image) return
        loading = true
        try {
            val ms = withContext(Dispatchers.IO) { readEditDuration(context, Uri.parse(clip.uri), audio = true) }
            val start = project.startOf(project.clips.indexOfFirst { it.id == clip.id })
            val item = CutAudio(uri = clip.uri, name = "Original sound", sourceMs = ms, start = start,
                trimStart = clip.trimStart, trimEnd = min(ms, clip.trimEnd))
            change(project.copy(audios = project.audios + item, clips = project.clips.map { if (it.id == clip.id) it.copy(volume = 0f) else it }))
            select(CutSel.AUDIO, item.id)
        } catch (e: Exception) {
            message = "This clip has no sound to extract."
        } finally { loading = false }
    }

    fun addImageLayer(uri: Uri) {
        retain(uri)
        val layer = CutLayer(kind = LayerKind.IMAGE, uri = uri.toString(), start = position, length = min(4000L, max(1000L, project.duration - position)), size = .5f)
        change(project.copy(layers = project.layers + layer))
        select(CutSel.LAYER, layer.id)
    }

    fun addText(text: String = "Tap to edit") {
        val layer = CutLayer(kind = LayerKind.TEXT, text = text, start = position, length = min(3000L, max(1000L, project.duration - position)))
        change(project.copy(layers = project.layers + layer))
        select(CutSel.LAYER, layer.id)
    }

    fun addSticker(emoji: String) {
        val layer = CutLayer(kind = LayerKind.STICKER, text = emoji, start = position, length = min(3000L, max(1000L, project.duration - position)), size = .16f)
        change(project.copy(layers = project.layers + layer))
        select(CutSel.LAYER, layer.id)
    }

    // ---- editing -------------------------------------------------------------------------------
    fun updateClip(id: String, continuous: Boolean = false, f: (CutClip) -> CutClip) =
        change(project.copy(clips = project.clips.map { if (it.id == id) f(it) else it }), continuous)

    fun updateLayer(id: String, continuous: Boolean = false, f: (CutLayer) -> CutLayer) =
        change(project.copy(layers = project.layers.map { if (it.id == id) f(it) else it }), continuous)

    fun updateAudio(id: String, continuous: Boolean = false, f: (CutAudio) -> CutAudio) =
        change(project.copy(audios = project.audios.map { if (it.id == id) f(it) else it }), continuous)

    /** Split whatever is selected at the playhead, or the clip under it when nothing is selected. */
    fun split() {
        val t = position
        when (selKind) {
            CutSel.LAYER -> selectedLayer?.let { l ->
                if (t <= l.start + 200 || t >= l.end - 200) { message = "Move the playhead inside the layer first."; return }
                val b = l.copy(id = UUID.randomUUID().toString(), start = t, length = l.end - t)
                change(project.copy(layers = project.layers.flatMap { if (it.id == l.id) listOf(l.copy(length = t - l.start), b) else listOf(it) }))
            }
            CutSel.AUDIO -> selectedAudio?.let { a ->
                if (t <= a.start + 200 || t >= a.end - 200) { message = "Move the playhead inside the audio first."; return }
                val cut = a.trimStart + (t - a.start)
                val b = a.copy(id = UUID.randomUUID().toString(), start = t, trimStart = cut, fadeIn = false)
                change(project.copy(audios = project.audios.flatMap { if (it.id == a.id) listOf(a.copy(trimEnd = cut, fadeOut = false), b) else listOf(it) }))
            }
            else -> {
                val i = if (selKind == CutSel.CLIP) project.clips.indexOfFirst { it.id == selId } else project.clipAt(t)
                val c = project.clips.getOrNull(i) ?: return
                val local = t - project.startOf(i)
                if (local < 150 || local > c.length - 150) { message = "Move the playhead at least 0.15s from the clip edge."; return }
                val srcCut = c.trimStart + (local * c.speed).toLong()
                val a = c.copy(trimEnd = srcCut)
                val b = c.copy(id = UUID.randomUUID().toString(), trimStart = srcCut)
                change(project.copy(clips = project.clips.flatMap { if (it.id == c.id) listOf(a, b) else listOf(it) }))
            }
        }
    }

    fun delete() {
        when (selKind) {
            CutSel.CLIP -> change(project.copy(clips = project.clips.filter { it.id != selId }))
            CutSel.LAYER -> change(project.copy(layers = project.layers.filter { it.id != selId }))
            CutSel.AUDIO -> change(project.copy(audios = project.audios.filter { it.id != selId }))
            CutSel.NONE -> return
        }
        select(CutSel.NONE)
    }

    fun duplicate() {
        when (selKind) {
            CutSel.CLIP -> {
                val i = project.clips.indexOfFirst { it.id == selId }
                if (i < 0) return
                val copy = project.clips[i].copy(id = UUID.randomUUID().toString())
                change(project.copy(clips = project.clips.toMutableList().also { it.add(i + 1, copy) }))
                select(CutSel.CLIP, copy.id)
            }
            CutSel.LAYER -> selectedLayer?.let { l ->
                val copy = l.copy(id = UUID.randomUUID().toString(), x = (l.x + .05f).coerceAtMost(.95f), y = (l.y + .05f).coerceAtMost(.95f))
                change(project.copy(layers = project.layers + copy))
                select(CutSel.LAYER, copy.id)
            }
            CutSel.AUDIO -> selectedAudio?.let { a ->
                val copy = a.copy(id = UUID.randomUUID().toString(), start = a.end)
                change(project.copy(audios = project.audios + copy))
                select(CutSel.AUDIO, copy.id)
            }
            CutSel.NONE -> {}
        }
    }

    /** Move a main-track clip to a new slot in the sequence. */
    fun reorder(id: String, to: Int) {
        val from = project.clips.indexOfFirst { it.id == id }
        if (from < 0) return
        val target = to.coerceIn(0, project.clips.lastIndex)
        if (target == from) return
        change(project.copy(clips = project.clips.toMutableList().also { it.add(target, it.removeAt(from)) }))
    }

    /** Trim a main-track clip from either edge by [deltaMs] of timeline time (continuous while dragging). */
    fun trimClip(id: String, fromStart: Boolean, deltaMs: Long) {
        updateClip(id, continuous = true) { c ->
            val src = (deltaMs * c.speed).toLong()
            if (fromStart) {
                val v = (c.trimStart + src).coerceIn(0L, c.trimEnd - (150 * c.speed).toLong())
                c.copy(trimStart = v)
            } else {
                val limit = if (c.image) 60_000L else c.sourceMs
                val v = (c.trimEnd + src).coerceIn(c.trimStart + (150 * c.speed).toLong(), limit)
                c.copy(trimEnd = v)
            }
        }
    }

    fun trimLayer(id: String, fromStart: Boolean, deltaMs: Long) {
        updateLayer(id, continuous = true) { l ->
            if (fromStart) {
                val s = (l.start + deltaMs).coerceIn(0L, l.end - 300)
                l.copy(start = s, length = l.end - s)
            } else l.copy(length = max(300L, l.length + deltaMs))
        }
    }

    fun trimAudio(id: String, fromStart: Boolean, deltaMs: Long) {
        updateAudio(id, continuous = true) { a ->
            if (fromStart) {
                val v = (a.trimStart + deltaMs).coerceIn(0L, a.trimEnd - 300)
                val shift = v - a.trimStart
                a.copy(trimStart = v, start = max(0L, a.start + shift))
            } else a.copy(trimEnd = (a.trimEnd + deltaMs).coerceIn(a.trimStart + 300, a.sourceMs))
        }
    }

    fun moveLayer(id: String, deltaMs: Long) = updateLayer(id, continuous = true) { it.copy(start = max(0L, it.start + deltaMs)) }
    fun moveAudio(id: String, deltaMs: Long) = updateAudio(id, continuous = true) { it.copy(start = max(0L, it.start + deltaMs)) }
}
