package app.streamforge.ui

import app.streamforge.R
import app.streamforge.CrashDiagnostics

import android.app.Activity
import android.content.Intent
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.AccountCircle
import coil.compose.AsyncImage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.runtime.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.streamforge.stream.StreamService
import app.streamforge.stream.CastDooDebugLog
import kotlinx.coroutines.delay

private var Background by mutableStateOf(CastDooPalette.LightBackground)
private var Panel by mutableStateOf(CastDooPalette.LightSurface)
private var PanelRaised by mutableStateOf(CastDooPalette.LightSurfaceRaised)
private var Accent by mutableStateOf(CastDooPalette.Accent)
private var Muted by mutableStateOf(CastDooPalette.LightMuted)
private var AppText by mutableStateOf(CastDooPalette.LightText)
private val LiveRed = CastDooPalette.Danger
private val CardShape = RoundedCornerShape(18.dp)
private val CardBorder get() = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule)
private val Good = CastDooPalette.Success

private fun applyAppPalette(mode: String, accentHex: String) {
    CastDooPalette.applyTheme(mode)
    val light = mode != "black"
    Background = if (light) CastDooPalette.LightBackground else CastDooPalette.Ink
    Panel = if (light) CastDooPalette.LightSurface else CastDooPalette.Surface
    PanelRaised = if (light) CastDooPalette.LightSurfaceRaised else CastDooPalette.SurfaceRaised
    Muted = if (light) CastDooPalette.LightMuted else CastDooPalette.Muted
    AppText = if (light) CastDooPalette.LightText else CastDooPalette.Text
    Accent = runCatching { Color(android.graphics.Color.parseColor(accentHex)) }.getOrDefault(Color(0xFF1763C6))
    CastDooPalette.Accent = Accent
}

private fun saveProgramPreviewScreenshot(context: android.content.Context): Boolean {
    val bitmap = runCatching { StreamService.previewView?.bitmap }.getOrNull() ?: return false
    return runCatching {
        val name = "CastDoo_Screenshot_${java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())}.jpg"
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CastDoo")
                put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = context.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create screenshot file")
        context.contentResolver.openOutputStream(uri)?.use { output ->
            if (!bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 94, output)) {
                throw IllegalStateException("Could not save screenshot")
            }
        } ?: throw IllegalStateException("Could not write screenshot")
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            values.clear()
            values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
        }
        true
    }.getOrDefault(false).also { if (!bitmap.isRecycled) bitmap.recycle() }
}

private data class LogoChoice(val id: String, val title: String, val detail: String, val iconRes: Int)

private data class StreamQuality(val label: String, val width: Int, val height: Int, val fps: Int, val bitrate: Int)

private val qualityOptions = listOf(
    StreamQuality("360p", 640, 360, 30, 900_000),
    StreamQuality("480p", 854, 480, 30, 1_500_000),
    StreamQuality("720p", 1280, 720, 30, 2_500_000),
    StreamQuality("1080p", 1920, 1080, 30, 5_000_000),
    StreamQuality("1440p", 2560, 1440, 30, 12_000_000),
    StreamQuality("4K", 3840, 2160, 30, 18_000_000)
)
private val fpsOptions = listOf(15, 30, 45, 60, 90)
private fun allowedQuality(option: StreamQuality, tier: String): Boolean =
    option.height <= when (tier) { "max" -> 2160; "plus" -> 1080; else -> 720 }
private fun allowedFps(fps: Int, tier: String): Boolean =
    fps <= when (tier) { "max" -> 90; "plus" -> 60; else -> 30 }


private data class OutputAspect(val id: String, val label: String, val width: Int, val height: Int)
private val outputAspects = listOf(
    OutputAspect("16:9", "16:9", 16, 9),
    OutputAspect("9:16", "9:16", 9, 16),
    OutputAspect("1:1", "1:1", 1, 1),
    OutputAspect("4:5", "4:5", 4, 5),
    OutputAspect("5:4", "5:4", 5, 4),
    OutputAspect("4:3", "4:3", 4, 3),
    OutputAspect("3:2", "3:2", 3, 2),
    OutputAspect("2:3", "2:3", 2, 3),
    OutputAspect("3:4", "3:4", 3, 4),
    OutputAspect("21:9", "21:9", 21, 9)
)

