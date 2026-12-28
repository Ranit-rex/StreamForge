package app.streamforge.stream

import app.streamforge.ui.CastDooTestingAnalytics

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.PendingIntent
import android.media.MediaCodecList
import android.media.MediaMetadataRetriever
import android.app.NotificationManager
import android.app.Service
import android.graphics.Color as AndroidColor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Movie
import android.graphics.RectF
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.MediaFormat
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.PowerManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.TextureView
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.audio.MixAudioSource
import com.pedro.encoder.input.sources.audio.SilenceAudioSource
import com.pedro.encoder.input.sources.video.NoVideoSource
import com.pedro.encoder.input.sources.video.ScreenSource
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.utils.gl.AspectRatioMode
import com.pedro.library.generic.GenericStream
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import app.streamforge.ui.PartyVoiceService
import app.streamforge.ui.CastDooChatBridge
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class StreamService : Service(), ConnectChecker {
    companion object {
        const val ACTION_START_STREAM = "app.streamforge.START_STREAM"
        const val ACTION_STOP_STREAM = "app.streamforge.STOP_STREAM"
        const val ACTION_START_RECORDING = "app.streamforge.START_RECORDING"
        const val ACTION_START_LOCAL_RECORDING = "app.streamforge.START_LOCAL_RECORDING"
        const val ACTION_START_STUDIO_PREVIEW = "app.streamforge.START_STUDIO_PREVIEW"
        const val ACTION_STOP_STUDIO_PREVIEW = "app.streamforge.STOP_STUDIO_PREVIEW"
        const val ACTION_STOP_RECORDING = "app.streamforge.STOP_RECORDING"
        const val ACTION_TOGGLE_RECORDING_PAUSE = "app.streamforge.TOGGLE_RECORDING_PAUSE"
        const val ACTION_UPDATE_COLOR = "app.streamforge.UPDATE_COLOR"
        const val ACTION_APPLY_SCENE = "app.streamforge.APPLY_SCENE"
        const val EXTRA_SCENE_INDEX = "scene_index"
        const val EXTRA_SCENE_JSON = "scene_json"
        const val ACTION_PREVIEW_SURFACE_READY = "app.streamforge.PREVIEW_SURFACE_READY"
        const val ACTION_STOP_PREVIEW = "app.streamforge.STOP_PREVIEW"
        const val ACTION_CHANGE_CAPTURE_SOURCE = "app.streamforge.CHANGE_CAPTURE_SOURCE"
        const val EXTRA_PREVIEW_GENERATION = "preview_surface_generation"
        @Volatile var previewSurfaceGeneration = 0
        // Compose key for a brand-new Live preview TextureView on every session.
        val livePreviewSessionKey = MutableStateFlow(0)
        const val ACTION_TOGGLE_MIC = "app.streamforge.TOGGLE_MIC"
        const val ACTION_SET_LIVE_BITRATE = "app.streamforge.SET_LIVE_BITRATE"
        const val ACTION_UPDATE_AUDIO_MIX = "app.streamforge.UPDATE_AUDIO_MIX"
        const val EXTRA_MIC_GAIN = "audio_mic_gain"
        const val EXTRA_GAME_GAIN = "audio_game_gain"
        @Volatile var previewView: TextureView? = null
        const val EXTRA_COLOR_BRIGHTNESS = "color_brightness"
        const val EXTRA_COLOR_CONTRAST = "color_contrast"
        const val EXTRA_COLOR_SATURATION = "color_saturation"
        const val EXTRA_COLOR_SHARPNESS = "color_sharpness"
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_RESULT_DATA = "projection_result_data"
        const val EXTRA_ENDPOINT = "stream_endpoint"
        const val EXTRA_WIDTH = "stream_width"
        const val EXTRA_HEIGHT = "stream_height"
        const val EXTRA_FPS = "stream_fps"
        const val EXTRA_BITRATE = "stream_bitrate"
        private const val CHANNEL_ID = "streamforge_live"
        private const val NOTIFICATION_ID = 7401
        val debugSnapshot = MutableStateFlow("Waiting for service diagnostics")
        val status = MutableStateFlow("Ready")
        val streaming = MutableStateFlow(false)
        val recording = MutableStateFlow(false)
        val recordingPrepared = MutableStateFlow(false)
        val recordingPaused = MutableStateFlow(false)
        val studioPreviewReady = MutableStateFlow(false)
        val recordingStartedAt = MutableStateFlow(0L)
        val bitrateKbps = MutableStateFlow(0L)
        val streamResolution = MutableStateFlow("1280 × 720")
        val streamFps = MutableStateFlow(30)
        val streamStartedAt = MutableStateFlow(0L)
        val networkHealth = MutableStateFlow("Network monitoring")
        val microphoneMuted = MutableStateFlow(false)
        val microphoneGain = MutableStateFlow(1f)
        val gameAudioGain = MutableStateFlow(1f)
        val gameAudioAvailable = MutableStateFlow(false)
        val colorBrightness = MutableStateFlow(1.0f)
        val colorContrast = MutableStateFlow(1.0f)
        val colorSaturation = MutableStateFlow(1.0f)
        val colorSharpness = MutableStateFlow(0.0f)
    }

    private var stream: GenericStream? = null
    @Volatile private var previewAttachedView: TextureView? = null

    /** Records lifecycle state without exposing stream keys, tokens, or captured content. */
    private fun debug(event: String, extra: String = "") {
        val view = previewView
        val source = activeScreenSource
        val active = stream
        val runtime = Runtime.getRuntime()
        val metrics = runCatching { resources.displayMetrics }.getOrNull()
        val snapshot = listOf(
            "event=" + event,
            "status=" + status.value,
            "live=" + streaming.value,
            "recording=" + recording.value,
            "recordingPaused=" + recordingPaused.value,
            "studioPreviewReady=" + studioPreviewReady.value,
            "streamIsStreaming=" + runCatching { active?.isStreaming }.getOrNull(),
            "streamIsOnPreview=" + runCatching { active?.isOnPreview }.getOrNull(),
            "streamIsRecording=" + runCatching { active?.isRecording }.getOrNull(),
            "previewAttachedExists=" + (previewAttachedView != null),
            "previewAttachedMatchesCurrent=" + (previewAttachedView != null && previewAttachedView === view),
            "previewSurfaceGeneration=" + previewSurfaceGeneration,
            "livePreviewSessionKey=" + livePreviewSessionKey.value,
            "previewViewAvailable=" + runCatching { view?.isAvailable }.getOrNull(),
            "previewViewSize=" + (view?.width ?: 0) + "x" + (view?.height ?: 0),
            "outputSize=" + activeStreamWidth + "x" + activeStreamHeight,
            "sourceSize=" + (source?.width ?: 0) + "x" + (source?.height ?: 0),
            "sourceRotation=" + source?.rotation,
            "sourceFps=" + source?.fps,
            "projectionExists=" + (projection != null),
            "colorFilterExists=" + (colorGradingFilter != null),
            "streamResolution=" + streamResolution.value,
            "fps=" + streamFps.value,
            "bitrateKbps=" + bitrateKbps.value,
            "requestedBitrate=" + requestedVideoBitrate,
            "activeBitrate=" + activeVideoBitrate,
            "microphoneMuted=" + microphoneMuted.value,
            "gameAudioAvailable=" + gameAudioAvailable.value,
            "thermalStatus=" + thermalStatus,
            "lowRamDevice=" + lowRamDevice,
            "device=" + Build.MANUFACTURER + "/" + Build.MODEL,
            "sdk=" + Build.VERSION.SDK_INT,
            "display=" + (metrics?.widthPixels ?: 0) + "x" + (metrics?.heightPixels ?: 0) + "@" + metrics?.density,
            "heapUsedKB=" + (runtime.totalMemory() - runtime.freeMemory()) / 1024L,
            "heapMaxKB=" + runtime.maxMemory() / 1024L,
            "details=" + extra.replace("\n", " ").take(2500)
        ).joinToString(" | ")
        debugSnapshot.value = snapshot
        CastDooDebugLog.event(this, event, snapshot)
    }

    private var microphoneSource = MicrophoneSource()
    private var mixedAudioSource: MixAudioSource? = null
    // Read-only taps into RootEncoder 2.8.1's separate pre-mix PCM buffers.
    // These fields are kept by the existing com.pedro R8 rule; audio bytes are never modified.
    @Volatile private var audioMeterManager: Any? = null
    private var audioMeterMicBufferField: java.lang.reflect.Field? = null
    private var audioMeterDeviceBufferField: java.lang.reflect.Field? = null
    private val overlayAudioMeters = ArrayList<OverlayAudioMeter>()
    private var colorGradingFilter: ColorGradingFilterRender? = null
    private var projection: MediaProjection? = null
    private var activeScreenSource: ScreenSource? = null
    private var recordFile: File? = null
    @Volatile private var recordingStartRunnable: Runnable? = null
    private var requestedVideoBitrate = 4_500_000
    private var adaptiveBitrateEnabled = true
    private var activeVideoBitrate = 4_500_000
    private var lastBitrateAdjustmentAt = 0L
    private var stableNetworkSince = 0L
    private var thermalStatus = PowerManager.THERMAL_STATUS_NONE
    private val thermalListener = PowerManager.OnThermalStatusChangedListener { status ->
        thermalStatus = status
        applyThermalBitrateLimit()
    }
    private var activeStreamWidth = 1280
    private var activeStreamHeight = 720
    private var activeSceneIndex = 0
    private var lowRamDevice = false
    private val gifMovies = mutableMapOf<String, Movie>()
    private val sceneImages = mutableMapOf<String, Bitmap>()
    // Decode video frames away from the main/GL scheduling path. Only the newest
    // decoded frame is retained for each overlay so slow devices can skip frames.
    private val videoDecodeExecutor = Executors.newSingleThreadExecutor()
    private val videoDecodePending = ConcurrentHashMap.newKeySet<String>()
    private val videoDecoders = ConcurrentHashMap<String, HardwareVideoFrameDecoder>()
    private val videoStartedAt = ConcurrentHashMap<String, Long>()
    private val videoDurationMs = ConcurrentHashMap<String, Long>()
    private val videoSourceFps = ConcurrentHashMap<String, Int>()
    private val videoFrameBitmaps = ConcurrentHashMap<String, Bitmap>()
    private val videoLastFrameAt = ConcurrentHashMap<String, Long>()
    // Keep MediaCodec as the primary overlay decoder. Some Android codec
    // implementations advertise flexible YUV but stop returning Image frames
    // after the first output; in that case use timestamp-based frame extraction
    // for this overlay only, without changing the stream encoder or quality.
    private val videoFallbackRetrievers = ConcurrentHashMap<String, MediaMetadataRetriever>()
    private val videoNullFrameCounts = ConcurrentHashMap<String, Int>()
    private val videoLastPts = ConcurrentHashMap<String, Long>()
    private val videoLastPtsProgressAt = ConcurrentHashMap<String, Long>()
    // Allow one in-place hardware decoder restart before considering any alternate path.
    private val videoHardwareRestartCounts = ConcurrentHashMap<String, Int>()
    // Hardware mode plays each clip on its own real-time thread (see HardwareVideoPlayer).
    private val hardwarePlayers = ConcurrentHashMap<String, HardwareVideoPlayer>()

    private val hardwarePlayerFailedAt = ConcurrentHashMap<String, Long>()

    private fun ensureHardwarePlayer(uriString: String, loop: Boolean) {
        if (SystemClock.uptimeMillis() - (hardwarePlayerFailedAt[uriString] ?: 0L) < 3000L) return
        val existing = hardwarePlayers[uriString]
        if (existing != null) { existing.loop = loop; return }
        val player = HardwareVideoPlayer(
            this, Uri.parse(uriString), loop,
            onInfo = { duration, fps -> videoDurationMs[uriString] = duration; videoSourceFps[uriString] = fps },
            onFrame = { frame ->
                synchronized(videoFrameLock) {
                    videoFrameBitmaps.put(uriString, frame)?.let { previous ->
                        if (previous !== frame && !previous.isRecycled) previous.recycle()
                    }
                }
            },
            onFailed = { hardwarePlayerFailedAt[uriString] = SystemClock.uptimeMillis(); hardwarePlayers.remove(uriString) }
        )
        if (hardwarePlayers.putIfAbsent(uriString, player) == null) player.start()
    }

    private fun stopHardwarePlayer(uriString: String) {
        hardwarePlayers.remove(uriString)?.close()
    }
    private val videoFrameLock = Any()
    @Volatile private var requestedVideoUris: Set<String> = emptySet()
    private val gifStartedAt = mutableMapOf<String, Long>()
    private val gifFrameHandler = Handler(Looper.getMainLooper())
    private val gifFrameRunnable = object : Runnable {
        override fun run() {
            if (streaming.value || recording.value || studioPreviewReady.value) {
                applyScene(activeSceneIndex)
            }
        }
    }
    private var overlayRoot: LinearLayout? = null
    private var overlayExpanded = false
    private var overlayMicLabel: TextView? = null
    private val overlayMicTiles = ArrayList<TextView>()
    private var overlayTimerLabel: TextView? = null
    private var overlayStatsLabel: TextView? = null
    private var overlayChatText: TextView? = null
    private var overlayModeLabel: TextView? = null
    private var overlayPauseLabel: TextView? = null
    private var overlayBubbleTimer: TextView? = null
    private var overlayBubbleMode: TextView? = null
    private val overlayHandler = Handler(Looper.getMainLooper())
    private val audioMeterTicker = object : Runnable {
        override fun run() {
            if (overlayRoot == null) return
            val (micLevel, deviceLevel) = readMixAudioLevels()
            overlayAudioMeters.getOrNull(0)?.level = micLevel
            overlayAudioMeters.getOrNull(1)?.level = deviceLevel
            val voice = PartyVoiceService.state.value
            val remoteRms = voice.remoteLevel.coerceIn(0f, 1f)
            val remoteDb = if (remoteRms < 0.0008f) -60f else 20f * kotlin.math.log10(remoteRms)
            val partyMeter = ((remoteDb + 60f) / 60f).coerceIn(0f, 1f)
            overlayAudioMeters.getOrNull(2)?.level = if (voice.speakerEnabled) partyMeter else 0f
            overlayHandler.postDelayed(this, 75L)
        }
    }
    private val overlayTicker = object : Runnable {
        override fun run() {
            if (overlayRoot == null) return
            val startedAt = if (recording.value) recordingStartedAt.value else streamStartedAt.value
            val clock = if (recording.value && recordingPaused.value && recordingPauseStartedAt > 0L) recordingPauseStartedAt else System.currentTimeMillis()
            val elapsed = ((clock - startedAt).coerceAtLeast(0L) / 1000L)
            overlayTimerLabel?.text = String.format(Locale.US, "%02d:%02d:%02d", elapsed / 3600, (elapsed % 3600) / 60, elapsed % 60)
            overlayBubbleTimer?.text = String.format(Locale.US, "%02d:%02d", (elapsed % 3600) / 60, elapsed % 60)
            // Keep the floating live controls visible over CastDoo and other apps.
            overlayRoot?.visibility = View.VISIBLE
            overlayStatsLabel?.text = "${streamResolution.value}  •  ${bitrateKbps.value} kbps  •  ${streamFps.value} FPS"
            overlayModeLabel?.text = if (streaming.value && recording.value) "Live + recording" else if (recording.value) "Local recording" else "Live stream"
            overlayConnectionLabel?.text = when { streaming.value -> "Connected · ${networkHealth.value}"; recording.value -> "Local capture · ready"; else -> "Session ending" }
            overlayBubbleMode?.text = if (recording.value) "● Rec" else "● Live"
            if (recording.value) overlayPauseLabel?.text = overlayTileText(if (recordingPaused.value) "▶" else "Ⅱ", if (recordingPaused.value) "Resume" else "Pause")
            styleMicTiles()
            val recentChat = YouTubeLiveChat.messages.value.takeLast(4).joinToString("\n")
            overlayChatText?.text = if (recentChat.isBlank()) YouTubeLiveChat.connectionState.value else recentChat
            overlayPartyRefresh?.invoke()
            val widthNow = resources.displayMetrics.widthPixels
            if (widthNow != overlayLastWidth) { overlayLastWidth = widthNow; overlayRelayout?.invoke() }
            overlayHandler.postDelayed(this, 1000L)
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        overlayHandler.post { overlayRelayout?.invoke() }
        overlayHandler.postDelayed({ overlayRelayout?.invoke() }, 400L)
    }

    override fun onCreate() {
        super.onCreate()
        debug("SERVICE_ON_CREATE")
        createNotificationChannel()
        val activityManager = getSystemService(ActivityManager::class.java)
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memoryInfo)
        lowRamDevice = activityManager?.isLowRamDevice == true || (memoryInfo.totalMem in 1L..2_500_000_000L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val powerManager = getSystemService(PowerManager::class.java)
                thermalStatus = powerManager.currentThermalStatus
                powerManager.addThermalStatusListener({ command -> Handler(Looper.getMainLooper()).post(command) }, thermalListener)
            }
        }
        createStreamEngine()
        debug("STREAM_ENGINE_CREATED")
    }

    /** Build a fresh RootEncoder/GL/audio graph. Used for app startup and each new live session. */
    private fun createStreamEngine() {
        val studioPrefs = getSharedPreferences("streamforge_studio", 0)
        val audioBitrate = studioPrefs.getInt("audio_bitrate_kbps", 128).coerceIn(64, 320) * 1_000
        val audioEnhancements = studioPrefs.getBoolean("audio_enhancements", true)
        microphoneGain.value = studioPrefs.getFloat("audio_mic_gain", 1f).coerceIn(0f, 2f)
        gameAudioGain.value = studioPrefs.getFloat("audio_game_gain", 1f).coerceIn(0f, 2f)
        microphoneSource = MicrophoneSource()
        stream = GenericStream(this, this, NoVideoSource(), microphoneSource).apply {
            // Low-RAM devices render at a capped cadence to reduce CPU/GPU heat.
            getGlInterface().setForceRender(true, 33)
            prepareAudio(44_100, true, audioBitrate, echoCanceler = audioEnhancements, noiseSuppressor = audioEnhancements)
            // A smaller queue detects upload congestion sooner on mobile networks.
            getStreamClient().resizeCache(200)
            getStreamClient().setReTries(5)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent != null && intent.action in setOf(ACTION_START_STREAM, ACTION_START_STUDIO_PREVIEW, ACTION_START_LOCAL_RECORDING)) {
            val uid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
            val tier = uid?.let { app.streamforge.ui.CastDooLocalMembership.tier(this, it) } ?: "free"
            val edge = when (tier) { "max" -> 3840; "plus" -> 1920; else -> 1280 }
            val fpsLimit = when (tier) { "max" -> 90; "plus" -> 60; else -> 30 }
            val width = intent.getIntExtra(EXTRA_WIDTH, 1280)
            val height = intent.getIntExtra(EXTRA_HEIGHT, 720)
            val longest = maxOf(width, height)
            if (longest > edge) {
                fun scaled(value: Int) = ((value.toLong() * edge / longest).toInt() / 2 * 2).coerceAtLeast(320)
                intent.putExtra(EXTRA_WIDTH, scaled(width)).putExtra(EXTRA_HEIGHT, scaled(height))
            }
            intent.putExtra(EXTRA_FPS, intent.getIntExtra(EXTRA_FPS, 30).coerceAtMost(fpsLimit))
        }
        when (intent?.action) {
            ACTION_START_STREAM -> startScreenStream(intent)
            ACTION_START_STUDIO_PREVIEW -> startStudioPreview(intent)
            ACTION_CHANGE_CAPTURE_SOURCE -> changeCaptureSource(intent)
            ACTION_STOP_STUDIO_PREVIEW -> stopStudioPreview()
            ACTION_STOP_STREAM -> stopStream()
            ACTION_START_RECORDING -> startRecording()
            ACTION_START_LOCAL_RECORDING -> startLocalRecording(intent)
            ACTION_STOP_RECORDING -> stopRecording()
            ACTION_TOGGLE_RECORDING_PAUSE -> toggleRecordingPause()
            ACTION_PREVIEW_SURFACE_READY -> attachPreviewSurface(intent)
            ACTION_STOP_PREVIEW -> detachPreviewSurface(intent)
            ACTION_TOGGLE_MIC -> toggleMicrophone()
            ACTION_SET_LIVE_BITRATE -> setLiveBitrate(intent.getIntExtra(EXTRA_BITRATE, requestedVideoBitrate))
            ACTION_UPDATE_AUDIO_MIX -> updateAudioMix(
                intent.getFloatExtra(EXTRA_MIC_GAIN, microphoneGain.value),
                intent.getFloatExtra(EXTRA_GAME_GAIN, gameAudioGain.value)
            )
            ACTION_APPLY_SCENE -> applyScene(intent.getIntExtra(EXTRA_SCENE_INDEX, 0), intent.getStringExtra(EXTRA_SCENE_JSON))
            ACTION_UPDATE_COLOR -> updateColorTuning(
                intent.getFloatExtra(EXTRA_COLOR_BRIGHTNESS, colorBrightness.value),
                intent.getFloatExtra(EXTRA_COLOR_CONTRAST, colorContrast.value),
                intent.getFloatExtra(EXTRA_COLOR_SATURATION, colorSaturation.value),
                intent.getFloatExtra(EXTRA_COLOR_SHARPNESS, colorSharpness.value)
            )
        }
        return START_NOT_STICKY
    }

    private data class EncoderProfile(val width: Int, val height: Int, val fps: Int, val minBitrate: Int, val maxBitrate: Int)

    /** Resolve a supported H.264 profile; requested UI qualities are not hardware guarantees. */
    private fun resolveEncoderProfile(requestedWidth: Int, requestedHeight: Int, requestedFps: Int, requireExactResolution: Boolean = false): EncoderProfile {
        // Build candidate sizes from the requested output ratio instead of only
        // landscape presets. This keeps portrait, square and ultrawide outputs real
        // encoder dimensions rather than stretching a 16:9 stream into the preview.
        val requestedRatio = requestedWidth.toFloat() / requestedHeight.coerceAtLeast(1)
        val requestedLongEdge = maxOf(requestedWidth, requestedHeight)
        val sizes = if (requireExactResolution) {
            // Live output must never silently downgrade the resolution selected in Studio.
            // Check the exact requested dimensions against the device H.264 encoder below.
            listOf(requestedWidth to requestedHeight)
        } else {
            val edgePresets = (if (lowRamDevice) listOf(1280, 854, 640) else listOf(3840, 2560, 1920, 1280, 854, 640))
                .filter { it <= requestedLongEdge }
            edgePresets.map { longEdge ->
                val width: Int
                val height: Int
                if (requestedRatio >= 1f) {
                    width = longEdge
                    height = (longEdge / requestedRatio).toInt()
                } else {
                    height = longEdge
                    width = (longEdge * requestedRatio).toInt()
                }
                (width.coerceAtLeast(2) / 2 * 2) to (height.coerceAtLeast(2) / 2 * 2)
            }.filter { (width, height) ->
                width >= 320 && height >= 320 && width <= requestedWidth && height <= requestedHeight
            }.sortedByDescending { it.first * it.second }
        }
        val encoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
            info.isEncoder && info.supportedTypes.any { it.equals("video/avc", ignoreCase = true) }
        }
        for ((width, height) in sizes) {
            val fpsOptions = if (lowRamDevice) listOf(requestedFps, 30, 24, 15).distinct() else listOf(requestedFps, 30, 24, 15).distinct()
            for (fps in fpsOptions) {
                val caps = encoders.firstNotNullOfOrNull { info ->
                    runCatching {
                        val videoCaps = info.getCapabilitiesForType("video/avc").videoCapabilities
                        videoCaps?.takeIf { it.areSizeAndRateSupported(width, height, fps.toDouble()) }
                    }.getOrNull()
                }
                if (caps != null) return EncoderProfile(width, height, fps, caps.bitrateRange.lower, caps.bitrateRange.upper)
            }
        }
        throw IllegalStateException(if (requireExactResolution) "This device cannot encode the selected " + requestedWidth + "×" + requestedHeight + " live resolution. Choose a supported quality." else "This device has no compatible H.264 screen encoder profile")
    }

    /** Keep app-window capture dimensions in sync with Android's selected-content picker. */
    private fun createScreenSource(activeProjection: MediaProjection): ScreenSource {
        // Bind resize/visibility callbacks to the ScreenSource created for this exact
        // MediaProjection. A delayed callback from an old capture grant must never
        // resize the next session's source or change its GL output orientation.
        var callbackSource: ScreenSource? = null
        val callback = object : MediaProjection.Callback() {
            override fun onCapturedContentResize(width: Int, height: Int) {
                debug("MEDIA_PROJECTION_CONTENT_RESIZE", "width=" + width + " height=" + height)
                if (width <= 0 || height <= 0) return
                val source = callbackSource ?: return
                if (projection !== activeProjection || activeScreenSource !== source) return
                val update = runCatching {
                    // RootEncoder derives GL orientation from VideoSource.width/height.
                    // Refresh only the source owned by this projection when its app rotates.
                    val captureWidth = (width - width % 2).coerceAtLeast(2)
                    val captureHeight = (height - height % 2).coerceAtLeast(2)
                    check(source.init(captureWidth, captureHeight, source.fps, source.rotation)) {
                        "Unsupported captured app dimensions"
                    }
                    source.surfaceTexture?.setDefaultBufferSize(captureWidth, captureHeight)
                    source.resize(captureWidth, captureHeight)
                    colorGradingFilter?.setScreenSourceSize(captureWidth, captureHeight)
                    // Keep the encoder canvas fixed to the selected output aspect ratio.
                    applyOutputOrientation(activeStreamWidth, activeStreamHeight)
                }
                if (projection === activeProjection && activeScreenSource === source) {
                    status.value = update.fold(
                        onSuccess = { debug("MEDIA_PROJECTION_RESIZE_APPLIED", "source=" + width + "x" + height); "Captured app · ${width}×${height}" },
                        onFailure = { "Capture orientation update failed: ${it.message ?: "unknown"}" }
                    )
                }
            }

            override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
                debug("MEDIA_PROJECTION_VISIBILITY", "visible=" + isVisible)
                val source = callbackSource ?: return
                if (projection !== activeProjection || activeScreenSource !== source) return
                status.value = if (isVisible) {
                    "Selected app visible"
                } else {
                    "Selected app hidden · keep it visible in split-screen/PiP or choose Full display"
                }
            }
        }
        return ScreenSource(applicationContext, activeProjection, callback).also { source ->
            callbackSource = source
            activeScreenSource = source
        }
    }

    /** Keep the encoded canvas orientation tied to the selected output ratio, not phone rotation. */
    private fun applyOutputOrientation(width: Int, height: Int) {
        val orientation = if (height > width) OrientationForced.PORTRAIT else OrientationForced.LANDSCAPE
        stream?.getGlInterface()?.forceOrientation(orientation)
    }

    private fun startStudioPreview(intent: Intent) {
        debug("STUDIO_PREVIEW_START_REQUEST")
        if (streaming.value || recording.value || studioPreviewReady.value) return
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val projectionData: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        val width = intent.getIntExtra(EXTRA_WIDTH, 1280).coerceIn(320, 3840)
        val height = intent.getIntExtra(EXTRA_HEIGHT, 720).coerceIn(320, 3840)
        val fps = intent.getIntExtra(EXTRA_FPS, 30).coerceIn(15, 90)
        if (projectionData == null) {
            status.value = "Screen permission was not granted"
            stopSelf()
            return
        }
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, buildNotification("Studio preview readying…"),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            )
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, projectionData)
                ?: throw IllegalStateException("Screen capture permission was not granted")
            val profile = resolveEncoderProfile(width, height, fps)
            activeStreamWidth = profile.width
            activeStreamHeight = profile.height
            streamResolution.value = "${profile.width} × ${profile.height}"
            streamFps.value = profile.fps
            stream?.forceBt709Color(true)
            val prepared = stream?.prepareVideo(profile.width, profile.height, 4_500_000.coerceIn(profile.minBitrate, profile.maxBitrate), profile.fps, rotation = 0, recordWidth = profile.width, recordHeight = profile.height) == true
            if (!prepared) throw IllegalStateException("Could not prepare the preview encoder")
            stream?.changeVideoSource(createScreenSource(projection!!))
            // Re-apply after source initialization: changeVideoSource installs the
            // ScreenSource's native orientation config, which otherwise overrides
            // the selected output orientation and can shrink portrait capture.
            applyOutputOrientation(profile.width, profile.height)
            configureAudioMix()
            installColorFilters()
            studioPreviewReady.value = true
            status.value = "Studio preview ready · not live"
            startPreviewIfAvailable()
            applyScene(getSharedPreferences("streamforge_studio", 0).getInt("active_scene", 0))
        } catch (error: Exception) {
            studioPreviewReady.value = false
            projection?.stop()
            projection = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            status.value = "Preview failed: ${error.message ?: error.javaClass.simpleName}"
            stopSelf()
        }
    }

    private fun stopStudioPreview() {
        debug("STUDIO_PREVIEW_STOP_REQUEST")
        if (streaming.value || recording.value) return
        // Keep teardown ownership in onDestroy. Stopping the GL preview here and
        // again during release can enqueue duplicate asynchronous GL stop requests.
        previewAttachedView = null
        studioPreviewReady.value = false
        gifFrameHandler.removeCallbacks(gifFrameRunnable)
        colorGradingFilter = null
        status.value = "Preview stopped"
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startScreenStream(intent: Intent) {
        debug("LIVE_START_REQUEST")
        val endpoint = intent.getStringExtra(EXTRA_ENDPOINT).orEmpty()
        val width = intent.getIntExtra(EXTRA_WIDTH, 1280).coerceIn(320, 3840)
        val height = intent.getIntExtra(EXTRA_HEIGHT, 720).coerceIn(320, 3840)
        val fps = intent.getIntExtra(EXTRA_FPS, 30).coerceIn(15, 90)
        val bitrate = intent.getIntExtra(EXTRA_BITRATE, 4_500_000).coerceIn(800_000, 35_000_000)
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val projectionData: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (endpoint.isBlank() || projectionData == null) {
            status.value = "Missing screen permission or destination"
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        if (recording.value) {
            status.value = "Stop local recording before starting a new live stream"
            return
        }
        // A new live attempt always receives a new Compose AndroidView identity.
        // This prevents a previous session TextureView from being reused after stop.
        livePreviewSessionKey.value = livePreviewSessionKey.value + 1
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, buildNotification("Resetting live preview…"),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        )
        try {
            // Match the local-recording capture lifecycle: StreamService creates one
            // GenericStream in onCreate(), then this session prepares that same engine
            // with its fresh MediaProjection. Do not release/recreate the GL graph here.
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, projectionData)
                ?: throw IllegalStateException("Screen capture permission was not granted")
            debug("LIVE_PROJECTION_CREATED")
            val activeProjection = projection
                ?: throw IllegalStateException("Screen capture permission expired · choose the screen again")
            val profile = resolveEncoderProfile(width, height, fps, requireExactResolution = true)
            val encoderBitrate = bitrate.coerceIn(profile.minBitrate, profile.maxBitrate)
            requestedVideoBitrate = encoderBitrate
            activeVideoBitrate = encoderBitrate
            adaptiveBitrateEnabled = getSharedPreferences("streamforge_studio", 0).getBoolean("adaptive_bitrate", true)
            lastBitrateAdjustmentAt = 0L
            stableNetworkSince = 0L
            networkHealth.value = if (profile.width != width || profile.height != height || profile.fps != fps || encoderBitrate != bitrate) {
                "Device encoder limit · ${profile.width}×${profile.height} @ ${profile.fps} FPS · ${encoderBitrate / 1_000_000f} Mbps"
            } else "Network monitoring"
            streamResolution.value = "${profile.width} × ${profile.height}"
            streamFps.value = profile.fps
            activeStreamWidth = profile.width
            activeStreamHeight = profile.height
            bitrateKbps.value = 0L

            stream?.forceBt709Color(true)
            val prepared = stream?.prepareVideo(
                profile.width, profile.height, encoderBitrate, profile.fps,
                rotation = 0, recordWidth = profile.width, recordHeight = profile.height
            ) == true
            if (!prepared) {
                throw IllegalStateException("The device rejected ${profile.width}×${profile.height} @ ${profile.fps} FPS. Choose a lower preset.")
            }
            debug("LIVE_ENCODER_PREPARED", "profile=" + profile.width + "x" + profile.height + "@" + profile.fps + " bitrate=" + encoderBitrate)
            applyOutputOrientation(profile.width, profile.height)
            stream?.changeVideoSource(createScreenSource(activeProjection))
            debug("LIVE_SCREEN_SOURCE_ATTACHED")
            applyOutputOrientation(profile.width, profile.height)
            configureAudioMix()
            installColorFilters()

            stream?.startStream(endpoint)
            debug("LIVE_NETWORK_START_CALLED")
            status.value = "Connecting…"
            startPreviewIfAvailable()
        } catch (error: Exception) {
            CastDooDebugLog.error(this, "LIVE_START_EXCEPTION", error, debugSnapshot.value)
            stopStream("Could not start: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    // All preview starts go through this single serialized path. Previously the
    // surface callback and the stream-connection callback could both call
    // startPreview() independently while RootEncoder was still attaching the GL
    // surface. That race could leave the next Live session using a stale viewport.
    private fun attachPreviewSurface(intent: Intent) {
        val generation = intent.getIntExtra(EXTRA_PREVIEW_GENERATION, -1)
        if (generation != previewSurfaceGeneration) return
        val targetView = previewView ?: return
        requestPreviewAttach(generation, targetView)
    }

    private fun requestPreviewAttach(generation: Int, targetView: TextureView) {
        debug("PREVIEW_ATTACH_REQUEST", "requestedGeneration=" + generation + " target=" + targetView.width + "x" + targetView.height + " available=" + targetView.isAvailable)
        if (generation != previewSurfaceGeneration || previewView !== targetView ||
            !targetView.isAvailable || targetView.width <= 0 || targetView.height <= 0
        ) return

        val activeStream = stream ?: return
        if (activeStream.isOnPreview && previewAttachedView === targetView) {
            runCatching {
                activeStream.getGlInterface().setPreviewResolution(targetView.width, targetView.height)
                activeStream.getGlInterface().setAspectRatioMode(if (streaming.value) AspectRatioMode.Adjust else AspectRatioMode.Fill)
            }
            return
        }

        // If another TextureView owns the preview, request one stop. RootEncoder
        // completes this asynchronously; the attach loop below waits for it.
        if (activeStream.isOnPreview && previewAttachedView !== targetView) {
            // A null owner reference does not prove the GL preview has stopped.
            // Stop any preview not owned by this exact TextureView before reattaching.
            debug("PREVIEW_STALE_GL_SURFACE_STOP", "oldViewTracked=" + (previewAttachedView != null))
            previewAttachedView = null
            runCatching { activeStream.stopPreview() }
        }
        schedulePreviewSurfaceAttach(generation, targetView, 0)
    }

    private fun schedulePreviewSurfaceAttach(generation: Int, targetView: TextureView, attempt: Int) {
        Handler(Looper.getMainLooper()).postDelayed({
            if (generation != previewSurfaceGeneration || previewView !== targetView ||
                !targetView.isAvailable || targetView.width <= 0 || targetView.height <= 0
            ) return@postDelayed

            val activeStream = stream ?: return@postDelayed
            if (attempt == 0 || attempt % 5 == 0) debug("PREVIEW_ATTACH_WAIT", "attempt=" + attempt + " glPreview=" + activeStream.isOnPreview + " trackedView=" + (previewAttachedView === targetView))
            if (activeStream.isOnPreview) {
                // A start may already be in progress from an earlier queued callback.
                // If it belongs to this exact view, do not stop/restart it or reset its
                // viewport. If it belongs to the previous view, wait for its stop.
                if (previewAttachedView === targetView) {
                    runCatching {
                        activeStream.getGlInterface().setPreviewResolution(targetView.width, targetView.height)
                        activeStream.getGlInterface().setAspectRatioMode(if (streaming.value) AspectRatioMode.Adjust else AspectRatioMode.Fill)
                    }
                    return@postDelayed
                }
                if (attempt < 30) schedulePreviewSurfaceAttach(generation, targetView, attempt + 1)
                else status.value = "Preview surface is still releasing · try again"
                return@postDelayed
            }

            runCatching {
                activeStream.getGlInterface().setPreviewResolution(targetView.width, targetView.height)
                activeStream.getGlInterface().setAspectRatioMode(if (streaming.value) AspectRatioMode.Adjust else AspectRatioMode.Fill)
                debug("PREVIEW_START_BEFORE", "target=" + targetView.width + "x" + targetView.height)
                activeStream.startPreview(targetView)
                debug("PREVIEW_START_AFTER", "glPreview=" + activeStream.isOnPreview)
                // Set ownership immediately so a second queued callback cannot start
                // another GL preview against the same TextureView.
                previewAttachedView = targetView
            }.onFailure {
                previewAttachedView = null
                CastDooDebugLog.error(this, "PREVIEW_ATTACH_EXCEPTION", it, debugSnapshot.value)
                status.value = "Preview unavailable: ${it.message ?: "surface error"}"
            }
        }, if (attempt == 0) 120L else 80L)
    }

    private fun detachPreviewSurface(intent: Intent) {
        val generation = intent.getIntExtra(EXTRA_PREVIEW_GENERATION, -1)
        debug("PREVIEW_DETACH_REQUEST", "generation=" + generation)
        if (generation != previewSurfaceGeneration) return
        previewAttachedView = null
        runCatching { stream?.let { if (it.isOnPreview) it.stopPreview() } }
    }

    private fun changeCaptureSource(intent: Intent) {
        debug("CAPTURE_SOURCE_CHANGE_REQUEST")
        val wasStreaming = streaming.value
        if (recording.value) {
            status.value = "Stop local recording before changing capture source"
            return
        }
        if (wasStreaming) {
            runCatching { stream?.let { if (it.isStreaming) it.stopStream() } }
            streaming.value = false
            streamStartedAt.value = 0L
            hideFloatingControls()
            YouTubeLiveChat.stop()
        } else {
            runCatching { stream?.let { if (it.isOnPreview) it.stopPreview() } }
        }
        projection?.stop()
        projection = null
        activeScreenSource = null
        studioPreviewReady.value = false
        if (wasStreaming) {
            status.value = "Capture source changed · reconnecting stream…"
            Handler(Looper.getMainLooper()).postDelayed({ startScreenStream(intent) }, 500L)
        } else {
            startStudioPreview(intent)
        }
    }

    private fun startPreviewIfAvailable() {
        val activeStream = stream ?: return
        val view = previewView ?: return
        if ((!activeStream.isStreaming && !studioPreviewReady.value && !recording.value) || projection == null) return
        if (!view.isAvailable || view.width <= 0 || view.height <= 0) return

        // Do not start GL preview here directly. Surface callbacks also request an
        // attach, so both events must use the same serialized attach path.
        requestPreviewAttach(previewSurfaceGeneration, view)
    }

    private fun installColorFilters() {
        val activeStream = stream ?: return
        // Load the last user-selected tuning only when the stream pipeline is being prepared.
        val prefs = getSharedPreferences("streamforge_studio", 0)
        colorBrightness.value = prefs.getFloat("color_brightness", colorBrightness.value).coerceIn(0.8f, 1.35f)
        colorContrast.value = prefs.getFloat("color_contrast", colorContrast.value).coerceIn(0.8f, 1.4f)
        colorSaturation.value = prefs.getFloat("color_saturation", colorSaturation.value).coerceIn(0f, 2f)
        colorSharpness.value = prefs.getFloat("color_sharpness", colorSharpness.value).coerceIn(0f, 0.8f)
        val filter = ColorGradingFilterRender().apply {
            setColorTuning(
                colorBrightness.value - 1.0f,
                colorContrast.value,
                colorSaturation.value,
                colorSharpness.value
            )
        }
        // Exactly one GL pass is installed before streaming starts. Slider
        // changes update uniforms only; no filter-list mutations happen live.
        activeStream.getGlInterface().setFilter(filter)
        colorGradingFilter = filter
        activeScreenSource?.let { filter.setScreenSourceSize(it.width, it.height) }
        applyScene(getSharedPreferences("streamforge_studio", 0).getInt("active_scene", 0))
    }

    private fun sceneChromaKeyFilter(item: org.json.JSONObject): android.graphics.ColorFilter? {
        if (!item.optBoolean("chromaKeyEnabled", false)) return null
        val key = runCatching { AndroidColor.parseColor(item.optString("chromaKeyColor", "#00FF00")) }.getOrNull() ?: return null
        val red = AndroidColor.red(key)
        val green = AndroidColor.green(key)
        val blue = AndroidColor.blue(key)
        val dominant = when {
            red >= green && red >= blue -> 0
            green >= red && green >= blue -> 1
            else -> 2
        }
        val threshold = item.optDouble("chromaKeyThreshold", .22).toFloat().coerceIn(.05f, .65f)
        val scale = 1f / (1f - threshold)
        val coefficients = floatArrayOf(.5f * scale, .5f * scale, .5f * scale)
        coefficients[dominant] = -scale
        val matrix = floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            coefficients[0], coefficients[1], coefficients[2], 0f, 255f
        )
        return android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(matrix))
    }

    private fun applyScene(sceneIndex: Int, sceneJsonOverride: String? = null) {
        if (sceneIndex != activeSceneIndex) debug("SCENE_CHANGE", "sceneIndex=" + sceneIndex + " hasOverride=" + (sceneJsonOverride != null))
        val filter = colorGradingFilter ?: return
        val prefs = getSharedPreferences("streamforge_studio", 0)
        val raw = sceneJsonOverride ?: prefs.getString("scenes", "[]").orEmpty()
        val scenes = runCatching { org.json.JSONArray(raw) }.getOrNull()
        if (scenes == null || scenes.length() == 0) {
            val scale = minOf(1f, 1920f / activeStreamWidth.coerceAtLeast(1), 1080f / activeStreamHeight.coerceAtLeast(1))
            val width = (activeStreamWidth * scale).toInt().coerceAtLeast(320)
            val height = (activeStreamHeight * scale).toInt().coerceAtLeast(180)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            if (privacyModeEnabled) {
                canvas.drawColor(AndroidColor.rgb(8, 13, 22))
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    textSize = (width * .065f).coerceIn(34f, 88f)
                }
                canvas.drawText("BE RIGHT BACK", width / 2f, height / 2f, paint)
            }
            filter.setSceneOverlayBitmap(bitmap)
            gifFrameHandler.removeCallbacks(gifFrameRunnable)
            if (streaming.value || recording.value || studioPreviewReady.value) {
                gifFrameHandler.postDelayed(gifFrameRunnable, 100L)
            }
            return
        }
        val safeIndex = sceneIndex.coerceIn(0, scenes.length() - 1)
        activeSceneIndex = safeIndex
        val scene = scenes.optJSONObject(safeIndex) ?: return
        val layers = scene.optJSONArray("layers") ?: org.json.JSONArray()
        val screenLayerIndex = (0 until layers.length()).firstOrNull { index ->
            layers.optJSONObject(index)?.let {
                it.optString("kind") == "screen" && it.optBoolean("visible", true)
            } == true
        } ?: -1
        val screenLayer = if (screenLayerIndex >= 0) layers.optJSONObject(screenLayerIndex) else null
        val hasBackground = (0 until layers.length()).any { i ->
            layers.optJSONObject(i)?.let { it.optString("kind") == "background" && it.optBoolean("visible", true) } == true
        }
        if (screenLayer != null && !hasBackground) {
            filter.setScreenRect(
                screenLayer.optDouble("x", 0.0).toFloat(),
                screenLayer.optDouble("y", 0.0).toFloat(),
                screenLayer.optDouble("width", 1.0).toFloat(),
                screenLayer.optDouble("height", 1.0).toFloat()
            )
        } else if (hasBackground) {
            filter.setScreenRect(0f, 0f, .001f, .001f)
        } else {
            // No visible display layer means no display capture. In particular,
            // a deliberately empty scene must stay empty in preview, stream and MP4.
            filter.setScreenRect(0f, 0f, .001f, .001f)
        }
        if (screenLayer != null && !hasBackground) {
            filter.setScreenTransform(
                screenLayer.optDouble("rotation", 0.0).toFloat(),
                screenLayer.optDouble("cropLeft", 0.0).toFloat(),
                screenLayer.optDouble("cropTop", 0.0).toFloat(),
                screenLayer.optDouble("cropRight", 1.0).toFloat(),
                screenLayer.optDouble("cropBottom", 1.0).toFloat()
            )
        } else filter.setScreenTransform(0f, 0f, 0f, 1f, 1f)
        // Overlay textures are composited separately from the gameplay texture.
        // Keep overlay composition at up to Full HD for crisp 1080p output without
        // allocating a full 4K ARGB bitmap on every compositor refresh.
        val overlayScale = minOf(1f, 1920f / activeStreamWidth.coerceAtLeast(1), 1080f / activeStreamHeight.coerceAtLeast(1))
        val outputWidth = (activeStreamWidth * overlayScale).toInt().coerceAtLeast(320)
        val outputHeight = (activeStreamHeight * overlayScale).toInt().coerceAtLeast(180)
        val visibleVideoUris = (0 until layers.length()).mapNotNull { index ->
            layers.optJSONObject(index)?.takeIf {
                it.optBoolean("visible", true) && it.optString("kind") == "video"
            }?.optString("text")?.takeIf { it.isNotBlank() }
        }.distinct().take(2).toSet()
        if (visibleVideoUris != requestedVideoUris) {
            requestedVideoUris = visibleVideoUris
            // Release codecs for removed layers on the decoder worker, never
            // concurrently with an in-flight decode operation.
            runCatching {
                videoDecodeExecutor.execute {
                    hardwarePlayers.keys.filter { it !in visibleVideoUris }.forEach { stopHardwarePlayer(it) }
                    val stale = (videoDecoders.keys + videoFrameBitmaps.keys).distinct().filter { it !in visibleVideoUris }
                    stale.forEach { uri ->
                        videoDecoders.remove(uri)?.let { runCatching { it.close() } }
                        videoFallbackRetrievers.remove(uri)?.let { runCatching { it.release() } }
                        synchronized(videoFrameLock) {
                            videoFrameBitmaps.remove(uri)?.let { if (!it.isRecycled) it.recycle() }
                        }
                        videoStartedAt.remove(uri)
                        videoDurationMs.remove(uri)
                        videoSourceFps.remove(uri)
                        videoLastFrameAt.remove(uri)
                        videoLastPts.remove(uri)
                        videoLastPtsProgressAt.remove(uri)
                        videoHardwareRestartCounts.remove(uri)
                    }
                }
            }
        }
        // Keep layers on either side of Display Capture in separate textures.
        // The GL filter composites the lower stack first, then the captured screen,
        // then the upper stack, preserving the exact order shown in the scene editor.
        val behindBitmap = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
        val frontBitmap = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
        val behindCanvas = Canvas(behindBitmap)
        val frontCanvas = Canvas(frontBitmap)

        var activeVideoLayerCount = 0
        for (i in 0 until layers.length()) {
            val item = layers.optJSONObject(i) ?: continue
            if (!item.optBoolean("visible", true)) continue
            val canvas = if (screenLayerIndex >= 0 && i < screenLayerIndex) behindCanvas else frontCanvas
            val kind = item.optString("kind")
            if (kind == "video") {
                activeVideoLayerCount += 1
                // Most phones expose only one or two reliable simultaneous
                // flexible-YUV decoders. Keep extra clips in the editable scene,
                // but don't allocate codecs for them during live composition.
                if (activeVideoLayerCount > 2) continue
            }
            if (kind == "screen") continue
            val left = item.optDouble("x", .08).toFloat().coerceIn(0f, 1f) * outputWidth
            val top = item.optDouble("y", .08).toFloat().coerceIn(0f, 1f) * outputHeight
            val width = item.optDouble("width", .42).toFloat().coerceIn(.02f, 1f) * outputWidth
            val height = item.optDouble("height", .16).toFloat().coerceIn(.02f, 1f) * outputHeight
            val rect = RectF(left, top, (left + width).coerceAtMost(outputWidth.toFloat()), (top + height).coerceAtMost(outputHeight.toFloat()))
            val alpha = (item.optDouble("opacity", 1.0).toFloat().coerceIn(0f, 1f) * 255).toInt()
            val chromaFilter = if (kind == "image" || kind == "gif" || kind == "video") sceneChromaKeyFilter(item) else null
            val chromaLayerSave = if (chromaFilter != null) {
                canvas.saveLayer(rect, Paint(Paint.ANTI_ALIAS_FLAG).apply { colorFilter = chromaFilter })
            } else -1

            canvas.save()
            canvas.rotate(item.optDouble("rotation", 0.0).toFloat(), rect.centerX(), rect.centerY())
            when (kind) {
                "background" -> {
                    val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(0f, 0f, outputWidth.toFloat(), outputHeight.toFloat(), AndroidColor.rgb(9, 15, 34), AndroidColor.rgb(35, 18, 62), Shader.TileMode.CLAMP)
                    }
                    canvas.drawRect(0f, 0f, outputWidth.toFloat(), outputHeight.toFloat(), backgroundPaint)
                    val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.argb(55, 95, 135, 255) }
                    canvas.drawCircle(outputWidth * .82f, outputHeight * .22f, outputHeight * .22f, glow)
                }
                "frame" -> {
                    val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = (outputWidth * .008f).coerceIn(4f, 12f)
                        color = AndroidColor.rgb(89, 220, 255)
                    }
                    canvas.drawRoundRect(rect, 24f, 24f, framePaint)
                    framePaint.strokeWidth = (outputWidth * .0025f).coerceIn(2f, 5f)
                    framePaint.color = AndroidColor.rgb(181, 112, 255)
                    val corner = rect.width() * .10f
                    canvas.drawLine(rect.left, rect.top + corner, rect.left, rect.top, framePaint)
                    canvas.drawLine(rect.left, rect.top, rect.left + corner, rect.top, framePaint)
                    canvas.drawLine(rect.right - corner, rect.bottom, rect.right, rect.bottom, framePaint)
                    canvas.drawLine(rect.right, rect.bottom, rect.right, rect.bottom - corner, framePaint)
                }
                "text" -> {
                    val value = item.optString("text").trim()
                    if (value.isNotEmpty()) {
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = AndroidColor.WHITE
                            this.alpha = alpha
                            color = runCatching { AndroidColor.parseColor(item.optString("textColor", "#FFFFFFFF")) }.getOrDefault(AndroidColor.WHITE)
                            typeface = Typeface.create(item.optString("fontFamily", "sans-serif"), Typeface.BOLD)
                            textSize = ((rect.height() * .58f).coerceIn(20f, 112f) * item.optDouble("fontSizeScale", 1.0).toFloat().coerceIn(.5f, 2f))
                            setShadowLayer(5f, 2f, 2f, AndroidColor.BLACK)
                        }
                        val baseline = rect.top + (rect.height() - (paint.descent() + paint.ascent())) / 2f
                        canvas.save()
                        canvas.clipRect(rect)
                        canvas.drawText(value, rect.left + rect.width() * .025f, baseline, paint)
                        canvas.restore()
                    }
                }
                "image" -> {
                    val uri = runCatching { Uri.parse(item.optString("text")) }.getOrNull()
                    val uriString = uri?.toString().orEmpty()
                    val image = if (uriString.isNotBlank()) sceneImages[uriString] ?: runCatching {
                        contentResolver.openInputStream(Uri.parse(uriString))?.use { BitmapFactory.decodeStream(it) }
                    }.getOrNull()?.also { sceneImages[uriString] = it } else null
                    if (image != null && !image.isRecycled) {
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha }
                        val src = RectF(
                            image.width * item.optDouble("cropLeft", 0.0).toFloat(),
                            image.height * item.optDouble("cropTop", 0.0).toFloat(),
                            image.width * item.optDouble("cropRight", 1.0).toFloat(),
                            image.height * item.optDouble("cropBottom", 1.0).toFloat()
                        )
                        canvas.drawBitmap(image, android.graphics.Rect(src.left.toInt(), src.top.toInt(), src.right.toInt(), src.bottom.toInt()), rect, paint)
                    }
                }
                "gif" -> {
                    val uriString = item.optString("text")
                    val movie = gifMovies[uriString] ?: runCatching {
                        contentResolver.openInputStream(Uri.parse(uriString))?.use { Movie.decodeStream(it) }
                    }.getOrNull()?.also {
                        gifMovies[uriString] = it
                        gifStartedAt[uriString] = SystemClock.uptimeMillis()
                    }
                    if (movie != null) {
                        val duration = movie.duration().coerceAtLeast(100)
                        val elapsed = SystemClock.uptimeMillis() - (gifStartedAt[uriString] ?: SystemClock.uptimeMillis())
                        val movieTime = if (item.optBoolean("loop", true)) elapsed % duration else elapsed.coerceAtMost((duration - 1).toLong())
                        movie.setTime(movieTime.toInt())
                        canvas.save()
                        canvas.clipRect(rect)
                        val cropL = item.optDouble("cropLeft", 0.0).toFloat()
                        val cropT = item.optDouble("cropTop", 0.0).toFloat()
                        val cropR = item.optDouble("cropRight", 1.0).toFloat()
                        val cropB = item.optDouble("cropBottom", 1.0).toFloat()
                        val scaleX = rect.width() / (movie.width().coerceAtLeast(1) * (cropR - cropL).coerceAtLeast(.02f))
                        val scaleY = rect.height() / (movie.height().coerceAtLeast(1) * (cropB - cropT).coerceAtLeast(.02f))
                        canvas.translate(rect.left - movie.width() * cropL * scaleX, rect.top - movie.height() * cropT * scaleY)
                        canvas.scale(scaleX, scaleY)
                        movie.draw(canvas, 0f, 0f)
                        canvas.restore()
                    }
                }
                "timer" -> {
                    val elapsed = if (recordingStartedAt.value > 0L) System.currentTimeMillis() - recordingStartedAt.value
                        else if (streamStartedAt.value > 0L) System.currentTimeMillis() - streamStartedAt.value else 0L
                    val seconds = (elapsed / 1000L).coerceAtLeast(0L)
                    val label = String.format(Locale.US, "%02d:%02d", (seconds / 60L) % 100L, seconds % 60L)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = runCatching { AndroidColor.parseColor(item.optString("textColor", "#FFFFFFFF")) }.getOrDefault(AndroidColor.WHITE)
                        this.alpha = alpha
                        typeface = Typeface.create(item.optString("fontFamily", "sans-serif"), Typeface.BOLD)
                        textSize = (rect.height() * .62f).coerceIn(22f, 100f) * item.optDouble("fontSizeScale", 1.0).toFloat().coerceIn(.5f, 2f)
                    }
                    canvas.drawText(label, rect.left + rect.width() * .03f, rect.centerY() - (paint.ascent() + paint.descent()) / 2f, paint)
                }
                "video" -> {
                    val uriString = item.optString("text")
                    val now = SystemClock.uptimeMillis()
                    val manualFps = item.optInt("fps", 0).coerceIn(0, 60)
                    val sourceFps = videoSourceFps[uriString] ?: 30
                    val targetFps = (if (manualFps == 0) sourceFps else manualFps).coerceIn(5, 60)
                    val frameInterval = (1000L / targetFps).coerceAtLeast(16L)
                    val lastFrameAt = videoLastFrameAt[uriString] ?: 0L
                    val hardwareMode = (getSharedPreferences("streamforge_studio", 0)
                        .getString("video_preview_mode", "decode") ?: "decode") == "hardware"
                    if (hardwareMode) {
                        videoDecoders.remove(uriString)?.let { runCatching { it.close() } }
                        videoFallbackRetrievers.remove(uriString)?.let { runCatching { it.release() } }
                        ensureHardwarePlayer(uriString, item.optBoolean("loop", true))
                    } else stopHardwarePlayer(uriString)
                    if (!hardwareMode && now - lastFrameAt >= frameInterval && videoDecodePending.add(uriString)) {
                        videoLastFrameAt[uriString] = now
                        val shouldLoop = item.optBoolean("loop", true)
                        videoDecodeExecutor.execute {
                            try {
                                val nowElapsed = SystemClock.uptimeMillis()
                                videoStartedAt.putIfAbsent(uriString, nowElapsed)
                                val elapsed = (nowElapsed - (videoStartedAt[uriString] ?: nowElapsed)).coerceAtLeast(0L)
                                var frame: Bitmap? = null
                                // Stream overlay playback must honor the user's selected mode.
                                // Recovery is mode-local: Hardware restarts/recreates MediaCodec;
                                // Decode resets/recreates MediaMetadataRetriever. Never cross-switch.
                                val selectedMode = getSharedPreferences("streamforge_studio", 0)
                                    .getString("video_preview_mode", "decode") ?: "decode"
                                if (selectedMode == "hardware") {
                                    videoFallbackRetrievers.remove(uriString)?.let { runCatching { it.release() } }
                                    try {
                                        val decoder = videoDecoders[uriString] ?: HardwareVideoFrameDecoder(
                                            this@StreamService, Uri.parse(uriString)
                                        ).also {
                                            videoDecoders[uriString] = it
                                            videoDurationMs[uriString] = it.durationMs
                                            videoSourceFps[uriString] = it.frameRate
                                        }
                                        frame = decoder.nextFrame(shouldLoop)
                                        val pts = decoder.lastFramePresentationTimeUs
                                        if (pts >= 0L) {
                                            val previousPts = videoLastPts.put(uriString, pts)
                                            if (previousPts == null || pts > previousPts || (previousPts - pts) > 500_000L) {
                                                videoLastPtsProgressAt[uriString] = nowElapsed
                                            } else if (nowElapsed - (videoLastPtsProgressAt[uriString] ?: nowElapsed) >= 1800L) {
                                                throw IllegalStateException("Hardware decoder frame timestamp stalled")
                                            }
                                        } else if (frame == null && nowElapsed - (videoLastPtsProgressAt[uriString] ?: nowElapsed) >= 1800L) {
                                            throw IllegalStateException("Hardware decoder stopped producing frames")
                                        }
                                    } catch (_: Exception) {
                                        val currentDecoder = videoDecoders[uriString]
                                        val restartCount = videoHardwareRestartCounts[uriString] ?: 0
                                        if (currentDecoder != null && restartCount < 1) {
                                            // First recovery: reset the currently selected hardware codec.
                                            runCatching { currentDecoder.restartPlayback() }
                                            videoHardwareRestartCounts[uriString] = restartCount + 1
                                        } else {
                                            // Second recovery: recreate a hardware decoder for the same source.
                                            videoDecoders.remove(uriString)?.let { runCatching { it.close() } }
                                            videoHardwareRestartCounts[uriString] = 0
                                        }
                                        videoLastPts.remove(uriString)
                                        videoLastPtsProgressAt[uriString] = nowElapsed
                                    }
                                } else {
                                    videoDecoders.remove(uriString)?.let { runCatching { it.close() } }
                                    videoLastPts.remove(uriString)
                                    videoLastPtsProgressAt.remove(uriString)
                                    try {
                                        val retriever = videoFallbackRetrievers[uriString] ?: MediaMetadataRetriever().also {
                                            it.setDataSource(this@StreamService, Uri.parse(uriString))
                                            videoFallbackRetrievers[uriString] = it
                                            val durationText = it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                                            val fpsText = it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                                            videoDurationMs[uriString] = durationText?.toLongOrNull()?.coerceAtLeast(1L) ?: 1L
                                            videoSourceFps[uriString] = fpsText?.toFloatOrNull()?.toInt()?.coerceIn(5, 60) ?: 30
                                        }
                                        val duration = (videoDurationMs[uriString] ?: 1L).coerceAtLeast(1L)
                                        val positionMs = if (shouldLoop) elapsed % duration else elapsed.coerceAtMost(duration - 1L)
                                        frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                                            retriever.getScaledFrameAtTime(
                                                positionMs * 1000L,
                                                MediaMetadataRetriever.OPTION_CLOSEST,
                                                960,
                                                540
                                            )
                                        } else {
                                            retriever.getFrameAtTime(positionMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                                                ?.let { original ->
                                                    Bitmap.createScaledBitmap(
                                                        original,
                                                        minOf(960, original.width).coerceAtLeast(1),
                                                        (original.height * (minOf(960, original.width).toFloat() / original.width)).toInt().coerceAtLeast(1),
                                                        true
                                                    ).also { scaled -> if (scaled !== original && !original.isRecycled) original.recycle() }
                                                }
                                        } ?: throw IllegalStateException("Decode returned no frame")
                                    } catch (_: Exception) {
                                        // Decode recovery stays in Decode: release the failed retriever
                                        // so the next refresh creates a fresh one for this same URI.
                                        videoFallbackRetrievers.remove(uriString)?.let { runCatching { it.release() } }
                                    }
                                }
                                if (frame != null) {
                                    synchronized(videoFrameLock) {
                                        videoFrameBitmaps.put(uriString, frame!!)?.let { previous ->
                                            if (previous !== frame && !previous.isRecycled) previous.recycle()
                                        }
                                    }
                                }
                            } catch (_: OutOfMemoryError) {
                                synchronized(videoFrameLock) {
                                    videoFrameBitmaps.remove(uriString)?.let { if (!it.isRecycled) it.recycle() }
                                }
                                videoDecoders.remove(uriString)?.close()
                                videoSourceFps.remove(uriString)
                                videoDurationMs.remove(uriString)
                            } catch (_: Exception) {
                                // Keep the last good frame; timestamp extraction is retried
                                // on the next overlay refresh.
                                videoFallbackRetrievers.remove(uriString)?.let { runCatching { it.release() } }
                            } finally {
                                videoDecodePending.remove(uriString)
                            }
                        }
                    }
                    synchronized(videoFrameLock) {
                        videoFrameBitmaps[uriString]?.takeIf { !it.isRecycled }?.let { frame ->
                            canvas.drawBitmap(frame, null, rect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha })
                        }
                    }
                }
                "camera" -> {
                    val background = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = AndroidColor.argb((alpha * .72f).toInt(), 28, 42, 58)
                    }
                    canvas.drawRoundRect(rect, 16f, 16f, background)
                    val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = AndroidColor.WHITE
                        this.alpha = alpha
                        textSize = (rect.height() * .16f).coerceIn(14f, 32f)
                        typeface = Typeface.DEFAULT_BOLD
                    }
                    canvas.drawText("CAMERA SOURCE", rect.left + 12f, rect.centerY(), label)
                }
            }
            canvas.restore()
            if (chromaLayerSave >= 0) canvas.restoreToCount(chromaLayerSave)
        }
        if (privacyModeEnabled) {
            val privacyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(8, 13, 22) }
            frontCanvas.drawRect(0f, 0f, outputWidth.toFloat(), outputHeight.toFloat(), privacyPaint)
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.WHITE
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                textSize = (outputWidth * .065f).coerceIn(34f, 88f)
            }
            frontCanvas.drawText("BE RIGHT BACK", outputWidth / 2f, outputHeight / 2f, titlePaint)
        }
        filter.setSceneOverlayBitmaps(behindBitmap, frontBitmap)
        val hasVideo = (0 until layers.length()).any { i ->
            layers.optJSONObject(i)?.let { it.optBoolean("visible", true) && it.optString("kind") == "video" } == true
        }
        val requestedVideoFps = (0 until layers.length()).mapNotNull { i ->
            layers.optJSONObject(i)?.takeIf { it.optBoolean("visible", true) && it.optString("kind") == "video" }?.let { item ->
                val manual = item.optInt("fps", 0)
                (if (manual == 0) videoSourceFps[item.optString("text")] ?: 30 else manual).coerceIn(5, 60)
            }
        }.maxOrNull() ?: 5
        val hasAnimatedLayer = (0 until layers.length()).any { i ->
            layers.optJSONObject(i)?.let {
                it.optBoolean("visible", true) && (it.optString("kind") == "gif" || it.optString("kind") == "video" || it.optString("kind") == "timer")
            } == true
        }
        // Match GL redraw cadence to the source frame rate, up to 60 FPS.
        stream?.getGlInterface()?.setForceRender(true, if (hasVideo) requestedVideoFps else 5)
        gifFrameHandler.removeCallbacks(gifFrameRunnable)
        if (streaming.value || recording.value || studioPreviewReady.value) {
            // Keep the logo's colour swipe alive in a static scene too. Animated
            // video/GIF scenes retain their source cadence; otherwise refresh at 10 FPS.
            val frameInterval = when {
                hasVideo -> (1000L / requestedVideoFps).coerceAtLeast(16L)
                hasAnimatedLayer -> 200L
                else -> 100L
            }
            gifFrameHandler.postDelayed(gifFrameRunnable, frameInterval)
        }
    }

    private fun updateColorTuning(brightness: Float, contrast: Float, saturation: Float, sharpness: Float) {
        colorBrightness.value = brightness.coerceIn(0.8f, 1.35f)
        colorContrast.value = contrast.coerceIn(0.8f, 1.4f)
        colorSaturation.value = saturation.coerceIn(0f, 2f)
        colorSharpness.value = sharpness.coerceIn(0f, 0.8f)

        // Mutate only volatile shader parameters on the existing single filter.
        colorGradingFilter?.setColorTuning(
            colorBrightness.value - 1.0f,
            colorContrast.value,
            colorSaturation.value,
            colorSharpness.value
        )
    }

    private fun startLocalRecording(intent: Intent) {
        debug("LOCAL_RECORDING_CAPTURE_REQUEST")
        recordingPrepared.value = false
        if (streaming.value || recording.value) {
            startRecording()
            return
        }
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val projectionData: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        val width = intent.getIntExtra(EXTRA_WIDTH, 1280).coerceIn(320, 3840)
        val height = intent.getIntExtra(EXTRA_HEIGHT, 720).coerceIn(320, 3840)
        val fps = intent.getIntExtra(EXTRA_FPS, 30).coerceIn(15, 90)
        val bitrate = intent.getIntExtra(EXTRA_BITRATE, 4_500_000).coerceIn(1_000_000, 25_000_000)
        if (resultCode != android.app.Activity.RESULT_OK || projectionData == null) {
            status.value = "Screen recording permission was not granted"
            stopSelf()
            return
        }
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification("Preparing local screen recording…"),
                if (Build.VERSION.SDK_INT >= 29) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else 0
            )
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, projectionData)
                ?: throw IllegalStateException("Screen capture permission was not granted")
            activeStreamWidth = width
            activeStreamHeight = height
            val profile = resolveEncoderProfile(width, height, fps)
            val encoderBitrate = bitrate.coerceIn(profile.minBitrate, profile.maxBitrate)
            activeStreamWidth = profile.width
            activeStreamHeight = profile.height
            streamResolution.value = "${profile.width} × ${profile.height}"
            streamFps.value = profile.fps
            stream?.forceBt709Color(true)
            val prepared = stream?.prepareVideo(profile.width, profile.height, encoderBitrate, profile.fps, rotation = 0, recordWidth = profile.width, recordHeight = profile.height) == true
            if (!prepared) throw IllegalStateException("The device rejected ${profile.width}×${profile.height} recording. Choose a lower preset.")
            stream?.changeVideoSource(createScreenSource(projection!!))
            configureAudioMix(recordingMode = true)
            installColorFilters()
            // Prepare the projection and primary stream/audio pipeline before the countdown.
            // The isolated MP4 encoder is allocated only when recording actually starts.
            recordingStartRunnable?.let { Handler(Looper.getMainLooper()).removeCallbacks(it) }
            recordingStartRunnable = null
            status.value = "Ready to record"
            updateOngoingNotification("Ready · countdown starting")
            recordingPrepared.value = true
        } catch (error: Exception) {
            recordingPrepared.value = false
            status.value = "Could not start recording: ${error.message ?: error.javaClass.simpleName}"
            projection?.stop()
            projection = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun startRecording() {
        debug("RECORDING_START_REQUEST")
        recordingPrepared.value = false
        val activeStream = stream ?: return
        if (activeStream.isRecording) return
        val directory = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
        if (!directory.exists()) directory.mkdirs()
        val numberPattern = Regex("""CastDoo Recording No (\d+)""", RegexOption.IGNORE_CASE)
        val nextNumber = (directory.listFiles()?.mapNotNull {
            numberPattern.find(it.nameWithoutExtension)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }?.maxOrNull() ?: 0) + 1
        recordFile = File(directory, "CastDoo Recording No $nextNumber.mp4")
        runCatching { activeStream.startRecord(recordFile!!.absolutePath) { } }
            .onSuccess {
                CastDooTestingAnalytics.track(this, "recording_start")
                recording.value = true
                recordingStartedAt.value = System.currentTimeMillis()
                debug("RECORDING_STARTED", "fileName=" + (recordFile?.name ?: "unknown"))
                status.value = if (streaming.value) "Recording locally" else "Recording screen locally"
                updateOngoingNotification(if (streaming.value) "LIVE · Local recording active" else "Local screen recording active")
                // The scene was initially composed while recording=false, so animated
                // overlays had no frame ticker. Start the ticker as soon as the recorder
                // is live; this advances video overlays beyond their first decoded frame.
                applyScene(activeSceneIndex)
                startPreviewIfAvailable()
                Handler(Looper.getMainLooper()).post { showFloatingControls() }
                nudgeScreenFrames()
            }
            .onFailure { error ->
                CastDooDebugLog.error(this, "RECORDING_START_EXCEPTION", error, debugSnapshot.value)
                // If encoder startup failed after the muxer opened, close the partial
                // recording and release its dedicated encoder without touching Live.
                if (activeStream.isRecording) runCatching { activeStream.stopRecord() }
                recording.value = false
                status.value = "Recording failed: ${error.message ?: error.javaClass.simpleName}"
                if (!streaming.value) {
                    projection?.stop()
                    projection = null
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
    }

    /**
     * MediaProjection can leave a still screen without a fresh frame after recording starts.
     * A tiny VirtualDisplay resize forces the compositor to submit a current frame.
     */
    private fun nudgeScreenFrames() {
        val handler = Handler(Looper.getMainLooper())
        listOf(250L, 1200L, 3000L).forEach { delayMs ->
            handler.postDelayed({
                if (!recording.value || recordingPaused.value) return@postDelayed
                val source = activeScreenSource ?: return@postDelayed
                // Use the selected app's current dimensions, not the encoder's
                // original dimensions, so a portrait/landscape switch stays intact.
                val width = source.width
                val height = source.height
                if (width <= 0 || height <= 0) return@postDelayed
                runCatching {
                    source.surfaceTexture?.setDefaultBufferSize(width + 2, height)
                    source.resize(width + 2, height)
                }
                handler.postDelayed({
                    runCatching {
                        source.surfaceTexture?.setDefaultBufferSize(width, height)
                        source.resize(width, height)
                    }
                }, 120L)
            }, delayMs)
        }
    }

    private fun toggleRecordingPause() {
        debug("RECORDING_PAUSE_TOGGLE_REQUEST", "currentlyPaused=" + recordingPaused.value)
        val activeStream = stream ?: return
        if (!recording.value) return
        runCatching {
            if (recordingPaused.value) {
                activeStream.resumeRecord()
                recordingStartedAt.value += (System.currentTimeMillis() - recordingPauseStartedAt).coerceAtLeast(0L)
                recordingPauseStartedAt = 0L
                recordingPaused.value = false
                status.value = "Recording resumed"
            } else {
                activeStream.pauseRecord()
                recordingPauseStartedAt = System.currentTimeMillis()
                recordingPaused.value = true
                status.value = "Recording paused"
            }
            updateOngoingNotification(if (recordingPaused.value) "Recording paused" else "Recording resumed")
            overlayRoot?.let { updateOverlayLabels(it) }
            android.widget.Toast.makeText(this, if (recordingPaused.value) "Recording paused" else "Recording resumed", android.widget.Toast.LENGTH_SHORT).show()
        }.onFailure { status.value = "Could not change recording state: ${it.message ?: "recording error"}" }
    }

    private var recordingPauseStartedAt = 0L

    private fun stopRecording() {
        debug("RECORDING_STOP_REQUEST")
        if (!streaming.value) previewAttachedView = null
        recordingPrepared.value = false
        recordingStartRunnable?.let { Handler(Looper.getMainLooper()).removeCallbacks(it) }
        recordingStartRunnable = null
        val completedFile = recordFile
        val activeStream = stream
        if (recording.value) runCatching { activeStream?.stopRecord() }
        recording.value = false
        recordingPaused.value = false
        recordingPauseStartedAt = 0L
        recordingStartedAt.value = 0L
        debug("RECORDING_STOPPED", "fileName=" + (completedFile?.name ?: "unknown") + " liveContinues=" + streaming.value)
        status.value = if (streaming.value) "LIVE" else "Recording saved"
        if (streaming.value) {
            if (completedFile != null) saveRecordingToGallery(completedFile)
            updateOngoingNotification("LIVE · Streaming active")
        } else {
            if (completedFile != null) saveRecordingToGallery(completedFile)
            // Stop the capture graph only after the recorder has been asked to
            // finalize its MP4. All teardown calls are guarded because Android's
            // projection/GL callbacks can arrive while the service is stopping.
            runCatching { activeStream?.let { if (it.isOnPreview) it.stopPreview() } }
            runCatching { projection?.stop() }
            projection = null
            activeScreenSource = null
            studioPreviewReady.value = false
            colorGradingFilter = null
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
        }
    }

    private fun saveRecordingToGallery(source: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !source.exists()) return
        Thread({
            try {
                Thread.sleep(500L)
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, source.name)
                    put(android.provider.MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(android.provider.MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CastDoo")
                    put(android.provider.MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Could not create a Movies/CastDoo entry")
                contentResolver.openOutputStream(uri)?.use { output ->
                    source.inputStream().use { input -> input.copyTo(output) }
                } ?: throw IllegalStateException("Could not write the MP4")
                val ready = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Video.Media.IS_PENDING, 0)
                }
                contentResolver.update(uri, ready, null, null)
                // Keep the app copy: the Recordings library lists these files, so deleting
                // it here made every finished recording vanish from history.
                status.value = "Recording saved to Movies/CastDoo"
                if (recordFile == source) recordFile = null
            } catch (error: Throwable) {
                android.util.Log.w("StreamService", "Could not publish recording to Movies/CastDoo", error)
                status.value = "Recording saved in CastDoo storage"
            }
        }, "castdoo-save-recording").start()
    }

    private fun applyThermalBitrateLimit() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !streaming.value) return
        val threshold = PowerManager.THERMAL_STATUS_MODERATE
        if (thermalStatus < threshold) return
        val factor = if (thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) 0.70f else 0.85f
        val reduced = (activeVideoBitrate * factor).toInt().coerceAtLeast(900_000)
        if (reduced < activeVideoBitrate) {
            activeVideoBitrate = reduced
            runCatching { stream?.setVideoBitrateOnFly(reduced) }
            stableNetworkSince = 0L
            networkHealth.value = if (thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
                "Device temperature high · bitrate reduced"
            } else {
                "Device warming · bitrate reduced"
            }
        }
    }

    private fun setLiveBitrate(requested: Int) {
        debug("LIVE_BITRATE_CHANGE_REQUEST", "requested=" + requested)
        val active = stream ?: return
        if (!streaming.value || !active.isStreaming) return
        val safeBitrate = requested.coerceIn(600_000, 35_000_000)
        val applied = runCatching { active.setVideoBitrateOnFly(safeBitrate); true }.getOrDefault(false)
        if (applied) {
            requestedVideoBitrate = safeBitrate
            activeVideoBitrate = safeBitrate
            adaptiveBitrateEnabled = getSharedPreferences("streamforge_studio", 0).getBoolean("adaptive_bitrate", true)
            lastBitrateAdjustmentAt = SystemClock.elapsedRealtime()
            stableNetworkSince = 0L
            networkHealth.value = "Manual target · ${safeBitrate / 1000} kbps"
            status.value = "LIVE • target ${safeBitrate / 1000} kbps"
        } else {
            networkHealth.value = "Could not apply live bitrate"
        }
    }

    private fun stopStream(finalStatus: String = "Stream stopped") {
        debug("LIVE_STOP_REQUEST", "finalStatus=" + finalStatus)
        previewAttachedView = null
        // If live and local recording are active together, finalize the recording
        // before tearing down MediaProjection and the GL/encoder graph.
        if (recording.value) {
            recordingStartRunnable?.let { Handler(Looper.getMainLooper()).removeCallbacks(it) }
            recordingStartRunnable = null
            val completedFile = recordFile
            runCatching { stream?.stopRecord() }
            if (completedFile != null) saveRecordingToGallery(completedFile)
            recording.value = false
            recordingPaused.value = false
            recordingPauseStartedAt = 0L
            recordingStartedAt.value = 0L
        }
        // Stop the network stream here, but leave GL preview teardown and engine
        // release to onDestroy. RootEncoder preview shutdown is asynchronous; issuing
        // another stopPreview during onDestroy can race the same GL surface.
        runCatching { stream?.let { if (it.isStreaming) it.stopStream() } }
        streaming.value = false
        studioPreviewReady.value = false
        streamStartedAt.value = 0L
        gifFrameHandler.removeCallbacks(gifFrameRunnable)
        hideFloatingControls()
        YouTubeLiveChat.stop()
        // Keep MediaProjection and its ScreenSource alive until onDestroy releases
        // RootEncoder/GL. Stopping projection here can invalidate the producer surface
        // while the GL preview is still asynchronously shutting down.
        colorGradingFilter = null
        status.value = finalStatus
        debug("LIVE_STOP_COMPLETE", "finalStatus=" + finalStatus)
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }


    private fun bindAudioMeterSource(mix: MixAudioSource?) {
        audioMeterManager = null
        audioMeterMicBufferField = null
        audioMeterDeviceBufferField = null
        if (mix == null) return
        runCatching {
            // RootEncoder 2.8.1 keeps the mic and playback-capture PCM buffers separate
            // inside MixAudioSource's MicrophoneManager. Only read these buffers for metering.
            val managerField = mix.javaClass.getDeclaredField("microphone").apply { isAccessible = true }
            val manager = managerField.get(mix) ?: return@runCatching
            val micField = manager.javaClass.getDeclaredField("pcmBuffer").apply { isAccessible = true }
            val deviceField = manager.javaClass.getDeclaredField("pcmBufferDevice").apply { isAccessible = true }
            audioMeterManager = manager
            audioMeterMicBufferField = micField
            audioMeterDeviceBufferField = deviceField
        }.onFailure {
            status.value = "Audio meters unavailable: ${it.message ?: "PCM tap not found"}"
        }
    }

    private fun pcmBufferLevel(field: java.lang.reflect.Field?): Float {
        val bytes = runCatching { field?.get(audioMeterManager) as? ByteArray }.getOrNull() ?: return 0f
        if (bytes.size < 2) return 0f
        var sum = 0.0
        var samples = 0
        var index = 0
        while (index + 1 < bytes.size) {
            val raw = ((bytes[index + 1].toInt() shl 8) or (bytes[index].toInt() and 0xff)).toShort().toInt()
            val normalized = raw / 32768.0
            sum += normalized * normalized
            samples++
            index += 2
        }
        if (samples == 0) return 0f
        val rms = kotlin.math.sqrt(sum / samples).toFloat()
        if (rms < 0.0008f) return 0f
        val db = 20f * kotlin.math.log10(rms)
        return ((db + 60f) / 60f).coerceIn(0f, 1f)
    }

    private fun readMixAudioLevels(): Pair<Float, Float> {
        if (mixedAudioSource == null) return 0f to 0f
        return pcmBufferLevel(audioMeterMicBufferField) to pcmBufferLevel(audioMeterDeviceBufferField)
    }

    private fun configureAudioMix(recordingMode: Boolean = false) {
        val activeStream = stream ?: return
        val activeProjection = projection
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && activeProjection != null) {
            runCatching {
                val mix = MixAudioSource(activeProjection)
                activeStream.changeAudioSource(mix)
                val prefs = getSharedPreferences("streamforge_studio", 0)
                val mode = if (recordingMode) prefs.getString("record_audio_mode", "both") ?: "both" else "both"
                val micSetting = if (recordingMode) prefs.getFloat("record_mic_gain", 1f) else prefs.getFloat("audio_mic_gain", 1f)
                val gameSetting = if (recordingMode) prefs.getFloat("record_game_gain", 1f) else prefs.getFloat("audio_game_gain", 1f)
                val mic = if (recordingMode && mode !in listOf("mic", "both")) 0f else micSetting.coerceIn(0f, 2f)
                val game = if (recordingMode && mode !in listOf("game", "both")) 0f else gameSetting.coerceIn(0f, 2f)
                mix.microphoneVolume = if (microphoneMuted.value && !recordingMode) 0f else mic
                mix.internalVolume = game
                mixedAudioSource = mix
                bindAudioMeterSource(mix)
                microphoneGain.value = mic
                gameAudioGain.value = game
                gameAudioAvailable.value = true
            }.onFailure {
                mixedAudioSource = null
                bindAudioMeterSource(null)
                gameAudioAvailable.value = false
                status.value = "Game audio unavailable · microphone remains active"
            }
        } else {
            mixedAudioSource = null
            bindAudioMeterSource(null)
            gameAudioAvailable.value = false
            activeStream.changeAudioSource(microphoneSource)
        }
    }

    private fun updateAudioMix(micGain: Float, gameGain: Float) {
        debug("AUDIO_MIX_UPDATE", "micGain=" + micGain + " gameGain=" + gameGain)
        val safeMic = micGain.coerceIn(0f, 2f)
        val safeGame = gameGain.coerceIn(0f, 2f)
        microphoneGain.value = safeMic
        gameAudioGain.value = safeGame
        getSharedPreferences("streamforge_studio", 0).edit()
            .putFloat("audio_mic_gain", safeMic)
            .putFloat("audio_game_gain", safeGame)
            .apply()
        mixedAudioSource?.let { mix ->
            runCatching {
                mix.microphoneVolume = if (microphoneMuted.value) 0f else safeMic
                mix.internalVolume = safeGame
            }.onFailure { status.value = "Audio mix update failed: ${it.message ?: "audio error"}" }
        }
    }

    private fun toggleMicrophone() {
        debug("MICROPHONE_TOGGLE_REQUEST", "mutedBefore=" + microphoneMuted.value)
        val muted = !microphoneMuted.value
        val activeStream = stream
        if (activeStream == null) {
            status.value = "Microphone control is available while recording or live"
            return
        }
        val changed = runCatching {
            val mix = mixedAudioSource
            if (mix != null) {
                mix.microphoneVolume = if (muted) 0f else microphoneGain.value
            } else {
                if (muted) activeStream.changeAudioSource(SilenceAudioSource())
                else activeStream.changeAudioSource(microphoneSource)
            }
        }
        if (changed.isFailure) {
            status.value = "Microphone toggle failed: ${changed.exceptionOrNull()?.message ?: "audio source error"}"
            return
        }
        microphoneMuted.value = muted
        status.value = if (muted) "Microphone muted" else "Microphone unmuted"
        overlayRoot?.let { updateOverlayLabels(it) }
    }

    private var overlayPanel: View? = null
    private var overlayPartyNameLabel: TextView? = null
    private var overlayPartyRefresh: (() -> Unit)? = null
    private var overlayRelayout: (() -> Unit)? = null
    private var overlayLastWidth = 0
    private var lastPeerSignature = ""
    private var lastSceneSignature = ""
    private val overlayScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
    private var overlayConnectionLabel: TextView? = null
    private var overlayMicMuteAction: TextView? = null
    @Volatile private var privacyModeEnabled = false

    /**
     * Shared CastDoo floating console for both LIVE and local recording.
     * The compact launcher expands into a performance panel inspired by the
     * supplied gaming dashboard reference, while keeping gameplay visible.
     */
    private fun showFloatingControls() {
        if (recording.value && !getSharedPreferences("streamforge_studio", 0).getBoolean("record_floating_controls", true)) return
        if (overlayRoot != null || !android.provider.Settings.canDrawOverlays(this)) return
        if (!streaming.value && !recording.value) return

        val manager = getSystemService(WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        // Heavier animation only on strong phones (8 GB+ RAM, 8+ cores, high clocks).
        val fancy = app.streamforge.ui.CastDooPerformance.animationsEnabled(this)
        // The whole console is drawn at this fraction of its design size.
        val uiScale = 0.68f
        fun glass(color: Int, radius: Int, stroke: Int = 0x80AEB8CC.toInt()) = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != 0) setStroke(dp(1), stroke)
        }
        fun label(value: String, size: Float, color: Int = 0xFF22252F.toInt(), bold: Boolean = false) =
            TextView(this).apply {
                text = value
                textSize = size
                setTextColor(color)
                if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(5), dp(4), dp(5), dp(4))
                includeFontPadding = false
            }
        fun heading(value: String) = label(value, 10f, 0xFF666D82.toInt(), true).apply {
            gravity = Gravity.START
            setPadding(dp(2), dp(11), dp(2), dp(7))
        }
        fun action(value: String, tint: Int = 0xFFE3E7F0.toInt(), onClick: () -> Unit) =
            label(value, 11f, 0xFF22252F.toInt(), true).apply {
                background = glass(tint, 13, 0x80AEB8CC.toInt())
                minHeight = dp(44)
                elevation = dp(5).toFloat()
                isClickable = true
                isFocusable = true
                contentDescription = value
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                    val idleBackground = background
                    background = glass(0xFFD3DCF2.toInt(), 13, 0xFF3D7BE8.toInt())
                    animate().scaleX(0.92f).scaleY(0.92f).setDuration(75).withEndAction {
                        animate().scaleX(1f).scaleY(1f).setDuration(if (fancy) 280 else 100)
                            .setInterpolator(if (fancy) android.view.animation.OvershootInterpolator(3.2f) else android.view.animation.LinearInterpolator()).start()
                        postDelayed({ background = idleBackground }, 180)
                    }.start()
                    runCatching { onClick() }.onFailure {
                        status.value = "Action failed: ${it.message ?: "please try again"}"
                    }
                }
            }
        fun row(vararg views: View): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            views.forEachIndexed { index, view ->
                addView(view, LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                    if (index < views.lastIndex) marginEnd = dp(7)
                })
            }
        }
        fun glassCard(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glass(0xB8F8F9FC.toInt(), 16, 0x55AEB8CC.toInt())
            elevation = dp(2).toFloat()
            setPadding(dp(9), dp(8), dp(9), dp(8))
        }

        val accent = 0xFFD6598F.toInt()
        val cyan = 0xFF3D7BE8.toInt()
        val liveColor = if (recording.value) accent else 0xFFD6598F.toInt()

        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = glass(0xF5F5F7FB.toInt(), 23, if (recording.value) 0xCCD6598F.toInt() else 0xCC3D7BE8.toInt())
            elevation = dp(18).toFloat()
            setPadding(dp(5), dp(7), dp(5), dp(7))
        }
        val bubbleMode = label(if (recording.value) "● Rec" else "● Live", 9f, liveColor, true)
        overlayBubbleMode = bubbleMode
        bubble.addView(bubbleMode)
        val bubbleTimer = label("00:00", 12f, 0xFF22252F.toInt(), true)
        overlayBubbleTimer = bubbleTimer
        bubble.addView(bubbleTimer)
        val bubbleParams = WindowManager.LayoutParams(
            dp(70), dp(70), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = dp(12); y = dp(150) }

        // Liquid-glass console: translucent layered surfaces, soft elevation and a compact spatial sidebar.
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(7), dp(7), dp(7), dp(7))
            background = glass(0xC4E6E9F0.toInt(), 25, 0x80AEB8CC.toInt())
            elevation = dp(26).toFloat()
        }
        val panelRoot = android.widget.FrameLayout(this).apply { visibility = View.GONE }
        panelRoot.addView(panel, android.widget.FrameLayout.LayoutParams(dp(300), dp(450)))
        panel.pivotX = 0f
        panel.pivotY = 0f
        overlayPanel = panelRoot

        val sidebar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            background = glass(0xB0DDE1EA.toInt(), 19, 0x55AEB8CC.toInt())
            setPadding(dp(3), dp(6), dp(3), dp(6))
        }
        panel.addView(sidebar, LinearLayout.LayoutParams(dp(46), LinearLayout.LayoutParams.MATCH_PARENT).apply {
            marginEnd = dp(9)
        })

        val main = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glass(0x80F4F6FA.toInt(), 19, 0x44AEB8CC.toInt())
            setPadding(dp(10), dp(9), dp(10), dp(8))
        }
        panel.addView(main, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))

        var refreshActivePage: () -> Unit = {}
        var openSettingsPage: () -> Unit = {}
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val headerBlock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headerBlock.addView(label("CastDoo console", 9f, cyan, true).apply {
            gravity = Gravity.START
        })
        val mode = label(
            if (streaming.value && recording.value) "Live + recording"
            else if (recording.value) "Local recording" else "Live session",
            16f, 0xFF22252F.toInt(), true
        ).apply { gravity = Gravity.START; setPadding(dp(1), dp(4), 0, 0) }
        overlayModeLabel = mode
        headerBlock.addView(mode)
        header.addView(headerBlock, LinearLayout.LayoutParams(0, dp(44), 1f))
        val sessionBadge = label(if (streaming.value) "● Live" else "● Rec", 9f, if (streaming.value) 0xFF3D7BE8.toInt() else accent, true).apply {
            background = glass(0xFFECEFF5.toInt(), 12, 0x66D6598F.toInt())
            setPadding(dp(9), dp(7), dp(9), dp(7))
            maxLines = 1
        }
        header.addView(sessionBadge, LinearLayout.LayoutParams(-2, dp(32)).apply { marginEnd = dp(5) })
        header.addView(action("↻", 0xFFDCE8FB.toInt()) { refreshActivePage() }, LinearLayout.LayoutParams(dp(38), dp(40)).apply { marginEnd = dp(5) })
        header.addView(action("⚙", 0xFFE8EAF1.toInt()) { openSettingsPage() }, LinearLayout.LayoutParams(dp(38), dp(40)).apply { marginEnd = dp(5) })
        val close = label("×", 22f, 0xFFB03A6C.toInt(), true).apply {
            background = glass(0xFFFBE1EC.toInt(), 14, 0x66D6598F.toInt())
            isClickable = true
            isFocusable = true
            contentDescription = "Close controls"
            setOnClickListener { panelRoot.visibility = View.GONE }
        }
        header.addView(close, LinearLayout.LayoutParams(dp(40), dp(40)))
        main.addView(header)
        val connectionLine = label(if (streaming.value) "Connected · ${networkHealth.value}" else "Local capture · ready", 9f, 0xFF666D82.toInt(), true).apply {
            gravity = Gravity.START
            background = glass(0xFFECEFF5.toInt(), 10, 0x44AEB8CC.toInt())
            setPadding(dp(9), dp(6), dp(9), dp(6))
        }
        overlayConnectionLabel = connectionLine
        main.addView(connectionLine, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(27)).apply { topMargin = dp(4) })
        val overlaySettingsPrefs = getSharedPreferences("castdoo_overlay_settings", MODE_PRIVATE)
        fun settingEnabled(key: String, default: Boolean = true) = overlaySettingsPrefs.getBoolean(key, default)

        val pageHost = android.widget.FrameLayout(this)
        // A slow moving colour wash behind the pages, like a looping video background.
        if (fancy) pageHost.addView(OverlayAmbientView(this), android.widget.FrameLayout.LayoutParams(-1, -1))
        main.addView(pageHost, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = dp(5) })

        val pageNames = listOf("Status", "Scenes", "Graphics", "Party", "Chat", "Settings", "More")
        val pageIcons = listOf("📊", "🎬", "🎨", "👥", "💬", "⚙️", "☰")
        val pages = linkedMapOf<String, View>()
        val navButtons = linkedMapOf<String, TextView>()
        var activePage = "Status"
        var onPageShown: (String) -> Unit = {}

        fun addPage(name: String): LinearLayout {
            // Each page scrolls on its own, so the console keeps one fixed size however many
            // options a page holds. fillViewport lets short pages stretch their weighted rows.
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(2), dp(1), dp(2), dp(6))
            }
            val scroll = android.widget.ScrollView(this).apply {
                isFillViewport = true
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                visibility = View.GONE
                addView(body, android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
                ))
            }
            pageHost.addView(scroll, android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            ))
            pages[name] = scroll
            return body
        }
        fun showPage(name: String) {
            activePage = name
            pages.forEach { (key, page) ->
                page.visibility = if (key == name) View.VISIBLE else View.GONE
            }
            navButtons.forEach { (key, button) ->
                button.background = glass(
                    if (key == name) 0xFFD6E3FC.toInt() else 0xFFEEF0F5.toInt(),
                    13,
                    if (key == name) 0xFF3D7BE8.toInt() else 0x44AEB8CC.toInt()
                )
                button.setTextColor(if (key == name) cyan else 0xFF666D82.toInt())
                button.elevation = if (key == name) dp(7).toFloat() else 0f
            }
            if (fancy) {
                pages[name]?.let { page ->
                    page.alpha = 0f
                    page.translationX = dp(18).toFloat()
                    page.animate().alpha(1f).translationX(0f).setDuration(240)
                        .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
                    val body = (page as? android.view.ViewGroup)?.getChildAt(0) as? android.view.ViewGroup
                    if (body != null) for (i in 0 until body.childCount) {
                        val child = body.getChildAt(i)
                        child.alpha = 0f
                        child.translationY = dp(14).toFloat()
                        child.animate().alpha(1f).translationY(0f).setStartDelay(i * 45L).setDuration(300)
                            .setInterpolator(android.view.animation.OvershootInterpolator(1.3f)).start()
                    }
                }
                navButtons[name]?.let { nav ->
                    nav.scaleX = .7f; nav.scaleY = .7f
                    nav.animate().scaleX(1f).scaleY(1f).setDuration(320)
                        .setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
                }
            }
            onPageShown(name)
        }
        openSettingsPage = {
            if (activePage == "Chat") {
                getSharedPreferences("streamforge_studio", MODE_PRIVATE).edit().putBoolean("open_chat_tab", true).apply()
                startActivity(Intent(this, app.streamforge.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            } else showPage("Settings")
        }

        sidebar.addView(label("CD", 17f, 0xFFFFFFFF.toInt(), true).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFD6598F.toInt(), 0xFF3D7BE8.toInt())).apply { cornerRadius = dp(15).toFloat() }
            elevation = dp(3).toFloat()
        }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { bottomMargin = dp(5) })
        pageNames.forEachIndexed { index, name ->
            val nav = label("${pageIcons[index]}\n$name", 8f, 0xFF666D82.toInt(), true).apply {
                background = glass(0xFFEEF0F5.toInt(), 11, 0)
                contentDescription = name
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                    showPage(name)
                }
            }
            navButtons[name] = nav
            sidebar.addView(nav, LinearLayout.LayoutParams(dp(44), dp(40)).apply { bottomMargin = dp(4) })
        }
        sidebar.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        sidebar.addView(label("●", 12f, if (recording.value) accent else 0xFFD6598F.toInt(), true))

        val statusPage = addPage("Status")
        var fitPagesWithoutScrolling: () -> Unit = {}
        fun tileRow(vararg views: View): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            views.forEachIndexed { index, view ->
                addView(view, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (index < views.lastIndex) marginEnd = dp(7)
                })
            }
        }
        fun tile(glyph: String, caption: String, tint: Int, ink: Int = 0xFF22252F.toInt(), onClick: () -> Unit): TextView =
            action(caption, tint, onClick).apply {
                text = overlayTileText(glyph, caption)
                setTextColor(ink)
                textSize = 11f
                minHeight = dp(44)
            }

        // Session card: timer first, everything else supports it
        val sessionCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFFFBE3EE.toInt(), 0xFFDCE8FD.toInt())).apply {
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), 0x66D6598F.toInt())
            }
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        val timerColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val timer = label("00:00:00", 26f, 0xFF22252F.toInt(), true).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(2)) }
        overlayTimerLabel = timer
        timerColumn.addView(timer)
        val stats = label("", 10f, 0xFF3B4152.toInt()).apply { gravity = Gravity.START; setPadding(0, 0, 0, 0) }
        overlayStatsLabel = stats
        timerColumn.addView(stats)
        sessionCard.addView(timerColumn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val refreshRate = runCatching {
            @Suppress("DEPRECATION")
            (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.refreshRate.toInt().coerceAtLeast(1)
        }.getOrDefault(0)
        val batteryPct = runCatching {
            getSystemService(android.os.BatteryManager::class.java)
                ?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
                ?.takeIf { it in 0..100 }?.let { "$it%" } ?: "—"
        }.getOrDefault("—")
        val sideInfo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        sideInfo.addView(label("Battery $batteryPct", 11f, 0xFF3B4152.toInt(), true).apply { gravity = Gravity.END })
        sideInfo.addView(label(if (refreshRate > 0) "Display ${refreshRate} Hz" else "Display", 10f, 0xFF666D82.toInt()).apply { gravity = Gravity.END })
        sessionCard.addView(sideInfo)
        statusPage.addView(sessionCard, LinearLayout.LayoutParams(-1, -2))

        // Quick controls: large tiles that stretch to use the space the panel has
        val pause = tile(if (recordingPaused.value) "▶" else "Ⅱ", if (recordingPaused.value) "Resume" else "Pause", 0xFFD6E3FC.toInt(), 0xFF1F57B8.toInt()) {
            if (recording.value) toggleRecordingPause() else markMoment()
        }.apply {
            if (!recording.value) text = overlayTileText("★", "Moment")
        }
        overlayPauseLabel = pause
        val screenshot = tile("▣", "Shot", 0xFFE3E7F0.toInt()) { saveOverlayScreenshot() }
        overlayMicTiles.clear()
        fun micTile(): TextView = tile("🎤", "Mic", 0xFFDCEEE6.toInt()) {
            toggleMicrophone()
            overlayHandler.postDelayed({ styleMicTiles() }, 230L)
        }.also { overlayMicTiles.add(it) }
        val micToggle = micTile()
        overlayMicMuteAction = micToggle
        overlayMicLabel = micToggle
        val privacy = tile("◐", if (privacyModeEnabled) "Hidden" else "Privacy", 0xFFECE4F4.toInt()) {
            privacyModeEnabled = !privacyModeEnabled
            applyScene(activeSceneIndex)
            status.value = if (privacyModeEnabled) "Privacy mode · Be right back is on stream" else "Privacy mode ended"
            android.widget.Toast.makeText(this, status.value, android.widget.Toast.LENGTH_SHORT).show()
            overlayRoot?.let { updateOverlayLabels(it) }
        }
        styleMicTiles()
        statusPage.addView(tileRow(pause, screenshot, micToggle, privacy), LinearLayout.LayoutParams(-1, -2, 1f).apply { topMargin = dp(7) })

        // Sound mixer: mic, game and teammates, directly under the mic button
        val studioPrefs = getSharedPreferences("streamforge_studio", 0)
        var teammateVolume = studioPrefs.getFloat("overlay_teammate_volume", 1f).coerceIn(0f, 1f)
        fun applyTeammateVolume() {
            PartyVoiceService.state.value.participants.forEach { PartyVoiceService.setRemoteVolume(this, it.id, teammateVolume) }
        }
        val levelBars = ArrayList<Triple<android.widget.SeekBar, () -> Float, Int>>()
        overlayAudioMeters.clear()
        fun levelRow(caption: String, getter: () -> Float, maxPct: Int, onChange: (Float) -> Unit): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label(caption, 10f, 0xFF3B4152.toInt(), true).apply { gravity = Gravity.START }, LinearLayout.LayoutParams(dp(54), -2))
            val bar = android.widget.SeekBar(this@StreamService).apply {
                max = maxPct
                progress = (getter() * 100).toInt().coerceIn(0, maxPct)
                progressTintList = android.content.res.ColorStateList.valueOf(0xFF3D7BE8.toInt())
                thumbTintList = android.content.res.ColorStateList.valueOf(0xFFD6598F.toInt())
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) { if (fromUser) onChange(progress / 100f) }
                    override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
                })
            }
            levelBars.add(Triple(bar, getter, maxPct))
            addView(bar, LinearLayout.LayoutParams(0, dp(28), 1f))
        }
        fun soundCard(): LinearLayout = glassCard().apply {
            fun addMeter() {
                val meter = OverlayAudioMeter(this@StreamService)
                overlayAudioMeters.add(meter)
                addView(meter, LinearLayout.LayoutParams(-1, dp(7)).apply { topMargin = dp(2); bottomMargin = dp(1) })
            }
            addMeter()
            addView(levelRow("Mic", { microphoneGain.value }, 200) { updateAudioMix(it, gameAudioGain.value) })
            addMeter()
            addView(levelRow("Device", { gameAudioGain.value }, 200) { updateAudioMix(microphoneGain.value, it) })
            addMeter()
            addView(levelRow("Party", { teammateVolume }, 100) {
                teammateVolume = it.coerceIn(0f, 1f)
                studioPrefs.edit().putFloat("overlay_teammate_volume", teammateVolume).apply()
                applyTeammateVolume()
            })
        }
        val statusSoundCard = soundCard()
        statusPage.addView(statusSoundCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
        val stop = action(if (recording.value) "Stop and save recording" else "End live", 0xFFFBE1EC.toInt()) {
            if (recording.value) stopRecording() else stopStream("Stream stopped")
        }.apply { setTextColor(0xFFB03A6C.toInt()); textSize = 12f; minHeight = dp(38) }
        statusPage.addView(stop, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(7) })

        // Scenes: the app's own scenes (defaults included) as a swipeable carousel, no recording needed
        val scenesPage = addPage("Scenes")
        val scenesHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scenesPage.addView(scenesHost)
        fun readScenes(): org.json.JSONArray = runCatching {
            val raw = getSharedPreferences("streamforge_studio", 0).getString("scenes", "").orEmpty()
            val list = app.streamforge.ui.decodeScenes(raw).scenes.ifEmpty { app.streamforge.ui.defaultScenes() }
            org.json.JSONArray(app.streamforge.ui.encodeScenes(list))
        }.getOrDefault(org.json.JSONArray())
        var sceneViewIndex = -1
        var renderSceneMetaRef: () -> Unit = {}
        fun renderSceneMeta() = renderSceneMetaRef()
        lateinit var renderScenes: () -> Unit
        fun useScene(index: Int) {
            val prefs = getSharedPreferences("streamforge_studio", 0)
            val scenes = readScenes()
            if (prefs.getString("scenes", "").orEmpty().isBlank() && scenes.length() > 0) {
                prefs.edit().putString("scenes", scenes.toString()).apply()
            }
            applyScene(index)
            prefs.edit().putInt("active_scene", index).apply()
            activeSceneIndex = index
            status.value = "Scene applied"
            renderScenes()
        }
        renderScenes = {
            scenesHost.removeAllViews()
            val scenes = readScenes()
            val count = scenes.length()
            if (count == 0) {
                scenesHost.addView(glassCard().apply {
                    addView(label("No scenes yet", 13f, 0xFF22252F.toInt(), true).apply { gravity = Gravity.START })
                    addView(label("Create a scene in CastDoo and it shows up here.", 10.5f, 0xFF666D82.toInt()).apply { gravity = Gravity.START; setPadding(0, dp(4), 0, 0) })
                })
            } else {
                val live = activeSceneIndex.coerceIn(0, count - 1)
                if (sceneViewIndex !in 0 until count) sceneViewIndex = live
                val cardW = dp(196)
                val gap = dp(8)
                val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val scroller = object : android.widget.HorizontalScrollView(this) {
                    override fun onInterceptTouchEvent(ev: android.view.MotionEvent): Boolean {
                    if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN || ev.actionMasked == android.view.MotionEvent.ACTION_MOVE) {
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    val intercepted = super.onInterceptTouchEvent(ev)
                    if (ev.actionMasked == android.view.MotionEvent.ACTION_UP || ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL) {
                        parent?.requestDisallowInterceptTouchEvent(false)
                    }
                    return intercepted
                }
                override fun onTouchEvent(ev: android.view.MotionEvent): Boolean {
                        val handled = super.onTouchEvent(ev)
                        if (ev.actionMasked == android.view.MotionEvent.ACTION_UP || ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL) {
                            postDelayed({
                                val target = ((scrollX + (cardW + gap) / 2) / (cardW + gap)).coerceIn(0, count - 1)
                                smoothScrollTo(target * (cardW + gap), 0)
                                if (target != sceneViewIndex) { sceneViewIndex = target; renderSceneMeta() }
                            }, 140)
                        }
                        return handled
                    }
                }.apply {
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = View.OVER_SCROLL_NEVER
                    clipToPadding = false
                    addView(strip)
                }
                for (i in 0 until count) {
                    val scene = scenes.optJSONObject(i) ?: continue
                    strip.addView(OverlaySceneThumb(this, scene.optJSONArray("layers"), true), LinearLayout.LayoutParams(cardW, dp(104)).apply {
                        if (i < count - 1) marginEnd = gap
                    })
                }
                scenesHost.addView(scroller, LinearLayout.LayoutParams(-1, dp(104)))
                scroller.post { scroller.scrollTo(sceneViewIndex * (cardW + gap), 0) }
                val nameLabel = label("", 12f, 0xFF22252F.toInt(), true).apply { setPadding(0, dp(6), 0, dp(2)) }
                val dots = label("", 11f, 0xFF3D7BE8.toInt(), true)
                val useButton = action("Use this scene", 0xFFD6598F.toInt()) {}
                scenesHost.addView(nameLabel)
                scenesHost.addView(dots)
                scenesHost.addView(useButton, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(6) })
                scenesHost.addView(label("Swipe left or right to browse", 9.5f, 0xFF666D82.toInt()).apply { setPadding(0, dp(5), 0, 0) })
                renderSceneMetaRef = {
                    val name = scenes.optJSONObject(sceneViewIndex)?.optString("name").orEmpty().ifBlank { "Scene ${sceneViewIndex + 1}" }
                    val onAir = sceneViewIndex == live
                    nameLabel.text = "$name   ${sceneViewIndex + 1} / $count"
                    dots.text = (0 until count).joinToString(" ") { if (it == sceneViewIndex) "●" else "○" }
                    useButton.text = if (onAir) "On air now" else "Use this scene"
                    useButton.background = glass(if (onAir) 0xFFDCEEE6.toInt() else 0xFFD6598F.toInt(), 13, 0)
                    useButton.setTextColor(if (onAir) 0xFF1F7A5C.toInt() else 0xFFFFFFFF.toInt())
                    useButton.setOnClickListener {
                        useButton.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                        if (!onAir) useScene(sceneViewIndex)
                    }
                }
                renderSceneMeta()
            }
        }
        renderScenes()

        // Graphics: the app's colour grading with +/- steps, reset and a live sample preview
        val graphicsPage = addPage("Graphics")
        val gradingPreview = OverlayGradingPreview(this)
        graphicsPage.addView(gradingPreview, LinearLayout.LayoutParams(-1, dp(96)))
        val valueLabels = HashMap<String, TextView>()
        fun grade(): FloatArray = floatArrayOf(colorBrightness.value, colorContrast.value, colorSaturation.value, colorSharpness.value)
        fun refreshGrade() {
            val g = grade()
            gradingPreview.update(g[0], g[1], g[2])
            valueLabels["Brightness"]?.text = String.format(Locale.US, "%.2f", g[0])
            valueLabels["Contrast"]?.text = String.format(Locale.US, "%.2f", g[1])
            valueLabels["Saturation"]?.text = String.format(Locale.US, "%.2f", g[2])
            valueLabels["Sharpness"]?.text = String.format(Locale.US, "%.2f", g[3])
        }
        fun setGrade(b: Float, c: Float, sat: Float, sh: Float) {
            updateColorTuning(b, c, sat, sh)
            getSharedPreferences("streamforge_studio", 0).edit()
                .putFloat("color_brightness", colorBrightness.value).putFloat("color_contrast", colorContrast.value)
                .putFloat("color_saturation", colorSaturation.value).putFloat("color_sharpness", colorSharpness.value).apply()
            refreshGrade()
        }
        fun stepper(caption: String, index: Int, step: Float): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            fun change(delta: Float) {
                val g = grade()
                g[index] = g[index] + delta
                setGrade(g[0], g[1], g[2], g[3])
            }
            addView(label(caption, 10.5f, 0xFF3B4152.toInt(), true).apply { gravity = Gravity.START }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(action("−", 0xFFE3E7F0.toInt()) { change(-step) }.apply { textSize = 16f; minHeight = dp(30) }, LinearLayout.LayoutParams(dp(36), dp(30)))
            val value = label("", 11f, 0xFF22252F.toInt(), true)
            valueLabels[caption] = value
            addView(value, LinearLayout.LayoutParams(dp(42), -2))
            addView(action("+", 0xFFD6E3FC.toInt()) { change(step) }.apply { textSize = 16f; minHeight = dp(30) }, LinearLayout.LayoutParams(dp(36), dp(30)))
        }
        graphicsPage.addView(glassCard().apply {
            addView(stepper("Brightness", 0, 0.02f))
            addView(stepper("Contrast", 1, 0.02f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            addView(stepper("Saturation", 2, 0.05f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            addView(stepper("Sharpness", 3, 0.02f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        graphicsPage.addView(tileRow(
            tile("↺", "Reset", 0xFFFBE1EC.toInt(), 0xFFB03A6C.toInt()) { setGrade(1f, 1f, 1f, 0f) },
            tile("✦", "Vivid", 0xFFF8EADF.toInt(), 0xFFB8631C.toInt()) { setGrade(1.02f, 1.18f, 1.35f, 0.18f) },
            tile("◼", "Cinema", 0xFFECE4F4.toInt(), 0xFF5B4BD6.toInt()) { setGrade(0.96f, 1.22f, 0.82f, 0.12f) }
        ), LinearLayout.LayoutParams(-1, -2, 1f).apply { topMargin = dp(6) })
        graphicsPage.addView(label("Sample preview. Changes apply to your stream and recording straight away.", 9f, 0xFF666D82.toInt()).apply {
            gravity = Gravity.START; setPadding(dp(2), dp(4), 0, 0)
        })
        refreshGrade()

        // Audio
        val audioPage = addPage("Audio")
        audioPage.addView(heading("Live audio mix"))
        audioPage.addView(soundCard())
        audioPage.addView(glassCard().apply {
            addView(label("Mic  ·  Your voice", 10f, 0xFF303747.toInt(), true))
            addView(label("Game / device  ·  Screen and game audio", 10f, 0xFF303747.toInt(), true).apply { setPadding(0, dp(5), 0, 0) })
            addView(label("Party / team  ·  Remote voice chat", 10f, 0xFF303747.toInt(), true).apply { setPadding(0, dp(5), 0, 0) })
            addView(label("Background audio is included in device audio; it is not independently captured by the current mixer.", 9f, 0xFF666D82.toInt()).apply { setPadding(0, dp(7), 0, 0) })
        })
        audioPage.addView(tileRow(
            micTile(),
            tile("🔊", "Team sound", 0xFFD6E3FC.toInt(), 0xFF1F57B8.toInt()) {
                val voice = PartyVoiceService.state.value
                PartyVoiceService.setSpeakerEnabled(this, !voice.speakerEnabled)
            }
        ), LinearLayout.LayoutParams(-1, -2, 1f).apply { topMargin = dp(7) })

        // Chat: reuse the exact YouTube link saved by the Studio Chat tab.
        val chatPage = addPage("Chat")
        // ScrollView normally measures its child as wrap-content; force this page body to
        // the viewport height so the weighted WebView receives the entire remaining area.
        chatPage.layoutParams = android.widget.FrameLayout.LayoutParams(-1, -1)
        val chatWebView = WebView(this).apply {
            setBackgroundColor(AndroidColor.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.mediaPlaybackRequiresUserGesture = false
            isNestedScrollingEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE ->
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
            isVerticalScrollBarEnabled = true
            isHorizontalScrollBarEnabled = false
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    view.evaluateJavascript(YouTubeLiveChatUrl.hideChromeCss(), null)
                }
            }
        }
        chatPage.addView(heading("YouTube live chat"))
        // Reclaim the small unused strip below the chat without changing popup dimensions.
        chatPage.setPadding(dp(2), dp(1), dp(2), 0)
        chatPage.addView(chatWebView, LinearLayout.LayoutParams(-1, 0, 1f))
        val chatStatus = label("Paste a YouTube LIVE link in Studio → Chat.", 10f, 0xFF596174.toInt()).apply {
            gravity = Gravity.START
            setPadding(dp(2), dp(1), dp(2), 0)
        }
        chatPage.addView(chatStatus, LinearLayout.LayoutParams(-1, dp(16)))
        chatPage.post {
            val savedLink = getSharedPreferences("streamforge_chat", MODE_PRIVATE).getString("youtube_video_id", "").orEmpty()
            val target = YouTubeLiveChatUrl.toChatUrl(savedLink)
            if (target != null) {
                chatStatus.text = "Loading YouTube live chat…"
                chatWebView.loadUrl(target)
            }
        }

        refreshActivePage = {
            if (activePage == "Chat") {
                val savedLink = getSharedPreferences("streamforge_chat", MODE_PRIVATE).getString("youtube_video_id", "").orEmpty()
                val target = YouTubeLiveChatUrl.toChatUrl(savedLink)
                if (target != null) chatWebView.reload() else chatStatus.text = "Add a YouTube LIVE link in Studio → Chat first."
            } else { overlayPartyRefresh?.invoke() }
        }

        // Party: Join and Create are separate pages. Inside a room both show the room.
        val user = FirebaseAuth.getInstance().currentUser
        val fallbackName = user?.displayName?.takeIf { it.isNotBlank() } ?: "CastDoo member"
        overlayPartyNameLabel = label(fallbackName, 12f, 0xFF22252F.toInt())
        val joinPage = addPage("Party")
        var partyMode = "Join"
        var codeInput = ""
        var joinMessage = ""
        var joining = false
        var lastPartySignature = ""
        val partyNameChoices = listOf("Gaming Party", "After Hours", "Pixel Lounge", "Squad Central", "Victory Room", "Creator Corner", "Next Match", "Party Base")
        var createName = partyNameChoices.random()
        var createPublic = true
        lateinit var renderJoin: () -> Unit
        lateinit var renderCreate: () -> Unit
        fun pill(text: String, fill: Int, textColor: Int, stroke: Int = 0, onClick: (() -> Unit)? = null) = label(text, 11f, textColor, true).apply {
            background = glass(fill, 13, stroke)
            minHeight = dp(34)
            if (onClick != null) {
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                    if (fancy) animate().scaleX(.9f).scaleY(.9f).setDuration(70).withEndAction {
                        animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
                    }.start()
                    runCatching { onClick() }.onFailure { status.value = "Action failed: ${it.message ?: "please try again"}" }
                }
            }
        }
        fun partyRow(vararg views: View, height: Int = 36): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            views.forEachIndexed { index, view ->
                addView(view, LinearLayout.LayoutParams(0, dp(height), 1f).apply { if (index < views.lastIndex) marginEnd = dp(5) })
            }
        }
        lateinit var applyPartyMode: () -> Unit
        fun rerenderParty() { applyPartyMode(); if (PartyVoiceService.active.value || partyMode == "Join") renderJoin() else renderCreate() }
        fun renderInRoom(host: LinearLayout) {
            val voice = PartyVoiceService.state.value
            val prefsParty = getSharedPreferences("streamforge_party", 0)
            val roomId = prefsParty.getString("room_id", "").orEmpty()
            val roomLabel = prefsParty.getString("room_name", "").orEmpty().ifBlank { "Party" }
            host.addView(glassCard().apply {
                addView(label("You are in this room", 9.5f, 0xFFD6598F.toInt(), true).apply { gravity = Gravity.START })
                addView(label(roomLabel, 15f, 0xFF22252F.toInt(), true).apply { gravity = Gravity.START })
                addView(label("Code $roomId  ·  ${voice.participants.size.coerceAtLeast(1)} here  ·  ${if (voice.mediaConnected) "Voice connected" else voice.status}", 9.5f, 0xFF666D82.toInt()).apply { gravity = Gravity.START })
            })
            host.addView(heading("In the room"))
            val friendNames = CastDooChatBridge.contacts.map { it.name.trim().lowercase() }.toSet()
            val people = voice.participants.take(6)
            if (people.isEmpty()) {
                host.addView(label("Waiting for others to join", 10.5f, 0xFF666D82.toInt()).apply { gravity = Gravity.START })
            } else {
                people.chunked(2).forEach { pair ->
                    val chips = pair.map { person ->
                        val talking = person.id in voice.speaking
                        val isFriend = person.name.trim().lowercase() in friendNames
                        pill(
                            (if (person.muted) "🔇 " else if (talking) "● " else if (isFriend) "♥ " else "") + person.name.take(12),
                            if (talking) 0xFFFBE1EC.toInt() else if (isFriend) 0xFFD6E3FC.toInt() else 0xFFECEFF5.toInt(),
                            if (talking) 0xFFB03A6C.toInt() else if (isFriend) 0xFF1F57B8.toInt() else 0xFF22252F.toInt(),
                            if (talking) 0xFFD6598F.toInt() else 0
                        ).apply { textSize = 10.5f; minHeight = dp(28) }
                    }
                    val rowViews = ArrayList<View>(chips)
                    if (rowViews.size == 1) rowViews.add(View(this))
                    host.addView(partyRow(*rowViews.toTypedArray(), height = 28), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
                }
                if (voice.participants.size > 6) host.addView(label("+${voice.participants.size - 6} more", 9.5f, 0xFF666D82.toInt()).apply { gravity = Gravity.START })
            }
            host.addView(tileRow(
                tile(if (voice.micEnabled) "🎤" else "🔇", if (voice.micEnabled) "Mic on" else "Mic off", if (voice.micEnabled) 0xFF2FA878.toInt() else 0xFFD6598F.toInt(), 0xFFFFFFFF.toInt()) { PartyVoiceService.setMicEnabled(this, !voice.micEnabled) },
                tile(if (voice.speakerEnabled) "🔊" else "🔈", if (voice.speakerEnabled) "Sound" else "Muted", if (voice.speakerEnabled) 0xFF3D7BE8.toInt() else 0xFFD6598F.toInt(), 0xFFFFFFFF.toInt()) { PartyVoiceService.setSpeakerEnabled(this, !voice.speakerEnabled) },
                tile("⧉", "Copy", 0xFFE3E7F0.toInt()) {
                    getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("CastDoo party code", roomId))
                    status.value = "Party code copied"
                },
                tile("⎋", "Leave", 0xFFFBE1EC.toInt(), 0xFFB03A6C.toInt()) {
                    PartyVoiceService.leave(this)
                    prefsParty.edit().remove("room_id").remove("voice_token").remove("room_name").apply()
                    joinMessage = "You left the party"
                    codeInput = ""
                }
            ), LinearLayout.LayoutParams(-1, -2, 1f).apply { topMargin = dp(6) })
        }
        val joinHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val createHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val modeBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun modePill(mode: String, caption: String): TextView = pill(caption, 0xFFECEFF5.toInt(), 0xFF666D82.toInt()) {
            partyMode = mode; joinMessage = ""; lastPartySignature = ""; rerenderParty()
        }
        val joinModePill = modePill("Join", "Join a party")
        val createModePill = modePill("Create", "Create a party")
        modeBar.addView(joinModePill, LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(5) })
        modeBar.addView(createModePill, LinearLayout.LayoutParams(0, dp(34), 1f))
        joinPage.addView(modeBar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        joinPage.addView(joinHost, LinearLayout.LayoutParams(-1, -2))
        joinPage.addView(createHost, LinearLayout.LayoutParams(-1, -2))
        applyPartyMode = {
            val inRoom = PartyVoiceService.active.value
            modeBar.visibility = if (inRoom) View.GONE else View.VISIBLE
            joinHost.visibility = if (inRoom || partyMode == "Join") View.VISIBLE else View.GONE
            createHost.visibility = if (!inRoom && partyMode == "Create") View.VISIBLE else View.GONE
            val on = partyMode == "Join"
            joinModePill.background = glass(if (on) 0xFFD6E3FC.toInt() else 0xFFECEFF5.toInt(), 13, if (on) 0xFF3D7BE8.toInt() else 0)
            joinModePill.setTextColor(if (on) 0xFF1F57B8.toInt() else 0xFF666D82.toInt())
            createModePill.background = glass(if (!on) 0xFFFBE1EC.toInt() else 0xFFECEFF5.toInt(), 13, if (!on) 0xFFD6598F.toInt() else 0)
            createModePill.setTextColor(if (!on) 0xFFB03A6C.toInt() else 0xFF666D82.toInt())
        }
        renderJoin = {
            joinHost.removeAllViews()
            if (PartyVoiceService.active.value) renderInRoom(joinHost) else {
                val prefsParty = getSharedPreferences("streamforge_party", 0)
                val savedRoom = prefsParty.getString("room_id", "").orEmpty()
                val savedName = prefsParty.getString("room_name", "").orEmpty().ifBlank { "last party" }
                joinHost.addView(label("Join a party", 14f, 0xFF22252F.toInt(), true).apply { gravity = Gravity.START; setPadding(dp(2), 0, 0, dp(4)) })
                joinHost.addView(
                    label(codeInput.ifEmpty { "Enter party code" }, if (codeInput.isEmpty()) 12f else 22f,
                        if (codeInput.isEmpty()) 0xFF666D82.toInt() else 0xFF22252F.toInt(), true).apply {
                        background = glass(0xB8F8F9FC.toInt(), 14, if (codeInput.length >= 6) 0xCCD6598F.toInt() else 0x55AEB8CC)
                    },
                    LinearLayout.LayoutParams(-1, dp(42))
                )
                listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("-", "0", "⌫")).forEach { keyRow ->
                    joinHost.addView(
                        partyRow(*keyRow.map { key ->
                            pill(key, 0xFFECEFF5.toInt(), 0xFF22252F.toInt()) {
                                codeInput = if (key == "⌫") codeInput.dropLast(1) else if (codeInput.length < 8) codeInput + key else codeInput
                                joinMessage = ""
                                renderJoin()
                            }.apply { textSize = 15f; minHeight = dp(30) }
                        }.toTypedArray(), height = 31),
                        LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
                    )
                }
                val canJoin = codeInput.length >= 6 && !joining
                joinHost.addView(
                    pill(if (joining) "Joining…" else "Join party", if (canJoin) 0xFFD6598F.toInt() else 0xFFE3E7F0.toInt(), if (canJoin) 0xFFFFFFFF.toInt() else 0xFF8A90A3.toInt()) {
                        if (!canJoin) return@pill
                        joining = true; joinMessage = ""
                        renderJoin()
                        overlayScope.launch {
                            val failure = app.streamforge.ui.quickJoinPartyFromOverlay(this@StreamService, codeInput)
                            joining = false
                            if (failure == null) { joinMessage = ""; codeInput = "" } else joinMessage = failure
                            renderJoin()
                        }
                    },
                    LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(6) }
                )
                if (savedRoom.isNotBlank()) {
                    joinHost.addView(pill("Rejoin $savedName", 0xFFD6E3FC.toInt(), 0xFF1F57B8.toInt()) {
                        if (joining) return@pill
                        joining = true
                        renderJoin()
                        overlayScope.launch {
                            val failure = app.streamforge.ui.quickJoinPartyFromOverlay(this@StreamService, savedRoom)
                            joining = false
                            joinMessage = failure.orEmpty()
                            renderJoin()
                        }
                    }, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(5) })
                }
                if (joinMessage.isNotBlank()) joinHost.addView(label(joinMessage, 9.5f, 0xFFD6598F.toInt()).apply { gravity = Gravity.START; setPadding(dp(2), dp(5), 0, 0) })
            }
        }
        renderCreate = {
            createHost.removeAllViews()
            if (PartyVoiceService.active.value) Unit else {
                createHost.addView(label("Create a party", 14f, 0xFF22252F.toInt(), true).apply { gravity = Gravity.START; setPadding(dp(2), 0, 0, dp(6)) })
                createHost.addView(glassCard().apply {
                    addView(label("Room name", 9.5f, 0xFF666D82.toInt()).apply { gravity = Gravity.START })
                    addView(pill("$createName  ↻", 0xFFECEFF5.toInt(), 0xFF22252F.toInt()) {
                        createName = partyNameChoices.filter { it != createName }.random()
                        renderCreate()
                    }, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(3) })
                    addView(label("Who can find it", 9.5f, 0xFF666D82.toInt()).apply { gravity = Gravity.START; setPadding(0, dp(8), 0, 0) })
                    addView(partyRow(
                        pill("Public", if (createPublic) 0xFFD6E3FC.toInt() else 0xFFECEFF5.toInt(), if (createPublic) 0xFF1F57B8.toInt() else 0xFF666D82.toInt(), if (createPublic) 0xFF3D7BE8.toInt() else 0) { createPublic = true; renderCreate() },
                        pill("Private", if (!createPublic) 0xFFD6E3FC.toInt() else 0xFFECEFF5.toInt(), if (!createPublic) 0xFF1F57B8.toInt() else 0xFF666D82.toInt(), if (!createPublic) 0xFF3D7BE8.toInt() else 0) { createPublic = false; renderCreate() }
                    ), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
                })
                createHost.addView(
                    pill(if (joining) "Creating…" else "Create and join", if (joining) 0xFFE3E7F0.toInt() else 0xFF3D7BE8.toInt(), if (joining) 0xFF8A90A3.toInt() else 0xFFFFFFFF.toInt()) {
                        if (joining) return@pill
                        joining = true; joinMessage = ""
                        renderCreate()
                        overlayScope.launch {
                            val failure = app.streamforge.ui.quickCreatePartyFromOverlay(this@StreamService, createName, if (createPublic) "public" else "private")
                            joining = false
                            joinMessage = failure.orEmpty()
                            renderCreate()
                        }
                    },
                    LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(8) }
                )
                if (joinMessage.isNotBlank()) createHost.addView(label(joinMessage, 9.5f, 0xFFD6598F.toInt()).apply { gravity = Gravity.START; setPadding(dp(2), dp(5), 0, 0) })
                createHost.addView(label("Friends can join with the party code from the Join tab.", 9.5f, 0xFF666D82.toInt()).apply { gravity = Gravity.START; setPadding(dp(2), dp(8), 0, 0) })
            }
        }
        overlayPartyRefresh = refresh@{
            val voice = PartyVoiceService.state.value
            val inParty = PartyVoiceService.active.value
            val peerSignature = voice.participants.joinToString { it.id }
            if (inParty && teammateVolume < 1f && peerSignature != lastPeerSignature) { lastPeerSignature = peerSignature; applyTeammateVolume() }
            if (activePage == "Scenes") {
                val sceneSignature = "${activeSceneIndex}|${getSharedPreferences("streamforge_studio", 0).getString("scenes", "").orEmpty().hashCode()}"
                if (sceneSignature != lastSceneSignature) { lastSceneSignature = sceneSignature; renderScenes() }
            }
            // Audio levels are refreshed by audioMeterTicker from the live PCM taps.
            if (activePage != "Party") return@refresh
            val signature = "$activePage|$partyMode|$inParty|${voice.participants.joinToString { it.id + it.muted }}|${if (inParty) voice.speaking.toString() else ""}|${voice.micEnabled}|${voice.speakerEnabled}|${voice.mediaConnected}|${voice.status}"
            if (signature != lastPartySignature) { lastPartySignature = signature; rerenderParty() }
        }
        rerenderParty()
        onPageShown = { name ->
            levelBars.forEach { (bar, getter, maxPct) -> bar.progress = (getter() * 100).toInt().coerceIn(0, maxPct) }
            lastPartySignature = ""
            when (name) {
                "Scenes" -> renderScenes()
                "Party" -> rerenderParty()
                "Graphics" -> refreshGrade()
            }
        }

        val settingsPage = addPage("Settings")
        settingsPage.addView(heading("Session · read only"))
        settingsPage.addView(glassCard().apply {
            addView(label("Output  ·  " + streamResolution.value, 12f, 0xFF22252F.toInt(), true).apply { gravity = Gravity.START })
            addView(label("Frame rate  ·  " + streamFps.value + " FPS", 10.5f, 0xFF666D82.toInt()).apply { gravity = Gravity.START; setPadding(0, dp(5), 0, 0) })
            addView(label("Current bitrate  ·  " + bitrateKbps.value + " kbps", 10.5f, 0xFF666D82.toInt()).apply { gravity = Gravity.START; setPadding(0, dp(5), 0, 0) })
        })
        settingsPage.addView(heading("Popup preferences"))
        fun overlayToggle(title: String, key: String, default: Boolean = true, onChanged: (Boolean) -> Unit = {}): View =
            android.widget.CheckBox(this).apply {
                text = title
                textSize = 11f
                setTextColor(0xFF303747.toInt())
                buttonTintList = android.content.res.ColorStateList.valueOf(0xFF8065D8.toInt())
                isChecked = settingEnabled(key, default)
                setPadding(dp(3), dp(2), dp(3), dp(2))
                setOnCheckedChangeListener { _, checked ->
                    overlaySettingsPrefs.edit().putBoolean(key, checked).apply()
                    onChanged(checked)
                }
            }
        settingsPage.addView(glassCard().apply {
            addView(overlayToggle("Show connection status", "show_connection", true) { connectionLine.visibility = if (it) View.VISIBLE else View.GONE })
            addView(overlayToggle("Show Live / Recording badge", "show_session_badge", true) { sessionBadge.visibility = if (it) View.VISIBLE else View.GONE })
            addView(overlayToggle("Show audio mixer on Status", "show_status_mixer", true) { statusSoundCard.visibility = if (it) View.VISIBLE else View.GONE })
            addView(overlayToggle("Show navigation labels", "show_nav_labels", true) { show ->
                navButtons.forEach { (name, button) ->
                    val index = pageNames.indexOf(name)
                    val icon = pageIcons.getOrNull(index).orEmpty()
                    button.text = if (show) icon + " " + name else icon
                }
            })
            addView(overlayToggle("Keep screen awake while popup is open", "keep_awake", false) { panelRoot.keepScreenOn = it })
            addView(label("Popup transparency", 10f, 0xFF666D82.toInt(), true).apply { gravity = Gravity.START; setPadding(0, dp(7), 0, 0) })
            addView(android.widget.SeekBar(this@StreamService).apply {
                max = 35
                progress = overlaySettingsPrefs.getInt("panel_transparency", 0).coerceIn(0, 35)
                progressTintList = android.content.res.ColorStateList.valueOf(0xFF8065D8.toInt())
                thumbTintList = android.content.res.ColorStateList.valueOf(0xFFD6598F.toInt())
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                        if (fromUser) {
                            panel.alpha = (1f - progress / 100f).coerceIn(.65f, 1f)
                            overlaySettingsPrefs.edit().putInt("panel_transparency", progress).apply()
                        }
                    }
                    override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
                })
            }, LinearLayout.LayoutParams(-1, dp(30)))
        })
        settingsPage.addView(action("Reset popup preferences", 0xFFECE4F4.toInt()) {
            overlaySettingsPrefs.edit().clear().apply()
            connectionLine.visibility = View.VISIBLE
            sessionBadge.visibility = View.VISIBLE
            statusSoundCard.visibility = View.VISIBLE
            panel.alpha = 1f
            panelRoot.keepScreenOn = false
            showPage("Settings")
        }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })
        settingsPage.addView(label("Bitrate and output are shown for monitoring only. Stream and recording settings stay unchanged.", 9f, 0xFF666D82.toInt()).apply { setPadding(dp(2), dp(5), dp(2), 0) })

        val morePage = addPage("More")
        morePage.addView(heading("Tools"))
        morePage.addView(tileRow(
            tile("▣", "Screenshot", 0xFFE3E7F0.toInt()) { saveOverlayScreenshot() },
            tile("★", "Mark moment", 0xFFD6E3FC.toInt(), 0xFF1F57B8.toInt()) { markMoment() }
        ), LinearLayout.LayoutParams(-1, -2, 1f))
        morePage.addView(tileRow(
            tile("⌂", "Open CastDoo", 0xFFECE4F4.toInt()) {
                startActivity(Intent(this, app.streamforge.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            },
            tile("✕", "Hide panel", 0xFFEEF0F5.toInt()) { panelRoot.visibility = View.GONE }
        ), LinearLayout.LayoutParams(-1, -2, 1f).apply { topMargin = dp(7) })
        morePage.addView(heading("Session"))
        morePage.addView(action(if (recording.value) "Stop and save recording" else "End live session", 0xFFFBE1EC.toInt()) {
            if (recording.value) stopRecording() else stopStream("Stream stopped")
        }.apply { setTextColor(0xFFB03A6C.toInt()) }, LinearLayout.LayoutParams(-1, dp(48)))

        fitPagesWithoutScrolling = {}
        pageNames.forEach { name ->
            val nav = navButtons[name]
            nav?.setOnClickListener { showPage(name) }
        }
        connectionLine.visibility = if (settingEnabled("show_connection", true)) View.VISIBLE else View.GONE
        sessionBadge.visibility = if (settingEnabled("show_session_badge", true)) View.VISIBLE else View.GONE
        statusSoundCard.visibility = if (settingEnabled("show_status_mixer", true)) View.VISIBLE else View.GONE
        panel.alpha = (1f - overlaySettingsPrefs.getInt("panel_transparency", 0) / 100f).coerceIn(.65f, 1f)
        panelRoot.keepScreenOn = settingEnabled("keep_awake", false)
        navButtons.forEach { (name, button) ->
            val index = pageNames.indexOf(name)
            val icon = pageIcons.getOrNull(index).orEmpty()
            button.text = if (settingEnabled("show_nav_labels", true)) icon + " " + name else icon
        }
        showPage("Status")
        fitPagesWithoutScrolling()

        // Firebase profile name is resolved from the signed-in account, then the user's Firestore profile.
        user?.uid?.let { uid ->
            runCatching {
                FirebaseFirestore.getInstance().collection("users").document(uid).get()
                    .addOnSuccessListener { doc ->
                        val name = listOf("displayName", "username", "name")
                            .firstNotNullOfOrNull { key -> doc.getString(key)?.takeIf { it.isNotBlank() } }
                            ?: FirebaseAuth.getInstance().currentUser?.displayName
                            ?: fallbackName
                        overlayPartyNameLabel?.text = name
                    }
            }
        }

        var screenWidthDp = (resources.displayMetrics.widthPixels / density).toInt()
        var screenHeightDp = (resources.displayMetrics.heightPixels / density).toInt()
        var isLandscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        fun currentPanelWidth(): Int = if (isLandscape) {
            (screenWidthDp * 0.62f).toInt().coerceAtMost(screenWidthDp - 24).coerceAtLeast(240)
        } else {
            (screenWidthDp - 28).coerceIn(300, 500)
        }
        var panelWidth = currentPanelWidth()
        // Preserve the existing fixed height; landscape changes width only.
        val panelHeight = 450
        val panelParams = WindowManager.LayoutParams(
            (dp(panelWidth) * uiScale).toInt(), (dp(panelHeight) * uiScale).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (isLandscape) dp(screenWidthDp - panelWidth - 12) else dp(8)
            y = if (isLandscape) dp(24) else dp(12)
        }

        fun positionPanelWithBubble() {
            // Re-read orientation and dimensions every time the popup opens or moves.
            // The overlay service can survive the game's portrait-to-landscape rotation.
            screenWidthDp = (resources.displayMetrics.widthPixels / density).toInt()
            screenHeightDp = (resources.displayMetrics.heightPixels / density).toInt()
            isLandscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            panelWidth = currentPanelWidth()
            val screenWidth = resources.displayMetrics.widthPixels
            val screenHeight = resources.displayMetrics.heightPixels
            val sideMargin = dp(12)
            val verticalMargin = if (isLandscape) dp(24) else dp(12)
            val maxPanelWidth = (screenWidth - sideMargin * 2).coerceAtLeast(dp(240))
            val maxPanelHeight = (screenHeight - verticalMargin * 2).coerceAtLeast(dp(280))
            // The console is laid out at its design size and drawn at uiScale, so every page
            // keeps its proportions while the window is 30 to 40 percent smaller.
            val baseWidth = minOf(dp(panelWidth), (maxPanelWidth / uiScale).toInt())
            val baseHeight = minOf(dp(panelHeight), (maxPanelHeight / uiScale).toInt())
            panelParams.width = (baseWidth * uiScale).toInt()
            panelParams.height = (baseHeight * uiScale).toInt()
            val innerParams = panel.layoutParams
            if (innerParams == null || innerParams.width != baseWidth || innerParams.height != baseHeight) {
                panel.layoutParams = android.widget.FrameLayout.LayoutParams(baseWidth, baseHeight)
            }
            panel.scaleX = uiScale
            panel.scaleY = uiScale
            // Keep the popup attached to the floating launcher. On the left half,
            // open to its right; on the right half, open to its left.
            val bubbleWidth = dp(70)
            val bubbleCenterX = bubbleParams.x + bubbleWidth / 2
            val launcherOnRight = bubbleCenterX > screenWidth / 2
            panelParams.x = if (isLandscape) {
                if (launcherOnRight) {
                    (bubbleParams.x - panelParams.width - dp(4)).coerceAtLeast(sideMargin)
                } else {
                    (bubbleParams.x + bubbleWidth + dp(4)).coerceAtMost(
                        (screenWidth - panelParams.width - sideMargin).coerceAtLeast(sideMargin)
                    )
                }
            } else {
                // Portrait remains full-width; align its nearest edge with the launcher side.
                if (launcherOnRight) (bubbleParams.x + bubbleWidth - panelParams.width).coerceIn(
                    sideMargin, (screenWidth - panelParams.width - sideMargin).coerceAtLeast(sideMargin)
                ) else bubbleParams.x.coerceIn(
                    sideMargin, (screenWidth - panelParams.width - sideMargin).coerceAtLeast(sideMargin)
                )
            }
            panelParams.y = if (isLandscape) {
                (bubbleParams.y - dp(8)).coerceIn(verticalMargin, (screenHeight - panelParams.height - verticalMargin).coerceAtLeast(verticalMargin))
            } else {
                dp(12)
            }
            if (panelRoot.parent != null) runCatching { manager.updateViewLayout(panelRoot, panelParams) }
        }

        // Tapping anywhere outside the panel closes it, so it can never get stuck open.
        panelRoot.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE && panelRoot.visibility == View.VISIBLE) panelRoot.visibility = View.GONE
            false
        }
        // The game can rotate while the console is open. Re-clamp the launcher into the new
        // screen and rebuild the panel geometry so it never keeps landscape sizes in portrait.
        overlayRelayout = relayout@{
            val maxBubbleX = (resources.displayMetrics.widthPixels - dp(70)).coerceAtLeast(0)
            val maxBubbleY = (resources.displayMetrics.heightPixels - dp(70)).coerceAtLeast(0)
            bubbleParams.x = bubbleParams.x.coerceIn(0, maxBubbleX)
            bubbleParams.y = bubbleParams.y.coerceIn(0, maxBubbleY)
            if (bubble.parent != null) runCatching { manager.updateViewLayout(bubble, bubbleParams) }
            positionPanelWithBubble()
            fitPagesWithoutScrolling()
        }
        overlayLastWidth = resources.displayMetrics.widthPixels

        bubble.setOnClickListener {
            if (panelRoot.visibility == View.VISIBLE) panelRoot.visibility = View.GONE
            else {
                positionPanelWithBubble()
                panelRoot.visibility = View.VISIBLE
                if (fancy) {
                    panelRoot.alpha = 0f
                    panelRoot.scaleX = .82f
                    panelRoot.scaleY = .82f
                    panelRoot.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(280)
                        .setInterpolator(android.view.animation.OvershootInterpolator(1.8f)).start()
                } else {
                    panelRoot.alpha = 1f; panelRoot.scaleX = 1f; panelRoot.scaleY = 1f
                }
                panelRoot.post { positionPanelWithBubble() }
            }
        }
        bubble.setOnTouchListener(object : View.OnTouchListener {
            private var sx = 0
            private var sy = 0
            private var tx = 0f
            private var ty = 0f
            private var dragged = false
            override fun onTouch(view: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        sx = bubbleParams.x; sy = bubbleParams.y
                        tx = event.rawX; ty = event.rawY; dragged = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - tx).toInt()
                        val dy = (event.rawY - ty).toInt()
                        if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(5)) dragged = true
                        val maxBubbleX = (resources.displayMetrics.widthPixels - dp(70)).coerceAtLeast(0)
                        bubbleParams.x = (sx + dx).coerceIn(0, maxBubbleX)
                        val maxBubbleY = (resources.displayMetrics.heightPixels - dp(70)).coerceAtLeast(0)
                        bubbleParams.y = (sy + dy).toInt().coerceIn(0, maxBubbleY)
                        runCatching { manager.updateViewLayout(bubble, bubbleParams) }
                        positionPanelWithBubble()
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!dragged) bubble.performClick()
                        return true
                    }
                }
                return false
            }
        })

        runCatching {
            // Panel first, launcher second: the round icon always stays on top of the panel.
            manager.addView(panelRoot, panelParams)
            manager.addView(bubble, bubbleParams)
            overlayRoot = bubble
            panelRoot.visibility = View.GONE
            overlayHandler.removeCallbacks(overlayTicker)
            overlayHandler.removeCallbacks(audioMeterTicker)
            overlayHandler.post(overlayTicker)
            overlayHandler.post(audioMeterTicker)
        }.onFailure {
            runCatching { manager.removeView(bubble) }
            runCatching { manager.removeView(panelRoot) }
            overlayRoot = null
            overlayPanel = null
            status.value = "Floating controls unavailable: ${it.message ?: "overlay error"}"
        }
    }

    /** Mic tiles are solid green when the mic is live and solid pink when it is muted, so the state reads at a glance. */
    private fun styleMicTiles() {
        val muted = microphoneMuted.value
        val radius = 13f * resources.displayMetrics.density
        overlayMicTiles.forEach { tile ->
            tile.text = overlayTileText(if (muted) "🔇" else "🎤", if (muted) "Mic off" else "Mic on")
            tile.setTextColor(0xFFFFFFFF.toInt())
            tile.background = GradientDrawable().apply {
                cornerRadius = radius
                setColor(if (muted) 0xFFD6598F.toInt() else 0xFF2FA878.toInt())
                setStroke((1.5f * resources.displayMetrics.density).toInt(), if (muted) 0xFFB03A6C.toInt() else 0xFF1F7A5C.toInt())
            }
        }
    }

    private fun overlayTileText(glyph: String, caption: String): CharSequence =
        android.text.SpannableString("$glyph\n$caption").apply {
            setSpan(android.text.style.RelativeSizeSpan(1.6f), 0, glyph.length, 0)
        }

    /** Saves the current session time so the moment is easy to find while editing later. */
    private fun markMoment() {
        val startedAt = if (recording.value) recordingStartedAt.value else streamStartedAt.value
        val seconds = ((System.currentTimeMillis() - startedAt).coerceAtLeast(0L) / 1000L)
        val stamp = String.format(Locale.US, "%02d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60)
        val prefs = getSharedPreferences("streamforge_studio", 0)
        val existing = prefs.getString("session_moments", "").orEmpty()
        prefs.edit().putString("session_moments", (existing + (if (existing.isBlank()) "" else ",") + stamp).takeLast(600)).apply()
        status.value = "Moment marked at $stamp"
        android.widget.Toast.makeText(this, "Moment marked at $stamp", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun saveOverlayScreenshot() {
        val bitmap = runCatching { previewView?.bitmap }.getOrNull()
        if (bitmap == null) {
            status.value = "Screenshot unavailable until the stream preview is ready"
            return
        }
        runCatching {
            val name = "CastDoo_Screenshot_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.jpg"
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= 29) {
                    put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CastDoo")
                    put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val uri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create screenshot file")
            contentResolver.openOutputStream(uri)?.use { output ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 94, output)) throw IllegalStateException("Screenshot encoding failed")
            } ?: throw IllegalStateException("Could not write screenshot")
            if (Build.VERSION.SDK_INT >= 29) {
                values.clear()
                values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
            }
            status.value = "Screenshot saved to Pictures/CastDoo"
            android.widget.Toast.makeText(this, "Screenshot saved to Pictures/CastDoo", android.widget.Toast.LENGTH_SHORT).show()
        }.onFailure {
            status.value = "Screenshot failed: ${it.message ?: "storage error"}"
            android.widget.Toast.makeText(this, status.value, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun updateOverlayLabels(root: LinearLayout) {
        styleMicTiles()
        overlayStatsLabel?.text = "${streamResolution.value}  •  ${bitrateKbps.value} kbps  •  ${streamFps.value} FPS"
        overlayModeLabel?.text = if (streaming.value && recording.value) "Live + recording" else if (recording.value) "Local recording" else "Live stream"
        if (recording.value) overlayPauseLabel?.text = overlayTileText(if (recordingPaused.value) "▶" else "Ⅱ", if (recordingPaused.value) "Resume" else "Pause")
    }

    private fun hideFloatingControls() {
        val root = overlayRoot ?: return
        val manager = getSystemService(WINDOW_SERVICE) as WindowManager
        overlayHandler.removeCallbacks(overlayTicker)
        overlayHandler.removeCallbacks(audioMeterTicker)
        overlayAudioMeters.clear()
        runCatching { manager.removeView(root) }
        overlayPanel?.let { panel -> runCatching { manager.removeView(panel) } }
        overlayPanel = null
        overlayRoot = null
        overlayMicMuteAction = null
        overlayExpanded = false
        overlayMicLabel = null
        overlayMicTiles.clear()
        overlayTimerLabel = null
        overlayStatsLabel = null
        overlayChatText = null
        overlayModeLabel = null
        overlayPauseLabel = null
        overlayBubbleTimer = null
        overlayBubbleMode = null
        overlayPartyNameLabel = null
        overlayPartyRefresh = null
        overlayRelayout = null
        overlayConnectionLabel = null
        overlayMicMuteAction = null
        privacyModeEnabled = false
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable = GradientDrawable().apply { setColor(color); cornerRadius = radius * resources.displayMetrics.density }
    private fun buildNotification(message: String): Notification {
        val openApp = PendingIntent.getActivity(
            this, 7401, Intent(this, app.streamforge.MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle(if (recording.value) "StreamForge · Recording" else "StreamForge is active")
            .setContentText(message)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (recording.value && recordingStartedAt.value > 0L) {
            builder.setWhen(recordingStartedAt.value).setUsesChronometer(true)
        }
        if (recording.value) {
            val toggleRecording = PendingIntent.getService(
                this, 7402, Intent(this, StreamService::class.java).setAction(ACTION_TOGGLE_RECORDING_PAUSE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val stopRecording = PendingIntent.getService(
                this, 7403, Intent(this, StreamService::class.java).setAction(ACTION_STOP_RECORDING),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                if (recordingPaused.value) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                if (recordingPaused.value) "Resume" else "Pause",
                toggleRecording
            )
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopRecording)
        }
        return builder.build()
    }

    private fun updateOngoingNotification(message: String) {
        runCatching {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Live streaming", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    override fun onConnectionStarted(url: String) { status.value = "Connecting to destination…" }
    override fun onConnectionSuccess() {
        debug("NETWORK_CONNECTION_SUCCESS")
        CastDooTestingAnalytics.track(this, "stream_start")
        streaming.value = true
        streamStartedAt.value = System.currentTimeMillis()
        // Recording starts its preview after the capture pipeline is ready. Do the
        // same only after the live connection succeeds; the earlier call in
        // startScreenStream can run before RootEncoder reports itself streaming.
        Handler(Looper.getMainLooper()).post { startPreviewIfAvailable() }
        applyScene(activeSceneIndex)
        microphoneMuted.value = false
        Handler(Looper.getMainLooper()).post { showFloatingControls() }
        status.value = "LIVE"
        debug("NETWORK_STATE_LIVE")
        applyThermalBitrateLimit()
        updateOngoingNotification(if (recording.value) "LIVE · Local recording active" else "LIVE · Streaming active")
    }
    override fun onConnectionFailed(reason: String) {
        debug("NETWORK_CONNECTION_FAILED", "reasonLength=" + reason.length + " reasonHash=" + reason.hashCode())
        streaming.value = false
        streamStartedAt.value = 0L
        val retrying = runCatching { stream?.getStreamClient()?.reTry(3_000L, reason) ?: false }.getOrDefault(false)
        if (retrying) {
            status.value = "Reconnecting… $reason"
            return
        }
        stopStream("Connection failed: $reason")
    }
    override fun onNewBitrate(bitrate: Long) {
        bitrateKbps.value = bitrate / 1000
        CastDooDebugLog.event(this, "NETWORK_BITRATE_CALLBACK", "bitrate=" + bitrate + " bitrateKbps=" + bitrateKbps.value + " resolution=" + streamResolution.value + " fps=" + streamFps.value)
        val activeStream = stream
        val now = SystemClock.elapsedRealtime()
        if (streaming.value && adaptiveBitrateEnabled && activeStream != null && now - lastBitrateAdjustmentAt >= 5_000L) {
            lastBitrateAdjustmentAt = now
            val congested = runCatching { activeStream.getStreamClient().hasCongestion() }.getOrDefault(false)
            if (congested) {
                stableNetworkSince = 0L
                val reduced = (activeVideoBitrate * 0.80).toInt().coerceAtLeast(600_000)
                if (reduced < activeVideoBitrate) {
                    activeVideoBitrate = reduced
                    runCatching { activeStream.setVideoBitrateOnFly(reduced) }
                    networkHealth.value = "Network congested · reducing bitrate"
                } else {
                    networkHealth.value = "Network congested · minimum bitrate reached"
                }
            } else {
                if (stableNetworkSince == 0L) stableNetworkSince = now
                if (thermalStatus < PowerManager.THERMAL_STATUS_MODERATE && now - stableNetworkSince >= 30_000L && activeVideoBitrate < requestedVideoBitrate) {
                    activeVideoBitrate = (activeVideoBitrate * 1.05).toInt().coerceAtMost(requestedVideoBitrate)
                    runCatching { activeStream.setVideoBitrateOnFly(activeVideoBitrate) }
                    stableNetworkSince = now
                }
                networkHealth.value = if (activeVideoBitrate < requestedVideoBitrate) {
                    "Connection recovering · ${activeVideoBitrate / 1000} kbps target"
                } else {
                    "Connection stable"
                }
            }
        }
        status.value = if (streaming.value) "LIVE • ${bitrate / 1000} kbps" else status.value
    }
    override fun onDisconnect() {
        debug("NETWORK_DISCONNECTED")
        streaming.value = false
        streamStartedAt.value = 0L
        Handler(Looper.getMainLooper()).post { hideFloatingControls() }
        YouTubeLiveChat.stop()
        status.value = "Disconnected"
    }
    override fun onAuthError() { debug("DESTINATION_AUTH_ERROR"); stopStream("Authentication failed · check your stream key") }
    override fun onAuthSuccess() { debug("DESTINATION_AUTH_SUCCESS"); status.value = "Destination authenticated" }

    override fun onDestroy() {
        debug("SERVICE_ON_DESTROY_BEGIN")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { getSystemService(PowerManager::class.java).removeThermalStatusListener(thermalListener) }
        }
        // Do not call stopRecording() here: it can call stopSelf() and tear down
        // MediaProjection a second time while Android is already destroying us.
        if (recording.value) runCatching { stream?.stopRecord() }
        recording.value = false
        recordingPaused.value = false
        recordingStartedAt.value = 0L
        if (streaming.value) runCatching { stream?.let { if (it.isStreaming) it.stopStream() } }
        streaming.value = false
        streamStartedAt.value = 0L
        YouTubeLiveChat.stop()
        hideFloatingControls()
        gifFrameHandler.removeCallbacks(gifFrameRunnable)
        gifMovies.clear()
        gifStartedAt.clear()

        // Drain the decoder worker before releasing codecs so a frame task
        // cannot race native MediaCodec teardown.
        videoDecodeExecutor.shutdown()
        runCatching {
            if (!videoDecodeExecutor.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS)) {
                videoDecodeExecutor.shutdownNow()
                videoDecodeExecutor.awaitTermination(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
            }
        }
        // close() synchronizes with nextFrame(), protecting native codec state
        // even if a device decoder takes longer than the worker grace period.
        videoDecoders.values.toList().forEach { runCatching { it.close() } }
        videoDecoders.clear()
        hardwarePlayers.keys.toList().forEach { stopHardwarePlayer(it) }
        videoFallbackRetrievers.values.forEach { runCatching { it.release() } }
        videoFallbackRetrievers.clear()
        videoNullFrameCounts.clear()
        videoLastPts.clear()
        videoLastPtsProgressAt.clear()
        videoHardwareRestartCounts.clear()
        synchronized(videoFrameLock) {
            videoFrameBitmaps.values.forEach { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
            videoFrameBitmaps.clear()
        }
        videoLastFrameAt.clear()
        videoStartedAt.clear()
        videoDurationMs.clear()
        videoSourceFps.clear()
        sceneImages.values.forEach { if (!it.isRecycled) it.recycle() }
        sceneImages.clear()
        // This is the single owner of GL preview shutdown for a service instance.
        // Stop the preview once, release the RootEncoder graph, then stop its
        // MediaProjection so capture callbacks cannot outlive the GL source.
        runCatching {
            stream?.let {
                if (it.isOnPreview) it.stopPreview()
                it.release()
            }
        }
        stream = null
        previewView = null
        previewAttachedView = null
        // Invalidate delayed attach callbacks from the destroyed service instance.
        previewSurfaceGeneration += 1
        colorGradingFilter = null
        runCatching { projection?.stop() }
        projection = null
        activeScreenSource = null
        studioPreviewReady.value = false
        debug("SERVICE_ON_DESTROY_COMPLETE")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

/** Popup thumbnail renderer mirrors the saved scene's real layer positions and content. */
private class OverlaySceneThumb(context: android.content.Context, private val layers: org.json.JSONArray?, private val large: Boolean) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapCache = HashMap<String, Bitmap?>()
    private fun contentBitmap(raw: String, kind: String): Bitmap? {
        if (raw.isBlank()) return null
        if (bitmapCache.containsKey(raw)) return bitmapCache[raw]
        val uri = runCatching { Uri.parse(raw) }.getOrNull()
        val bitmap = runCatching {
            when {
                kind == "video" || kind == "gif" -> MediaMetadataRetriever().let { retriever ->
                    try {
                        if (uri?.scheme == "content" || uri?.scheme == "file") retriever.setDataSource(context, uri)
                        else retriever.setDataSource(raw)
                        retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } finally { retriever.release() }
                }
                uri?.scheme == "content" || uri?.scheme == "file" -> context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                else -> BitmapFactory.decodeFile(raw)
            }
        }.getOrNull()
        bitmapCache[raw] = bitmap
        return bitmap
    }
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val round = h * if (large) .08f else .14f
        paint.color = 0xFF171C2A.toInt()
        canvas.drawRoundRect(0f, 0f, w, h, round, round, paint)
        val array = layers ?: return
        for (i in 0 until array.length()) {
            val layer = array.optJSONObject(i) ?: continue
            if (!layer.optBoolean("visible", true)) continue
            val x = layer.optDouble("x", 0.0).toFloat()
            val y = layer.optDouble("y", 0.0).toFloat()
            val lw = layer.optDouble("width", 1.0).toFloat()
            val lh = layer.optDouble("height", 1.0).toFloat()
            val kind = layer.optString("kind")
            val rect = RectF(x * w, y * h, (x + lw) * w, (y + lh) * h)
            val alpha = (layer.optDouble("opacity", 1.0).toFloat().coerceIn(0f, 1f) * 255).toInt()
            when (kind) {
                "background" -> {
                    paint.color = runCatching { AndroidColor.parseColor(layer.optString("textColor", "#FF202B45")) }.getOrDefault(0xFF202B45.toInt())
                    paint.alpha = alpha
                    canvas.drawRect(rect, paint)
                }
                "image", "video", "gif" -> {
                    val bitmap = contentBitmap(layer.optString("text"), kind)
                    if (bitmap != null && !bitmap.isRecycled) {
                        paint.alpha = alpha
                        canvas.drawBitmap(bitmap, null, rect, paint)
                    } else {
                        paint.color = if (kind == "image") 0xFF3FBF94.toInt() else 0xFFE8892F.toInt()
                        paint.alpha = alpha
                        canvas.drawRoundRect(rect, round * .5f, round * .5f, paint)
                        paint.color = AndroidColor.WHITE
                        paint.textSize = (rect.height() * .22f).coerceAtLeast(7f)
                        canvas.drawText(if (kind == "image") "IMAGE" else "MEDIA", rect.left + 3f, rect.centerY(), paint)
                    }
                }
                "text", "timer" -> {
                    paint.color = runCatching { AndroidColor.parseColor(layer.optString("textColor", "#FFFFFFFF")) }.getOrDefault(AndroidColor.WHITE)
                    paint.alpha = alpha
                    paint.textSize = (rect.height() * .48f * layer.optDouble("fontSizeScale", 1.0).toFloat()).coerceIn(7f, h * .35f)
                    paint.typeface = Typeface.create(layer.optString("fontFamily", "sans-serif"), Typeface.BOLD)
                    val value = layer.optString("text").ifBlank { if (kind == "timer") "00:00" else "Text" }
                    canvas.save()
                    canvas.clipRect(rect)
                    canvas.drawText(value, rect.left + 2f, rect.centerY() + paint.textSize * .34f, paint)
                    canvas.restore()
                }
                "camera" -> {
                    paint.color = 0xFFD6598F.toInt()
                    paint.alpha = alpha
                    canvas.drawRoundRect(rect, round * .6f, round * .6f, paint)
                    paint.color = AndroidColor.WHITE
                    paint.textSize = (rect.height() * .25f).coerceAtLeast(7f)
                    canvas.drawText("CAM", rect.left + 3f, rect.centerY(), paint)
                }
                "screen" -> {
                    paint.color = 0xFF294E8A.toInt()
                    paint.alpha = alpha
                    canvas.drawRoundRect(rect, round * .4f, round * .4f, paint)
                    paint.color = 0xFFBBD7FF.toInt()
                    paint.textSize = (rect.height() * .16f).coerceAtLeast(6f)
                    canvas.drawText("SCREEN", rect.left + 3f, rect.centerY(), paint)
                }
                else -> {
                    paint.color = 0xFF959CB0.toInt()
                    paint.alpha = alpha
                    canvas.drawRoundRect(rect, round * .4f, round * .4f, paint)
                }
            }
        }
    }
}

/** Compact live level meter used above each popup audio channel. */
private class OverlayAudioMeter(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var level: Float = 0f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }
    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val w = width.toFloat()
        val radius = h / 2f
        paint.color = 0x223B4152
        canvas.drawRoundRect(0f, 0f, w, h, radius, radius, paint)
        val fill = w * level
        paint.color = when {
            level >= .78f -> 0xFFE34F55.toInt()
            level >= .48f -> 0xFFE6B83F.toInt()
            else -> 0xFF35B879.toInt()
        }
        if (fill > 0f) canvas.drawRoundRect(0f, 0f, fill, h, radius, radius, paint)
    }
}

/** A sample picture with the same brightness, contrast and saturation maths as the stream filter. */
private class OverlayGradingPreview(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var matrixFilter: android.graphics.ColorMatrixColorFilter? = null
    fun update(brightness: Float, contrast: Float, saturation: Float) {
        val sat = android.graphics.ColorMatrix().apply { setSaturation(saturation) }
        val offset = 128f * (1f - contrast)
        val con = android.graphics.ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, offset, 0f, contrast, 0f, 0f, offset, 0f, 0f, contrast, 0f, offset, 0f, 0f, 0f, 1f, 0f
        ))
        val bright = android.graphics.ColorMatrix().apply { setScale(brightness, brightness, brightness, 1f) }
        sat.postConcat(con)
        sat.postConcat(bright)
        matrixFilter = android.graphics.ColorMatrixColorFilter(sat)
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paint.colorFilter = matrixFilter
        val clip = android.graphics.Path().apply { addRoundRect(0f, 0f, w, h, h * .1f, h * .1f, android.graphics.Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clip)
        paint.shader = android.graphics.LinearGradient(0f, 0f, 0f, h * .7f, 0xFF6FB1F2.toInt(), 0xFFF7D9B5.toInt(), android.graphics.Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        paint.color = 0xFFFFC857.toInt(); canvas.drawCircle(w * .8f, h * .25f, h * .13f, paint)
        paint.color = 0xFF3FA76B.toInt(); canvas.drawCircle(w * .25f, h * 1.05f, h * .55f, paint)
        paint.color = 0xFF2E7D55.toInt(); canvas.drawCircle(w * .7f, h * 1.15f, h * .6f, paint)
        paint.color = 0xFFD6598F.toInt(); canvas.drawRoundRect(w * .42f, h * .45f, w * .52f, h * .85f, 12f, 12f, paint)
        paint.color = 0xFFF2C6A0.toInt(); canvas.drawCircle(w * .47f, h * .38f, h * .09f, paint)
        paint.color = 0xFF3D7BE8.toInt(); canvas.drawRoundRect(w * .08f, h * .55f, w * .2f, h * .8f, 10f, 10f, paint)
        canvas.restore()
        paint.colorFilter = null
    }
}

/** Slow drifting colour blobs behind the pages. Only added on strong phones, and it pauses when hidden. */
private class OverlayAmbientView(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var progress = 0f
    private var shaders: List<android.graphics.RadialGradient> = emptyList()
    private val animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 11000L
        repeatCount = android.animation.ValueAnimator.INFINITE
        interpolator = android.view.animation.LinearInterpolator()
        addUpdateListener { progress = it.animatedValue as Float; invalidate() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val radius = maxOf(w, h) * .6f
        fun blob(color: Int) = android.graphics.RadialGradient(0f, 0f, radius, color, 0x00FFFFFF, Shader.TileMode.CLAMP)
        shaders = listOf(blob(0x55D6598F), blob(0x553D7BE8), blob(0x446A56D6))
    }

    override fun onDraw(canvas: Canvas) {
        val radius = maxOf(width, height) * .6f
        val angle = progress * 2f * Math.PI.toFloat()
        shaders.forEachIndexed { i, shader ->
            val phase = i * 2.1f
            val cx = width * (.5f + .42f * kotlin.math.sin(angle + phase))
            val cy = height * (.5f + .42f * kotlin.math.cos(angle * (1f + i * .15f) + phase))
            paint.shader = shader
            canvas.save()
            canvas.translate(cx, cy)
            canvas.drawCircle(0f, 0f, radius, paint)
            canvas.restore()
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (!animator.isStarted) animator.start() }
    override fun onDetachedFromWindow() { animator.cancel(); super.onDetachedFromWindow() }
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!animator.isStarted) return
        if (isVisible) animator.resume() else animator.pause()
    }
}
