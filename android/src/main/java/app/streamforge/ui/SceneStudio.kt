package app.streamforge.ui

import app.streamforge.stream.StreamService
import app.streamforge.stream.CastDooBrandmarkRenderer
import app.streamforge.camera.local.CameraLayerPreview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.LinearGradient
import android.graphics.Shader
import android.net.Uri
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.os.Build
import android.os.SystemClock
import android.view.Surface
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.text.font.FontWeight
import org.json.JSONArray
import org.json.JSONObject
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Scene model, persistence and editing operations live in SceneLogic.kt (pure Kotlin, unit-tested).
private const val CASTDOO_BRAND_LAYER_ID = Long.MIN_VALUE

private fun sceneDefaults() = defaultScenes()
private fun encodeSceneList(items: List<SceneModel>): String = encodeScenes(items)
private fun decodeSceneList(raw: String): List<SceneModel> = decodeScenes(raw).scenes

/**
 * Keeps scene video players alive while the user moves between Studio pages.
 * TextureView surfaces may be detached/recreated, but the MediaPlayer itself is retained.
 */
private object SceneVideoPlayback {
    class State internal constructor(
        val uri: String,
        val context: android.content.Context,
        val loop: Boolean,
        player: MediaPlayer
    ) {
        var player: MediaPlayer = player
        val ready = mutableStateOf(false)
        val playing = mutableStateOf(false)
        val positionMs = mutableIntStateOf(0)
        val durationMs = mutableIntStateOf(0)
        val error = mutableStateOf<String?>(null)
        var wantsPlayback: Boolean = true
        var requestedVolume: Float = 0f
        var requestedMuted: Boolean = false
        var surfaceTexture: SurfaceTexture? = null
        var surface: Surface? = null
        var generation: Int = 0
        var recovering: Boolean = false
    }

    private val states = mutableMapOf<String, State>()
    @Volatile private var appInForeground: Boolean = true

    @Synchronized
    fun get(context: android.content.Context, uri: String, loop: Boolean, autoPlay: Boolean = true): State {
        states[uri]?.let { state ->
            state.wantsPlayback = if (state.ready.value) state.wantsPlayback else autoPlay
            return state
        }
        val state = State(uri, context.applicationContext, loop, MediaPlayer())
        state.wantsPlayback = autoPlay
        states[uri] = state
        prepare(state, 0)
        return state
    }

    private fun configureAndPrepare(state: State, resumeAt: Int) {
        val media = state.player
        val token = ++state.generation
        state.ready.value = false
        state.playing.value = false
        state.error.value = null
        try {
            val audioAttributes = android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE)
                .apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        setAllowedCapturePolicy(android.media.AudioAttributes.ALLOW_CAPTURE_BY_NONE)
                    }
                }.build()
            media.setAudioAttributes(audioAttributes)
            media.setVolume(0f, 0f)
            media.isLooping = state.loop
            media.setOnPreparedListener { prepared ->
                synchronized(this) {
                    if (state.player !== prepared || state.generation != token) return@synchronized
                    state.durationMs.value = prepared.duration.coerceAtLeast(0)
                    state.ready.value = true
                    if (resumeAt > 0) runCatching { prepared.seekTo(resumeAt.coerceIn(0, state.durationMs.value)) }
                    applyVolume(state)
                    if (state.wantsPlayback) {
                        runCatching { prepared.start(); state.playing.value = true }
                            .onFailure { state.error.value = it.message ?: "Could not resume video" }
                    }
                    state.recovering = false
                }
            }
            media.setOnCompletionListener { completed ->
                synchronized(this) {
                    if (state.player === completed && state.generation == token) {
                        state.positionMs.value = completed.duration.coerceAtLeast(0)
                        state.playing.value = false
                    }
                }
            }
            media.setOnErrorListener { failed, what, extra ->
                synchronized(this) {
                    if (state.player === failed && state.generation == token) {
                        recover(state, "Playback error ($what/$extra)")
                    }
                }
                true
            }
            media.setDataSource(state.context, Uri.parse(state.uri))
            state.surface?.takeIf { it.isValid }?.let(media::setSurface)
            media.prepareAsync()
        } catch (error: Exception) {
            state.error.value = error.message ?: "Could not prepare video"
            state.ready.value = false
            state.playing.value = false
            state.recovering = false
        }
    }

    @Synchronized
    private fun prepare(state: State, resumeAt: Int) {
        configureAndPrepare(state, resumeAt)
    }

    @Synchronized
    private fun recover(state: State, reason: String) {
        if (state.recovering) return
        state.recovering = true
        val old = state.player
        val position = if (state.ready.value) runCatching { old.currentPosition }.getOrDefault(state.positionMs.value) else state.positionMs.value
        state.positionMs.value = position.coerceAtLeast(0)
        state.ready.value = false
        state.playing.value = false
        state.error.value = "Recovering video…"
        runCatching { old.setOnErrorListener(null) }
        runCatching { old.reset() }
        runCatching { old.release() }
        state.player = MediaPlayer()
        configureAndPrepare(state, position)
        // If preparation itself fails, the visible error remains actionable; a later surface
        // attach can trigger another recovery rather than leaving the old dead player cached.
        if (state.player === old) state.error.value = reason
    }

    @Synchronized
    fun attach(context: android.content.Context, uri: String, loop: Boolean, texture: SurfaceTexture) {
        val state = states[uri] ?: get(context, uri, loop)
        val sameSurface = state.surfaceTexture === texture && state.surface?.isValid == true
        if (sameSurface) {
            if (state.ready.value && state.wantsPlayback && !state.player.isPlaying) {
                runCatching { state.player.start(); state.playing.value = true }
                    .onFailure { recover(state, it.message ?: "Could not resume video surface") }
            }
            return
        }
        val previous = state.surface
        val next = Surface(texture)
        state.surfaceTexture = texture
        state.surface = next
        runCatching {
            // Rebind the retained player to the newly-created TextureView surface.
            // Navigation can destroy the old view; the media player and its clock stay alive.
            state.player.setSurface(next)
            if (!sameSurface) previous?.release()
            if (state.ready.value) {
                val resumeAt = state.positionMs.value.coerceIn(0, state.durationMs.value.coerceAtLeast(0))
                if (!sameSurface && resumeAt > 0) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        state.player.seekTo(resumeAt.toLong(), MediaPlayer.SEEK_CLOSEST)
                    } else {
                        @Suppress("DEPRECATION")
                        state.player.seekTo(resumeAt)
                    }
                }
                if (state.wantsPlayback && !state.player.isPlaying) {
                    state.player.start()
                    state.playing.value = true
                }
            }
        }.onFailure {
            if (!sameSurface) runCatching { previous?.release() }
            recover(state, it.message ?: "Could not attach video surface")
        }
    }

    @Synchronized
    fun detach(uri: String, texture: SurfaceTexture) {
        val state = states[uri] ?: return
        if (state.surfaceTexture !== texture) return
        // Navigation is a temporary surface detach, not the end of playback.
        // Snapshot the real decoder position and pause before releasing the view surface.
        if (state.ready.value) runCatching {
            state.positionMs.value = state.player.currentPosition.coerceIn(0, state.durationMs.value.coerceAtLeast(0))
            if (state.player.isPlaying) state.player.pause()
            state.playing.value = false
        }
        runCatching { state.surface?.release() }
        state.surface = null
        state.surfaceTexture = null
    }

    private fun applyVolume(state: State) {
        val audible = appInForeground && !state.requestedMuted
        val volume = if (audible) state.requestedVolume.coerceIn(0f, 1f) else 0f
        runCatching { state.player.setVolume(volume, volume) }
    }

    @Synchronized
    fun activateScene(activeUris: Set<String>) {
        states.values.forEach { state ->
            if (state.uri !in activeUris) {
                if (state.ready.value) runCatching {
                    if (state.player.isPlaying) state.player.pause()
                    state.positionMs.value = state.player.currentPosition.coerceAtLeast(0)
                }
                state.playing.value = false
            } else if (state.wantsPlayback && state.ready.value) {
                runCatching {
                    if (!state.player.isPlaying) state.player.start()
                    state.playing.value = true
                }.onFailure { recover(state, it.message ?: "Scene video recovery") }
            }
        }
    }

    @Synchronized
    fun pauseForBackground() {
        appInForeground = false
        states.values.forEach(::applyVolume)
    }

    @Synchronized
    fun resumeInForeground() {
        appInForeground = true
        states.values.forEach { state ->
            applyVolume(state)
            if (state.wantsPlayback && state.ready.value) runCatching {
                if (!state.player.isPlaying) state.player.start()
                state.playing.value = true
            }.onFailure { recover(state, it.message ?: "Foreground video recovery") }
        }
    }

    @Synchronized
    fun setAutoPlay(state: State, autoPlay: Boolean) {
        state.wantsPlayback = autoPlay
        if (!state.ready.value) return
        runCatching {
            if (autoPlay && !state.player.isPlaying) state.player.start()
            else if (!autoPlay && state.player.isPlaying) state.player.pause()
            state.playing.value = autoPlay
        }.onFailure { recover(state, it.message ?: "Playback state recovery") }
    }

    @Synchronized
    fun setAudio(state: State, volume: Float, muted: Boolean) {
        state.requestedVolume = volume.coerceIn(0f, 1f)
        state.requestedMuted = muted
        applyVolume(state)
    }

    @Synchronized
    fun toggle(state: State) {
        state.wantsPlayback = !state.wantsPlayback
        if (!state.ready.value) return
        runCatching {
            if (state.wantsPlayback) state.player.start() else state.player.pause()
            state.playing.value = state.wantsPlayback
        }.onFailure { recover(state, it.message ?: "Playback control recovery") }
    }

    @Synchronized
    fun seek(state: State, positionMs: Int) {
        val target = positionMs.coerceIn(0, state.durationMs.value.coerceAtLeast(0))
        state.positionMs.value = target
        if (state.ready.value) runCatching { state.player.seekTo(target) }
            .onFailure { recover(state, it.message ?: "Seek recovery") }
    }

    @Synchronized
    fun refresh(state: State) {
        if (state.ready.value) runCatching {
            // Program/Live preview can remain mounted after the editor playback card
            // is removed. Keep the retained MediaPlayer clock advancing independently
            // of that card and recover if Android silently stopped playback.
            if (state.wantsPlayback && state.surface?.isValid == true && !state.player.isPlaying) {
                state.player.start()
            }
            state.positionMs.value = state.player.currentPosition.coerceIn(0, state.durationMs.value.coerceAtLeast(0))
            state.playing.value = state.player.isPlaying
        }.onFailure { recover(state, it.message ?: "Playback refresh recovery") }
    }
}