private fun outputDimensions(quality: StreamQuality, aspect: OutputAspect): Pair<Int, Int> {
    val longEdge = maxOf(quality.width, quality.height)
    val width: Int
    val height: Int
    if (aspect.width >= aspect.height) {
        width = longEdge
        height = (longEdge.toFloat() * aspect.height / aspect.width).toInt()
    } else {
        height = longEdge
        width = (longEdge.toFloat() * aspect.width / aspect.height).toInt()
    }
    // MediaCodec video dimensions must be even. Keep the selected long edge and round down.
    return (width.coerceAtLeast(2) / 2 * 2) to (height.coerceAtLeast(2) / 2 * 2)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StreamForgeApp(
    onStartStream: (String, Int, Int, Int, Int, String) -> Unit,
    onStopStream: () -> Unit,
    onStartRecording: (Int, Int, Int, Int) -> Unit,
    onStopRecording: () -> Unit,
    onPreparePreview: (Int, Int, Int, Int, String) -> Unit,
    onStopStudioPreview: () -> Unit,
    onChangeCaptureSource: (String, Int, Int, Int, Int, String) -> Unit,
    compactMode: Boolean = false,
    initialCreatorId: String? = null
 ) {
    val context = LocalContext.current
    // Cached verified membership is a local UX gate, not a server entitlement.
    val systemBarView = LocalView.current
    val prefs = remember { context.getSharedPreferences("streamforge_studio", android.content.Context.MODE_PRIVATE) }
    var platform by remember { mutableStateOf(prefs.getString("stream_platform", "YouTube") ?: "YouTube") }
    var server by remember { mutableStateOf(prefs.getString("stream_server", null) ?: platformPreset(platform)) }
    var streamKey by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    val lowRamDevice = remember {
        val manager = context.getSystemService(android.app.ActivityManager::class.java)
        val memory = android.app.ActivityManager.MemoryInfo()
        manager?.getMemoryInfo(memory)
        manager?.isLowRamDevice == true || (memory.totalMem > 0L && memory.totalMem <= 2_500_000_000L)
    }
    // Migrate the old combined resolution/FPS preset indexes once to the new independent controls.
    val qualityPresetIndexes = remember {
        if (!prefs.getBoolean("quality_presets_v2", false)) {
            fun migrate(old: Int): Int = when (old) {
                0 -> 5 // 4K
                1 -> 4 // 1440p
                2, 3 -> 3 // 1080p
                4, 5 -> 2 // 720p
                6 -> 1 // 480p
                else -> if (lowRamDevice) 1 else 2
            }
            val streamIndex = migrate(prefs.getInt("quality_index", if (lowRamDevice) 6 else 5))
            val recordIndex = migrate(prefs.getInt("recording_quality_index", if (lowRamDevice) 6 else 0))
            prefs.edit().putInt("quality_index", streamIndex)
                .putInt("recording_quality_index", recordIndex)
                .putBoolean("quality_presets_v2", true).apply()
            streamIndex to recordIndex
        } else {
            prefs.getInt("quality_index", if (lowRamDevice) 1 else 2) to
                prefs.getInt("recording_quality_index", if (lowRamDevice) 1 else 3)
        }
    }
    // Start low-memory phones in 480p; other phones start in 720p.
    var selectedQuality by remember { mutableStateOf(qualityOptions.getOrElse(qualityPresetIndexes.first) { qualityOptions[if (lowRamDevice) 1 else 2] }) }
    var selectedStreamFps by remember { mutableIntStateOf(prefs.getInt("stream_fps", 30).let { if (it in fpsOptions) it else 30 }) }
    var streamAspect by remember { mutableStateOf(outputAspects.firstOrNull { it.id == (prefs.getString("stream_aspect", "16:9") ?: "16:9") } ?: outputAspects.first()) }
    var captureMode by remember { mutableStateOf(if (android.os.Build.VERSION.SDK_INT >= 34) "GAME" else "FULL") }
    var showLiveDashboard by remember { mutableStateOf(true) }
    var selectedCreatorId by remember { mutableStateOf(initialCreatorId.orEmpty()) }
    var selectedTab by remember { mutableIntStateOf(if (!initialCreatorId.isNullOrBlank()) 13 else if (prefs.getBoolean("open_party_tab", false)) 9 else 16) }
    var chatConversationOpen by remember { mutableStateOf(false) }
    val betaAuth = remember { FirebaseAuth.getInstance() }
    var betaUser by remember { mutableStateOf(betaAuth.currentUser?.uid) }
    DisposableEffect(betaAuth) {
        val listener = FirebaseAuth.AuthStateListener { betaUser = it.currentUser?.uid }
        betaAuth.addAuthStateListener(listener)
        onDispose { betaAuth.removeAuthStateListener(listener) }
    }
    var localTier by remember(betaUser) { mutableStateOf(betaUser?.let { CastDooLocalMembership.tier(context, it) } ?: "free") }
    LaunchedEffect(betaUser) {
        val uid = betaUser ?: return@LaunchedEffect
        var retryAt = 0L
        while (true) {
            localTier = CastDooLocalMembership.tier(context, uid)
            val now = System.currentTimeMillis()
            if (!CastDooLocalMembership.verifiedRecently(context, uid) && now >= retryAt) {
                retryAt = now + 60_000L
                refreshCastDooPlusStatus(context) { localTier = it }
            }
            delay(5000)
        }
    }
    val betaKey = "creator_beta_" + (betaUser ?: "guest")
    // CastDoo AI and the Video Editor are primary features, not a beta programme.
    val betaTester = true
    var shortcutEnabled by remember(betaKey) { mutableStateOf(prefs.getBoolean(betaKey + "_shortcut", true)) }
    var aiBlack by remember(betaKey) { mutableStateOf(prefs.getBoolean(betaKey + "_black", false)) }
    var showNewAi by remember(betaKey, betaTester) { mutableStateOf(false) }
    var showEditor by remember(betaKey, betaTester) { mutableStateOf(false) }
    val setShortcut: (Boolean) -> Unit = {
        shortcutEnabled = it
        prefs.edit().putBoolean(betaKey + "_shortcut", it).apply()
    }
    val setAiBlack: (Boolean) -> Unit = {
        aiBlack = it
        prefs.edit().putBoolean(betaKey + "_black", it).apply()
    }
    LaunchedEffect(Unit) {
        if (prefs.getBoolean("open_party_tab", false)) prefs.edit().putBoolean("open_party_tab", false).apply()
        if (prefs.getBoolean("open_chat_tab", false)) {
            prefs.edit().putBoolean("open_chat_tab", false).apply()
            selectedTab = 6
        }
    }
    // Home keeps its own scroll position; every other page opens at the top instead of inheriting it.
    val homeScroll = rememberScrollState()
    val pageScroll = remember(selectedTab) { androidx.compose.foundation.ScrollState(0) }
    LaunchedEffect(Unit) { CastDooChatBridge.unread = totalUnread(CastDooChatStore.load(context)) }
    val chatRequest = CastDooChatBridge.openWith
    LaunchedEffect(chatRequest) { if (chatRequest != null) selectedTab = 13 }
    val creatorDeepLink = CastDooChatBridge.openCreatorProfileId
    LaunchedEffect(creatorDeepLink) {
        if (creatorDeepLink.isNotBlank()) {
            selectedCreatorId = creatorDeepLink
            selectedTab = 13
            CastDooChatBridge.openCreatorProfileId = ""
        }
    }
    val partyInviteDeepLink = CastDooChatBridge.openPartyRoomId
    LaunchedEffect(partyInviteDeepLink) {
        if (partyInviteDeepLink.isNotBlank()) selectedTab = 9
    }
    val chatNotificationRoom = CastDooChatBridge.pendingRoomId
    LaunchedEffect(chatNotificationRoom) { if (chatNotificationRoom.isNotBlank()) selectedTab = 12 }
    val incomingPrivateCall = CastDooChatBridge.pendingCallId
    LaunchedEffect(incomingPrivateCall) { if (incomingPrivateCall.isNotBlank()) selectedTab = 13 }
    var aiPosition by remember { mutableStateOf(Offset(Float.NaN, Float.NaN)) }
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val savedTheme = remember(context, systemDark) { resolveCastDooThemePreference(context, systemDark) }
    var uiThemeMode by remember {
        mutableStateOf(when (savedTheme) {
            "dark", "black" -> "black"
            "white" -> "white"
            "classic" -> "classic"
            "light" -> "black"
            else -> "system"
        })
    }
    val effectiveThemeMode = if (uiThemeMode == "system") {
        if (androidx.compose.foundation.isSystemInDarkTheme()) "black" else "white"
    } else uiThemeMode
    var uiAccent by remember {
        val savedAccent = prefs.getString("ui_accent", null)
        mutableStateOf(
            // Use CastDoo blue as the default; migrate the previous default purple.
            if (savedAccent.isNullOrBlank() || savedAccent.equals("#8065D8", ignoreCase = true) || savedAccent.equals("#246FE5", ignoreCase = true)) "#1763C6"
            else savedAccent
        )
    }
    var showQuickMenu by remember { mutableStateOf(false) }
    SideEffect {
        val window = (systemBarView.context as? Activity)?.window
        if (window != null) {
            @Suppress("DEPRECATION")
            run { window.statusBarColor = android.graphics.Color.TRANSPARENT; window.navigationBarColor = android.graphics.Color.TRANSPARENT }
            WindowInsetsControllerCompat(window, systemBarView).apply {
                val lightBars = when {
                    showNewAi -> !aiBlack
                    showEditor -> false
                    else -> effectiveThemeMode != "black"
                }
                isAppearanceLightStatusBars = lightBars
                isAppearanceLightNavigationBars = lightBars
            }
        }
    }
    LaunchedEffect(uiThemeMode, effectiveThemeMode, uiAccent) {
        applyAppPalette(effectiveThemeMode, uiAccent)
        prefs.edit().putString("ui_theme_mode", uiThemeMode).putString("ui_accent", uiAccent).apply()
    }
    var elapsedSeconds by remember { mutableLongStateOf(0L) }
    var colorBrightness by remember { mutableFloatStateOf(prefs.getFloat("color_brightness", 1f)) }
    var colorContrast by remember { mutableFloatStateOf(prefs.getFloat("color_contrast", 1f)) }
    var colorSaturation by remember { mutableFloatStateOf(prefs.getFloat("color_saturation", 1f)) }
    var colorSharpness by remember { mutableFloatStateOf(prefs.getFloat("color_sharpness", 0f)) }
    val applyStudioColor: (Float, Float, Float, Float) -> Unit = { brightness, contrast, saturation, sharpness ->
        colorBrightness = brightness
        colorContrast = contrast
        colorSaturation = saturation
        colorSharpness = sharpness
        prefs.edit()
            .putFloat("color_brightness", brightness)
            .putFloat("color_contrast", contrast)
            .putFloat("color_saturation", saturation)
            .putFloat("color_sharpness", sharpness)
            .apply()
        if (StreamService.streaming.value || StreamService.recording.value) {
            context.startService(Intent(context, StreamService::class.java).apply {
                action = StreamService.ACTION_UPDATE_COLOR
                putExtra(StreamService.EXTRA_COLOR_BRIGHTNESS, brightness)
                putExtra(StreamService.EXTRA_COLOR_CONTRAST, contrast)
                putExtra(StreamService.EXTRA_COLOR_SATURATION, saturation)
                putExtra(StreamService.EXTRA_COLOR_SHARPNESS, sharpness)
            })
        }
    }
    var targetBitrateMbps by remember { mutableFloatStateOf(prefs.getFloat("video_bitrate_mbps", (selectedQuality.bitrate / 1_000_000f).coerceIn(0.8f, 35f)).coerceIn(0.8f, 35f)) }
    var adaptiveBitrate by remember { mutableStateOf(prefs.getBoolean("adaptive_bitrate", true)) }
    var audioBitrateKbps by remember { mutableFloatStateOf(prefs.getInt("audio_bitrate_kbps", 128).toFloat()) }
    var audioEnhancements by remember { mutableStateOf(prefs.getBoolean("audio_enhancements", true)) }
    var microphoneGain by remember { mutableFloatStateOf(prefs.getFloat("audio_mic_gain", 1f).coerceIn(0f, 2f)) }
    var gameGain by remember { mutableFloatStateOf(prefs.getFloat("audio_game_gain", 1f).coerceIn(0f, 2f)) }

    // Keep the Studio mixer UI in sync with changes made from the floating popup.
    LaunchedEffect(Unit) {
        launch { StreamService.microphoneGain.collect { microphoneGain = it.coerceIn(0f, 2f) } }
        launch { StreamService.gameAudioGain.collect { gameGain = it.coerceIn(0f, 2f) } }
    }
    var keepScreenAwake by remember { mutableStateOf(prefs.getBoolean("keep_screen_awake", true)) }
    var recordingQuality by remember { mutableStateOf(qualityOptions.getOrElse(qualityPresetIndexes.second) { qualityOptions[if (lowRamDevice) 1 else 3] }) }
    var recordingFps by remember { mutableIntStateOf(prefs.getInt("recording_fps", 30).let { if (it in fpsOptions) it else 30 }) }
    var recordingBitrateMbps by remember { mutableFloatStateOf(prefs.getFloat("recording_bitrate_mbps", (recordingQuality.bitrate / 1_000_000f).coerceIn(1f, 25f)).coerceIn(1f, 25f)) }
    var recordAudioMode by remember { mutableStateOf(prefs.getString("record_audio_mode", "both") ?: "both") }
    var recordMicGain by remember { mutableFloatStateOf(prefs.getFloat("record_mic_gain", 1f).coerceIn(0f, 2f)) }
    var recordGameGain by remember { mutableFloatStateOf(prefs.getFloat("record_game_gain", 1f).coerceIn(0f, 2f)) }
    var recordCountdownSeconds by remember { mutableIntStateOf(prefs.getInt("record_countdown_seconds", 3).coerceIn(0, 60)) }
    var recordFloatingControls by remember { mutableStateOf(prefs.getBoolean("record_floating_controls", true)) }
    var recordColorPreset by remember { mutableStateOf(prefs.getString("record_color_preset", "natural") ?: "natural") }
    var showRecordingConfirm by remember { mutableStateOf(false) }
    SideEffect {
        castDooOpenSubscription = { showNewAi = false; showEditor = false; showRecordingConfirm = false; selectedTab = 17 }
    }
    var recordingAdvancedExpanded by remember { mutableStateOf(false) }
    var recordingElapsedSeconds by remember { mutableLongStateOf(0L) }
    var destinationExpanded by remember { mutableStateOf(false) }
    var showStudioAspectMenu by remember { mutableStateOf(false) }
    var audioExpanded by remember { mutableStateOf(false) }
    var studioColorExpanded by remember { mutableStateOf(false) }
    var qualityExpanded by remember { mutableStateOf(false) }
    var colorExpanded by remember { mutableStateOf(false) }
    val status by StreamService.status.collectAsState()
    val isStreaming by StreamService.streaming.collectAsState()
    val isRecording by StreamService.recording.collectAsState()
    val isRecordingPaused by StreamService.recordingPaused.collectAsState()
    val studioPreviewReady by StreamService.studioPreviewReady.collectAsState()
    val livePreviewSessionKey by StreamService.livePreviewSessionKey.collectAsState()
    val bitrate by StreamService.bitrateKbps.collectAsState()
    val liveResolution by StreamService.streamResolution.collectAsState()
    val liveFps by StreamService.streamFps.collectAsState()
    val startedAt by StreamService.streamStartedAt.collectAsState()
    val networkHealth by StreamService.networkHealth.collectAsState()
    val microphoneMuted by StreamService.microphoneMuted.collectAsState()
    val recordingStartedAt by StreamService.recordingStartedAt.collectAsState()
    val streamOutputSize = remember(selectedQuality, streamAspect) { outputDimensions(selectedQuality, streamAspect) }

    // Friends load once when the app opens. After that only the refresh button reloads them.
    LaunchedEffect(Unit) {
        delay(1500)
        if (!CastDooSocialCache.loaded) runCatching { castDooLoadSocial(context) }
    }
    LaunchedEffect(isRecording) { if (isRecording) CastDooActivity.record(context, "record") }
    LaunchedEffect(isStreaming) { if (isStreaming) CastDooActivity.record(context, "live") }
    val partyActive by PartyVoiceService.active.collectAsState()
    LaunchedEffect(partyActive) { if (partyActive) CastDooActivity.record(context, "party") }

    LaunchedEffect(isRecording, isRecordingPaused, recordingStartedAt) {
        if (isRecording && !isRecordingPaused && recordingStartedAt > 0L) {
            while (isRecording && !isRecordingPaused) {
                recordingElapsedSeconds = ((System.currentTimeMillis() - recordingStartedAt) / 1000L).coerceAtLeast(0L)
                delay(1000)
            }
        } else if (!isRecording) recordingElapsedSeconds = 0L
    }

    LaunchedEffect(isStreaming, startedAt) {
        if (isStreaming && startedAt > 0L) {
            while (isStreaming) {
                elapsedSeconds = ((System.currentTimeMillis() - startedAt) / 1000L).coerceAtLeast(0L)
                delay(1000)
            }
        } else elapsedSeconds = 0L
    }

    LaunchedEffect(isStreaming, isRecording) { CastDooFeedback.muted = isStreaming || isRecording }

    fun executeCreatorPlan(plan: List<CreatorAction>): String {
        if (!betaTester || betaUser != betaAuth.currentUser?.uid) return "Beta Tester is off."
        val currentTier = betaUser?.let { CastDooLocalMembership.tier(context, it) } ?: "free"
        for (step in plan) {
            if (step.control == CreatorControl.QUALITY && qualityOptions.none { it.label == step.value && allowedQuality(it, currentTier) })
                return "This resolution is unavailable on your plan. No changes made."
            if (step.control == CreatorControl.FPS && !allowedFps(step.value.toIntOrNull() ?: Int.MAX_VALUE, currentTier))
                return "This frame rate is unavailable on your plan. No changes made."
        }
        val mix = plan.any { it.control == CreatorControl.MIC || it.control == CreatorControl.GAME }
        if (mix && StreamService.recording.value) return "Stop recording before changing live levels. No changes made."
        val config = setOf(CreatorControl.ASPECT, CreatorControl.NOISE, CreatorControl.ADAPTIVE, CreatorControl.QUALITY, CreatorControl.RATE, CreatorControl.FPS)
        if (plan.any { it.control in config } && (StreamService.streaming.value ||
                StreamService.recording.value || StreamService.studioPreviewReady.value)) {
            return "Stop the preview, live stream or recording before changing stream settings. No changes made."
        }
        val result = mutableListOf<String>()
        val edit = prefs.edit()
        // A manual bitrate overrides the preset default even if spoken first.
        for (step in plan.sortedBy { if (it.control == CreatorControl.QUALITY) 0 else 1 }) {
            val on = step.value == "on"
            when (step.control) {
                CreatorControl.MIC -> {
                    microphoneGain = step.value.toFloat() / 100f
                    edit.putFloat("audio_mic_gain", microphoneGain)
                }
                CreatorControl.GAME -> {
                    gameGain = step.value.toFloat() / 100f
                    edit.putFloat("audio_game_gain", gameGain)
                }
                CreatorControl.ASPECT -> {
                    streamAspect = outputAspects.first { it.id == step.value }
                    edit.putString("stream_aspect", streamAspect.id)
                }
                CreatorControl.NOISE -> {
                    audioEnhancements = on
                    edit.putBoolean("audio_enhancements", on)
                }
                CreatorControl.ADAPTIVE -> {
                    adaptiveBitrate = on
                    edit.putBoolean("adaptive_bitrate", on)
                }
                CreatorControl.AWAKE -> {
                    keepScreenAwake = on
                    edit.putBoolean("keep_screen_awake", on)
                    val flag = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                    (context as? Activity)?.window?.let { if (on) it.addFlags(flag) else it.clearFlags(flag) }
                }
                CreatorControl.SHORTCUT -> setShortcut(on)
                CreatorControl.CHAT_THEME -> setAiBlack(step.value == "black")
                CreatorControl.THEME -> uiThemeMode = step.value
                CreatorControl.FPS -> {
                    selectedStreamFps = step.value.toInt()
                    edit.putInt("stream_fps", selectedStreamFps)
                }
                CreatorControl.QUALITY -> {
                    selectedQuality = qualityOptions.first { it.label == step.value }
                    targetBitrateMbps = selectedQuality.bitrate / 1_000_000f
                    edit.putInt("quality_index", qualityOptions.indexOf(selectedQuality))
                        .putFloat("video_bitrate_mbps", targetBitrateMbps)
                }
                CreatorControl.RATE -> {
                    targetBitrateMbps = step.value.toFloat()
                    edit.putFloat("video_bitrate_mbps", targetBitrateMbps)
                }
                CreatorControl.NAVIGATE -> {
                    showNewAi = false
                    if (step.value == "Video editor") showEditor = true
                    else selectedTab = when (step.value) {
                        "Studio" -> 0
                        "Scenes" -> 2
                        "Recordings" -> 3
                        "Settings" -> 4
                        "Chat" -> 6
                        "Party" -> 9
                        "Notifications" -> 12
                        "Photo editor" -> 15
                        "Help" -> 19
                        "Guide" -> 21
                        else -> 16
                    }
                }
                CreatorControl.STATUS -> {
                    fun state(enabled: Boolean) = if (enabled) "on" else "off"
                    result += "Stream · ${streamAspect.id} · ${selectedQuality.label} at $selectedStreamFps FPS · $targetBitrateMbps Mbps\n" +
                        "Mic ${(microphoneGain * 100).roundToInt()}% · Game ${(gameGain * 100).roundToInt()}%\n" +
                        "Adaptive bitrate ${state(adaptiveBitrate)} · Noise cancellation ${state(audioEnhancements)}\n" +
                        "Keep screen awake ${state(keepScreenAwake)} · Floating AI ${state(shortcutEnabled)}"
                    continue
                }
            }
            result += step.description
        }
        edit.apply()
        if (mix && StreamService.streaming.value && !StreamService.recording.value) {
            runCatching {
                context.startService(Intent(context, StreamService::class.java).apply {
                    action = StreamService.ACTION_UPDATE_AUDIO_MIX
                    putExtra(StreamService.EXTRA_MIC_GAIN, microphoneGain)
                    putExtra(StreamService.EXTRA_GAME_GAIN, gameGain)
                })
            }.onFailure { result += "Levels saved. Could not update the running stream." }
        }
        if (plan.any { it.control in config }) result += "Saved for your next session."
        if (plan.last().control == CreatorControl.NAVIGATE && result.size > 1) {
            android.widget.Toast.makeText(context, result.joinToString(" · "), android.widget.Toast.LENGTH_SHORT).show()
        }
        return result.joinToString("\n")
    }

    val castDooFontFamily = remember {
        FontFamily(android.graphics.Typeface.create("sans-serif-rounded", android.graphics.Typeface.NORMAL))
    }
    val baseTypography = Typography()
    val castDooTypography = baseTypography.copy(
        displayLarge = baseTypography.displayLarge.copy(fontFamily = castDooFontFamily),
        displayMedium = baseTypography.displayMedium.copy(fontFamily = castDooFontFamily),
        displaySmall = baseTypography.displaySmall.copy(fontFamily = castDooFontFamily),
        headlineLarge = baseTypography.headlineLarge.copy(fontFamily = castDooFontFamily),
        headlineMedium = baseTypography.headlineMedium.copy(fontFamily = castDooFontFamily),
        headlineSmall = baseTypography.headlineSmall.copy(fontFamily = castDooFontFamily),
        titleLarge = baseTypography.titleLarge.copy(fontFamily = castDooFontFamily),
        titleMedium = baseTypography.titleMedium.copy(fontFamily = castDooFontFamily),
        titleSmall = baseTypography.titleSmall.copy(fontFamily = castDooFontFamily),
        bodyLarge = baseTypography.bodyLarge.copy(fontFamily = castDooFontFamily),
        bodyMedium = baseTypography.bodyMedium.copy(fontFamily = castDooFontFamily),
        bodySmall = baseTypography.bodySmall.copy(fontFamily = castDooFontFamily),
        labelLarge = baseTypography.labelLarge.copy(fontFamily = castDooFontFamily),
        labelMedium = baseTypography.labelMedium.copy(fontFamily = castDooFontFamily),
        labelSmall = baseTypography.labelSmall.copy(fontFamily = castDooFontFamily)
    )
    val keyboardOpen = androidx.compose.foundation.layout.WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    val showFloatingToolbar = selectedTab >= 0 && selectedTab != 5 && !keyboardOpen && !compactMode
    val pageScrolls = selectedTab !in setOf(2, 5, 6, 9, 19, 21)
    var floatingToolbarExpanded by remember { mutableStateOf(true) }

    MaterialTheme(
        typography = castDooTypography,
        colorScheme = if (effectiveThemeMode != "black") lightColorScheme(
            primary = Accent, onPrimary = CastDooPalette.LightSurface, secondary = CastDooPalette.AccentAlt,
            background = Background, surface = Panel, onSurface = AppText,
            surfaceVariant = PanelRaised, onSurfaceVariant = Muted,
            outline = if (effectiveThemeMode != "black") CastDooPalette.LightRule else CastDooPalette.Rule, error = CastDooPalette.Danger
        ) else darkColorScheme(
            primary = Accent, onPrimary = CastDooPalette.LightSurface, secondary = CastDooPalette.AccentAlt,
            background = Background, surface = Panel, onSurface = AppText,
            surfaceVariant = PanelRaised, onSurfaceVariant = Muted,
            outline = CastDooPalette.Rule, error = CastDooPalette.Danger
        ),
        shapes = Shapes(
            small = RoundedCornerShape(16.dp),
            medium = RoundedCornerShape(20.dp),
            large = RoundedCornerShape(24.dp)
        )
    ) {
        CastDooBackdrop(base = Background) {
        Surface(Modifier.fillMaxSize(), color = Color.Transparent) {
            if (compactMode) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(if (isStreaming) "● CASTDOO LIVE" else if (isRecording) "● RECORDING" else "CASTDOO", color = if (isStreaming) LiveRed else Accent, fontSize = 11.sp, fontWeight = FontWeight.Black)
                        Text(if (isStreaming) "${formatDuration(elapsedSeconds)}  ·  ${bitrate} kbps" else status, color = AppText, fontSize = 10.sp, maxLines = 1)
                    }
                    TextButton(onClick = {
                        context.startService(Intent(context, StreamService::class.java).setAction(StreamService.ACTION_TOGGLE_MIC))
                    }, enabled = isStreaming) { Text(if (microphoneMuted) "MIC OFF" else "MIC", color = if (microphoneMuted) LiveRed else Accent, fontSize = 10.sp) }
                    TextButton(onClick = onStopStream, enabled = isStreaming) { Text("END", color = LiveRed, fontWeight = FontWeight.Black, fontSize = 10.sp) }
                }
            }
            Box(Modifier.then(if (compactMode) Modifier.size(0.dp) else Modifier.fillMaxSize()).imePadding()) {
                Column(
                    Modifier.fillMaxSize().fillMaxWidth()
                        .then(if (false) Modifier.background(CastDooChatBackground) else Modifier)
                        .statusBarsPadding().navigationBarsPadding()
                        .then(if (selectedTab == 2 || selectedTab == 5 || selectedTab == 6 || selectedTab == 9 || selectedTab == 19 || selectedTab == 21) Modifier else Modifier.verticalScroll(if (selectedTab == 16) homeScroll else pageScroll))
                        .padding(
                            start = when (selectedTab) { 2 -> 8.dp; 5 -> 0.dp; else -> 14.dp },
                            top = when (selectedTab) { 2 -> 4.dp; 5 -> 0.dp; else -> 6.dp },
                            end = when (selectedTab) { 2 -> 8.dp; 5 -> 0.dp; else -> 14.dp },
                            bottom = when {
                                showFloatingToolbar && (pageScrolls || selectedTab == 9) -> if (selectedTab == 0) 144.dp else 112.dp
                                selectedTab == 2 -> 4.dp
                                selectedTab == 5 -> 0.dp
                                else -> 6.dp
                            }
                        ),
                    verticalArrangement = Arrangement.spacedBy(if (selectedTab == 2 || selectedTab == 5) 0.dp else if (selectedTab == 17) 6.dp else 9.dp)
                ) {
                    if (selectedTab != 5 && selectedTab != 17) {
                        CastDooGlobalTopBar(onSubscription = { selectedTab = 17 })
                    }
                    if (selectedTab in setOf(2, 3, 4, 9)) {
                        val pageHeading = when (selectedTab) { 2 -> "Scene"; 3 -> "Recordings"; 4 -> "Settings"; else -> "Party" }
                        Text(pageHeading, color = AppText, fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp))
                    }
                    if (selectedTab == 0 || selectedTab == 2 || selectedTab == 6) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 0.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = selectedTab == 0, onClick = { selectedTab = 0 }, label = { Text("Studio", fontSize = 11.sp) }, modifier = Modifier.weight(1f).height(32.dp), shape = RoundedCornerShape(10.dp))
                            FilterChip(selected = selectedTab == 2, onClick = { selectedTab = 2 }, label = { Text("Scene", fontSize = 11.sp) }, modifier = Modifier.weight(1f).height(32.dp), shape = RoundedCornerShape(10.dp))
                            FilterChip(selected = selectedTab == 6, onClick = { selectedTab = 6 }, label = { Text("Chat", fontSize = 11.sp) }, modifier = Modifier.weight(1f).height(32.dp), shape = RoundedCornerShape(10.dp))
                        }
                    }
                    if (isRecording && selectedTab != 5) RecordingDashboard(
                        elapsed = recordingElapsedSeconds,
                        resolution = liveResolution,
                        paused = isRecordingPaused,
                        onTogglePause = {
                            context.startService(
                                Intent(context, StreamService::class.java)
                                    .setAction(StreamService.ACTION_TOGGLE_RECORDING_PAUSE)
                            )
                        },
                        onStop = onStopRecording
                    )

                    when (selectedTab) {
                        2 -> SceneStudio(
                            outputAspectRatio = streamOutputSize.first.toFloat() / streamOutputSize.second.toFloat(),
                            selectedAspect = streamAspect.id,
                            onAspectChange = { id ->
                                outputAspects.firstOrNull { it.id == id }?.let { aspect ->
                                    streamAspect = aspect
                                    prefs.edit().putString("stream_aspect", aspect.id).apply()
                                }
                            },
                            previewReady = studioPreviewReady,
                            isStreaming = isStreaming || isRecording,
                            onPreparePreview = { onPreparePreview(streamOutputSize.first, streamOutputSize.second, selectedStreamFps, (targetBitrateMbps * 1_000_000f).toInt(), captureMode) },
                            onStopStudioPreview = onStopStudioPreview,
                            onChangeCaptureSource = { onChangeCaptureSource(server.trim().trimEnd('/') + "/" + streamKey.trim().trimStart('/'), streamOutputSize.first, streamOutputSize.second, selectedStreamFps, (targetBitrateMbps * 1_000_000f).toInt(), captureMode) },
                            onApplyScene = { sceneIndex, sceneJson ->
                                if (StreamService.streaming.value || StreamService.studioPreviewReady.value || StreamService.recording.value) {
                                    context.startService(Intent(context, StreamService::class.java).apply {
                                        action = StreamService.ACTION_APPLY_SCENE
                                        putExtra(StreamService.EXTRA_SCENE_INDEX, sceneIndex)
                                        putExtra(StreamService.EXTRA_SCENE_JSON, sceneJson)
                                    })
                                }
                            }
                        )
                        3 -> RecordingLibrary()
                        16 -> CastDooHomePage(
                            isStreaming = isStreaming,
                            isRecording = isRecording,
                            betaTester = betaTester,
                            onOpenEditor = { showEditor = true },
                            onNavigate = { selectedTab = it },
                            onOpenAi = { showNewAi = true },
                            onOpenGuide = { selectedTab = 21 },
                            onOpenHelp = { selectedTab = 19 },
                            onStartRecording = {
                                selectedTab = 0
                                if (!isRecording) showRecordingConfirm = true
                            },
                            onGoLive = {
                                selectedTab = 0
                                if (!isStreaming) destinationExpanded = true
                            }
                        )
                        6 -> Box(
                            Modifier.weight(1f, fill = true).fillMaxWidth().fillMaxHeight()
                        ) {
                            // Give the in-app chat its own bounded viewport; the chat panel
                            // then allocates the remaining height to its message surface.
                            LiveChatPanel(Modifier.fillMaxSize())
                        }
                        14 -> CastDooChatPage(onHome = { selectedTab = 16 })
                        10 -> ChatIntegrationPanel()
                        9 -> PartyVoicePanel(Modifier.weight(1f))
                        15 -> PhotoEditorPanel()
                        20 -> CastDooActivityScreen(onBack = { selectedTab = 16 })
                        23 -> CastDooProfileEditScreen(onBack = { selectedTab = 13 })
                        17 -> key(betaUser) { CastDooSubscriptionScreen(onBack = { selectedTab = 13 }) }
                        19 -> CastDooHelpCenter(onBack = { selectedTab = 16 }, onOpenRecordings = { selectedTab = 3 }, onOpenStudio = { selectedTab = 0 })
                        21 -> CastDooGuideCenter(onBack = { selectedTab = 16 }, onOpenStudio = { selectedTab = 0 }, onOpenScenes = { selectedTab = 2 })
                        12 -> CastDooNotificationsPanel()
                        13 -> CastDooAccountProfileScreen(onOpenSettings = { selectedTab = 4 }, onOpenSubscription = { selectedTab = 17 })
                        7 -> DestinationsPanel()
                        8 -> MoreToolsPanel { selectedTab = it }
                        4 -> {
                        SettingsPanel(
                            uiThemeMode = uiThemeMode,
                            onThemeMode = { mode ->
                                uiThemeMode = mode
                                prefs.edit().putString("ui_theme_mode", mode).apply()
                            },
                            uiAccent = uiAccent,
                            onAccent = { hex ->
                                uiAccent = hex
                                prefs.edit().putString("ui_accent", hex).apply()
                            },
                            quality = selectedQuality,
                            streamFps = selectedStreamFps,
                            onStreamFps = {
                                selectedStreamFps = it
                                prefs.edit().putInt("stream_fps", it).apply()
                            },
                            onQuality = {
                                selectedQuality = it
                                targetBitrateMbps = it.bitrate / 1_000_000f
                                context.getSharedPreferences("streamforge_studio", android.content.Context.MODE_PRIVATE)
                                    .edit().putInt("quality_index", qualityOptions.indexOf(it))
                                    .putFloat("video_bitrate_mbps", targetBitrateMbps).apply()
                            },
                            bitrateMbps = targetBitrateMbps,
                            onBitrate = {
                                targetBitrateMbps = it
                                context.getSharedPreferences("streamforge_studio", android.content.Context.MODE_PRIVATE)
                                    .edit().putFloat("video_bitrate_mbps", it).apply()
                            },
                            adaptiveBitrate = adaptiveBitrate,
                            onAdaptiveBitrate = {
                                adaptiveBitrate = it
                                context.getSharedPreferences("streamforge_studio", android.content.Context.MODE_PRIVATE)
                                    .edit().putBoolean("adaptive_bitrate", it).apply()
                            },
                            audioBitrateKbps = audioBitrateKbps,
                            onAudioBitrate = {
                                audioBitrateKbps = it
                                context.getSharedPreferences("streamforge_studio", android.content.Context.MODE_PRIVATE)
                                    .edit().putInt("audio_bitrate_kbps", it.toInt()).apply()
                            },
                            audioEnhancements = audioEnhancements,
                            onAudioEnhancements = {
                                audioEnhancements = it
                                context.getSharedPreferences("streamforge_studio", android.content.Context.MODE_PRIVATE)
                                    .edit().putBoolean("audio_enhancements", it).apply()
                            },
                            keepScreenAwake = keepScreenAwake,
                            onKeepScreenAwake = {
                                keepScreenAwake = it
                                context.getSharedPreferences("streamforge_studio", android.content.Context.MODE_PRIVATE)
                                    .edit().putBoolean("keep_screen_awake", it).apply()
                                (context as? android.app.Activity)?.window?.let { window ->
                                    if (it) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                                    else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                                }
                            },
                            shortcutEnabled = shortcutEnabled,
                            onShortcutEnabled = setShortcut,
                            betaTester = betaTester,
                            onBetaTester = {},
                             brightness = colorBrightness, contrast = colorContrast,
                            saturation = colorSaturation, sharpness = colorSharpness,
                            onColor = { b, c, s, sh ->
                                colorBrightness = b; colorContrast = c; colorSaturation = s; colorSharpness = sh
                                // Persist tuning locally; do not start the encoder service for every slider tick.
                                context.getSharedPreferences("streamforge_studio", android.content.Context.MODE_PRIVATE)
                                    .edit()
                                    .putFloat("color_brightness", b)
                                    .putFloat("color_contrast", c)
                                    .putFloat("color_saturation", s)
                                    .putFloat("color_sharpness", sh)
                                    .apply()
                                // Only send live updates when a stream is already running.
                                if (StreamService.streaming.value) {
                                    context.startService(Intent(context, StreamService::class.java).apply {
                                        action = StreamService.ACTION_UPDATE_COLOR
                                        putExtra(StreamService.EXTRA_COLOR_BRIGHTNESS, b)
                                        putExtra(StreamService.EXTRA_COLOR_CONTRAST, c)
                                        putExtra(StreamService.EXTRA_COLOR_SATURATION, s)
                                        putExtra(StreamService.EXTRA_COLOR_SHARPNESS, sh)
                                    })
                                }
                            }
                        )
                        }
                        else -> {
                            val serverOk = server.trim().startsWith("rtmp://") || server.trim().startsWith("rtmps://")
                            val keyOk = streamKey.isNotBlank()
                            StudioPreviewSurface(
                                outputAspectRatio = (if (isRecording) outputDimensions(recordingQuality, streamAspect) else streamOutputSize).let { it.first.toFloat() / it.second.toFloat() },
                                previewReady = studioPreviewReady,
                                isStreaming = isStreaming || isRecording,
                                onPrepare = { onPreparePreview(streamOutputSize.first, streamOutputSize.second, selectedStreamFps, (targetBitrateMbps * 1_000_000f).toInt(), captureMode) },
                                onStop = onStopStudioPreview,
                                onChangeSource = { onChangeCaptureSource(server.trim().trimEnd('/') + "/" + streamKey.trim().trimStart('/'), streamOutputSize.first, streamOutputSize.second, selectedStreamFps, (targetBitrateMbps * 1_000_000f).toInt(), captureMode) },
                                sourceMonitorOnly = true,
                                previewSessionKey = livePreviewSessionKey
                            )
                            Text(
                                if (isStreaming) "Live · $liveResolution · $liveFps fps · " + (if (bitrate > 0) "$bitrate kbps" else "starting")
                                else (if (studioPreviewReady) liveResolution else selectedQuality.label.substringBefore(" · ")) + " · " + (if (studioPreviewReady) liveFps else selectedStreamFps) + " fps" + (if (studioPreviewReady) " · standby" else ""),
                                color = Muted, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            Row(Modifier.fillMaxWidth().padding(top = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Output format", color = AppText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Text("${streamOutputSize.first} × ${streamOutputSize.second}", color = Muted, fontSize = 9.sp)
                                Box {
                                    TextButton(
                                        onClick = { showStudioAspectMenu = true },
                                        enabled = !isStreaming && !isRecording && !studioPreviewReady,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) { Text("${streamAspect.id}  ▾", fontSize = 10.sp) }
                                    DropdownMenu(expanded = showStudioAspectMenu, onDismissRequest = { showStudioAspectMenu = false }) {
                                        outputAspects.forEach { aspect ->
                                            DropdownMenuItem(
                                                text = { Text(aspect.label, fontSize = 12.sp) },
                                                onClick = {
                                                    streamAspect = aspect
                                                    prefs.edit().putString("stream_aspect", aspect.id).apply()
                                                    showStudioAspectMenu = false
                                                },
                                                enabled = !isStreaming && !isRecording && !studioPreviewReady
                                            )
                                        }
                                    }
                                }
                            }
                            if (isStreaming || isRecording || studioPreviewReady) {
                                Text("Stop the active session or preview to change output format.", color = Muted, fontSize = 9.sp)
                            }
                            if (isStreaming) {
                                if (showLiveDashboard) LiveDashboard(
                                    elapsed = elapsedSeconds, bitrate = bitrate, resolution = liveResolution,
                                    fps = liveFps, networkHealth = networkHealth, targetBitrateMbps = targetBitrateMbps,
                                    onBitrateChange = { value ->
                                        targetBitrateMbps = value
                                        prefs.edit().putFloat("video_bitrate_mbps", value).apply()
                                        context.startService(Intent(context, StreamService::class.java).apply {
                                            action = StreamService.ACTION_SET_LIVE_BITRATE
                                            putExtra(StreamService.EXTRA_BITRATE, (value * 1_000_000f).toInt())
                                        })
                                    },
                                    onHide = { showLiveDashboard = false }, onStop = onStopStream
                                ) else Surface(color = CastDooPalette.DangerSurface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                    Row(Modifier.fillMaxWidth().clickable { showLiveDashboard = true }.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                                        LiveDot()
                                        Text("Live · ${formatDuration(elapsedSeconds)}", color = AppText, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                        Text("View stats", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }


                            Surface(color = Panel, shape = CardShape, border = CardBorder, modifier = Modifier.fillMaxWidth().castDooEntrance(0)) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        if (isStreaming) "You are live on $platform" else if (isRecording) "Recording to your device" else if (serverOk && keyOk) "Ready to go live on $platform" else "Almost ready",
                                        color = AppText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold
                                    )
                                    ReadyChips(serverOk = serverOk, keyOk = keyOk, previewOn = studioPreviewReady)
                                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                        Button(
                                            onClick = {
                                                CastDooFeedback.perform(context, if (isStreaming) CastDooCue.EndLive else CastDooCue.GoLive)
                                                if (isStreaming) onStopStream() else {
                                                    val cleanServer = server.trim().trimEnd('/')
                                                    val cleanKey = streamKey.trim().trimStart('/')
                                                    if ((cleanServer.startsWith("rtmp://") || cleanServer.startsWith("rtmps://")) && cleanKey.isNotBlank()) {
                                                        val safeQuality = if (allowedQuality(selectedQuality, localTier)) selectedQuality else qualityOptions[2]
                                                        val safeSize = outputDimensions(safeQuality, streamAspect)
                                                        onStartStream("$cleanServer/$cleanKey", safeSize.first, safeSize.second, selectedStreamFps.coerceAtMost(if (localTier == "max") 90 else if (localTier == "plus") 60 else 30), (if (safeQuality == selectedQuality) targetBitrateMbps else 2.5f).times(1_000_000f).toInt(), captureMode)
                                                    }
                                                }
                                            },
                                            modifier = Modifier.weight(1.25f).height(56.dp),
                                            enabled = isStreaming || (!isRecording && streamKey.isNotBlank() && (server.startsWith("rtmp://") || server.startsWith("rtmps://"))),
                                            colors = ButtonDefaults.buttonColors(containerColor = if (isStreaming) CastDooPalette.DangerSurface else Accent, contentColor = if (isStreaming) CastDooPalette.Danger else CastDooPalette.LightSurface),
                                            shape = RoundedCornerShape(28.dp)
                                        ) { Text(if (isStreaming) "End live" else "Go live", fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
                                        OutlinedButton(
                                            onClick = {
                                                CastDooFeedback.perform(context, if (isRecording) CastDooCue.EndLive else CastDooCue.Record)
                                                if (isRecording) onStopRecording() else showRecordingConfirm = true
                                            },
                                            modifier = Modifier.weight(1f).height(56.dp),
                                            shape = RoundedCornerShape(28.dp),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = if (isRecording) LiveRed else AppText)
                                        ) { Text(if (isRecording) "Stop" else "Record", fontWeight = FontWeight.Medium, fontSize = 14.sp) }
                                    }
                                    if (!isStreaming && !isRecording && !(serverOk && keyOk)) Text(
                                        if (!serverOk) "Add your server address in Stream platform below to enable Go live." else "Paste your stream key in Stream platform below to enable Go live.",
                                        color = CastDooPalette.Warning, fontSize = 12.sp, fontWeight = FontWeight.Medium
                                    )
                                    if (isRecording) Text("Local MP4 recording is active · ${formatDuration(recordingElapsedSeconds)}", color = LiveRed, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    if (isStreaming) {
                                        OutlinedButton(
                                            onClick = {
                                                context.startService(Intent(context, StreamService::class.java).setAction(StreamService.ACTION_TOGGLE_MIC))
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = if (microphoneMuted) LiveRed else Good)
                                        ) {
                                            Text(if (microphoneMuted) "Microphone muted · tap to unmute" else "Microphone on · tap to mute", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                        }
                                    }
                                }
                            }

                            SoundPanel(
                                microphoneGain = microphoneGain,
                                gameGain = gameGain,
                                noiseCancellation = audioEnhancements,
                                onMicrophoneGain = {
                                    microphoneGain = it
                                    prefs.edit().putFloat("audio_mic_gain", it).apply()
                                    // Use service state, not the potentially stale Compose screen flags.
                                    if (StreamService.streaming.value || StreamService.recording.value) {
                                        context.startService(Intent(context, StreamService::class.java).apply {
                                            action = StreamService.ACTION_UPDATE_AUDIO_MIX
                                            putExtra(StreamService.EXTRA_MIC_GAIN, it)
                                            putExtra(StreamService.EXTRA_GAME_GAIN, gameGain)
                                        })
                                    }
                                },
                                onGameGain = {
                                    gameGain = it
                                    prefs.edit().putFloat("audio_game_gain", it).apply()
                                    // Use service state, not the potentially stale Compose screen flags.
                                    if (StreamService.streaming.value || StreamService.recording.value) {
                                        context.startService(Intent(context, StreamService::class.java).apply {
                                            action = StreamService.ACTION_UPDATE_AUDIO_MIX
                                            putExtra(StreamService.EXTRA_MIC_GAIN, microphoneGain)
                                            putExtra(StreamService.EXTRA_GAME_GAIN, it)
                                        })
                                    }
                                },
                                onNoiseCancellation = {
                                    audioEnhancements = it
                                    prefs.edit().putBoolean("audio_enhancements", it).apply()
                                },
                                isStreaming = isStreaming || isRecording
                            )


                            Text("Set up your stream", color = AppText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            Surface(color = Panel, shape = CardShape, border = CardBorder, modifier = Modifier.fillMaxWidth().castDooEntrance(1)) {
                                Column {
                                    SetupRow(
                                        title = "Stream platform",
                                        summary = if (streamKey.isBlank()) "$platform · add your stream key" else "$platform · key added",
                                        ok = serverOk && keyOk,
                                        expanded = destinationExpanded,
                                        onToggle = { destinationExpanded = !destinationExpanded }
                                    ) {
                                        PlatformChips(platform) { selected ->
                                            platform = selected
                                            server = platformPreset(selected)
                                            prefs.edit().putString("stream_platform", selected).putString("stream_server", server).apply()
                                        }
                                        Text(platformHelp(platform), color = Muted, fontSize = 12.sp)
                                        OutlinedTextField(
                                            value = server,
                                            onValueChange = { server = it; prefs.edit().putString("stream_server", it).apply() },
                                            modifier = Modifier.fillMaxWidth(),
                                            label = { Text("Server address (RTMP / RTMPS)") }, singleLine = true
                                        )
                                        OutlinedTextField(
                                            value = streamKey, onValueChange = { streamKey = it.take(200) },
                                            modifier = Modifier.fillMaxWidth(),
                                            label = { Text("Stream key") }, singleLine = true,
                                            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                                            trailingIcon = { TextButton(onClick = { showKey = !showKey }) { Text(if (showKey) "Hide" else "Show") } }
                                        )
                                        Text("Your stream key stays on this device.", color = Muted, fontSize = 12.sp)
                                    }
                                    HorizontalDivider(color = CastDooPalette.Rule)
                                    SetupRow(
                                        title = "Video quality",
                                        summary = selectedQuality.label,
                                        ok = true,
                                        expanded = qualityExpanded,
                                        onToggle = { qualityExpanded = !qualityExpanded }
                                    ) {
                                QualityPicker(selectedQuality, localTier) {
                                    selectedQuality = it
                                    targetBitrateMbps = it.bitrate / 1_000_000f
                                    context.getSharedPreferences("streamforge_studio", android.content.Context.MODE_PRIVATE)
                                        .edit().putInt("quality_index", qualityOptions.indexOf(it))
                                        .putFloat("video_bitrate_mbps", targetBitrateMbps).apply()
                                }
                                Text("Frame rate", color = AppText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                FpsPicker(selectedStreamFps, localTier) {
                                    selectedStreamFps = it
                                    prefs.edit().putInt("stream_fps", it).apply()
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    InfoTile("Output", "${streamOutputSize.first}×${streamOutputSize.second}", Modifier.weight(1f))
                                    InfoTile("Frame rate", "${selectedStreamFps} FPS", Modifier.weight(1f))
                                    InfoTile("Bitrate", "$targetBitrateMbps Mbps", Modifier.weight(1f))
                                }
                                Text("4K requires a capable encoder and strong, stable upload speed. Adaptive bitrate responds to network congestion.", color = Muted, fontSize = 10.sp)
                                    }
                                    HorizontalDivider(color = CastDooPalette.Rule)
                                    SetupRow(
                                        title = "Color grading",
                                        summary = if (colorBrightness == 1f && colorContrast == 1f && colorSaturation == 1f && colorSharpness == 0f) "Natural" else "Custom",
                                        ok = true,
                                        expanded = studioColorExpanded,
                                        onToggle = { studioColorExpanded = !studioColorExpanded }
                                    ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Adjust the look", color = Muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                    OutlinedButton(
                                        onClick = { applyStudioColor(1f, 1f, 1f, 0f) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) { Text("Reset", fontSize = 11.sp) }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilterChip(selected = false, onClick = { applyStudioColor(1f, 1f, 1f, 0f) }, label = { Text("Natural") })
                                    FilterChip(selected = false, onClick = { colorBrightness = 1.02f; colorContrast = 1.18f; colorSaturation = 1.35f; colorSharpness = 0.18f; applyStudioColor(1.02f, 1.18f, 1.35f, 0.18f) }, label = { Text("Vivid") })
                                    FilterChip(selected = false, onClick = { colorBrightness = 0.96f; colorContrast = 1.22f; colorSaturation = 0.82f; colorSharpness = 0.12f; applyStudioColor(0.96f, 1.22f, 0.82f, 0.12f) }, label = { Text("Cinema") })
                                }
                                ColourSlider("Brightness", colorBrightness, 0.8f..1.35f) { value ->
                                    colorBrightness = value
                                    applyStudioColor(value, colorContrast, colorSaturation, colorSharpness)
                                }
                                ColourSlider("Contrast", colorContrast, 0.8f..1.4f) { value ->
                                    colorContrast = value
                                    applyStudioColor(colorBrightness, value, colorSaturation, colorSharpness)
                                }
                                ColourSlider("Saturation", colorSaturation, 0f..2f) { value ->
                                    colorSaturation = value
                                    applyStudioColor(colorBrightness, colorContrast, value, colorSharpness)
                                }
                                ColourSlider("Sharpness", colorSharpness, 0f..0.8f) { value ->
                                    colorSharpness = value
                                    applyStudioColor(colorBrightness, colorContrast, colorSaturation, value)
                                }
                                    }
                                }
                            }

                            Text("Shortcuts", color = AppText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                QuickTile("▦", "Scenes", "", Modifier.weight(1f)) { selectedTab = 2 }
                                QuickTile("▤", "Recordings", "", Modifier.weight(1f)) { selectedTab = 3 }
                                QuickTile("⚙", "Settings", "", Modifier.weight(1f)) { selectedTab = 4 }
                            }

                        }
                    }
                }
                if (showFloatingToolbar) {
                    HorizontalFloatingToolbar(
                        expanded = floatingToolbarExpanded,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 10.dp)
                            .border(1.dp, CastDooPalette.Rule, RoundedCornerShape(50)),
                        colors = FloatingToolbarDefaults.standardFloatingToolbarColors(),
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 6.dp),
                        expandedShadowElevation = 12.dp,
                        collapsedShadowElevation = 8.dp,
                        leadingContent = {
                            val destinations = listOf(
                                Triple(0, "Studio", Icons.Outlined.Videocam),
                                Triple(16, "Home", Icons.Outlined.Home),
                                
                                Triple(9, "Party", Icons.Outlined.Groups),
                                Triple(13, "Account", Icons.Outlined.AccountCircle)
                            )
                            destinations.forEach { (tab, label, icon) ->
                                val selected = if (tab == 0) selectedTab == 0 || selectedTab == 2 else selectedTab == tab
                                IconButton(
                                    onClick = {
                                        selectedTab = tab
                                        if (tab == 13) selectedCreatorId = ""
                                    },
                                    modifier = Modifier.size(49.dp)
                                ) {
                                    Icon(
                                        icon,
                                        contentDescription = label,
                                        tint = if (selected) Accent else AppText.copy(alpha = 0.76f),
                                        modifier = Modifier.size(25.dp)
                                    )
                                }
                            }
                            Box {
                                IconButton(onClick = { showQuickMenu = true }, modifier = Modifier.size(49.dp)) {
                                    Icon(Icons.Outlined.MoreVert, contentDescription = "More", tint = AppText, modifier = Modifier.size(25.dp))
                                }
                                DropdownMenu(expanded = showQuickMenu, onDismissRequest = { showQuickMenu = false }) {
                                    DropdownMenuItem(text = { Text("Account") }, onClick = { showQuickMenu = false; selectedTab = 13 })
                                    DropdownMenuItem(text = { Text("Settings") }, onClick = { showQuickMenu = false; selectedTab = 4 })
                                    DropdownMenuItem(text = { Text("Notifications") }, onClick = { showQuickMenu = false; selectedTab = 12 })
                                    DropdownMenuItem(text = { Text("Activity") }, onClick = { showQuickMenu = false; selectedTab = 20 })
                                    DropdownMenuItem(text = { Text("Membership") }, onClick = { showQuickMenu = false; selectedTab = 17 })
                                    DropdownMenuItem(text = { Text("Help centre") }, onClick = { showQuickMenu = false; selectedTab = 19 })
                                    DropdownMenuItem(text = { Text("Recordings") }, onClick = { showQuickMenu = false; selectedTab = 3 })
                                }
                            }
                        }
                    ) {
                        IconButton(
                            onClick = { floatingToolbarExpanded = !floatingToolbarExpanded },
                            modifier = Modifier.size(49.dp)
                        ) {
                            Icon(
                                if (floatingToolbarExpanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                                contentDescription = if (floatingToolbarExpanded) "Collapse navigation" else "Expand navigation",
                                tint = Accent,
                                modifier = Modifier.size(27.dp)
                            )
                        }
                    }
                }
            }
            if (betaTester && shortcutEnabled && !showNewAi && !showEditor && !keyboardOpen && !compactMode) {
                BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding().statusBarsPadding()) {
                    val density = LocalDensity.current
                    val fabSize = 56.dp
                    val maxX = with(density) { (maxWidth - fabSize - 12.dp).toPx() }.coerceAtLeast(0f)
                    val maxY = with(density) { (maxHeight - 150.dp).toPx().coerceAtLeast(12.dp.toPx()) }
                    val minY = with(density) { 12.dp.toPx() }
                    LaunchedEffect(maxX, maxY) {
                        if (!aiPosition.x.isFinite() || !aiPosition.y.isFinite()) {
                            aiPosition = Offset(maxX, maxY.coerceAtLeast(minY))
                        } else {
                            aiPosition = Offset(aiPosition.x.coerceIn(0f, maxX), aiPosition.y.coerceIn(minY, maxY))
                        }
                    }
                    FloatingActionButton(
                        onClick = {
                            showNewAi = true
                        },
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    (if (aiPosition.x.isFinite()) aiPosition.x else maxX).roundToInt(),
                                    (if (aiPosition.y.isFinite()) aiPosition.y else maxY).roundToInt()
                                )
                            }
                            .pointerInput(maxX, maxY) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    val currentX = if (aiPosition.x.isFinite()) aiPosition.x else maxX
                                    val currentY = if (aiPosition.y.isFinite()) aiPosition.y else maxY
                                    aiPosition = Offset(
                                        (currentX + dragAmount.x).coerceIn(0f, maxX),
                                        (currentY + dragAmount.y).coerceIn(minY, maxY)
                                    )
                                }
                            }
                            .size(fabSize),
                        containerColor = Color.Transparent,
                        contentColor = Color.White,
                        shape = CircleShape,
                        elevation = androidx.compose.material3.FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp)
                    ) {
                        CastDooAiOrb(Modifier.size(52.dp))
                    }
                }
            }
            // Host both workspaces in the edge-to-edge activity. Full-screen dialogs on some
            // Android 15 phones measure taller than the visible window and lose bottom insets.
            if (betaTester && !compactMode) key(betaKey) {
                if (showNewAi) CastDooNewAiPopup(
                    black = aiBlack,
                    onBlack = setAiBlack,
                    onDismiss = { showNewAi = false },
                    execute = { plan -> executeCreatorPlan(plan) }
                )
                if (showEditor) CutEditorPanel(betaKey, onBack = { showEditor = false })
            }
            if (showRecordingConfirm) {
                var recPage by remember { mutableIntStateOf(0) }
                val lastPage = 3
                val closeSetup = { showRecordingConfirm = false; recordingAdvancedExpanded = false }
                Dialog(
                    onDismissRequest = closeSetup,
                    properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = true)
                ) {
                    Surface(modifier = Modifier.fillMaxSize(), color = Background) {
                        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 6.dp)) {
                            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    when (recPage) { 0 -> "Video quality"; 1 -> "Audio"; 2 -> "Color and look"; else -> "Ready to record" },
                                     color = AppText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = closeSetup) { Text("Cancel", color = Muted) }
                            }
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                repeat(lastPage + 1) { dot ->
                                    Box(
                                        Modifier.weight(if (dot == recPage) 2f else 1f).height(4.dp)
                                            .background(if (dot <= recPage) Accent else Muted.copy(alpha = .25f), RoundedCornerShape(2.dp))
                                    )
                                }
                            }
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                androidx.compose.animation.Crossfade(targetState = recPage, label = "record-page") { page ->
                                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        when (page) {
                                            0 -> {
                                                Text("Pick the resolution and frame rate for the MP4.", color = Muted, fontSize = 11.sp)
                                                QualityPicker(recordingQuality, localTier) { option ->
                                                    recordingQuality = option
                                                    prefs.edit().putInt("recording_quality_index", qualityOptions.indexOf(option)).apply()
                                                    recordingBitrateMbps = (option.bitrate / 1_000_000f).coerceIn(1f, 25f)
                                                }
                                                Text("Frame rate", color = AppText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                                FpsPicker(recordingFps, localTier) {
                                                    recordingFps = it
                                                    prefs.edit().putInt("recording_fps", it).apply()
                                                }
                                                Text(
                                                    if (isStreaming) "While LIVE, local recording follows the active stream profile so the broadcast is not changed."
                                                    else "The selected resolution and FPS are applied to the MP4 recording.",
                                                    color = Muted, fontSize = 10.sp, lineHeight = 14.sp
                                                )
                                                val size = outputDimensions(recordingQuality, streamAspect)
                                                Text("${size.first} × ${size.second} at ${recordingFps} FPS, ${streamAspect.label}", color = AppText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                                if (lowRamDevice) Text("Device saver is on, so lower presets are suggested.", color = Muted, fontSize = 12.sp)
                                                Text("Video bitrate  ${"%.1f".format(java.util.Locale.US, recordingBitrateMbps)} Mbps", color = AppText, fontSize = 11.sp)
                                                Slider(value = recordingBitrateMbps, onValueChange = { recordingBitrateMbps = it }, valueRange = 1f..25f)
                                            }
                                            1 -> {
                                                Text("Choose what the recording captures.", color = Muted, fontSize = 11.sp)
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    listOf("mute" to "Mute", "game" to "Game", "mic" to "Mic", "both" to "Both").forEach { (mode, label) ->
                                                        FilterChip(selected = recordAudioMode == mode, onClick = { recordAudioMode = mode }, modifier = Modifier.weight(1f), label = { Text(label, fontSize = 13.sp, maxLines = 1) })
                                                    }
                                                }
                                                if (recordAudioMode == "mic" || recordAudioMode == "both") {
                                                    Text("Microphone volume  ${(recordMicGain * 100).toInt()}%", color = AppText, fontSize = 11.sp)
                                                    Slider(value = recordMicGain, onValueChange = { recordMicGain = it }, valueRange = 0f..2f)
                                                }
                                                if (recordAudioMode == "game" || recordAudioMode == "both") {
                                                    Text("Game volume  ${(recordGameGain * 100).toInt()}%", color = AppText, fontSize = 11.sp)
                                                    Slider(value = recordGameGain, onValueChange = { recordGameGain = it }, valueRange = 0f..2f)
                                                }
                                                if (recordAudioMode == "mute") Text("The MP4 will have no sound.", color = Muted, fontSize = 12.sp)
                                            }
                                            2 -> {
                                                                                                Text("Same controls as live streaming. They apply to the recording.", color = Muted, fontSize = 11.sp)
                                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                    Text("Color grading", color = AppText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                                    OutlinedButton(
                                                        onClick = { recordColorPreset = "natural"; applyStudioColor(1f, 1f, 1f, 0f) },
                                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                        modifier = Modifier.height(32.dp)
                                                    ) { Text("Reset", fontSize = 11.sp) }
                                                }
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    listOf("natural" to "Natural", "cinematic" to "Cinema", "vivid" to "Vivid", "soft" to "Soft").forEach { (preset, label) ->
                                                        val values = when (preset) {
                                                            "cinematic" -> listOf(.98f, 1.12f, .86f, .12f)
                                                            "vivid" -> listOf(1.02f, 1.08f, 1.24f, .22f)
                                                            "soft" -> listOf(1.04f, .96f, .90f, .05f)
                                                            else -> listOf(1f, 1f, 1f, 0f)
                                                        }
                                                        ColorPresetCard(label, values, recordColorPreset == preset, Modifier.weight(1f)) {
                                                            recordColorPreset = preset
                                                            applyStudioColor(values[0], values[1], values[2], values[3])
                                                        }
                                                    }
                                                }
                                                ColourSlider("Brightness", colorBrightness, 0.8f..1.35f) { value ->
                                                    recordColorPreset = "custom"; applyStudioColor(value, colorContrast, colorSaturation, colorSharpness)
                                                }
                                                ColourSlider("Contrast", colorContrast, 0.8f..1.4f) { value ->
                                                    recordColorPreset = "custom"; applyStudioColor(colorBrightness, value, colorSaturation, colorSharpness)
                                                }
                                                ColourSlider("Saturation", colorSaturation, 0f..2f) { value ->
                                                    recordColorPreset = "custom"; applyStudioColor(colorBrightness, colorContrast, value, colorSharpness)
                                                }
                                                ColourSlider("Sharpness", colorSharpness, 0f..0.8f) { value ->
                                                    recordColorPreset = "custom"; applyStudioColor(colorBrightness, colorContrast, colorSaturation, value)
                                                }
                                            }
                                            else -> {
                                                Text("The timer shows over your game or any app you switch to.", color = Muted, fontSize = 11.sp)
                                                Text("Start delay  ${if (recordCountdownSeconds == 0) "none" else "${recordCountdownSeconds} seconds"}", color = AppText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    listOf(0, 3, 5, 10, 30).forEach { seconds ->
                                                        FilterChip(selected = recordCountdownSeconds == seconds, onClick = { recordCountdownSeconds = seconds }, modifier = Modifier.weight(1f),
                                                            label = { Text(if (seconds == 0) "Now" else "${seconds}s", fontSize = 12.sp, maxLines = 1) })
                                                    }
                                                }
                                                Slider(value = recordCountdownSeconds.toFloat(), onValueChange = { recordCountdownSeconds = it.toInt().coerceIn(0, 60) }, valueRange = 0f..60f, steps = 59)
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                        Text("Floating controls", color = AppText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                        Text("Pause or stop while you use other apps", color = Muted, fontSize = 12.sp)
                                                    }
                                                    Switch(checked = recordFloatingControls, onCheckedChange = { recordFloatingControls = it })
                                                }
                                                val size = outputDimensions(recordingQuality, streamAspect)
                                                Surface(color = AppText.copy(alpha = .05f), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                        Text("${size.first} × ${size.second} at ${recordingFps} FPS", color = AppText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                        Text("${"%.1f".format(java.util.Locale.US, recordingBitrateMbps)} Mbps, ${streamAspect.label}", color = Muted, fontSize = 12.sp)
                                                        Text(when (recordAudioMode) { "mute" -> "No audio"; "game" -> "Game audio"; "mic" -> "Microphone"; else -> "Game audio and microphone" }, color = Muted, fontSize = 12.sp)
                                                        Text("Look: ${recordColorPreset.replaceFirstChar { it.uppercase() }}", color = Muted, fontSize = 12.sp)
                                                    }
                                                }
                                                Text("Your MP4 is saved to this device when you stop.", color = Muted, fontSize = 12.sp)
                                            }
                                        }
                                        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            if (recPage > 0) {
                                                OutlinedButton(onClick = { recPage -= 1 }, modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(vertical = 9.dp)) { Text("Back") }
                                            }
                                            if (recPage < lastPage) {
                                                Button(onClick = { recPage += 1 }, modifier = Modifier.weight(1.6f).height(46.dp),
                                                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.White),
                                                    shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(vertical = 9.dp)
                                                ) { Text("Next", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                                            } else {
                                                Button(
                                                    onClick = {
                                                        closeSetup()
                                                        val selectedRecordSize = outputDimensions(recordingQuality, streamAspect)
                                                        prefs.edit()
                                                            .putString("record_audio_mode", recordAudioMode)
                                                            .putFloat("record_mic_gain", recordMicGain)
                                                            .putFloat("record_game_gain", recordGameGain)
                                                            .putInt("record_countdown_seconds", recordCountdownSeconds)
                                                            .putBoolean("record_floating_controls", recordFloatingControls)
                                                            .putString("record_color_preset", recordColorPreset)
                                                            .putFloat("recording_bitrate_mbps", recordingBitrateMbps)
                                                            .putInt("recording_fps", recordingFps)
                                                            .apply()
                                                        val safeRecordQuality = if (allowedQuality(recordingQuality, localTier)) recordingQuality else qualityOptions[2]
                                                        val safeRecordSize = outputDimensions(safeRecordQuality, streamAspect)
                                                        onStartRecording(safeRecordSize.first, safeRecordSize.second, recordingFps.coerceAtMost(if (localTier == "max") 90 else if (localTier == "plus") 60 else 30), (if (safeRecordQuality == recordingQuality) recordingBitrateMbps else 2.5f).times(1_000_000f).toInt())
                                                    },
                                                    modifier = Modifier.weight(1.6f).height(46.dp),
                                                    colors = ButtonDefaults.buttonColors(containerColor = LiveRed, contentColor = Color.White),
                                                    shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(vertical = 9.dp)
                                                ) { Text("Start recording", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                                            }
                                        }
                                    }
                                }
                            }


                        }
                    }
                }
            }

        }
    }
}

}

