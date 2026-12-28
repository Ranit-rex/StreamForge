package app.streamforge.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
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
    /** Rule-of-thirds guide on the preview (not saved with the project). */
    var grid by mutableStateOf(false)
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
    /** One muted player per video overlay, kept in sync with the playhead (shown by the preview). */
    val overlayPlayers = mutableStateMapOf<String, ExoPlayer>()
    /** Bumped to make the preview rebuild (after play-again or coming back to the app). */
    var epoch by mutableStateOf(0)
        private set
    /** Composition changes only after an edit is committed, not on every drag frame. */
    var previewRevision by mutableIntStateOf(0)
        private set
    /** Clip poses currently baked into the displayed player; live gestures render only their delta. */
    var renderedClips by mutableStateOf(initial.clips)
        private set
    @Volatile private var suspended = false
    private var endedOnce = false
    private var lastSeekAt = 0L
    private var seekPending = false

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
        if (before.clips.map { it.copy(tx = 0f, ty = 0f, zoom = 1f) } != project.clips.map { it.copy(tx = 0f, ty = 0f, zoom = 1f) }) previewRevision++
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
        previewRevision++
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
    var overlaysExpanded by mutableStateOf(false)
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
        lastSeekAt = android.os.SystemClock.uptimeMillis()
        player?.seekTo(position)
    }

    /** Cheap playhead move for dragging and flinging: the player is only asked to seek every ~70 ms. */
    fun scrub(ms: Long) {
        if (playing) pause()
        position = ms.coerceIn(0L, max(0L, project.duration - 1))
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastSeekAt >= 70) {
            lastSeekAt = now
            seekPending = false
            player?.seekTo(position)
        } else seekPending = true
    }

    /** Call when a drag or fling ends so the preview lands exactly on the playhead. */
    fun settle() {
        seekPending = false
        lastSeekAt = android.os.SystemClock.uptimeMillis()
        player?.seekTo(position)
    }

    fun pause() {
        player?.pause()
        playing = false
        music.values.forEach { it.pause() }
        overlayPlayers.values.forEach { it.pause() }
    }

    fun toggle() {
        val p = player ?: return
        if (p.playWhenReady && p.playbackState != Player.STATE_ENDED && !endedOnce) { pause(); return }
        if (endedOnce || p.playbackState == Player.STATE_ENDED || position >= project.duration - 1) {
            // A finished composition player will not reliably restart, so build a fresh one from the start.
            endedOnce = false
            if (position >= project.duration - 100) position = 0
            playing = true
            epoch++
            return
        }
        p.play()
        playing = true
    }

    private fun syncOverlays() {
        val videos = project.layers.filter { it.kind == LayerKind.VIDEO }
        val ids = videos.map { it.id }.toSet()
        overlayPlayers.keys.filter { it !in ids }.forEach { overlayPlayers.remove(it)?.release() }
        for (l in videos) {
            val offset = position - l.start
            val inRange = offset in 0 until l.length
            val exo = overlayPlayers[l.id]
            if (!inRange) { exo?.pause(); continue }
            val p = exo ?: ExoPlayer.Builder(context).build().also {
                it.volume = 0f
                it.setMediaItem(MediaItem.fromUri(l.uri))
                it.prepare()
                overlayPlayers[l.id] = it
            }
            val want = l.srcStart + offset
            if (playing) {
                if (!p.isPlaying || abs(p.currentPosition - want) > 300) p.seekTo(want)
                p.playWhenReady = true
            } else {
                p.playWhenReady = false
                if (abs(p.currentPosition - want) > 60) p.seekTo(want)
            }
        }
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
        suspended = false
        delay(if (playing) 0 else 250)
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
            val composition = withContext(Dispatchers.IO) { snapshot.composition(context, 720, 30, export = false) }
            instance.setComposition(composition)
            instance.prepare()
            if (position > 0) instance.seekTo(position)
            val old = player
            player = instance
            renderedClips = snapshot.clips
            handedOver = true
            if (playing) instance.play()
            runCatching { old?.release() }
            var frame = 0
            while (!suspended) {
                withFrameNanos { }
                val live = instance.playWhenReady && instance.playbackState != Player.STATE_ENDED
                if (playing && !live) playing = false
                if (instance.isPlaying || instance.playbackState == Player.STATE_ENDED)
                    position = instance.currentPosition.coerceIn(0L, max(0L, project.duration - 1))
                if (instance.playbackState == Player.STATE_ENDED) { playing = false; endedOnce = true }
                if (frame++ % 4 == 0) { syncMusic(); syncOverlays() }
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

    /** App went to the background: free every player (their surfaces die with the window). */
    fun suspendPreview() {
        suspended = true
        playing = false
        runCatching { player?.pause() }
        runCatching { player?.release() }
        player = null
        music.values.forEach { runCatching { it.release() } }
        music.clear()
        overlayPlayers.values.forEach { runCatching { it.release() } }
        overlayPlayers.clear()
    }

    /** App is back on screen: rebuild the preview at the same playhead. */
    fun resumePreview() { epoch++ }

    fun release() {
        commit()
        pause()
        runCatching { player?.release() }
        player = null
        music.values.forEach { runCatching { it.release() } }
        music.clear()
        overlayPlayers.values.forEach { runCatching { it.release() } }
        overlayPlayers.clear()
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
                        val aspect = runCatching {
                            if (image) loadEditImage(context, uri, 256).let { it.width.toFloat() / it.height }
                            else inspectSource(context, uri).let { p -> if (p.rotation % 180 != 0) p.height.toFloat() / p.width else p.width.toFloat() / p.height }
                        }.getOrDefault(0f)
                        CutClip(uri = uri.toString(), image = image, sourceMs = ms, aspect = aspect)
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

    /** Adds a photo or a video over the main track, at the playhead. */
    suspend fun addOverlayMedia(uri: Uri) {
        val image = context.contentResolver.getType(uri)?.startsWith("image/") == true
        retain(uri)
        val room = max(1000L, project.duration - position)
        val layer: CutLayer = if (image) {
            CutLayer(kind = LayerKind.IMAGE, uri = uri.toString(), start = position, length = min(4000L, room), size = .5f)
        } else {
            loading = true
            try {
                val (ms, aspect) = withContext(Dispatchers.IO) {
                    val ms = readEditDuration(context, uri)
                    val probe = runCatching { inspectSource(context, uri) }.getOrNull()
                    val a = probe?.let { p ->
                        val turned = p.rotation % 180 != 0
                        val w = if (turned) p.height else p.width
                        val h = if (turned) p.width else p.height
                        if (h > 0) w.toFloat() / h else 1.7778f
                    } ?: 1.7778f
                    ms to a
                }
                CutLayer(kind = LayerKind.VIDEO, uri = uri.toString(), start = position, length = min(ms, max(room, 2000L)),
                    size = .5f, sourceMs = ms, aspect = aspect, y = .3f)
            } catch (e: Exception) {
                message = "Could not open this video. ${e.message.orEmpty()}"
                return
            } finally { loading = false }
        }
        change(project.copy(layers = project.layers + layer))
        select(CutSel.LAYER, layer.id)
    }

    /** Moves the selected layer. With keyframes it edits the pose at the playhead, otherwise the base pose. */
    fun transformLayer(id: String, dx: Float, dy: Float, zoom: Float, rotate: Float) {
        val l = project.layers.firstOrNull { it.id == id } ?: return
        if (l.keys.isEmpty()) {
            updateLayer(id, continuous = true) {
                it.copy(
                    x = (it.x + dx).coerceIn(0f, 1f), y = (it.y + dy).coerceIn(0f, 1f),
                    size = (it.size * zoom).coerceIn(.02f, if (it.kind == LayerKind.TEXT || it.kind == LayerKind.STICKER) .6f else 1.5f),
                    rotation = it.rotation + rotate,
                )
            }
        } else {
            val t = (position - l.start).coerceIn(0L, l.length)
            val pose = l.poseAt(position)
            val key = CutKey(t, (pose.x + dx).coerceIn(0f, 1f), (pose.y + dy).coerceIn(0f, 1f), (pose.scale * zoom).coerceIn(.1f, 6f), pose.alpha)
            updateLayer(id, continuous = true) { it.copy(keys = it.keys.filter { k -> abs(k.t - t) > 120 } + key) }
        }
    }

    /** Adds (or refreshes) a keyframe at the playhead from the layer's current pose. */
    fun addKeyframe() {
        val l = selectedLayer ?: return
        if (position < l.start || position >= l.end) { message = "Move the playhead inside the layer first."; return }
        val t = position - l.start
        val pose = l.poseAt(position)
        val base = if (l.keys.isEmpty()) listOf(CutKey(0, pose.x, pose.y, pose.scale, pose.alpha)) else l.keys
        val key = CutKey(t, pose.x, pose.y, pose.scale, pose.alpha)
        updateLayer(l.id) { it.copy(keys = (base.filter { k -> abs(k.t - t) > 120 } + key).sortedBy { k -> k.t }) }
        message = "Keyframe added. Drag the layer at another time to animate it."
    }

    fun clearKeyframes() { selectedLayer?.let { l -> updateLayer(l.id) { it.copy(keys = emptyList()) } } }

    /** Turns the frame under the playhead into a still image clip, inserted at that point. */
    suspend fun freezeFrame() {
        val t = position
        val i = if (selKind == CutSel.CLIP) project.clips.indexOfFirst { it.id == selId } else project.clipAt(t)
        val c = project.clips.getOrNull(i) ?: return
        if (c.image) { message = "This clip is already a photo."; return }
        val local = t - project.startOf(i)
        if (local < 150 || local > c.length - 150) { message = "Move the playhead at least 0.15s from the clip edge."; return }
        val srcCut = c.trimStart + (local * c.speed).toLong()
        loading = true
        try {
            val file = withContext(Dispatchers.IO) {
                val retriever = android.media.MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, Uri.parse(c.uri))
                    val frame = checkNotNull(retriever.getFrameAtTime(srcCut * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST))
                    val out = File(File(context.filesDir, "cut").apply { mkdirs() }, "freeze_${UUID.randomUUID()}.png")
                    out.outputStream().use { frame.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                    out
                } finally { retriever.release() }
            }
            val a = c.copy(trimEnd = srcCut)
            val still = CutClip(uri = Uri.fromFile(file).toString(), image = true, sourceMs = 3000, trimEnd = 3000,
                mirror = c.mirror, fill = c.fill, filter = c.filter, brightness = c.brightness, contrast = c.contrast, saturation = c.saturation)
            val b = c.copy(id = UUID.randomUUID().toString(), trimStart = srcCut, transition = c.transition)
            change(project.copy(clips = project.clips.flatMap { if (it.id == c.id) listOf(a.copy(transition = "None"), still, b) else listOf(it) }))
            select(CutSel.CLIP, still.id)
        } catch (e: Exception) {
            message = "Could not freeze this frame."
        } finally { loading = false }
    }

    /** A finished voice recording becomes an audio item that starts where recording began. */
    suspend fun addRecording(file: File, startMs: Long) {
        try {
            val ms = withContext(Dispatchers.IO) { readEditDuration(context, Uri.fromFile(file), audio = true) }
            val item = CutAudio(uri = Uri.fromFile(file).toString(), name = "Voice", sourceMs = ms, start = startMs)
            change(project.copy(audios = project.audios + item))
            select(CutSel.AUDIO, item.id)
        } catch (e: Exception) {
            message = "That recording was too short."
        }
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

    /** Layer stacking: mode 1 = one step up, -1 = one step down, 2 = to the top, -2 = to the bottom. */
    fun reorderLayer(mode: Int) {
        val list = project.layers.toMutableList()
        val i = list.indexOfFirst { it.id == selId }
        if (selKind != CutSel.LAYER || i < 0) return
        val to = when (mode) { 1 -> i + 1; -1 -> i - 1; 2 -> list.lastIndex; else -> 0 }.coerceIn(0, list.lastIndex)
        if (to == i) { message = if (mode > 0) "Already on top" else "Already at the bottom"; return }
        list.add(to, list.removeAt(i))
        change(project.copy(layers = list))
    }

    fun updateAudio(id: String, continuous: Boolean = false, f: (CutAudio) -> CutAudio) =
        change(project.copy(audios = project.audios.map { if (it.id == id) f(it) else it }), continuous)

    /** Split whatever is selected at the playhead, or the clip under it when nothing is selected. */
    fun split() {
        val t = position
        when (selKind) {
            CutSel.LAYER -> selectedLayer?.let { l ->
                if (t <= l.start + 200 || t >= l.end - 200) { message = "Move the playhead inside the layer first."; return }
                val b = l.copy(id = UUID.randomUUID().toString(), start = t, length = l.end - t, srcStart = l.srcStart + (t - l.start), keys = emptyList())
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

    /** Remove everything before ([left]) or after the playhead from the selected item. */
    fun cutSide(left: Boolean) {
        val t = position
        when (selKind) {
            CutSel.LAYER -> selectedLayer?.let { l ->
                if (t <= l.start + 200 || t >= l.end - 200) { message = "Move the playhead inside the layer first."; return }
                updateLayer(l.id) {
                    if (left) it.copy(start = t, length = it.end - t, srcStart = it.srcStart + (t - it.start), keys = emptyList())
                    else it.copy(length = t - it.start)
                }
            }
            CutSel.AUDIO -> selectedAudio?.let { a ->
                if (t <= a.start + 200 || t >= a.end - 200) { message = "Move the playhead inside the audio first."; return }
                updateAudio(a.id) {
                    if (left) it.copy(start = t, trimStart = it.trimStart + (t - it.start))
                    else it.copy(trimEnd = it.trimStart + (t - it.start))
                }
            }
            else -> {
                val i = if (selKind == CutSel.CLIP) project.clips.indexOfFirst { it.id == selId } else project.clipAt(t)
                val c = project.clips.getOrNull(i) ?: return
                val local = t - project.startOf(i)
                if (local < 150 || local > c.length - 150) { message = "Move the playhead at least 0.15s from the clip edge."; return }
                val src = c.trimStart + (local * c.speed).toLong()
                updateClip(c.id) { if (left) it.copy(trimStart = src) else it.copy(trimEnd = src) }
                if (left) position = project.startOf(i)
            }
        }
    }

    /** Drag / pinch on the preview moves and zooms the selected main-track clip. */
    fun transformClip(id: String, dxFrac: Float, dyFrac: Float, zoom: Float) {
        updateClip(id, continuous = true) {
            it.copy(tx = (it.tx + dxFrac).coerceIn(-1.5f, 1.5f), ty = (it.ty - dyFrac).coerceIn(-1.5f, 1.5f), zoom = (it.zoom * zoom).coerceIn(.2f, 6f))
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

    /** Adds a marker at the playhead, or removes the one that is already there. */
    fun toggleMarker() {
        val near = project.markers.firstOrNull { kotlin.math.abs(it - position) < 200 }
        change(project.copy(markers = if (near != null) project.markers - near else (project.markers + position).sorted()))
        message = if (near != null) "Marker removed" else "Marker added"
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
                val moved = s - l.start
                if (l.kind == LayerKind.VIDEO && l.srcStart + moved < 0) l
                else l.copy(start = s, length = l.end - s, srcStart = if (l.kind == LayerKind.VIDEO) l.srcStart + moved else l.srcStart)
            } else {
                val cap = if (l.kind == LayerKind.VIDEO) l.sourceMs - l.srcStart else Long.MAX_VALUE
                l.copy(length = (l.length + deltaMs).coerceIn(300L, max(300L, cap)))
            }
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