@Composable
private fun SceneVideoPlaybackCard(
    uri: String,
    loop: Boolean,
    autoPlay: Boolean,
    volume: Float,
    muted: Boolean,
    onVolumeChange: (Float) -> Unit,
    onMuteChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    // The bar must drive the same player that the preview uses for the selected mode,
    // otherwise it shows a clock nobody is playing (frozen bar, pause does nothing).
    val prefs = remember { context.getSharedPreferences("streamforge_studio", 0) }
    var mode by remember { mutableStateOf(prefs.getString("video_preview_mode", "decode") ?: "decode") }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
            if (key == "video_preview_mode") mode = shared.getString(key, "decode") ?: "decode"
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val hardware = mode == "hardware"
    val decodeState = remember(uri, hardware) { if (hardware) null else SceneVideoPlayback.get(context, uri, loop, autoPlay) }
    val hardwareState = remember(uri, hardware) { if (hardware) HardwareScenePlayback.get(context, uri, loop, autoPlay) else null }
    LaunchedEffect(decodeState, autoPlay) { decodeState?.let { SceneVideoPlayback.setAutoPlay(it, autoPlay) } }
    LaunchedEffect(decodeState, volume, muted) { decodeState?.let { SceneVideoPlayback.setAudio(it, volume, muted) } }
    LaunchedEffect(hardwareState, volume, muted, loop) {
        hardwareState?.let { HardwareScenePlayback.setCardAudio(it, loop, volume, muted) }
    }
    LaunchedEffect(decodeState, hardwareState) {
        while (isActive) {
            decodeState?.let { SceneVideoPlayback.refresh(it) }
            hardwareState?.let { HardwareScenePlayback.refresh(it) }
            delay(200L)
        }
    }
    val ready = decodeState?.ready?.value ?: hardwareState?.ready?.value ?: false
    val playing = decodeState?.playing?.value ?: hardwareState?.playing?.value ?: false
    val positionMs = decodeState?.positionMs?.value ?: hardwareState?.positionMs?.value ?: 0
    val durationMs = decodeState?.durationMs?.value ?: hardwareState?.durationMs?.value ?: 0
    fun seekTo(value: Int) {
        decodeState?.let { SceneVideoPlayback.seek(it, value) }
        hardwareState?.let { HardwareScenePlayback.seek(it, value) }
    }
    fun togglePlay() {
        decodeState?.let { SceneVideoPlayback.toggle(it) }
        hardwareState?.let { HardwareScenePlayback.toggle(it) }
    }
    Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(6.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 4.dp, vertical = 1.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            // Line 1: timeline and play/pause.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.height(19.dp)) {
                Text(formatSceneVideoTime(positionMs), color = CastDooPalette.Text, fontSize = 8.sp)
                Slider(
                    value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat().coerceAtLeast(1f)),
                    onValueChange = { seekTo(it.toInt()) },
                    valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                    enabled = ready,
                    modifier = Modifier.weight(1f).height(13.dp)
                )
                Text(formatSceneVideoTime(durationMs), color = CastDooPalette.Muted, fontSize = 8.sp)
                androidx.compose.material3.IconButton(
                    onClick = { togglePlay() },
                    enabled = ready,
                    modifier = Modifier.size(19.dp)
                ) {
                    Text(if (playing) "Ⅱ" else "▶", color = CastDooPalette.Text, fontSize = 11.sp)
                }
            }
            // Line 2: mute and volume.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.height(17.dp)) {
                TextButton(onClick = { onMuteChange(!muted) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.height(16.dp)) {
                    Text(if (muted) "MUTE" else "SOUND", fontSize = 7.sp, maxLines = 1)
                }
                Slider(value = volume, onValueChange = onVolumeChange, enabled = !muted, modifier = Modifier.weight(1f).height(12.dp), valueRange = 0f..1f)
                Text("${(volume * 100).toInt()}%", color = CastDooPalette.Muted, fontSize = 7.sp)
            }
        }
    }
}

private fun formatSceneVideoTime(milliseconds: Int): String {
    val totalSeconds = (milliseconds.coerceAtLeast(0) / 1000)
    return String.format(java.util.Locale.US, "%d:%02d", totalSeconds / 60, totalSeconds % 60)
}


@Composable
fun SceneCompositionPreview(
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    forceDecode: Boolean = false,
    editorMode: Boolean = false,
    outputAspectRatio: Float = 16f / 9f
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { SceneVideoPlayback.resumeInForeground(); HardwareScenePlayback.resumeInForeground() }
                Lifecycle.Event.ON_STOP -> { SceneVideoPlayback.pauseForBackground(); HardwareScenePlayback.pauseForBackground() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            // Removing a preview composable is not the same as app backgrounding.
            // Keep the active player running; the lifecycle observer handles real background mute.
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    val prefs = remember { context.getSharedPreferences("streamforge_studio", 0) }
    var savedScenes by remember { mutableStateOf(decodeSceneList(prefs.getString("scenes", "") ?: "")) }
    var activeIndex by remember { mutableIntStateOf(prefs.getInt("active_scene", 0)) }
    var previewMode by remember { mutableStateOf(prefs.getString("video_preview_mode", "decode") ?: "decode") }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
            if (key == "scenes" || key == "active_scene") {
                savedScenes = decodeSceneList(shared.getString("scenes", "") ?: "")
                activeIndex = shared.getInt("active_scene", 0)
            }
            if (key == "video_preview_mode") {
                previewMode = shared.getString("video_preview_mode", "decode") ?: "decode"
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val renderMode = if (editorMode) "editor" else if (forceDecode) "decode" else previewMode
    val scene = savedScenes.getOrNull(activeIndex) ?: savedScenes.firstOrNull() ?: sceneDefaults().first()
    val bitmaps = remember(scene.layers.map { it.id to it.text }) {
        scene.layers.filter { (it.kind == "image" || it.kind == "gif") && it.text.isNotBlank() }.mapNotNull { item ->
            runCatching { context.contentResolver.openInputStream(Uri.parse(item.text))?.use { BitmapFactory.decodeStream(it) } }
                .getOrNull()?.let { item.id to it }
        }.toMap()
    }
    val videoFrames = remember { androidx.compose.runtime.mutableStateMapOf<Long, Bitmap>() }
    val videoErrors = remember { androidx.compose.runtime.mutableStateMapOf<Long, String>() }
    val videoSources = remember(editorMode, scene.layers.filter { it.kind == "video" }.map { it.id to (it.text to (it.loop to it.fps)) }) {
        if (editorMode) emptyList() else scene.layers.filter { it.kind == "video" && it.visible && it.text.isNotBlank() }
            // Keep two simultaneous native decoders as a safe mobile baseline.
            // Extra video layers remain in the scene and can still be edited.
            .take(2)
            .map { Triple(it.id, it.text, Triple(it.loop, it.fps, Triple(it.autoPlay, it.soundVolume to it.soundMuted, Unit))) }
    }
    // The retained native player is the persistent playback clock in both modes.
    // Frame-decode preview samples this clock instead of restarting at zero on navigation.
    val videoPlayers = remember(videoSources) {
        videoSources.associate { (id, uriString, settings) ->
            val player = SceneVideoPlayback.get(context, uriString, settings.first, settings.third.first && renderMode != "hardware")
            SceneVideoPlayback.setAutoPlay(player, settings.third.first && renderMode != "hardware")
            SceneVideoPlayback.setAudio(player, if (renderMode == "hardware") 0f else settings.third.second.first, settings.third.second.second || renderMode == "hardware")
            id to player
        }
    }
    // Keep the retained native player clock fresh even while its TextureView is temporarily
    // detached by page navigation. The player itself is held by SceneVideoPlayback.
    LaunchedEffect(videoPlayers, renderMode, videoSources) {
        while (isActive) {
            videoSources.forEach { source -> videoPlayers[source.first]?.let { state ->
                val hardwareActive = renderMode == "hardware"
                SceneVideoPlayback.setAutoPlay(state, source.third.third.first && !hardwareActive)
                SceneVideoPlayback.setAudio(
                    state,
                    if (hardwareActive) 0f else source.third.third.second.first,
                    source.third.third.second.second || hardwareActive
                )
                if (!hardwareActive) SceneVideoPlayback.refresh(state)
            } }
            delay(100L)
        }
    }
    // Decode mode remains available as a compatibility preview. Hardware mode below uses
    // the actual MediaPlayer output surface instead of repeatedly extracting still frames.
    val previewClockEpoch = remember(videoSources) { SystemClock.elapsedRealtime() }
    LaunchedEffect(videoSources, renderMode) {
        if (renderMode == "hardware") {
            videoFrames.values.toList().forEach { if (!it.isRecycled) it.recycle() }
            videoFrames.clear()
        } else {
        val sources = videoSources.mapNotNull { (id, uriString, settings) ->
            runCatching {
                val retriever = MediaMetadataRetriever()
                retriever.setDataSource(context, Uri.parse(uriString))
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.coerceAtLeast(1L) ?: 1L
                Triple(id, retriever, Pair(duration, settings))
            }.getOrNull()
        }
        try {
            while (isActive && sources.isNotEmpty()) {
                val now = SystemClock.elapsedRealtime()
                val frames = withContext(Dispatchers.IO) {
                    sources.mapNotNull { (id, retriever, settings) ->
                        val duration = settings.first
                        val autoPlay = settings.second.third.first
                        val loop = settings.second.first
                        val elapsed = if (autoPlay) (now - previewClockEpoch).coerceAtLeast(0L) else 0L
                        val rawPosition = if (loop && duration > 0L) elapsed % duration else elapsed.coerceAtMost((duration - 1L).coerceAtLeast(0L))
                        val timeMs = rawPosition.coerceIn(0L, (duration - 1L).coerceAtLeast(0L))
                        // Program Preview is a small thumbnail surface. Never decode the
                        // source at its native resolution (large 4K clips can exhaust heap).
                        runCatching {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                                retriever.getScaledFrameAtTime(
                                    timeMs * 1000L,
                                    MediaMetadataRetriever.OPTION_CLOSEST,
                                    960,
                                    540
                                )
                            } else {
                                retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                                    ?.let { full ->
                                        Bitmap.createScaledBitmap(
                                            full,
                                            960,
                                            (full.height * (960f / full.width)).toInt().coerceAtLeast(1),
                                            true
                                        ).also { if (it !== full && !full.isRecycled) full.recycle() }
                                    }
                            }
                        }.getOrNull()?.let { id to it }
                    }
                }
                frames.forEach { (id, frame) ->
                    val previous = videoFrames.put(id, frame)
                    if (previous !== frame && previous?.isRecycled == false) previous.recycle()
                }
                // A steady 30 FPS decode loop keeps the clip moving independently
                // of the native video surface and avoids 4K-sized bitmap churn.
                delay(33L)
            }
        } finally {
            sources.forEach { runCatching { it.second.release() } }
            videoFrames.values.toList().forEach { if (!it.isRecycled) it.recycle() }
            videoFrames.clear()
        }
        }
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        BoxWithConstraints(modifier.fillMaxWidth().aspectRatio(outputAspectRatio.coerceIn(0.45f, 2.4f)).background(Color.Black)) {
            val previewWidth = maxWidth
            val previewHeight = maxHeight
            val brandmarkTransition = rememberInfiniteTransition(label = "CastDoo brandmark")
            val brandmarkSweep by brandmarkTransition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "CastDoo colour swipe"
            )
            Canvas(Modifier.matchParentSize()) {
        drawRect(CastDooPalette.Ink)
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            }
            scene.layers.filter { it.visible && it.kind != "camera" && it.kind != "website" }.forEach { item ->
                val rect = RectF(item.x * size.width, item.y * size.height,
                    (item.x + item.width) * size.width, (item.y + item.height) * size.height)
                native.save()
                native.rotate(item.rotation, rect.centerX(), rect.centerY())
                paint.alpha = (item.opacity.coerceIn(0f, 1f) * 255).toInt()
                when (item.kind) {
                    "background" -> {
                        paint.style = Paint.Style.FILL
                        paint.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, android.graphics.Color.rgb(13, 15, 17), android.graphics.Color.rgb(53, 29, 21), Shader.TileMode.CLAMP)
                        native.drawRect(rect, paint)
                        paint.shader = null
                        paint.color = android.graphics.Color.argb(55, 255, 106, 53)
                        native.drawCircle(rect.right * .82f, rect.top + rect.height() * .22f, rect.height() * .22f, paint)
                    }
                    "frame" -> {
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = (rect.width() * .008f).coerceIn(3f, 10f)
                        paint.color = android.graphics.Color.rgb(255, 106, 53)
                        native.drawRoundRect(rect, 24f, 24f, paint)
                        paint.strokeWidth = (rect.width() * .0025f).coerceIn(1.5f, 4f)
                        paint.color = android.graphics.Color.rgb(255, 190, 145)
                        val corner = rect.width() * .10f
                        native.drawLine(rect.left, rect.top + corner, rect.left, rect.top, paint)
                        native.drawLine(rect.left, rect.top, rect.left + corner, rect.top, paint)
                        native.drawLine(rect.right - corner, rect.bottom, rect.right, rect.bottom, paint)
                        native.drawLine(rect.right, rect.bottom, rect.right, rect.bottom - corner, paint)
                        paint.style = Paint.Style.FILL
                    }
                    "screen" -> {
                        paint.style = Paint.Style.FILL
                        paint.color = android.graphics.Color.rgb(30, 37, 41)
                        native.drawRoundRect(rect, 12f, 12f, paint)
                        paint.color = android.graphics.Color.rgb(255, 134, 89)
                        paint.textSize = (rect.height() * .15f).coerceIn(20f, 54f)
                        val title = "DISPLAY CAPTURE"
                        native.drawText(title, rect.centerX() - paint.measureText(title) / 2f, rect.centerY() - 5f, paint)
                        paint.color = android.graphics.Color.LTGRAY
                        paint.textSize = (rect.height() * .065f).coerceIn(12f, 24f)
                        val hint = "Your gameplay, camera and other sources will appear here."
                        native.drawText(hint, rect.centerX() - paint.measureText(hint) / 2f, rect.centerY() + 26f, paint)
                    }
                    "text", "timer" -> {
                        paint.style = Paint.Style.FILL
                        paint.color = runCatching { android.graphics.Color.parseColor(item.textColor) }.getOrDefault(android.graphics.Color.WHITE)
                        paint.typeface = android.graphics.Typeface.create(item.fontFamily, android.graphics.Typeface.BOLD)
                        paint.textSize = ((rect.height() * .58f).coerceIn(12f, 48f) * item.fontSizeScale.coerceIn(.5f, 2f))
                        val shown = if (item.kind == "timer") {
                            val seconds = (System.currentTimeMillis() / 1000L) % 3600L
                            String.format(java.util.Locale.US, "%02d:%02d", seconds / 60L, seconds % 60L)
                        } else item.text.take(40)
                        native.drawText(shown, rect.left + 5f, rect.centerY(), paint)
                    }
                    "image", "gif" -> bitmaps[item.id]?.let { bitmap ->
                        val src = android.graphics.Rect(
                            (bitmap.width * item.cropLeft).toInt().coerceIn(0, bitmap.width - 1),
                            (bitmap.height * item.cropTop).toInt().coerceIn(0, bitmap.height - 1),
                            (bitmap.width * item.cropRight).toInt().coerceIn(1, bitmap.width),
                            (bitmap.height * item.cropBottom).toInt().coerceIn(1, bitmap.height)
                        )
                        paint.style = Paint.Style.FILL
                        native.drawBitmap(bitmap, src, rect, paint)
                    }
                    "video" -> if (renderMode != "hardware") {
                        val decoded = videoFrames[item.id]?.takeIf { !it.isRecycled }
                        if (decoded != null) {
                            val src = android.graphics.Rect(
                                (decoded.width * item.cropLeft).toInt().coerceIn(0, decoded.width - 1),
                                (decoded.height * item.cropTop).toInt().coerceIn(0, decoded.height - 1),
                                (decoded.width * item.cropRight).toInt().coerceIn(1, decoded.width),
                                (decoded.height * item.cropBottom).toInt().coerceIn(1, decoded.height)
                            )
                            paint.style = Paint.Style.FILL
                            native.drawBitmap(decoded, src, rect, paint)
                        } else {
                            paint.style = Paint.Style.FILL
                            paint.color = android.graphics.Color.rgb(31, 39, 49)
                            native.drawRoundRect(rect, 10f, 10f, paint)
                            paint.style = Paint.Style.STROKE
                            paint.strokeWidth = (rect.width() * .012f).coerceIn(2f, 4f)
                            paint.color = android.graphics.Color.rgb(255, 134, 89)
                            native.drawRoundRect(rect, 10f, 10f, paint)
                            paint.style = Paint.Style.FILL
                            paint.color = android.graphics.Color.WHITE
                            paint.textSize = (rect.height() * .14f).coerceIn(10f, 18f)
                            val label = item.name.ifBlank { "VIDEO" }.take(34)
                            native.drawText(label, rect.left + 8f, rect.centerY(), paint)
                        }
                    }
                }
                native.restore()
            }
        }
            }
            if (renderMode == "hardware" && !editorMode) {
                scene.layers.filter { it.visible && it.kind == "video" && it.text.isNotBlank() }.forEach { item ->
                    key(item.id, item.text) {
                        HardwareVideoPreview(
                            uriString = item.text,
                            loop = item.loop,
                            autoPlay = item.autoPlay,
                            volume = item.soundVolume,
                            muted = item.soundMuted,
                            modifier = Modifier
                                .offset(x = previewWidth * item.x, y = previewHeight * item.y)
                                .size(width = previewWidth * item.width, height = previewHeight * item.height)
                                .graphicsLayer(rotationZ = item.rotation, alpha = item.opacity.coerceIn(0f, 1f))
                        )
                    }
                }
            }
            scene.layers.filter { it.visible && it.kind == "website" && it.text.isNotBlank() }.forEach { item ->
                key(item.id, item.text) {
                    WebsiteLayerPreview(
                        url = item.text,
                        modifier = Modifier
                            .offset(x = previewWidth * item.x, y = previewHeight * item.y)
                            .size(width = previewWidth * item.width, height = previewHeight * item.height)
                            .graphicsLayer(rotationZ = item.rotation, alpha = item.opacity.coerceIn(0f, 1f))
                    )
                }
            }
            scene.layers.filter { it.visible && it.kind == "camera" }.forEach { item ->
                key(item.id) {
                    CameraLayerPreview(
                        lensFacing = item.cameraFacing,
                        modifier = Modifier
                            .offset(x = previewWidth * item.x, y = previewHeight * item.y)
                            .size(width = previewWidth * item.width, height = previewHeight * item.height)
                            .graphicsLayer(rotationZ = item.rotation, alpha = item.opacity.coerceIn(0f, 1f))
                    )
                }
            }
            // Draw last in the preview stack so it stays above cameras, websites,
            // hardware video surfaces and every user-created scene layer.
            Canvas(Modifier.matchParentSize()) {
                drawIntoCanvas { canvas ->
                    CastDooBrandmarkRenderer.draw(
                        canvas.nativeCanvas, size.width, size.height, brandmarkSweep
                    )
                }
            }
        }
    }
}