@Composable
fun StudioPreviewSurface(
    outputAspectRatio: Float = 16f / 9f,
    previewReady: Boolean,
    isStreaming: Boolean,
    onPrepare: () -> Unit,
    onStop: () -> Unit,
    onChangeSource: () -> Unit,
    compact: Boolean = false,
    sourceMonitorOnly: Boolean = false,
    previewSessionKey: Int = 0
) {
    // One fixed 16:9 slot; the rounded frame itself shrinks to the chosen output aspect,
    // so there is no empty black area around a portrait or ultra-wide picture.
    // SceneStudio already owns the canvas aspect ratio. In compact/editor mode,
    // the live TextureView must fill that exact canvas instead of imposing a second
    // fixed 16:9 parent and a second aspect-ratio measurement pass.
    BoxWithConstraints(
        if (compact) Modifier.fillMaxSize()
        else Modifier.fillMaxWidth().padding(horizontal = 8.dp).aspectRatio(16f / 9f)
    ) {
        val ratio = outputAspectRatio.coerceIn(0.45f, 2.4f)
        val fitWidth = if (ratio >= maxWidth / maxHeight) maxWidth else maxHeight * ratio
        Surface(
            color = Color.Black,
            shape = if (compact) RoundedCornerShape(0.dp) else RoundedCornerShape(14.dp),
            modifier = if (compact) Modifier.fillMaxSize()
            else Modifier.align(Alignment.Center).width(fitWidth).aspectRatio(ratio)
        ) {
            Box(Modifier.fillMaxSize()) {
            if (isStreaming || (sourceMonitorOnly && previewReady)) {
                key(previewSessionKey) {
                    AndroidView(
                        factory = { viewContext ->
                        TextureView(viewContext).also { view ->
                            StreamService.previewView = view
                            view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                                    CastDooDebugLog.event(viewContext, "TEXTURE_AVAILABLE", "size=" + width + "x" + height)
                                    val generation = ++StreamService.previewSurfaceGeneration
                                    if (StreamService.streaming.value || StreamService.recording.value || StreamService.studioPreviewReady.value) {
                                        viewContext.startService(Intent(viewContext, StreamService::class.java)
                                            .setAction(StreamService.ACTION_PREVIEW_SURFACE_READY)
                                            .putExtra(StreamService.EXTRA_PREVIEW_GENERATION, generation))
                                    }
                                }
                                override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                                    // TextureView can be measured again after its SurfaceTexture becomes available
                                    // (for example during the first live layout pass). Rebind the GL preview to
                                    // the final surface size so it cannot remain rendered in a stale, tiny viewport.
                                    CastDooDebugLog.event(viewContext, "TEXTURE_SIZE_CHANGED", "size=" + width + "x" + height)
                                    if (width > 0 && height > 0 && StreamService.previewView === view &&
                                        (StreamService.streaming.value || StreamService.recording.value || StreamService.studioPreviewReady.value)
                                    ) {
                                        val generation = ++StreamService.previewSurfaceGeneration
                                        viewContext.startService(Intent(viewContext, StreamService::class.java)
                                            .setAction(StreamService.ACTION_PREVIEW_SURFACE_READY)
                                            .putExtra(StreamService.EXTRA_PREVIEW_GENERATION, generation))
                                    }
                                }
                                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
                                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                    CastDooDebugLog.event(viewContext, "TEXTURE_DESTROYED", "view=" + view.width + "x" + view.height + " current=" + (StreamService.previewView === view))
                                    // Compose may destroy the previous session's TextureView after
                                    // the next session has already installed its replacement.
                                    // A stale view must never invalidate or stop the new preview.
                                    if (StreamService.previewView === view) {
                                        val generation = ++StreamService.previewSurfaceGeneration
                                        if (StreamService.streaming.value || StreamService.recording.value || StreamService.studioPreviewReady.value) {
                                            viewContext.startService(Intent(viewContext, StreamService::class.java)
                                                .setAction(StreamService.ACTION_STOP_PREVIEW)
                                                .putExtra(StreamService.EXTRA_PREVIEW_GENERATION, generation))
                                        }
                                        StreamService.previewView = null
                                    }
                                    return true
                                }
                            }
                        }
                    },
                        update = {
                        // Keep the TextureView at its natural layout size. GL preview
                        // fill/crop is configured in StreamService, not by scaling this view.
                        StreamService.previewView = it
                    },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Surface(color = Panel.copy(alpha = 0.88f), shape = RoundedCornerShape(7.dp), modifier = Modifier.align(Alignment.TopStart).padding(7.dp)) {
                    Text(if (StreamService.streaming.value) "● LIVE OUTPUT" else if (StreamService.recording.value) "● REC OUTPUT" else "● SOURCE PREVIEW", color = if (StreamService.streaming.value || StreamService.recording.value) LiveRed else Accent, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp), fontSize = 9.sp, fontWeight = FontWeight.Black)
                }
            } else {
                // Always render the active scene while screen capture is inactive.
                // Decode-only prevents two preview panes fighting over one MediaPlayer Surface.
                SceneCompositionPreview(Modifier.fillMaxSize(), outputAspectRatio = outputAspectRatio)
                Surface(color = Panel.copy(alpha = 0.88f), shape = RoundedCornerShape(7.dp), modifier = Modifier.align(Alignment.TopStart).padding(7.dp)) {
                    Text(if (sourceMonitorOnly) "● LIVE SCENE PREVIEW" else "● AUTO PREVIEW", color = Accent, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp), fontSize = 9.sp, fontWeight = FontWeight.Black)
                }
            }
        }
        }
    }
}

@Composable
private fun CastDooDebugPanel() {
    val context = LocalContext.current
    val owner = castDooIsPrimaryOwner(context)
    val snapshot by StreamService.debugSnapshot.collectAsState()
    var message by remember { mutableStateOf("Ready to collect a diagnostic trace.") }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            val ok = CastDooDebugLog.export(context, uri)
            message = if (ok) "Diagnostic log exported." else "Could not export the log. Try again."
        }
    }
    if (!owner) return
    Surface(
        color = Panel,
        shape = CardShape,
        border = CardBorder,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Debug monitor", color = AppText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Primary owner · detailed session trace", color = Muted, fontSize = 10.sp)
                }
                Text("LIVE LOG", color = Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            Text(snapshot.take(1100), color = Muted, fontSize = 9.sp, fontFamily = FontFamily.Monospace, maxLines = 5)
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Button(
                    onClick = {
                        CastDooDebugLog.mark(context, "TICK_GOOD", StreamService.debugSnapshot.value)
                        message = "Marked correct. State saved to log."
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp)
                ) { Text("✓ Correct", fontSize = 11.sp) }
                OutlinedButton(
                    onClick = {
                        CastDooDebugLog.mark(context, "CROSS_WRONG", StreamService.debugSnapshot.value)
                        message = "Marked incorrect. State saved to log."
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp)
                ) { Text("✕ Wrong", fontSize = 11.sp) }
            }
            OutlinedButton(
                onClick = {
                    CastDooDebugLog.event(context, "OWNER_REQUESTED_LOG_EXPORT", StreamService.debugSnapshot.value)
                    exportLauncher.launch("CastDoo_Debug_Log.txt")
                },
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
            ) { Text("↓ Download diagnostic log (.txt)", fontSize = 11.sp) }
            Text(message, color = Muted, fontSize = 10.sp)
        }
    }
}