@Composable
private fun WebsiteLayerPreview(url: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val normalizedUrl = remember(url) {
        val trimmed = url.trim()
        when {
            trimmed.startsWith("https://", true) || trimmed.startsWith("http://", true) -> trimmed
            trimmed.isNotBlank() -> "https://$trimmed"
            else -> "about:blank"
        }
    }
    val webViewRef = remember { mutableStateOf<android.webkit.WebView?>(null) }
    AndroidView(
        modifier = modifier.background(Color.Black),
        factory = { viewContext ->
            android.webkit.WebView(viewContext).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadsImagesAutomatically = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.textZoom = 100
                settings.mediaPlaybackRequiresUserGesture = false
                webViewClient = android.webkit.WebViewClient()
                webViewRef.value = this
                loadUrl(normalizedUrl)
            }
        },
        update = { view ->
            webViewRef.value = view
            if (view.tag != normalizedUrl) {
                view.tag = normalizedUrl
                view.loadUrl(normalizedUrl)
            }
        }
    )
    DisposableEffect(Unit) {
        onDispose {
            webViewRef.value?.apply {
                stopLoading()
                loadUrl("about:blank")
                removeAllViews()
                destroy()
            }
            webViewRef.value = null
        }
    }
}

private object HardwareScenePlayback {
    class State(val uri: String, val player: ExoPlayer) {
        val ready = mutableStateOf(false)
        val playing = mutableStateOf(false)
        val positionMs = mutableIntStateOf(0)
        val durationMs = mutableIntStateOf(0)
        val error = mutableStateOf<String?>(null)
        var wantsPlayback: Boolean = true
        var attached: Boolean = false
        var textureView: TextureView? = null
    }

    private val states = mutableMapOf<String, State>()

    @Synchronized
    fun get(context: android.content.Context, uri: String, loop: Boolean, autoPlay: Boolean): State {
        states[uri]?.let { state ->
            state.wantsPlayback = autoPlay
            state.player.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            if (!state.attached) state.player.playWhenReady = false
            return state
        }
        val player = ExoPlayer.Builder(context.applicationContext).build()
        val state = State(uri, player)
        state.wantsPlayback = autoPlay
        player.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                state.ready.value = playbackState == Player.STATE_READY
                state.durationMs.value = player.duration.takeIf { it > 0L }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: 0
                state.positionMs.value = player.currentPosition.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                if (playbackState == Player.STATE_ENDED) state.playing.value = false
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                state.playing.value = isPlaying
                state.positionMs.value = player.currentPosition.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                state.error.value = error.errorCodeName
                state.ready.value = false
                state.playing.value = false
            }
        })
        player.setMediaItem(MediaItem.fromUri(Uri.parse(uri)))
        player.volume = 1f
        player.prepare()
        player.playWhenReady = autoPlay
        states[uri] = state
        return state
    }

    @Synchronized
    fun update(state: State, loop: Boolean, autoPlay: Boolean, volume: Float, muted: Boolean) {
        state.wantsPlayback = autoPlay
        state.player.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        state.player.volume = if (muted) 0f else volume.coerceIn(0f, 1f)
        state.player.playWhenReady = state.attached && autoPlay
    }

    @Synchronized
    fun attach(state: State, view: TextureView) {
        if (state.textureView !== view) {
            state.textureView = view
            state.player.setVideoTextureView(view)
        }
        state.attached = true
        state.player.playWhenReady = state.wantsPlayback
    }

    @Synchronized
    fun detach(state: State, view: TextureView) {
        if (state.textureView !== view) return
        state.positionMs.value = state.player.currentPosition.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        state.wantsPlayback = state.player.playWhenReady || state.player.isPlaying || state.wantsPlayback
        state.attached = false
        state.player.clearVideoTextureView(view)
        state.textureView = null
        state.player.playWhenReady = false
        state.playing.value = false
    }

    @Synchronized
    fun toggle(state: State) {
        state.wantsPlayback = !state.wantsPlayback
        // The scene editor card has no video surface, so playback must not depend on attachment.
        state.player.playWhenReady = state.wantsPlayback
        state.playing.value = state.wantsPlayback && state.player.playbackState == Player.STATE_READY
    }

    @Synchronized
    fun setCardAudio(state: State, loop: Boolean, volume: Float, muted: Boolean) {
        state.player.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        state.player.volume = if (muted) 0f else volume.coerceIn(0f, 1f)
    }

    @Synchronized
    fun seek(state: State, positionMs: Int) {
        state.positionMs.value = positionMs.coerceAtLeast(0)
        state.player.seekTo(state.positionMs.value.toLong())
    }

    @Synchronized
    fun refresh(state: State) {
        state.positionMs.value = state.player.currentPosition.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        state.durationMs.value = state.player.duration.takeIf { it > 0L }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: 0
        state.playing.value = state.player.isPlaying
    }

    @Synchronized
    fun pauseForBackground() {
        states.values.forEach { state ->
            state.wantsPlayback = state.player.playWhenReady || state.player.isPlaying || state.wantsPlayback
            state.player.playWhenReady = false
        }
    }

    @Synchronized
    fun resumeInForeground() {
        states.values.filter { it.attached && it.wantsPlayback }.forEach { it.player.playWhenReady = true }
    }
}