/** A small sample scene graded with the preset's brightness, contrast and saturation. */
@Composable
private fun ColorPresetCard(label: String, values: List<Float>, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val brightness = values[0]; val contrast = values[1]; val saturation = values[2]
    val inv = 1f - saturation
    val rl = .213f * inv; val gl = .715f * inv; val bl = .072f * inv
    val scale = brightness * contrast
    val shift = (0.5f - 0.5f * contrast) * 255f
    val matrix = androidx.compose.ui.graphics.ColorMatrix(floatArrayOf(
        (rl + saturation) * scale, gl * scale, bl * scale, 0f, shift,
        rl * scale, (gl + saturation) * scale, bl * scale, 0f, shift,
        rl * scale, gl * scale, (bl + saturation) * scale, 0f, shift,
        0f, 0f, 0f, 1f, 0f
    ))
    Column(
        modifier.clip(RoundedCornerShape(12.dp))
            .border(if (selected) 2.dp else 1.dp, if (selected) Accent else Muted.copy(alpha = .3f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(0.85f)) {
            val w = size.width; val h = size.height
            drawContext.canvas.saveLayer(androidx.compose.ui.geometry.Rect(0f, 0f, w, h), androidx.compose.ui.graphics.Paint().apply { colorFilter = ColorFilter.colorMatrix(matrix) })
            drawRect(Brush.verticalGradient(listOf(Color(0xFF3F7FD8), Color(0xFFF2B47A), Color(0xFFF7D9A8)), 0f, h * .62f))
            drawCircle(Color(0xFFFFE08A), radius = w * .13f, center = androidx.compose.ui.geometry.Offset(w * .72f, h * .3f))
            val far = androidx.compose.ui.graphics.Path().apply {
                moveTo(0f, h * .66f); lineTo(w * .3f, h * .46f); lineTo(w * .55f, h * .62f); lineTo(w * .8f, h * .44f); lineTo(w, h * .6f); lineTo(w, h); lineTo(0f, h); close()
            }
            drawPath(far, Color(0xFF5B6FA8))
            val near = androidx.compose.ui.graphics.Path().apply {
                moveTo(0f, h * .8f); lineTo(w * .35f, h * .62f); lineTo(w * .7f, h * .82f); lineTo(w, h * .7f); lineTo(w, h); lineTo(0f, h); close()
            }
            drawPath(near, Color(0xFF2F8F6A))
            drawRect(Color(0xFFD9506E), topLeft = androidx.compose.ui.geometry.Offset(w * .12f, h * .76f), size = androidx.compose.ui.geometry.Size(w * .16f, h * .1f))
            drawContext.canvas.restore()
        }
        Text(label, color = AppText, fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.padding(vertical = 6.dp))
    }
}

@Composable
private fun RecordingDashboard(
    elapsed: Long,
    resolution: String,
    paused: Boolean,
    onTogglePause: () -> Unit,
    onStop: () -> Unit
) {
    // Match the live dashboard's visual language without changing the recorder.
    Surface(
        color = CastDooPalette.DangerSurface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(color = if (paused) CastDooPalette.Warning else LiveRed, shape = RoundedCornerShape(50)) {
                    Text(
                        if (paused) "● PAUSED" else "● RECORDING",
                        Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        color = AppText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black
                    )
                }
                Spacer(Modifier.width(9.dp))
                Text(formatDuration(elapsed), color = AppText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("LOCAL MP4", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                LiveMetric("Output", resolution, Modifier.weight(1f))
                LiveMetric("Format", "MP4", Modifier.weight(1f))
                LiveMetric("Saved to", "Device", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onTogglePause,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = if (paused) Accent else AppText)
                ) {
                    Text(if (paused) "Resume" else "Pause", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onStop,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = LiveRed)
                ) {
                    Text("Stop recording", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun CastDooGlobalTopBar(onSubscription: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CastDooWordmark(fontSize = 22.sp, animated = false)
        Spacer(Modifier.weight(1f))
        Surface(
            color = CastDooPalette.BlueTint,
            shape = CircleShape,
            modifier = Modifier.castDooPress(cue = CastDooCue.Select, onClick = onSubscription)
        ) {
            Row(
                Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text("✦", color = CastDooPalette.Accent, fontSize = 14.sp)
                Text("Go Plus", color = CastDooPalette.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun StudioHeader(isStreaming: Boolean, isRecording: Boolean, unreadChats: Int, onChat: () -> Unit, onSettings: () -> Unit, onProfile: () -> Unit, onSubscription: () -> Unit, onActivity: () -> Unit) {
    val context = LocalContext.current
    val uid = FirebaseAuth.getInstance().currentUser?.uid
    var planLabel by remember(uid) { mutableStateOf("free") }
    DisposableEffect(uid) {
        if (uid.isNullOrBlank()) {
            planLabel = "free"
            onDispose { }
        } else {
            refreshCastDooPlusStatus { plan ->
                if (FirebaseAuth.getInstance().currentUser?.uid == uid) planLabel = plan
            }
            onDispose { }
        }
    }
    val name = CastDooChatBridge.myDisplayName.trim().ifBlank { "there" }
    val hour = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
    val greeting = when { hour < 5 -> "Late night"; hour < 12 -> "Good morning"; hour < 17 -> "Good afternoon"; else -> "Good evening" }
    val planName = when (planLabel.lowercase()) { "max" -> "Max"; "plus" -> "Plus"; "studio" -> "Studio"; else -> "Free" }
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            CastDooWordmark(modifier = Modifier.padding(start = 2.dp), fontSize = 26.sp, animated = true)
            Text("$greeting, $name", color = CastDooPalette.Muted, fontSize = 11.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(start = 2.dp))
        }
        val firebasePhoto = FirebaseAuth.getInstance().currentUser?.photoUrl?.toString()
        val supabasePhoto = readCastDooSupabaseProfile(context)?.optString("avatar_url")?.takeIf { it.isNotBlank() }
        CastDooHeaderActions(
            planLabel = planLabel,
            photoUrl = firebasePhoto?.takeIf { it.isNotBlank() } ?: supabasePhoto,
            onMembership = onSubscription,
            onProfile = onProfile,
            onActivity = onActivity
        )
    }
}
@Composable
private fun SectionHeading(kicker: String, title: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, color = AppText, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StatusLine(isStreaming: Boolean, status: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(color = if (isStreaming) CastDooPalette.DangerSurface else CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(50)) {
            Text(if (isStreaming) "On air" else "Ready", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), color = if (isStreaming) LiveRed else Accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        Text(status, color = Muted, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun LiveDot() {
    Surface(color = LiveRed, shape = CircleShape, modifier = Modifier.size(7.dp)) {}
}

@Composable
private fun StudioAccordion(
    number: String, title: String, summary: String, expanded: Boolean, onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = Panel,
        shape = CardShape,
        border = CardBorder,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().clickable(onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, color = AppText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(summary, color = Muted, fontSize = 11.sp, maxLines = 1)
                }
                Text(if (expanded) "−" else "+", color = Accent, fontSize = 22.sp)
            }
            if (expanded) content()
        }
    }
}

@Composable
private fun QuickTile(icon: String, title: String, subtitle: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        color = Panel,
        shape = CardShape,
        border = CardBorder,
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(icon, color = Accent, fontSize = 19.sp)
            Text(title, color = AppText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            if (subtitle.isNotBlank()) Text(subtitle, color = Muted, fontSize = 11.sp, maxLines = 2)
        }
    }
}

@Composable
private fun SettingsPanel(
    uiThemeMode: String, onThemeMode: (String) -> Unit,
    uiAccent: String, onAccent: (String) -> Unit,
    quality: StreamQuality, onQuality: (StreamQuality) -> Unit,
    streamFps: Int, onStreamFps: (Int) -> Unit,
    bitrateMbps: Float, onBitrate: (Float) -> Unit,
    adaptiveBitrate: Boolean, onAdaptiveBitrate: (Boolean) -> Unit,
    audioBitrateKbps: Float, onAudioBitrate: (Float) -> Unit,
    audioEnhancements: Boolean, onAudioEnhancements: (Boolean) -> Unit,
    keepScreenAwake: Boolean, onKeepScreenAwake: (Boolean) -> Unit,
    betaTester: Boolean, onBetaTester: (Boolean) -> Unit,
    shortcutEnabled: Boolean, onShortcutEnabled: (Boolean) -> Unit,
    brightness: Float, contrast: Float, saturation: Float, sharpness: Float,
    onColor: (Float, Float, Float, Float) -> Unit
) {
    val logoContext = androidx.compose.ui.platform.LocalContext.current
    val settingsUid = FirebaseAuth.getInstance().currentUser?.uid
    val settingsTier = if (settingsUid != null) CastDooLocalMembership.tier(logoContext, settingsUid) else "free"
    var diagnosticsReport by remember { mutableStateOf("") }
    var diagnosticsStatus by remember { mutableStateOf("Crash logs and Android exit details are collected locally.") }
    val exportDiagnosticsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri == null) {
            diagnosticsStatus = "Export cancelled."
        } else {
            runCatching {
                val output = logoContext.contentResolver.openOutputStream(uri)
                    ?: error("Could not open the selected destination.")
                output.bufferedWriter(Charsets.UTF_8).use { it.write(diagnosticsReport) }
            }.onSuccess {
                diagnosticsStatus = "Saved. Attach this TXT file in ChatGPT so the crash trace can be inspected."
            }.onFailure {
                diagnosticsStatus = "Export failed: " + (it.message ?: it.javaClass.simpleName)
            }
        }
    }
    val logoPrefs = remember(logoContext) { logoContext.getSharedPreferences("castdoo_branding", android.content.Context.MODE_PRIVATE) }
    var selectedLogo by remember(logoContext) { mutableStateOf(logoPrefs.getString("app_logo", "current") ?: "current") }
    val logoChoices = listOf(
        LogoChoice("current", "CastDoo default", "The new blue creator ecosystem mark", R.drawable.castdoo_logo),
        LogoChoice("winter", "Winter edition", "Snow inspired seasonal mark", R.drawable.castdoo_logo_winter),
        LogoChoice("aurora", "Aurora", "Northern lights inspired", R.drawable.castdoo_logo_aurora),
        LogoChoice("neon", "Neon pulse", "Electric creator studio style", R.drawable.castdoo_logo_neon),
        LogoChoice("royal", "Royal creator", "Premium violet identity", R.drawable.castdoo_logo_royal)
    )
    fun applyLauncherLogo(id: String) {
        val packageManager = logoContext.packageManager
        val aliases = mapOf(
            "current" to "app.streamforge.LauncherCurrent",
            "winter" to "app.streamforge.LauncherWinter",
            "aurora" to "app.streamforge.LauncherAurora",
            "neon" to "app.streamforge.LauncherNeon",
            "royal" to "app.streamforge.LauncherRoyal"
        )
        val chosen = aliases[id] ?: aliases.getValue("current")
        aliases.values.forEach { className ->
            val component = android.content.ComponentName(logoContext, className)
            packageManager.setComponentEnabledSetting(
                component,
                if (className == chosen) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                android.content.pm.PackageManager.DONT_KILL_APP
            )
        }
        selectedLogo = id
        logoPrefs.edit().putString("app_logo", id).apply()
    }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val analyticsContext = androidx.compose.ui.platform.LocalContext.current
    val analyticsPrefs = remember(analyticsContext) { analyticsContext.getSharedPreferences("castdoo_testing_analytics", android.content.Context.MODE_PRIVATE) }
    var testingAnalyticsEnabled by remember(analyticsContext) { mutableStateOf(analyticsPrefs.getBoolean("consent", false)) }

    var settingsSection by remember { mutableStateOf("overview") }
    val settingsCategories = listOf(
        Triple("ai", "PING AI", "Assistant & floating access"),
        Triple("appearance", "Appearance", "Theme, accent & app icon"),
        Triple("video", "Video & Live", "Resolution, FPS & bitrate"),
        Triple("audio", "Audio", "Microphone & recording options"),
        Triple("privacy", "Privacy", "Analytics & consent"),
        Triple("advanced", "Advanced", "Diagnostics & developer tools")
    )
    Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp)) {
        Text("Your workspace, your rules", color = AppText, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Text("Fine-tune CastDoo. Changes save automatically.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        if (settingsSection != "overview") {
            Text(
                settingsCategories.firstOrNull { it.first == settingsSection }?.third ?: "",
                color = Muted, fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
        ) {
            item {
                Surface(
                    color = if (settingsSection == "overview") Accent else Panel,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.clickable { settingsSection = "overview" }
                ) {
                    Text("All settings", color = if (settingsSection == "overview") Color.White else AppText,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 15.dp, vertical = 11.dp))
                }
            }
            items(settingsCategories.size) { index ->
                val (key, title, _) = settingsCategories[index]
                Surface(
                    color = if (settingsSection == key) Accent else Panel,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.clickable { settingsSection = key }
                ) {
                    Text(title, color = if (settingsSection == key) Color.White else AppText,
                        fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 15.dp, vertical = 11.dp))
                }
            }
        }
    }
    if (settingsSection == "overview") {
        settingsCategories.forEach { (key, title, detail) ->
            if (key != "advanced" || castDooIsOwner(logoContext)) {
                Surface(
                    color = Panel, shape = RoundedCornerShape(16.dp), border = CardBorder,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clickable { settingsSection = key }
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 17.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(title, color = AppText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Text(detail, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
                        }
                        Icon(androidx.compose.material.icons.Icons.Outlined.ChevronRight, null, tint = Muted)
                    }
                }
            }
        }
    }
    if (settingsSection == "ai") {
    SetGroup("CastDoo AI", "Shows a small AI button above the toolbar. Drag it anywhere on screen.") {
        SetRow(androidx.compose.material.icons.Icons.Outlined.AutoAwesome, Color(0xFF7C5CFF), "Floating AI button", "One tap to open CastDoo AI", last = true) {
            SetSwitch(shortcutEnabled, onShortcutEnabled)
        }
    }

    }
    if (settingsSection == "appearance") {
    SetGroup("Appearance") {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SetSegmented(
                listOf("system" to "Device", "black" to "Black", "white" to "White", "classic" to "Classic"),
                uiThemeMode, onThemeMode
            )
            val colourBank = listOf("#8065D8", "#6B9FC8", "#32866C", "#B66B35", "#B95C68", "#A58BCB", "#85BFA9", "#DDAA8C", "#8C9DB2", "#D29AB2", "#777481", "#292733")
            Text("Accent colour", color = Muted, fontSize = 13.sp)
            colourBank.chunked(6).forEach { rowColours ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    rowColours.forEach { hex ->
                        val swatch = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Accent)
                        val on = uiAccent.equals(hex, true)
                        Box(
                            Modifier.size(40.dp).clip(CircleShape)
                                .clickable { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); onAccent(hex) },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(Modifier.size(30.dp).clip(CircleShape).background(swatch))
                            if (on) Box(Modifier.size(38.dp).border(2.dp, AppText, CircleShape))
                        }
                    }
                }
            }
        }
    }

    SetGroup("App icon", "Updates the launcher icon on your home screen and app drawer. More icons are coming.") {
        logoChoices.forEachIndexed { index, (id, title, detail, iconRes) ->
            val locked = id == "aurora" || id == "neon" || id == "royal"
            val chosen = selectedLogo == id
            Row(
                Modifier.fillMaxWidth().clickable(enabled = !locked) { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); applyLauncherLogo(id) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Image(painter = painterResource(iconRes), contentDescription = "$title app icon", modifier = Modifier.size(46.dp).clip(RoundedCornerShape(11.dp)))
                Column(Modifier.weight(1f)) {
                    Text(title, color = if (locked) Muted else AppText, fontSize = 16.sp)
                    Text(if (locked) "Coming soon" else detail, color = Muted, fontSize = 12.sp)
                }
                if (locked) Icon(Icons.Outlined.Lock, contentDescription = "Locked", tint = Muted, modifier = Modifier.size(18.dp))
                else if (chosen) Icon(Icons.Outlined.CheckCircle, contentDescription = "Selected", tint = Accent)
            }
            if (index < logoChoices.lastIndex) SetDivider(start = 74.dp)
        }
    }

    }
    if (settingsSection == "video") {
    SetGroup("Video quality", "Actual output depends on your device's encoder. Unsupported sizes fall back automatically and show the real resolution.") {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Resolution", color = Muted, fontSize = 13.sp)
            QualityPicker(quality, settingsTier, onQuality)
            Text("Frame rate", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            FpsPicker(streamFps, settingsTier, onStreamFps)
        }
        SetDivider(start = 14.dp)
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Video bitrate", color = AppText, fontSize = 16.sp, modifier = Modifier.weight(1f))
                Text("${"%.1f".format(bitrateMbps)} Mbps", color = Muted, fontSize = 15.sp)
            }
            Slider(value = bitrateMbps, onValueChange = onBitrate, valueRange = 0.8f..35f, steps = 169)
        }
        SetDivider(start = 14.dp)
        SetRow(null, Color.Transparent, "Adaptive bitrate", "Lowers bitrate on a weak connection, then recovers", last = true) {
            SetSwitch(adaptiveBitrate, onAdaptiveBitrate)
        }
    }

    }
    if (settingsSection == "audio") {
    SetGroup("Audio and recording", "Recordings are saved as MP4 in CastDoo's Movies folder. Your stream key is never included in diagnostic reports.") {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Audio bitrate", color = AppText, fontSize = 16.sp, modifier = Modifier.weight(1f))
                Text("${audioBitrateKbps.toInt()} kbps", color = Muted, fontSize = 15.sp)
            }
            Slider(value = audioBitrateKbps, onValueChange = onAudioBitrate, valueRange = 64f..320f, steps = 11)
        }
        SetDivider(start = 14.dp)
        SetRow(null, Color.Transparent, "Noise suppression", "Mic noise and echo cancellation") { SetSwitch(audioEnhancements, onAudioEnhancements) }
        SetDivider(start = 14.dp)
        SetRow(null, Color.Transparent, "Keep screen awake", "Stops the screen sleeping while CastDoo is open", last = true) { SetSwitch(keepScreenAwake, onKeepScreenAwake) }
    }

    }
    if (settingsSection == "privacy") {
    SetGroup("Account privacy", "Manage local application information without changing your account or subscription.") {
        SetRow(androidx.compose.material.icons.Icons.Outlined.Shield, Accent, "Clear saved icon choice",
            "Restore the default CastDoo launcher icon", last = true, onClick = { applyLauncherLogo("current") }) {
            Icon(androidx.compose.material.icons.Icons.Outlined.ChevronRight, null, tint = Muted)
        }
    }
    SetGroup("Privacy", "Shares your account email, time in the app, sessions and feature-use counts with the CastDoo testing admin. Turn it off any time.") {
        SetRow(androidx.compose.material.icons.Icons.Outlined.Shield, Color(0xFF34C759), "Share testing activity", "Optional", last = true) {
            SetSwitch(testingAnalyticsEnabled) { enabled ->
                testingAnalyticsEnabled = enabled
                (analyticsContext as? app.streamforge.MainActivity)?.setTestingAnalyticsConsent(enabled)
                    ?: analyticsPrefs.edit().putBoolean("consent", enabled).apply()
            }
        }
    }
    }

    if (settingsSection == "advanced" && castDooIsOwner(logoContext)) {
        SetGroup("Diagnostics", "Nothing is uploaded automatically. ${diagnosticsStatus}") {
            SetRow(androidx.compose.material.icons.Icons.Outlined.BugReport, Color(0xFFFF9500), "Export crash report", "Save a .txt file you can share", last = true,
                onClick = {
                    diagnosticsReport = CrashDiagnostics.buildExportReport(logoContext)
                    val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
                    exportDiagnosticsLauncher.launch("CastDoo_Crash_Report_$stamp.txt")
                }) {
                Icon(androidx.compose.material.icons.Icons.Outlined.ChevronRight, null, tint = Muted)
            }
        }
        Spacer(Modifier.height(12.dp))
        CastDooDebugPanel()
    }
    Spacer(Modifier.height(24.dp))
}

// ---- Settings building blocks: iOS-style inset grouped lists --------------------------------

@Composable
private fun SetGroup(caption: String? = null, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
        if (caption != null) Text(caption, color = Muted, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 16.dp, bottom = 7.dp))
        Surface(color = Panel, shape = RoundedCornerShape(18.dp), border = CardBorder, modifier = Modifier.fillMaxWidth()) {
            Column(content = content)
        }
        if (footer != null) Text(footer, color = Muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 7.dp))
    }
}

@Composable
private fun SetDivider(start: androidx.compose.ui.unit.Dp) {
    Box(Modifier.padding(start = start).fillMaxWidth().height(0.5.dp).background(CastDooPalette.Rule))
}

@Composable
private fun SetRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector?, tint: Color, title: String, subtitle: String? = null,
    last: Boolean = false, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (icon != null) Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(tint), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(19.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = AppText, fontSize = 16.sp)
            if (subtitle != null) Text(subtitle, color = Muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
        trailing()
    }
    if (!last) SetDivider(start = if (icon != null) 58.dp else 14.dp)
}

@Composable
private fun SetSwitch(checked: Boolean, onChecked: (Boolean) -> Unit) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Switch(
        checked = checked,
        onCheckedChange = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); onChecked(it) },
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF34C759), checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = Color.White, uncheckedTrackColor = Muted.copy(alpha = .35f), uncheckedBorderColor = Color.Transparent
        )
    )
}