@Composable
private fun HardwareVideoPreview(
    uriString: String, loop: Boolean, autoPlay: Boolean, volume: Float, muted: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state = remember(uriString) { HardwareScenePlayback.get(context, uriString, loop, autoPlay) }
    LaunchedEffect(state, autoPlay, volume, muted, loop) {
        HardwareScenePlayback.update(state, loop, autoPlay, volume, muted)
        while (isActive) {
            HardwareScenePlayback.refresh(state)
            delay(100L)
        }
    }
    Box(modifier.background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                TextureView(viewContext).apply {
                    isOpaque = false
                    HardwareScenePlayback.attach(state, this)
                }
            },
            update = { view -> HardwareScenePlayback.attach(state, view) },
            onRelease = { view -> HardwareScenePlayback.detach(state, view) }
        )
        state.error.value?.let { Text(it, color = Color.White, fontSize = 9.sp, modifier = Modifier.align(Alignment.Center)) }
    }
}

@Composable
private fun SceneVideoPlaybackModeSelector() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("streamforge_studio", 0) }
    var mode by remember { mutableStateOf(prefs.getString("video_preview_mode", "decode") ?: "decode") }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
            if (key == "video_preview_mode") mode = shared.getString(key, "decode") ?: "decode"
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Video preview", color = CastDooPalette.Muted, fontSize = 9.sp, modifier = Modifier.weight(1f))
        FilterChip(
            selected = mode == "decode",
            onClick = { mode = "decode"; prefs.edit().putString("video_preview_mode", "decode").apply() },
            label = { Text("Decode", fontSize = 11.sp) }
        )
        FilterChip(
            selected = mode == "hardware",
            onClick = { mode = "hardware"; prefs.edit().putString("video_preview_mode", "hardware").apply() },
            label = { Text("Hardware", fontSize = 11.sp) }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SceneStudio(
    outputAspectRatio: Float = 16f / 9f,
    selectedAspect: String = "16:9",
    onAspectChange: (String) -> Unit = {},
    previewReady: Boolean,
    isStreaming: Boolean,
    onPreparePreview: () -> Unit,
    onStopStudioPreview: () -> Unit,
    onChangeCaptureSource: () -> Unit,
    onApplyScene: (Int, String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("streamforge_studio", 0) }
    val scenes = remember {
        mutableStateListOf<SceneModel>().apply {
            val loaded = decodeSceneList(prefs.getString("scenes", "") ?: "")
            val needsMigration = prefs.getInt("scene_layout_version", 0) < 2
            val needsDisplayCaptureRename = prefs.getInt("scene_layout_version", 0) < 4
            val needsVideoFpsMigration = prefs.getInt("video_fps_mode_version", 0) < 1
            val resetLegacyDefaults = prefs.getInt("scene_layout_version", 0) < 3 && loaded.map { it.name } == listOf("Starting Soon", "Gameplay", "BRB", "Ending")
            val normalized = if (needsMigration || needsDisplayCaptureRename || needsVideoFpsMigration) loaded.map { savedScene ->
                savedScene.copy(layers = savedScene.layers.map { savedLayer ->
                    when {
                        savedLayer.kind == "video" && needsVideoFpsMigration -> savedLayer.copy(fps = 0)
                        needsMigration && savedLayer.kind == "screen" -> savedLayer.copy(x = 0f, y = 0f, width = 1f, height = 1f)
                        needsDisplayCaptureRename && savedLayer.kind == "screen" && savedLayer.name.equals("Game capture", true) -> savedLayer.copy(name = "Display Capture")
                        needsMigration && savedLayer.kind == "text" -> savedLayer.copy(width = .42f, height = .16f)
                        needsMigration && savedLayer.kind == "camera" -> savedLayer.copy(width = .30f, height = .24f)
                        needsMigration && savedLayer.kind == "image" -> savedLayer.copy(width = .34f, height = .34f)
                        else -> savedLayer
                    }
                })
            } else loaded
            addAll(if (resetLegacyDefaults) sceneDefaults() else normalized)
            if (needsMigration || needsDisplayCaptureRename || resetLegacyDefaults) prefs.edit().putInt("scene_layout_version", 4).apply()
            if (needsVideoFpsMigration) prefs.edit().putInt("video_fps_mode_version", 1).apply()
            if (prefs.getInt("video_preview_mode_default_version", 0) < 1) {
                prefs.edit().putString("video_preview_mode", "decode").putInt("video_preview_mode_default_version", 1).apply()
            }
        }
    }
    var active by remember { mutableIntStateOf(prefs.getInt("active_scene", 0)) }
    var selected by remember { mutableLongStateOf(-1L) }
    var addDialog by remember { mutableStateOf(false) }
    var websiteDialog by remember { mutableStateOf(false) }
    var websiteUrl by remember { mutableStateOf("https://") }
    var editingWebsiteLayerId by remember { mutableStateOf<Long?>(null) }
    var assetsDialog by remember { mutableStateOf(false) }
    var renameDialog by remember { mutableStateOf(false) }
    var renameLayerDialog by remember { mutableStateOf(false) }
    var transformDialog by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var sourceMessage by remember { mutableStateOf("") }
    var canvasWidth by remember { mutableFloatStateOf(1f) }
    var canvasHeight by remember { mutableFloatStateOf(1f) }
    var showMoreSettings by remember { mutableStateOf(false) }
    var showGrid by remember { mutableStateOf(prefs.getBoolean("scene_grid", false)) }
    var showSafeArea by remember { mutableStateOf(prefs.getBoolean("scene_safe_area", false)) }
    var snapEnabled by remember { mutableStateOf(prefs.getBoolean("scene_snap", true)) }
    var deleteSceneDialog by remember { mutableStateOf(false) }
    var resetGraphicsConfirm by remember { mutableStateOf(false) }
    var guideX by remember { mutableStateOf<Float?>(null) }
    var guideY by remember { mutableStateOf<Float?>(null) }
    val history = remember { UndoStack<SceneSnapshot>(50) }
    var historyVersion by remember { mutableIntStateOf(0) }
    var historyBaseline by remember { mutableStateOf<SceneSnapshot?>(null) }
    fun currentSnapshot(): SceneSnapshot {
        val i = active.coerceIn(0, scenes.lastIndex)
        return SceneSnapshot(scenes.toList(), i, i)
    }
    fun replaceScenes(list: List<SceneModel>) {
        scenes.clear()
        scenes.addAll(list)
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val idx = active.coerceIn(0, scenes.lastIndex)
            val current = scenes[idx]
            val mime = context.contentResolver.getType(uri).orEmpty()
            val kind = if (mime.equals("image/gif", true)) "gif" else "image"
            val layer = SceneLayer(System.nanoTime(), "${kind.uppercase()} ${current.layers.count { it.kind == kind } + 1}", kind, uri.toString(), .12f, .12f, .34f, .34f)
            scenes[idx] = current.copy(layers = current.layers + layer)
            selected = layer.id
        }
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val idx = active.coerceIn(0, scenes.lastIndex)
            val current = scenes[idx]
            val fallbackName = "Video ${current.layers.count { it.kind == "video" } + 1}"
            val sourceName = runCatching {
                context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0)?.substringBeforeLast('.', cursor.getString(0))?.takeIf { it.isNotBlank() } else null
                }
            }.getOrNull() ?: fallbackName
            val layer = SceneLayer(System.nanoTime(), sourceName, "video", uri.toString(), .12f, .12f, .42f, .32f, fps = 0)
            scenes[idx] = current.copy(layers = current.layers + layer)
            selected = layer.id
        }
    }

    val index = active.coerceIn(0, scenes.lastIndex)
    val scene = scenes[index]
    val latestApplyScene = rememberUpdatedState(onApplyScene)
    // Observe the complete serialized scene list. This catches every nested layer
    // edit/reorder/add/delete and sends the exact same snapshot to the live renderer.
    // A single collector also avoids races between async preference writes and service intents.
    LaunchedEffect(Unit) {
        snapshotFlow { active.coerceIn(0, scenes.lastIndex) to encodeSceneList(scenes) }
            .distinctUntilChanged()
            .collect { (sceneIndex, sceneJson) ->
                val currentScenes = decodeSceneList(sceneJson)
                val currentScene = currentScenes.getOrNull(sceneIndex)
                SceneVideoPlayback.activateScene(currentScene?.layers?.filter { it.kind == "video" }?.map { it.text }?.toSet().orEmpty())
                prefs.edit()
                    .putString("scenes", sceneJson)
                    .putInt("active_scene", sceneIndex)
                    .commit()
                latestApplyScene.value(sceneIndex, sceneJson)
            }
    }
    // Undo history: edits are grouped (a drag = one step) by waiting for the scene list to settle.
    LaunchedEffect(Unit) {
        historyBaseline = currentSnapshot()
        snapshotFlow { currentSnapshot() }
            .distinctUntilChanged()
            .collectLatest { snap ->
                delay(350)
                val before = historyBaseline
                if (before != null && before.scenes != snap.scenes) {
                    history.commit(before, snap)
                    historyVersion++
                }
                historyBaseline = snap
            }
    }
    LaunchedEffect(guideX, guideY) {
        if (guideX != null || guideY != null) CastDooFeedback.perform(context, CastDooCue.Tap)
    }
    val canUndo = historyVersion >= 0 && history.canUndo()
    val canRedo = historyVersion >= 0 && history.canRedo()
    val layer = scene.layers.firstOrNull { it.id == selected }

    fun restoreSnapshot(target: SceneSnapshot) {
        replaceScenes(target.scenes)
        active = target.active.coerceIn(0, scenes.lastIndex)
        selected = NO_SELECTION
        historyBaseline = target
        historyVersion++
    }
    fun undoEdit() {
        val previous = history.undo(currentSnapshot()) ?: return
        restoreSnapshot(previous)
        CastDooFeedback.perform(context, CastDooCue.Toggle)
    }
    fun redoEdit() {
        val next = history.redo(currentSnapshot()) ?: return
        restoreSnapshot(next)
        CastDooFeedback.perform(context, CastDooCue.Toggle)
    }

    fun updateLayer(id: Long, transform: (SceneLayer) -> SceneLayer) {
        val current = scenes[index]
        scenes[index] = current.copy(layers = current.layers.map { if (it.id == id) transform(it) else it })
    }
    val latestScene = rememberUpdatedState(scene)
    val latestSnap = rememberUpdatedState(snapEnabled)
    val latestUpdateLayer = rememberUpdatedState<(Long, (SceneLayer) -> SceneLayer) -> Unit>({ id, transform -> updateLayer(id, transform) })

    fun addSource(kind: String, websiteAddress: String = "") {
        if (kind == "image" || kind == "gif") { imagePicker.launch(arrayOf("image/*")); return }
        if (kind == "video") { videoPicker.launch(arrayOf("video/*")); return }
        val current = scenes[index]
        if (!canAddLayer(current.layers)) {
            sourceMessage = "This scene already has the maximum of $MAX_LAYERS layers."
            CastDooFeedback.perform(context, CastDooCue.Warning)
            return
        }
        if (kind == "screen" && current.layers.any { it.kind == "screen" }) {
            selected = current.layers.first { it.kind == "screen" }.id
            sourceMessage = "This scene already has Display Capture. Unlock it before moving or resizing."
            return
        }
        val count = current.layers.count { it.kind == kind } + 1
        val item = SceneLayer(
            System.nanoTime(),
            when (kind) { "text" -> "Text ${count}"; "camera" -> "Camera ${count}"; "timer" -> "Timer ${count}"; else -> "Display Capture" },
            kind,
            if (kind == "text") "YOUR TEXT" else if (kind == "timer") "00:00" else if (kind == "website") websiteAddress.trim().let { if (it.startsWith("http://", true) || it.startsWith("https://", true)) it else "https://$it" } else "",
            if (kind == "screen") 0f else .08f,
            if (kind == "screen") 0f else .08f,
            when (kind) { "screen" -> 1f; "text" -> .42f; "camera" -> .30f; "website" -> .82f; "timer" -> .22f; "video" -> .42f; else -> .34f },
            when (kind) { "screen" -> 1f; "text" -> .16f; "camera" -> .24f; "website" -> .46f; "timer" -> .12f; "video" -> .32f; else -> .34f },
            locked = kind == "screen", cameraFacing = "front"
        )
        sourceMessage = ""
        scenes[index] = current.copy(layers = current.layers + item)
        selected = item.id
    }

    fun addPreset(sceneName: String, title: String, subtitle: String) {
        if (!canAddScene(scenes.toList())) {
            sourceMessage = "Scene limit reached ($MAX_SCENES)."
            assetsDialog = false
            return
        }
        val stamp = System.nanoTime()
        val presetLayers = listOfNotNull(
            if (sceneName == "Neon Border") null else SceneLayer(stamp, "Gradient background", "background", sceneName, 0f, 0f, 1f, 1f, locked = true),
            SceneLayer(stamp + 1, "Neon frame", "frame", "", .025f, .04f, .95f, .92f),
            SceneLayer(stamp + 2, "Main title", "text", title, .10f, .40f, .80f, .16f),
            SceneLayer(stamp + 3, "Subtitle", "text", subtitle, .14f, .57f, .72f, .10f)
        )
        scenes.add(SceneModel(stamp, sceneName, presetLayers))
        active = scenes.lastIndex
        selected = -1L
        assetsDialog = false
        sourceMessage = "Free overlay pack added. Import your own background or GIF from Add source."
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Output aspect", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text(selectedAspect, color = CastDooPalette.Muted, fontSize = 11.sp)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("16:9", "9:16", "1:1", "4:5", "5:4", "4:3", "3:2", "2:3", "3:4", "21:9").forEach { ratio ->
                    FilterChip(
                        selected = selectedAspect == ratio,
                        enabled = !isStreaming && !previewReady,
                        onClick = { onAspectChange(ratio) },
                        label = { Text(ratio, fontSize = 10.sp) }
                    )
                }
            }
            if (isStreaming || previewReady) Text("Stop the active session or preview to change output format.", color = CastDooPalette.Muted, fontSize = 10.sp)
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Source", color = CastDooPalette.Muted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                Box(Modifier.fillMaxWidth(.82f).align(Alignment.CenterHorizontally)) {
                    StudioPreviewSurface(
                        outputAspectRatio = 16f / 9f,
                        previewReady = previewReady,
                        isStreaming = isStreaming,
                        sourceMonitorOnly = true,
                        onPrepare = onPreparePreview,
                        onStop = onStopStudioPreview,
                        onChangeSource = onChangeCaptureSource,
                        compact = true
                    )
                }
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Scene editor", color = CastDooPalette.Muted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    if (scene.layers.any { it.kind == "video" }) SceneVideoPlaybackModeSelector()
                    TextButton(onClick = { undoEdit() }, enabled = canUndo, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(24.dp)) {
                        Text("Undo", fontSize = 11.sp)
                    }
                    TextButton(onClick = { redoEdit() }, enabled = canRedo, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(24.dp)) {
                        Text("Redo", fontSize = 11.sp)
                    }
                    TextButton(onClick = { showMoreSettings = !showMoreSettings }, contentPadding = PaddingValues(horizontal = 3.dp, vertical = 0.dp), modifier = Modifier.height(18.dp)) {
                        Text("⋯", fontSize = 10.sp)
                    }
                }
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val canvasRatio = outputAspectRatio.coerceIn(0.45f, 2.4f)
                            val canvasContainerWidth = minOf(maxWidth * .82f, 320.dp * canvasRatio)
                            Surface(color = CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.width(canvasContainerWidth).align(Alignment.Center)) {
                            Column(Modifier.padding(3.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Box(Modifier.fillMaxWidth().aspectRatio(canvasRatio).background(CastDooPalette.Ink)) {
                                    SceneCompositionPreview(Modifier.fillMaxSize(), editorMode = true, outputAspectRatio = outputAspectRatio)
                                    Canvas(
                                        Modifier.fillMaxSize()
                                            .pointerInput(index) {
                                            detectTapGestures { point ->
                                                val hit = latestScene.value.layers.asReversed().firstOrNull { item ->
                                                    !item.locked && item.visible &&
                                                        point.x >= item.x * size.width &&
                                                        point.x <= (item.x + item.width) * size.width &&
                                                        point.y >= item.y * size.height &&
                                                        point.y <= (item.y + item.height) * size.height
                                                }
                                                selected = hit?.id ?: -1L
                                            }
                                        }
                                        .pointerInput(index) {
                                            awaitEachGesture {
                                                val down = awaitFirstDown(requireUnconsumed = false)
                                                val target = latestScene.value.layers.asReversed().firstOrNull { item ->
                                                    !item.locked && item.visible &&
                                                        down.position.x >= item.x * size.width &&
                                                        down.position.x <= (item.x + item.width) * size.width &&
                                                        down.position.y >= item.y * size.height &&
                                                        down.position.y <= (item.y + item.height) * size.height
                                                }
                                                if (target != null) {
                                                    selected = target.id
                                                    val left = target.x * size.width
                                                    val top = target.y * size.height
                                                    val right = (target.x + target.width) * size.width
                                                    val bottom = (target.y + target.height) * size.height
                                                    val edgeTouch = 38f
                                                    val resizeLeft = abs(down.position.x - left) < edgeTouch
                                                    val resizeRight = abs(down.position.x - right) < edgeTouch
                                                    val resizeTop = abs(down.position.y - top) < edgeTouch
                                                    val resizeBottom = abs(down.position.y - bottom) < edgeTouch
                                                    val resizeX = resizeLeft || resizeRight
                                                    val resizeY = resizeTop || resizeBottom
                                                    val resizeWithOneFinger = resizeX || resizeY
                                                    var previousCentroid = down.position
                                                    var previousDistance = 0f
                                                    var previousAngle = 0f
                                                    var rawX = target.x
                                                    var rawY = target.y
                                                    do {
                                                        val event = awaitPointerEvent()
                                                        val activePointers = event.changes.filter { it.pressed }
                                                        if (activePointers.isNotEmpty()) {
                                                            event.changes.filter { it.pressed }.forEach { it.consume() }
                                                            val centroid = androidx.compose.ui.geometry.Offset(
                                                                activePointers.map { it.position.x }.average().toFloat(),
                                                                activePointers.map { it.position.y }.average().toFloat()
                                                            )
                                                            if (activePointers.size == 1) {
                                                                val delta = centroid - previousCentroid
                                                                latestUpdateLayer.value(target.id) { current ->
                                                                    if (resizeWithOneFinger) {
                                                                        val dx = if (resizeX) delta.x / size.width else 0f
                                                                        val dy = if (resizeY) delta.y / size.height else 0f
                                                                        var newLeft = current.x + if (resizeLeft) dx else 0f
                                                                        var newRight = current.x + current.width + if (resizeRight) dx else 0f
                                                                        var newTop = current.y + if (resizeTop) dy else 0f
                                                                        var newBottom = current.y + current.height + if (resizeBottom) dy else 0f
                                                                        newLeft = newLeft.coerceIn(0f, (newRight - .06f).coerceAtLeast(0f))
                                                                        newRight = newRight.coerceIn((newLeft + .06f).coerceAtMost(1f), 1f)
                                                                        newTop = newTop.coerceIn(0f, (newBottom - .05f).coerceAtLeast(0f))
                                                                        newBottom = newBottom.coerceIn((newTop + .05f).coerceAtMost(1f), 1f)
                                                                        current.copy(x = newLeft, y = newTop, width = newRight - newLeft, height = newBottom - newTop)
                                                                    } else {
                                                                        rawX = (rawX + delta.x / size.width).coerceIn(0f, (1f - current.width).coerceAtLeast(0f))
                                                                        rawY = (rawY + delta.y / size.height).coerceIn(0f, (1f - current.height).coerceAtLeast(0f))
                                                                        val snapped = if (latestSnap.value) {
                                                                            snapMove(rawX, rawY, current.width, current.height, latestScene.value.layers.filter { it.id != current.id })
                                                                        } else SnapResult(rawX, rawY, null, null)
                                                                        guideX = snapped.guideX
                                                                        guideY = snapped.guideY
                                                                        current.copy(x = snapped.x, y = snapped.y)
                                                                    }
                                                                }
                                                                previousDistance = 0f
                                                            } else {
                                                                val p1 = activePointers[0].position
                                                                val p2 = activePointers[1].position
                                                                val dx = p2.x - p1.x
                                                                val dy = p2.y - p1.y
                                                                val distance = sqrt(dx * dx + dy * dy)
                                                                val angle = atan2(dy, dx)
                                                                if (previousDistance > 0f) {
                                                                    val zoom = (distance / previousDistance).coerceIn(.85f, 1.15f)
                                                                    val rotationDelta = Math.toDegrees((angle - previousAngle).toDouble()).toFloat()
                                                                    val pan = centroid - previousCentroid
                                                                    latestUpdateLayer.value(target.id) { current ->
                                                                        val width = (current.width * zoom).coerceIn(.06f, 1f)
                                                                        val height = (current.height * zoom).coerceIn(.05f, 1f)
                                                                        val centerX = current.x + current.width / 2f + pan.x / size.width
                                                                        val centerY = current.y + current.height / 2f + pan.y / size.height
                                                                        current.copy(
                                                                            width = width,
                                                                            height = height,
                                                                            x = (centerX - width / 2f).coerceIn(0f, 1f - width),
                                                                            y = (centerY - height / 2f).coerceIn(0f, 1f - height),
                                                                            rotation = (current.rotation + rotationDelta).coerceIn(-180f, 180f)
                                                                        )
                                                                    }
                                                                }
                                                                previousDistance = distance
                                                                previousAngle = angle
                                                            }
                                                            previousCentroid = centroid
                                                            event.changes.forEach { it.consume() }
                                                        } else {
                                                            previousDistance = 0f
                                                        }
                                                    } while (event.changes.any { it.pressed })
                                                    guideX = null
                                                    guideY = null
                                                }
                                            }
                                        }
                                    ) {
                                        canvasWidth = size.width
                                        canvasHeight = size.height
                                        if (showGrid) {
                                            val gridColor = Color.White.copy(alpha = .30f)
                                            for (i in 1..2) {
                                                drawLine(color = gridColor, start = androidx.compose.ui.geometry.Offset(size.width * i / 3f, 0f), end = androidx.compose.ui.geometry.Offset(size.width * i / 3f, size.height), strokeWidth = 1.5f)
                                                drawLine(color = gridColor, start = androidx.compose.ui.geometry.Offset(0f, size.height * i / 3f), end = androidx.compose.ui.geometry.Offset(size.width, size.height * i / 3f), strokeWidth = 1.5f)
                                            }
                                        }
                                        if (showSafeArea) {
                                            drawRect(
                                                color = Color(0xFFF5B544).copy(alpha = .8f),
                                                topLeft = androidx.compose.ui.geometry.Offset(size.width * .05f, size.height * .05f),
                                                size = androidx.compose.ui.geometry.Size(size.width * .9f, size.height * .9f),
                                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f)
                                            )
                                        }
                                        guideX?.let { gx ->
                                            drawLine(color = CastDooPalette.AccentPink, start = androidx.compose.ui.geometry.Offset(size.width * gx, 0f), end = androidx.compose.ui.geometry.Offset(size.width * gx, size.height), strokeWidth = 2.5f)
                                        }
                                        guideY?.let { gy ->
                                            drawLine(color = CastDooPalette.AccentPink, start = androidx.compose.ui.geometry.Offset(0f, size.height * gy), end = androidx.compose.ui.geometry.Offset(size.width, size.height * gy), strokeWidth = 2.5f)
                                        }
                                        val item = scene.layers.firstOrNull { it.id == selected && it.visible }
                                        if (item != null) {
                                            drawIntoCanvas { canvas ->
                                                val native = canvas.nativeCanvas
                                                val left = item.x * size.width
                                                val top = item.y * size.height
                                                val rect = RectF(left, top, left + size.width * item.width, top + size.height * item.height)
                                                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                                    style = Paint.Style.STROKE
                                                    strokeWidth = 3f
                                                    color = android.graphics.Color.CYAN
                                                }
                                                native.save()
                                                native.rotate(item.rotation, rect.centerX(), rect.centerY())
                                                native.drawRoundRect(rect, 8f, 8f, paint)
                                                if (!item.locked) {
                                                    paint.style = Paint.Style.FILL
                                                    val handle = 36f
                                                    listOf(
                                                        rect.left to rect.top, rect.centerX() to rect.top, rect.right to rect.top,
                                                        rect.left to rect.centerY(), rect.right to rect.centerY(),
                                                        rect.left to rect.bottom, rect.centerX() to rect.bottom, rect.right to rect.bottom
                                                    ).forEach { (x, y) ->
                                                        paint.color = android.graphics.Color.WHITE
                                                        native.drawCircle(x, y, handle / 2f, paint)
                                                        paint.color = android.graphics.Color.rgb(20, 35, 55)
                                                        native.drawCircle(x, y, 3f, paint)
                                                    }
                                                }
                                                native.restore()
                                            }
                                        }
                                    }
                                }
                                if (sourceMessage.isNotBlank()) Text(sourceMessage, color = CastDooPalette.AccentAlt, fontSize = 10.sp)
                                if (scene.layers.isEmpty()) Text("Your gameplay, camera and other sources will appear here. Add a source to build this scene.", color = CastDooPalette.AccentAlt, fontSize = 11.sp)
                            }
                            }
                        }
            }
        }

        // The two preview surfaces above remain pinned. Only this lower workspace scrolls.
        Column(
            Modifier.weight(1f).fillMaxWidth().heightIn(min = 0.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
        if (showMoreSettings) {
            Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(9.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                    Text("Canvas tools", color = CastDooPalette.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = snapEnabled, onClick = {
                            snapEnabled = !snapEnabled; prefs.edit().putBoolean("scene_snap", snapEnabled).apply()
                            CastDooFeedback.perform(context, CastDooCue.Toggle)
                        }, label = { Text("Snap guides", fontSize = 11.sp) })
                        FilterChip(selected = showGrid, onClick = {
                            showGrid = !showGrid; prefs.edit().putBoolean("scene_grid", showGrid).apply()
                            CastDooFeedback.perform(context, CastDooCue.Toggle)
                        }, label = { Text("Grid", fontSize = 11.sp) })
                        FilterChip(selected = showSafeArea, onClick = {
                            showSafeArea = !showSafeArea; prefs.edit().putBoolean("scene_safe_area", showSafeArea).apply()
                            CastDooFeedback.perform(context, CastDooCue.Toggle)
                        }, label = { Text("Safe area", fontSize = 11.sp) })
                    }
                    OutlinedButton(
                        onClick = { resetGraphicsConfirm = true },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) { Text("Reset all graphics", fontSize = 11.sp, color = CastDooPalette.Danger) }
                    Text("Drag a layer near an edge or centre and it snaps with a pink guide. Safe area keeps titles inside what every screen shows.", color = CastDooPalette.Muted, fontSize = 11.sp)
                }
            }
        }
        val selectedVideo = scene.layers.firstOrNull { it.id == selected && it.kind == "video" }
        if (selectedVideo != null) {
            SceneVideoPlaybackCard(uri = selectedVideo.text, loop = selectedVideo.loop, autoPlay = selectedVideo.autoPlay, volume = selectedVideo.soundVolume, muted = selectedVideo.soundMuted,
                onVolumeChange = { value -> updateLayer(selectedVideo.id) { it.copy(soundVolume = value) } },
                onMuteChange = { value -> updateLayer(selectedVideo.id) { it.copy(soundMuted = value) } })
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            scenes.forEachIndexed { i, item ->
                val chipColor by androidx.compose.animation.animateColorAsState(
                    if (i == index) CastDooPalette.Accent else CastDooPalette.Surface,
                    androidx.compose.animation.core.tween(180), label = "scene-chip"
                )
                Surface(
                    color = chipColor,
                    shape = RoundedCornerShape(50),
                    onClick = { active = i; selected = NO_SELECTION; CastDooFeedback.perform(context, CastDooCue.Select) }
                ) {
                    Text(item.name, color = if (i == index) CastDooPalette.LightSurface else CastDooPalette.Text,
                        fontSize = 12.sp, fontWeight = if (i == index) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
            Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(50), onClick = {
                if (canAddScene(scenes.toList())) {
                    replaceScenes(appendScene(scenes.toList(), SceneModel(SceneIds.next(), "Scene ${scenes.size + 1}", emptyList())))
                    active = scenes.lastIndex; selected = NO_SELECTION
                    CastDooFeedback.perform(context, CastDooCue.Success)
                } else {
                    sourceMessage = "Scene limit reached ($MAX_SCENES)."
                    CastDooFeedback.perform(context, CastDooCue.Warning)
                }
            }) { Text("+", color = CastDooPalette.Accent, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.Top
        ) {
            Surface(
                color = CastDooPalette.Surface, shape = RoundedCornerShape(11.dp),
                modifier = Modifier.weight(1f).height(176.dp)
            ) {
                Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Layers", color = CastDooPalette.Text, fontSize = 12.sp, maxLines = 1, softWrap = false, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { assetsDialog = true }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) { Text("Assets", fontSize = 11.sp) }
                        TextButton(onClick = { addDialog = true }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) { Text("+ Add", fontSize = 11.sp) }
                    }
                    {
                        val displayedLayers = scene.layers.asReversed()
                        LazyColumn(
                            modifier = Modifier.weight(1f, fill = false),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            item(key = "castdoo-permanent-brandmark") {
                                Surface(
                                    color = if (selected == CASTDOO_BRAND_LAYER_ID) CastDooPalette.DangerSurface else CastDooPalette.Surface,
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { selected = CASTDOO_BRAND_LAYER_ID }
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text("✦", color = Color(0xFF398BFF), fontSize = 16.sp)
                                        Column(Modifier.weight(1f)) {
                                            Text("CastDoo branding", color = CastDooPalette.Text, fontSize = 11.sp, maxLines = 1)
                                            Text("Always visible · Animated", color = CastDooPalette.Success, fontSize = 10.sp, maxLines = 1)
                                        }
                                        Text("🔒", fontSize = 14.sp)
                                    }
                                }
                            }
                            if (displayedLayers.isEmpty()) {
                                item(key = "castdoo-empty-custom-layers") {
                                    Text("No custom layers yet", color = CastDooPalette.Muted, fontSize = 11.sp)
                                }
                            }
                            items(displayedLayers, key = { it.id }) { item ->
                                var reorderDrag by remember(item.id) { mutableFloatStateOf(0f) }
                                Surface(
                                    color = if (item.id == selected) CastDooPalette.DangerSurface else CastDooPalette.Surface,
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                        .animateItem()
                                        .pointerInput(item.id, scene.layers) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = { selected = item.id; reorderDrag = 0f },
                                                onDragEnd = { reorderDrag = 0f },
                                                onDragCancel = { reorderDrag = 0f },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    reorderDrag += dragAmount.y
                                                    val threshold = 30.dp.toPx()
                                                    if (abs(reorderDrag) >= threshold) {
                                                        val currentDisplay = scenes[index].layers.asReversed().toMutableList()
                                                        val from = currentDisplay.indexOfFirst { it.id == item.id }
                                                        val to = (from + if (reorderDrag > 0f) 1 else -1).coerceIn(0, currentDisplay.lastIndex)
                                                        if (from >= 0 && from != to) {
                                                            val moving = currentDisplay.removeAt(from)
                                                            currentDisplay.add(to, moving)
                                                            scenes[index] = scenes[index].copy(layers = currentDisplay.asReversed())
                                                        }
                                                        reorderDrag = 0f
                                                    }
                                                }
                                            )
                                        },
                                    onClick = { selected = item.id }
                                ) {
                                    Row(Modifier.padding(horizontal = 5.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("⠿", color = CastDooPalette.Accent, fontSize = 17.sp)
                                        Column(Modifier.weight(1f)) {
                                            Text(item.name, color = CastDooPalette.Text, fontSize = 11.sp, maxLines = 1, softWrap = false)
                                            Text(if (item.visible) "Visible" else "Hidden", color = if (item.visible) CastDooPalette.Success else CastDooPalette.Muted, fontSize = 11.sp)
                                        }
                                        TextButton(onClick = { CastDooFeedback.perform(context, CastDooCue.Toggle); updateLayer(item.id) { it.copy(visible = !it.visible) } },
                                            contentPadding = PaddingValues(0.dp), modifier = Modifier.size(30.dp)) {
                                            Text(if (item.visible) "👁️" else "🙈", fontSize = 15.sp)
                                        }
                                        TextButton(onClick = {
                                            val locking = !item.locked
                                            CastDooFeedback.perform(context, CastDooCue.Toggle)
                                            updateLayer(item.id) { it.copy(locked = locking) }
                                            if (locking) selected = item.id
                                        }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(30.dp)) {
                                            Text(if (item.locked) "🔒" else "🔓", fontSize = 15.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Surface(
                color = CastDooPalette.Surface, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(176.dp)
            ) {
            Column(
                Modifier.fillMaxSize().padding(5.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text("Layer settings", color = CastDooPalette.Text, fontSize = 12.sp, maxLines = 1, softWrap = false, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                if (selected == CASTDOO_BRAND_LAYER_ID) {
                    Text("CastDoo branding", color = CastDooPalette.Accent, fontSize = 11.sp, maxLines = 1)
                    Text(
                        "Permanent brand layer. It stays above every scene layer and appears in Studio preview, live output and recordings.",
                        color = CastDooPalette.Muted, fontSize = 11.sp
                    )
                    Text("Locked by CastDoo · Cannot hide, move, edit or delete", color = CastDooPalette.Success, fontSize = 10.sp)
                    Text("Colour swipe animation is always on.", color = CastDooPalette.Muted, fontSize = 10.sp)
                } else if (layer == null) {
                    Text("Select a layer to edit its main controls.", color = CastDooPalette.Muted, fontSize = 11.sp)
                } else {
                    Text(layer.name, color = CastDooPalette.Accent, fontSize = 11.sp, maxLines = 1)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("Graphic size", color = CastDooPalette.Muted, fontSize = 10.sp, modifier = Modifier.weight(1f))
                        OutlinedButton(
                            onClick = { updateLayer(layer.id) { scaleLayer(it, .9f) } },
                            enabled = !layer.locked,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(28.dp)
                        ) { Text("−", fontSize = 16.sp) }
                        Text("${(layer.width * 100).toInt()}%", color = CastDooPalette.Text, fontSize = 10.sp)
                        OutlinedButton(
                            onClick = { updateLayer(layer.id) { scaleLayer(it, 1.1f) } },
                            enabled = !layer.locked,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(28.dp)
                        ) { Text("+", fontSize = 16.sp) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        OutlinedButton(
                            onClick = { draft = layer.name; renameLayerDialog = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(30.dp)
                        ) { Text("Rename", fontSize = 11.sp) }
                        OutlinedButton(
                            onClick = {
                                CastDooFeedback.perform(context, CastDooCue.Warning)
                                val remaining = deleteLayer(scenes[index].layers, layer.id)
                                scenes[index] = scenes[index].copy(layers = remaining)
                                selected = fixSelection(remaining, selected)
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(30.dp)
                        ) { Text("Delete", fontSize = 11.sp) }
                        OutlinedButton(
                            onClick = {
                                val (updated, newId) = duplicateLayer(scenes[index].layers, layer.id)
                                if (newId != null) {
                                    scenes[index] = scenes[index].copy(layers = updated)
                                    selected = newId
                                    CastDooFeedback.perform(context, CastDooCue.Success)
                                } else {
                                    sourceMessage = "This scene already has the maximum of $MAX_LAYERS layers."
                                    CastDooFeedback.perform(context, CastDooCue.Warning)
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(30.dp)
                        ) { Text("Duplicate", fontSize = 11.sp) }
                    }
                    Text("Stack order", color = CastDooPalette.Muted, fontSize = 11.sp)
                    listOf(
                        listOf("To back" to LayerOrder.Back, "Down" to LayerOrder.Backward),
                        listOf("Up" to LayerOrder.Forward, "To front" to LayerOrder.Front)
                    ).forEach { rowItems ->
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            rowItems.forEach { (label, order) ->
                                OutlinedButton(
                                    onClick = {
                                        CastDooFeedback.perform(context, CastDooCue.Select)
                                        scenes[index] = scenes[index].copy(layers = reorderLayer(scenes[index].layers, layer.id, order))
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                    modifier = Modifier.weight(1f).height(30.dp)
                                ) { Text(label, fontSize = 11.sp, maxLines = 1) }
                            }
                        }
                    }
                    Text("Align", color = CastDooPalette.Muted, fontSize = 11.sp)
                    listOf(
                        listOf("Left" to Align.Left, "Centre" to Align.CenterH, "Right" to Align.Right),
                        listOf("Top" to Align.Top, "Middle" to Align.CenterV, "Bottom" to Align.Bottom)
                    ).forEach { rowItems ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            rowItems.forEach { (label, align) ->
                                OutlinedButton(
                                    onClick = {
                                        CastDooFeedback.perform(context, CastDooCue.Select)
                                        updateLayer(layer.id) { alignLayer(it, align) }
                                    },
                                    enabled = !layer.locked,
                                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 2.dp),
                                    modifier = Modifier.weight(1f).height(30.dp)
                                ) { Text(label, fontSize = 11.sp, maxLines = 1) }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        OutlinedButton(
                            onClick = { CastDooFeedback.perform(context, CastDooCue.Select); updateLayer(layer.id) { rotateLayer90(it) } },
                            enabled = !layer.locked,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            modifier = Modifier.weight(1f).height(30.dp)
                        ) { Text("Rotate 90°", fontSize = 11.sp, maxLines = 1) }
                        OutlinedButton(
                            onClick = { CastDooFeedback.perform(context, CastDooCue.Select); updateLayer(layer.id) { resetGraphicSettings(it) } },
                            enabled = !layer.locked,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            modifier = Modifier.weight(1f).height(30.dp)
                        ) { Text("Reset settings", fontSize = 10.sp, maxLines = 1) }
                    }
                    if (layer.kind == "text" || layer.kind == "timer") {
                        OutlinedTextField(
                            value = layer.text, enabled = !layer.locked && layer.kind == "text",
                            onValueChange = { value -> updateLayer(layer.id) { it.copy(text = value) } },
                            label = { Text(if (layer.kind == "timer") "Timer label" else "Text", maxLines = 1) },
                            modifier = Modifier.fillMaxWidth(), singleLine = true
                        )
                    }
                    if (layer.kind == "video") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Auto play", color = CastDooPalette.Text, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Switch(checked = layer.autoPlay, enabled = !layer.locked, onCheckedChange = { value -> updateLayer(layer.id) { it.copy(autoPlay = value) } })
                        }
                    }
                    if (layer.kind == "website") {
                        OutlinedButton(
                            onClick = { editingWebsiteLayerId = layer.id; websiteUrl = layer.text; websiteDialog = true },
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) { Text("Change website URL", fontSize = 11.sp) }
                        Text("Website runs inside the scene preview.", color = CastDooPalette.Muted, fontSize = 8.sp)
                    }
                    if (layer.kind == "camera") {
                        Text("Camera", color = CastDooPalette.Muted, fontSize = 11.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            listOf("back" to "BACK", "front" to "FRONT").forEach { (facing, label) ->
                                FilterChip(
                                    selected = layer.cameraFacing == facing,
                                    onClick = { updateLayer(layer.id) { it.copy(cameraFacing = facing) } },
                                    enabled = !layer.locked,
                                    label = { Text(label, fontSize = 8.sp) }
                                )
                            }
                        }
                        Text("Live phone camera preview", color = CastDooPalette.Muted, fontSize = 8.sp)
                    }

                    if (layer.kind == "image" || layer.kind == "gif" || layer.kind == "video") {
                        OutlinedButton(
                            onClick = { if (layer.kind == "video") videoPicker.launch(arrayOf("video/*")) else imagePicker.launch(arrayOf("image/*")) },
                            enabled = !layer.locked, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 5.dp, vertical = 2.dp)
                        ) { Text("Replace media", fontSize = 11.sp) }
                    }
                    if (layer.kind == "video") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Loop", color = CastDooPalette.Text, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Switch(checked = layer.loop, enabled = !layer.locked, onCheckedChange = { value -> updateLayer(layer.id) { it.copy(loop = value) } })
                        }
                    }
                    if (layer.kind == "image" || layer.kind == "gif" || layer.kind == "video") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Chroma key", color = CastDooPalette.Text, fontSize = 11.sp)
                                Text("Remove a solid background color", color = CastDooPalette.Muted, fontSize = 9.sp)
                            }
                            Switch(checked = layer.chromaKeyEnabled, enabled = !layer.locked, onCheckedChange = { value -> updateLayer(layer.id) { it.copy(chromaKeyEnabled = value) } })
                        }
                        if (layer.chromaKeyEnabled) {
                            OutlinedTextField(
                                value = layer.chromaKeyColor,
                                onValueChange = { value -> updateLayer(layer.id) { it.copy(chromaKeyColor = value.filter { ch -> ch.isLetterOrDigit() || ch == '#' }.take(7)) } },
                                enabled = !layer.locked,
                                label = { Text("Key color · HEX") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text("Key strength · ${(layer.chromaKeyThreshold * 100).toInt()}%", color = CastDooPalette.Muted, fontSize = 10.sp)
                            Slider(value = layer.chromaKeyThreshold, onValueChange = { value -> updateLayer(layer.id) { it.copy(chromaKeyThreshold = value) } }, valueRange = .05f..0.65f, enabled = !layer.locked)
                            Text("Works best with evenly lit green, blue or magenta backgrounds.", color = CastDooPalette.Muted, fontSize = 9.sp)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        OutlinedButton(onClick = { transformDialog = true }, enabled = !layer.locked, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 5.dp, vertical = 3.dp)) {
                            Text("Size & position", fontSize = 11.sp)
                        }
                        OutlinedButton(onClick = { updateLayer(layer.id) { it.copy(locked = !it.locked) } }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 5.dp, vertical = 3.dp)) {
                            Text(if (layer.locked) "Unlock" else "Lock", fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        }
        if (showMoreSettings) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                OutlinedButton(onClick = { draft = scene.name; renameDialog = true }, modifier = Modifier.weight(1f)) { Text("Rename") }
                OutlinedButton(onClick = {
                    val result = duplicateScene(scenes.toList(), index)
                    if (result.scenes.size > scenes.size) {
                        replaceScenes(result.scenes); active = result.index; selected = NO_SELECTION
                        CastDooFeedback.perform(context, CastDooCue.Success)
                    } else {
                        sourceMessage = "Scene limit reached ($MAX_SCENES)."
                        CastDooFeedback.perform(context, CastDooCue.Warning)
                    }
                }, modifier = Modifier.weight(1f)) { Text("Duplicate") }
                OutlinedButton(onClick = { deleteSceneDialog = true }, enabled = scenes.size > 1, modifier = Modifier.weight(1f)) { Text("Delete") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                OutlinedButton(onClick = {
                    val moved = moveScene(scenes.toList(), index, index - 1, active)
                    replaceScenes(moved.scenes); active = moved.index
                    CastDooFeedback.perform(context, CastDooCue.Select)
                }, enabled = index > 0, modifier = Modifier.weight(1f)) { Text("Move left") }
                OutlinedButton(onClick = {
                    val moved = moveScene(scenes.toList(), index, index + 1, active)
                    replaceScenes(moved.scenes); active = moved.index
                    CastDooFeedback.perform(context, CastDooCue.Select)
                }, enabled = index < scenes.lastIndex, modifier = Modifier.weight(1f)) { Text("Move right") }
            }
        }
        }
    }

    if (transformDialog && layer != null) AlertDialog(
        onDismissRequest = { transformDialog = false },
        title = { Text("Size & position · ${layer.name}") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("WIDTH · ${(layer.width * 100).toInt()}%", color = CastDooPalette.Text, fontSize = 11.sp)
                Slider(value = layer.width, onValueChange = { v -> updateLayer(layer.id) { it.copy(width = v.coerceIn(.08f, 1f), x = it.x.coerceAtMost(1f - v)) } }, valueRange = .08f..1f)
                Text("HEIGHT · ${(layer.height * 100).toInt()}%", color = CastDooPalette.Text, fontSize = 11.sp)
                Slider(value = layer.height, onValueChange = { v -> updateLayer(layer.id) { it.copy(height = v.coerceIn(.05f, 1f), y = it.y.coerceAtMost(1f - v)) } }, valueRange = .05f..1f)
                Text("POSITION X · ${(layer.x * 100).toInt()}%", color = CastDooPalette.Text, fontSize = 11.sp)
                Slider(value = layer.x, onValueChange = { v -> updateLayer(layer.id) { it.copy(x = v.coerceIn(0f, 1f - it.width)) } }, valueRange = 0f..(1f - layer.width).coerceAtLeast(0f))
                Text("POSITION Y · ${(layer.y * 100).toInt()}%", color = CastDooPalette.Text, fontSize = 11.sp)
                Slider(value = layer.y, onValueChange = { v -> updateLayer(layer.id) { it.copy(y = v.coerceIn(0f, 1f - it.height)) } }, valueRange = 0f..(1f - layer.height).coerceAtLeast(0f))
                Text("ROTATION · ${layer.rotation.toInt()}°", color = CastDooPalette.Text, fontSize = 11.sp)
                Slider(value = layer.rotation, onValueChange = { v -> updateLayer(layer.id) { it.copy(rotation = v) } }, valueRange = -180f..180f)
                Text("OPACITY · ${(layer.opacity * 100).toInt()}%", color = CastDooPalette.Text, fontSize = 11.sp)
                Slider(value = layer.opacity, onValueChange = { v -> updateLayer(layer.id) { it.copy(opacity = v) } }, valueRange = 0f..1f)
                if (layer.kind == "screen" || layer.kind == "video" || layer.kind == "image" || layer.kind == "gif") {
                    Text("CROP LEFT · ${(layer.cropLeft * 100).toInt()}%", color = CastDooPalette.Text, fontSize = 11.sp)
                    Slider(value = layer.cropLeft, onValueChange = { v -> updateLayer(layer.id) { it.copy(cropLeft = v.coerceIn(0f, it.cropRight - .02f)) } }, valueRange = 0f..0.95f)
                    Text("CROP TOP · ${(layer.cropTop * 100).toInt()}%", color = CastDooPalette.Text, fontSize = 11.sp)
                    Slider(value = layer.cropTop, onValueChange = { v -> updateLayer(layer.id) { it.copy(cropTop = v.coerceIn(0f, it.cropBottom - .02f)) } }, valueRange = 0f..0.95f)
                    Text("CROP RIGHT · ${(layer.cropRight * 100).toInt()}%", color = CastDooPalette.Text, fontSize = 11.sp)
                    Slider(value = layer.cropRight, onValueChange = { v -> updateLayer(layer.id) { it.copy(cropRight = v.coerceIn(it.cropLeft + .02f, 1f)) } }, valueRange = .05f..1f)
                    Text("CROP BOTTOM · ${(layer.cropBottom * 100).toInt()}%", color = CastDooPalette.Text, fontSize = 11.sp)
                    Slider(value = layer.cropBottom, onValueChange = { v -> updateLayer(layer.id) { it.copy(cropBottom = v.coerceIn(it.cropTop + .02f, 1f)) } }, valueRange = .05f..1f)
                }
            }
        },
        confirmButton = { TextButton(onClick = { transformDialog = false }) { Text("Done") } },
        containerColor = CastDooPalette.Surface, titleContentColor = CastDooPalette.Text, textContentColor = CastDooPalette.Text
    )

    if (assetsDialog) AlertDialog(
        onDismissRequest = { assetsDialog = false },
        title = { Text("Free overlay assets") },
        text = { Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Scene templates", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            SceneTemplate.values().forEach { template ->
                TextButton(onClick = {
                    assetsDialog = false
                    if (canAddScene(scenes.toList())) {
                        replaceScenes(appendScene(scenes.toList(), buildTemplate(template, scenes.toList())))
                        active = scenes.lastIndex; selected = NO_SELECTION
                        sourceMessage = "${template.label} scene added."
                        CastDooFeedback.perform(context, CastDooCue.Success)
                    } else {
                        sourceMessage = "Scene limit reached ($MAX_SCENES)."
                        CastDooFeedback.perform(context, CastDooCue.Warning)
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("${template.label} · ${template.hint}", fontSize = 12.sp) }
            }
            Text("Overlay screens and imports", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text("Built-in 16:9 screens and borders. Import images, animated GIFs or looping video overlays.", color = CastDooPalette.Muted, fontSize = 11.sp)
            TextButton(onClick = { addPreset("Starting Soon", "STREAM STARTING SOON", "Thanks for waiting · We will be live shortly") }, modifier = Modifier.fillMaxWidth()) { Text("Starting Soon screen") }
            TextButton(onClick = { addPreset("BRB", "BE RIGHT BACK", "Taking a short break · Stay tuned") }, modifier = Modifier.fillMaxWidth()) { Text("BRB screen") }
            TextButton(onClick = { addPreset("Stream Ending", "THANKS FOR WATCHING", "Like · Follow · See you next time") }, modifier = Modifier.fillMaxWidth()) { Text("Stream Ending screen") }
            TextButton(onClick = { addPreset("Neon Border", "YOUR STREAM", "Customise this title and add your own GIF") }, modifier = Modifier.fillMaxWidth()) { Text("Neon border overlay") }
            TextButton(onClick = { assetsDialog = false; imagePicker.launch(arrayOf("image/gif")) }, modifier = Modifier.fillMaxWidth()) { Text("Import animated GIF overlay") }
            TextButton(onClick = { assetsDialog = false; imagePicker.launch(arrayOf("image/png", "image/jpeg", "image/webp")) }, modifier = Modifier.fillMaxWidth()) { Text("Import image / frame") }
            TextButton(onClick = { assetsDialog = false; videoPicker.launch(arrayOf("video/mp4", "video/webm", "video/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Import video overlay") }
        } },
        confirmButton = { TextButton(onClick = { assetsDialog = false }) { Text("Close") } },
        containerColor = CastDooPalette.Surface, titleContentColor = CastDooPalette.Text, textContentColor = CastDooPalette.Text
    )

    if (addDialog) AlertDialog(
        onDismissRequest = { addDialog = false }, title = { Text("Add to this scene") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Choose what you want to place on the canvas.", color = CastDooPalette.Muted, fontSize = 11.sp)
            listOf("screen" to "Display Capture", "text" to "Text overlay", "timer" to "Live timer", "image" to "Image or animated GIF", "video" to "Video overlay", "camera" to "Phone camera (front)", "website" to "Website / browser").forEach { (kind, label) ->
                TextButton(onClick = {
                    addDialog = false
                    if (kind == "website") {
                        editingWebsiteLayerId = null
                        websiteUrl = "https://"
                        websiteDialog = true
                    } else addSource(kind)
                }, modifier = Modifier.fillMaxWidth()) { Text(label) }
            }
        } },
        confirmButton = { TextButton(onClick = { addDialog = false }) { Text("Close") } }
    )
    if (websiteDialog) AlertDialog(
        onDismissRequest = { websiteDialog = false },
        title = { Text("Open website source") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Enter the website URL to add it as a scene source.", color = CastDooPalette.Muted, fontSize = 11.sp)
                OutlinedTextField(
                    value = websiteUrl,
                    onValueChange = { websiteUrl = it },
                    label = { Text("Website URL") },
                    placeholder = { Text("https://example.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val address = websiteUrl.trim()
                    if (address.isNotBlank() && address != "https://") {
                        val normalized = if (address.startsWith("http://", true) || address.startsWith("https://", true)) address else "https://$address"
                        val editingId = editingWebsiteLayerId
                        if (editingId != null) updateLayer(editingId) { it.copy(text = normalized) }
                        else addSource("website", normalized)
                        editingWebsiteLayerId = null
                        websiteDialog = false
                    }
                },
                enabled = websiteUrl.trim().isNotBlank() && websiteUrl.trim() != "https://"
            ) { Text("Add website") }
        },
        dismissButton = { TextButton(onClick = { websiteDialog = false }) { Text("Cancel") } }
    )
    if (deleteSceneDialog) AlertDialog(
        onDismissRequest = { deleteSceneDialog = false },
        title = { Text("Delete scene?") },
        text = { Text("\"${scene.name}\" and its ${scene.layers.size} layers will be removed. You can undo this right after.") },
        confirmButton = {
            TextButton(onClick = {
                val updated = deleteScene(scenes.toList(), index)
                val newActive = indexAfterDelete(active, index, updated.size)
                replaceScenes(updated)
                active = newActive
                selected = NO_SELECTION
                deleteSceneDialog = false
                CastDooFeedback.perform(context, CastDooCue.Warning)
            }) { Text("Delete", color = CastDooPalette.Danger) }
        },
        dismissButton = { TextButton(onClick = { deleteSceneDialog = false }) { Text("Cancel") } },
        containerColor = CastDooPalette.Surface, titleContentColor = CastDooPalette.Text, textContentColor = CastDooPalette.Text
    )
    if (renameDialog) AlertDialog(
        onDismissRequest = { renameDialog = false }, title = { Text("Rename scene") },
        text = { OutlinedTextField(value = draft, onValueChange = { draft = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { if (draft.isNotBlank()) replaceScenes(renameScene(scenes.toList(), index, draft)); renameDialog = false }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { renameDialog = false }) { Text("Cancel") } }
    )
    if (renameLayerDialog && layer != null) AlertDialog(
        onDismissRequest = { renameLayerDialog = false },
        title = { Text("Rename layer") },
        text = { OutlinedTextField(value = draft, onValueChange = { draft = it.take(MAX_NAME_LENGTH) }, singleLine = true) },
        confirmButton = {
            TextButton(onClick = {
                if (draft.isNotBlank()) updateLayer(layer.id) { it.copy(name = draft.trim()) }
                renameLayerDialog = false
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { renameLayerDialog = false }) { Text("Cancel") } }
    )
    if (resetGraphicsConfirm) AlertDialog(
        onDismissRequest = { resetGraphicsConfirm = false },
        title = { Text("Reset all graphics?") },
        text = { Text("All scene graphics return to their default size, position, opacity, colour and effects. Your text, images and video sources stay in place.") },
        confirmButton = {
            TextButton(onClick = {
                replaceScenes(scenes.map { saved -> saved.copy(layers = saved.layers.map { resetGraphicSettings(it) }) })
                showGrid = false
                showSafeArea = false
                snapEnabled = true
                prefs.edit()
                    .putBoolean("scene_grid", false)
                    .putBoolean("scene_safe_area", false)
                    .putBoolean("scene_snap", true)
                    .commit()
                selected = NO_SELECTION
                resetGraphicsConfirm = false
                CastDooFeedback.perform(context, CastDooCue.Success)
            }) { Text("Reset graphics", color = CastDooPalette.Danger) }
        },
        dismissButton = { TextButton(onClick = { resetGraphicsConfirm = false }) { Text("Cancel") } },
        containerColor = CastDooPalette.Surface, titleContentColor = CastDooPalette.Text, textContentColor = CastDooPalette.Text
    )
}