/** iOS-style segmented control: one raised segment slides over a recessed track. */
@Composable
private fun SetSegmented(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(PanelRaised).padding(3.dp)) {
        options.forEach { (key, label) ->
            val on = key == selected
            val bg by androidx.compose.animation.animateColorAsState(if (on) Panel else Color.Transparent, androidx.compose.animation.core.tween(180), label = "seg")
            Box(
                Modifier.weight(1f).height(34.dp).clip(RoundedCornerShape(9.dp)).background(bg)
                    .clickable { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); onSelect(key) },
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = if (on) AppText else Muted, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

@Composable
private fun SoundPanel(
    microphoneGain: Float,
    gameGain: Float,
    noiseCancellation: Boolean,
    onMicrophoneGain: (Float) -> Unit,
    onGameGain: (Float) -> Unit,
    onNoiseCancellation: (Boolean) -> Unit,
    isStreaming: Boolean
) {
    Surface(color = Panel, shape = CardShape, border = CardBorder, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Audio", color = AppText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(7.dp))
                Text(if (isStreaming) "On air" else "Ready", color = if (isStreaming) LiveRed else Muted, fontSize = 11.sp)
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Noise filter", color = Muted, fontSize = 11.sp)
                    Switch(checked = noiseCancellation, onCheckedChange = onNoiseCancellation, modifier = Modifier.height(28.dp).width(42.dp))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Mic", color = AppText, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.weight(1f))
                        Text("${(microphoneGain * 100).toInt()}%", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Slider(value = microphoneGain, onValueChange = onMicrophoneGain, valueRange = 0f..2f, modifier = Modifier.height(36.dp))
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Game or app", color = AppText, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.weight(1f))
                        Text("${(gameGain * 100).toInt()}%", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Slider(value = gameGain, onValueChange = onGameGain, valueRange = 0f..2f, modifier = Modifier.height(36.dp))
                }
            }
        }
    }
}
@Composable
private fun ColourSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val step = (range.endInclusive - range.start) / 20f
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = AppText, fontSize = 11.sp, modifier = Modifier.weight(1f))
        Text("${(value * 100).toInt()}%", color = Muted, fontSize = 10.sp)
        TextButton(
            onClick = { onChange((value - step).coerceIn(range.start, range.endInclusive)) },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            modifier = Modifier.height(30.dp)
        ) { Text("−", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        TextButton(
            onClick = { onChange((value + step).coerceIn(range.start, range.endInclusive)) },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            modifier = Modifier.height(30.dp)
        ) { Text("+", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
    }
    Slider(value = value, onValueChange = onChange, valueRange = range)
}

@Composable
private fun LiveDashboard(
    elapsed: Long, bitrate: Long, resolution: String, fps: Int, networkHealth: String,
    targetBitrateMbps: Float, onBitrateChange: (Float) -> Unit,
    onHide: () -> Unit, onStop: () -> Unit
) {
    Surface(color = CastDooPalette.DangerSurface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(color = LiveRed, shape = RoundedCornerShape(50)) {
                    Text("● LIVE", Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = AppText, fontSize = 10.sp, fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.width(9.dp))
                Text(formatDuration(elapsed), color = AppText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onHide) { Text("Hide", color = Muted, fontSize = 12.sp) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                LiveMetric("Bitrate", if (bitrate > 0) "$bitrate kbps" else "Starting…", Modifier.weight(1f))
                LiveMetric("Output", resolution, Modifier.weight(1f))
                LiveMetric("FPS", "$fps", Modifier.weight(1f))
            }
            Text("Live quality · ${"%.1f".format(targetBitrateMbps)} Mbps", color = AppText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Slider(value = targetBitrateMbps, onValueChange = onBitrateChange, valueRange = 0.8f..15f)
            Text("Network may still lower the actual bitrate automatically when connection quality drops.", color = Muted, fontSize = 9.sp)
            Text(networkHealth, color = if (networkHealth.contains("congested", ignoreCase = true)) CastDooPalette.AccentAlt else Muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) { Text("End broadcast") }
        }
    }
}

@Composable
private fun LiveMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, color = CastDooPalette.DangerSurface, shape = RoundedCornerShape(10.dp)) {
        Column(Modifier.padding(9.dp)) {
            Text(label, color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
            Text(value, color = AppText, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

private fun formatDuration(seconds: Long): String {
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val secs = seconds % 60
    return if (hours > 0) String.format("%d:%02d:%02d", hours, minutes, secs) else String.format("%02d:%02d", minutes, secs)
}

@Composable
private fun QualityPicker(selected: StreamQuality, tier: String, onSelect: (StreamQuality) -> Unit) {
    qualityOptions.chunked(3).forEach { rowOptions ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            rowOptions.forEach { option ->
                val ok = allowedQuality(option, tier)
                PickChip(option.label, selected.width == option.width, ok, Modifier.weight(1f)) {
                    if (ok) onSelect(option) else castDooOpenSubscription?.invoke()
                }
            }
            repeat(3 - rowOptions.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    if (qualityOptions.any { !allowedQuality(it, tier) })
        Text("Locked options need a premium plan. Tap one to see plans.", color = Muted, fontSize = 10.sp)
}

@Composable
private fun FpsPicker(selected: Int, tier: String, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        fpsOptions.forEach { fps ->
            val ok = allowedFps(fps, tier)
            PickChip(fps.toString(), selected == fps, ok, Modifier.weight(1f)) {
                if (ok) onSelect(fps) else castDooOpenSubscription?.invoke()
            }
        }
    }
}

/** A selectable pill. Locked options stay tappable and send the user to the subscription page. */
@Composable
private fun PickChip(label: String, selected: Boolean, unlocked: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier.height(40.dp).clip(shape)
            .background(if (selected) CastDooPalette.Accent else if (unlocked) PanelRaised else CastDooPalette.LavenderTint.copy(alpha = .5f))
            .border(1.dp, if (selected) CastDooPalette.Accent else CastDooPalette.Rule, shape)
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = if (selected) Color.White else if (unlocked) AppText else Muted, fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        if (!unlocked) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Outlined.Lock, contentDescription = "Premium", tint = Muted, modifier = Modifier.size(13.dp))
        }
    }
}

@Composable
private fun PlatformPicker(selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(selected, Modifier.weight(1f)); Text("▾")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOf("YouTube", "Twitch", "Kick", "Facebook Live", "TikTok Live", "Custom RTMP").forEach { name ->
                DropdownMenuItem(text = { Text(name) }, onClick = { onSelect(name); expanded = false })
            }
        }
    }
}

@Composable
private fun InfoTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, color = PanelRaised, shape = RoundedCornerShape(11.dp)) {
        Column(Modifier.padding(10.dp)) {
            Text(label, color = Muted, fontSize = 11.sp)
            Text(value, color = AppText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
        }
    }
}

@Composable
private fun PrimaryAction(label: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text(label) }
}


@Composable
private fun CaptureModeCard(title: String, detail: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        color = if (selected) CastDooPalette.DangerSurface else Panel,
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) Accent else CastDooPalette.SurfaceRaised)
    ) {
        Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (selected) "●  $title" else "○  $title", color = if (selected) Accent else AppText, fontSize = 10.sp, fontWeight = FontWeight.Black)
            Text(detail, color = Muted, fontSize = 9.sp, lineHeight = 13.sp)
        }
    }
}

@Composable
private fun MoreToolsPanel(onNavigate: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionHeading("WORKSPACE", "More tools")
        Text("Everything beyond your main broadcast controls, grouped in one place.", color = Muted, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            QuickTile("▤", "Recordings", "Play, export & delete", Modifier.weight(1f)) { onNavigate(3) }
            QuickTile("⚙", "Settings", "Quality & behaviour", Modifier.weight(1f)) { onNavigate(4) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            QuickTile("▧", "Photo & Thumbnail", "Layers, crop & text", Modifier.fillMaxWidth()) { onNavigate(15) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            QuickTile("◎", "Destinations", "Link creator accounts", Modifier.weight(1f)) { onNavigate(7) }
            QuickTile("♧", "Notifications", "Your announcements", Modifier.weight(1f)) { onNavigate(12) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            QuickTile("◎", "Account", "Personal details & preferences", Modifier.weight(1f)) { onNavigate(13) }
            QuickTile("✦", "Creator tools", "More workspace features", Modifier.weight(1f)) { onNavigate(8) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            QuickTile("✦", "Subscriptions", "Plans and membership", Modifier.fillMaxWidth()) { onNavigate(17) }
        }
        Surface(color = Panel, shape = CardShape, border = CardBorder, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("CASTDOO", color = AppText, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.1.sp)
                Text("Direct-to-platform streaming · Android-native capture · Local MP4 recordings", color = Muted, fontSize = 10.sp)
                Text("Your stream key stays on this device. Platform chat and AI integrations require their own connection.", color = Muted, fontSize = 10.sp)
            }
        }
    }
}


private const val STREAMFORGE_YOUTUBE_SCOPE = "https://www.googleapis.com/auth/youtube"

private suspend fun fetchYouTubeChannel(accessToken: String): Pair<String, String> = withContext(Dispatchers.IO) {
    val requestUrl = "https://www.googleapis.com/youtube/v3/channels?part=snippet&mine=true"
    val startedAt = android.os.SystemClock.elapsedRealtime()
    var statusCode = -1
    val connection = (URL(requestUrl).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 15000
        readTimeout = 20000
        setRequestProperty("Authorization", "Bearer $accessToken")
        setRequestProperty("Accept", "application/json")
    }
    try {
        val code = connection.responseCode
        statusCode = code
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = stream.bufferedReader().use { it.readText() }
        if (code !in 200..299) {
            val message = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }.getOrNull()
            throw IllegalStateException(message?.takeIf { it.isNotBlank() } ?: "YouTube authorization failed (HTTP $code)")
        }
        val items = JSONObject(body).optJSONArray("items")
        if (items == null || items.length() == 0) throw IllegalStateException("This Google account does not have an accessible YouTube channel.")
        val item = items.getJSONObject(0)
        val snippet = item.optJSONObject("snippet")
        val title = snippet?.optString("title")?.takeIf { it.isNotBlank() } ?: "YouTube channel"
        val id = item.optString("id")
        if (id.isBlank()) throw IllegalStateException("YouTube did not return a channel ID.")
        title to id
    } finally {
        connection.disconnect()
    }
}

@Composable
private fun DestinationsPanel() {
    val context = LocalContext.current
    val activity = context as? android.app.Activity
    val prefs = remember { context.getSharedPreferences("streamforge_youtube_link", android.content.Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var linked by remember { mutableStateOf(prefs.getBoolean("linked", false)) }
    var channelName by remember { mutableStateOf(prefs.getString("channel_name", "") ?: "") }
    var channelId by remember { mutableStateOf(prefs.getString("channel_id", "") ?: "") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var pendingAction by remember { mutableStateOf<((String) -> Unit)?>(null) }

    val authorizationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        try {
            val authorization = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(result.data)
            val token = authorization.accessToken
            val action = pendingAction
            pendingAction = null
            if (!token.isNullOrBlank() && action != null) action(token)
            else {
                busy = false
                message = "YouTube permission was not granted."
            }
        } catch (error: Exception) {
            pendingAction = null
            busy = false
            message = error.message ?: "YouTube authorization was cancelled."
        }
    }

    fun requestYouTubeAccess(action: (String) -> Unit) {
        if (activity == null) {
            message = "Open CastDoo on an Android activity to connect YouTube."
            return
        }
        busy = true
        message = "Opening Google's secure permission screen…"
        pendingAction = action
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(STREAMFORGE_YOUTUBE_SCOPE)))
            .build()
        Identity.getAuthorizationClient(activity).authorize(request)
            .addOnSuccessListener { authorization ->
                if (authorization.hasResolution()) {
                    val pendingIntent = authorization.pendingIntent
                    if (pendingIntent != null) {
                        authorizationLauncher.launch(IntentSenderRequest.Builder(pendingIntent.intentSender).build())
                    } else {
                        pendingAction = null
                        busy = false
                        message = "Google could not start the permission screen. Please try again."
                    }
                } else {
                    val token = authorization.accessToken
                    val next = pendingAction
                    pendingAction = null
                    if (!token.isNullOrBlank() && next != null) next(token)
                    else {
                        busy = false
                        message = "Google did not return an access token."
                    }
                }
            }
            .addOnFailureListener { error ->
                pendingAction = null
                busy = false
                message = error.message ?: "Could not connect to Google."
            }
    }

    fun loadChannel(token: String, announce: Boolean) {
        scope.launch {
            try {
                val result = fetchYouTubeChannel(token)
                channelName = result.first
                channelId = result.second
                linked = true
                prefs.edit()
                    .putBoolean("linked", true)
                    .putString("channel_name", result.first)
                    .putString("channel_id", result.second)
                    .apply()
                message = if (announce) "YouTube connected on this device." else ""
            } catch (error: Exception) {
                linked = false
                prefs.edit().putBoolean("linked", false).apply()
                message = error.message ?: "Could not read your YouTube channel."
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeading("CREATOR WORKSPACE", "Destinations")
        Text("Connect your YouTube channel directly from this phone. CastDoo does not receive or store your Google password or refresh token.", color = Muted, fontSize = 11.sp)
        Surface(color = Panel, shape = CardShape, border = CardBorder, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("YOUTUBE", color = AppText, fontSize = 12.sp, fontWeight = FontWeight.Black)
                        Text(if (linked) "CONNECTED ON THIS DEVICE" else "NOT CONNECTED", color = if (linked) Good else Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                    Surface(color = if (linked) CastDooPalette.SuccessSurface else PanelRaised, shape = RoundedCornerShape(50)) {
                        Text(if (linked) "● LINKED" else "○ OFFLINE", Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = if (linked) Good else Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (linked && channelName.isNotBlank()) {
                    Surface(color = PanelRaised, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(channelName, color = AppText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text("Channel ID: $channelId", color = Muted, fontSize = 9.sp)
                        }
                    }
                }
                Button(
                    onClick = {
                        requestYouTubeAccess { token -> loadChannel(token, true) }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (busy) "CONNECTING…" else if (linked) "REFRESH YOUTUBE CONNECTION" else "CONNECT YOUTUBE")
                }
                if (linked) {
                    OutlinedButton(
                        onClick = {
                            busy = true
                            val request = RevokeAccessRequest.builder()
                                .setScopes(listOf(Scope(STREAMFORGE_YOUTUBE_SCOPE)))
                                .build()
                            Identity.getAuthorizationClient(context).revokeAccess(request)
                                .addOnSuccessListener {
                                    linked = false
                                    channelName = ""
                                    channelId = ""
                                    prefs.edit().clear().apply()
                                    busy = false
                                    message = "YouTube access revoked and disconnected."
                                }
                                .addOnFailureListener { error ->
                                    busy = false
                                    message = error.message ?: "Google could not revoke access. Remove CastDoo from your Google Account permissions too."
                                }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("DISCONNECT & REVOKE ACCESS") }
                }
            }
        }
        Surface(color = Panel, shape = CardShape, border = CardBorder, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("DEVICE-ONLY PRIVACY", color = AppText, fontSize = 11.sp, fontWeight = FontWeight.Black)
                Text("Google Play services manages the device authorization grant and short-lived access-token cache. CastDoo stores only your channel name and channel ID locally; it does not save OAuth access or refresh tokens, and no CastDoo database is used for this connection.", color = Muted, fontSize = 10.sp)
                Text("Disconnect revokes the app's granted Google access. You can also remove CastDoo anytime from your Google Account's third-party connections.", color = Muted, fontSize = 10.sp)
            }
        }
        Surface(color = PanelRaised, shape = RoundedCornerShape(13.dp), modifier = Modifier.fillMaxWidth()) {
            Text("Broadcast creation, scheduled-stream selection and thumbnail upload will be enabled after the YouTube connection is verified in your Google Cloud project.", Modifier.padding(12.dp), color = Muted, fontSize = 9.sp)
        }
        if (message.isNotBlank()) {
            Text(message, color = if (message.contains("connected", true) || message.contains("revoked", true)) Good else Muted, fontSize = 10.sp)
        }
        Text("Other destinations will be added after YouTube is working end-to-end.", color = Muted, fontSize = 9.sp)
    }
}

@Composable
private fun ReadyChips(serverOk: Boolean, keyOk: Boolean, previewOn: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Server" to serverOk, "Stream key" to keyOk, "Preview" to previewOn).forEach { (name, ok) ->
            Surface(color = if (ok) CastDooPalette.SuccessSurface else CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(50)) {
                Row(Modifier.padding(horizontal = 11.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(color = if (ok) Good else CastDooPalette.Rule, shape = CircleShape, modifier = Modifier.size(7.dp)) {}
                    Text(name, color = if (ok) Good else Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

private val streamPlatforms = listOf(
    "YouTube" to Color(0xFFE5352B),
    "Twitch" to Color(0xFF9146FF),
    "Kick" to Color(0xFF3DAE12),
    "Facebook Live" to Color(0xFF1877F2),
    "TikTok Live" to Color(0xFFFE2C55),
    "Custom RTMP" to Color(0xFF7A7E92)
)

private fun platformPreset(name: String): String = when (name) {
    "YouTube" -> "rtmps://a.rtmp.youtube.com/live2"
    "Twitch" -> "rtmps://live.twitch.tv/app"
    "Kick" -> "rtmps://fa723fc1b171.global-contribute.live-video.net/app"
    "Facebook Live" -> "rtmps://live-api-s.facebook.com:443/rtmp/"
    else -> ""
}

private fun platformHelp(name: String): String = when (name) {
    "YouTube" -> "Find your key in YouTube Studio: Go live, then Stream."
    "Twitch" -> "Find your key in Creator Dashboard: Settings, then Stream."
    "Kick" -> "Find your server and key in Creator Dashboard: Settings, then Stream URL and Key."
    "Facebook Live" -> "Find your key in Live Producer under Streaming software."
    "TikTok Live" -> "TikTok gives you both the server address and the key in LIVE Studio. Paste both below."
    else -> "Paste the RTMP or RTMPS server address and the stream key from your platform."
}

@Composable
private fun PlatformChips(selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        streamPlatforms.forEach { (name, dot) ->
            val on = name == selected
            Surface(
                color = if (on) CastDooPalette.LavenderTint else CastDooPalette.SurfaceRaised,
                shape = RoundedCornerShape(50),
                border = if (on) androidx.compose.foundation.BorderStroke(1.5.dp, Accent) else null,
                modifier = Modifier.castDooPress(cue = CastDooCue.Select) { onSelect(name) }
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(color = dot, shape = CircleShape, modifier = Modifier.size(9.dp)) {}
                    Text(name, color = AppText, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun SetupRow(
    title: String,
    summary: String,
    ok: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val turn by animateFloatAsState(if (expanded) 90f else 0f, tween(220), label = "chevron")
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp)
                .castDooPress(cue = CastDooCue.Select, onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(color = if (ok) CastDooPalette.SuccessSurface else CastDooPalette.WarningSurface, shape = CircleShape, modifier = Modifier.size(28.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Text(if (ok) "✓" else "!", color = if (ok) Good else CastDooPalette.Warning, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, color = AppText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(summary, color = if (ok) Muted else CastDooPalette.Warning, fontSize = 12.sp, maxLines = 1)
            }
            Text("›", color = Accent, fontSize = 24.sp, modifier = Modifier.graphicsLayer { rotationZ = turn })
        }
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                content()
            }
        }
    }
}

// Play Store AAB build trigger: keep the upload bundle aligned with this latest UI source.
