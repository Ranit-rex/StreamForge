package app.streamforge

import android.Manifest
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.media.projection.MediaProjectionConfig
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.firebase.auth.FirebaseAuth
import app.streamforge.stream.StreamService
import app.streamforge.ui.StreamForgeApp
import app.streamforge.ui.CastDooChatBridge
import app.streamforge.ui.CastDooChatNetwork
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import app.streamforge.ui.CastDooAuthGate
import app.streamforge.ui.getCastDooSupabaseAccessToken
import app.streamforge.ui.readCastDooSupabaseProfile
import app.streamforge.ui.EditorAssetDownloads
import app.streamforge.ui.CastDooReleaseGate
import app.streamforge.ui.CastDooReleaseChannel
import app.streamforge.ui.CastDooGlobalCallOverlay
import app.streamforge.ui.ApiUsageMonitor
import app.streamforge.notifications.CastDooUnifiedPushService
import app.streamforge.notifications.CastDooFcmRegistration
import app.streamforge.notifications.CastDooPushRegistration
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : ComponentActivity() {
    @Volatile private var adminSessionRequestInFlight = false
    private val testingAnalyticsHandler = Handler(Looper.getMainLooper())
    private var testingAnalyticsHeartbeat: Runnable? = null
    private var testingAnalyticsLastHeartbeatElapsed = 0L
    private var testingAnalyticsSessionActive = false
    private var testingAnalyticsSessionId = ""
    private var testingAnalyticsIdentityKey = ""
    private val analyticsIdentityPoll = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                trackAppSession()
                testingAnalyticsHandler.postDelayed(this, 5_000L)
            }
        }
    }

    private var pendingEndpoint = ""
    private var pendingWidth = 1280
    private var pendingHeight = 720
    private var pendingFps = 30
    private var pendingBitrate = 4_500_000
    private var pendingRecordingOnly = false
    private var pendingStudioPreview = false
    private var pendingChangeCaptureSource = false
    private var pendingCaptureMode = "GAME"
    private var waitingForOverlayPermission = false
    private val recordingCountdownHandler = Handler(Looper.getMainLooper())
    private var recordingCountdownOverlay: android.view.View? = null
    private var recordingCountdownTask: Runnable? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    private val pushAuthListener = FirebaseAuth.AuthStateListener { auth ->
        if (auth.currentUser != null) {
            CastDooFcmRegistration.register(this)
            CastDooPushRegistration.register(this)
            trackAppSession()
        }
    }

    // Auth can complete through Google/Firebase or Supabase inside the Compose auth gate.
    // Watch provider changes as well as Firebase auth events so beta analytics starts
    // immediately after either sign-in method, without requiring an app restart.
    private val analyticsAuthStateListener =
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "active_provider") trackAppSession()
        }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.RECORD_AUDIO] == true) {
            requestScreenCapture()
        } else {
            StreamService.status.value = "Microphone permission is required for audio recording"
        }
    }

    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            val recordingOnly = pendingRecordingOnly
            val studioPreview = pendingStudioPreview
            val changeCaptureSource = pendingChangeCaptureSource
            pendingStudioPreview = false
            pendingChangeCaptureSource = false
            StreamService.status.value = when {
                changeCaptureSource -> "Switching capture source…"
                studioPreview -> "App selected · preparing Studio preview…"
                recordingOnly -> "Screen access granted · starting local recording…"
                else -> "Screen access granted · starting stream service…"
            }
            val serviceIntent = Intent(this, StreamService::class.java).apply {
                action = when {
                    changeCaptureSource -> StreamService.ACTION_CHANGE_CAPTURE_SOURCE
                    studioPreview -> StreamService.ACTION_START_STUDIO_PREVIEW
                    recordingOnly -> StreamService.ACTION_START_LOCAL_RECORDING
                    else -> StreamService.ACTION_START_STREAM
                }
                putExtra(StreamService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(StreamService.EXTRA_RESULT_DATA, data)
                putExtra(StreamService.EXTRA_ENDPOINT, pendingEndpoint)
                putExtra(StreamService.EXTRA_WIDTH, pendingWidth)
                putExtra(StreamService.EXTRA_HEIGHT, pendingHeight)
                putExtra(StreamService.EXTRA_FPS, pendingFps)
                putExtra(StreamService.EXTRA_BITRATE, pendingBitrate)
            }
            try {
                // Start capture preparation first. The service signals readiness after
                // MediaProjection and the encoder are initialized; only then does the
                // countdown run and startRecord fire on its deadline.
                ContextCompat.startForegroundService(this, serviceIntent)
            } catch (error: Exception) {
                StreamService.status.value = "Could not launch capture service: ${error.message ?: error.javaClass.simpleName}"
            }
        } else {
            pendingStudioPreview = false
            pendingChangeCaptureSource = false
            pendingRecordingOnly = false
            StreamService.recordingPrepared.value = false
            StreamService.status.value = "Screen sharing was cancelled or permission was denied"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app.streamforge.CrashDiagnostics.install(this)
        app.streamforge.CrashDiagnostics.event(this, "MAIN_ACTIVITY_CREATE")
        FirebaseAuth.getInstance().addAuthStateListener(pushAuthListener)
        lifecycleScope.launch {
            StreamService.recordingPrepared.collect { prepared ->
                if (prepared) {
                    StreamService.recordingPrepared.value = false
                    startRecordingWithCountdown {
                        sendServiceAction(StreamService.ACTION_START_RECORDING)
                    }
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            val notificationPrefs = getSharedPreferences("castdoo_notifications", MODE_PRIVATE)
            if (!notificationPrefs.getBoolean("permission_prompted", false)) {
                notificationPrefs.edit().putBoolean("permission_prompted", true).apply()
                window.decorView.postDelayed({ runCatching { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) } }, 4000L)
            }
        }
        CastDooReleaseChannel.initialize(this)
        // Non-essential work waits until the splash is over so the app starts gradually.
        window.decorView.postDelayed({ runCatching { EditorAssetDownloads.schedule(this) } }, 3500L)
        // Android 15 enforces edge-to-edge for targetSdk 35. Compose applies system-bar
        // insets to the content so the app header never sits underneath the status bar.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // System bars are transparent; Compose updates icon contrast for the active theme.
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        setContent {
          app.streamforge.ui.CastDooSplashGate {
            CastDooAuthGate {
              CastDooReleaseGate {
                Box(modifier = Modifier.fillMaxSize()) {
            StreamForgeApp(
                onStartStream = { endpoint, width, height, fps, bitrate, captureMode ->
                    sendTestingAnalyticsEvent("stream_start", 0)
                    pendingRecordingOnly = false
                    pendingStudioPreview = false
                    pendingEndpoint = endpoint
                    pendingWidth = width
                    pendingHeight = height
                    pendingFps = fps
                    pendingBitrate = bitrate
                    pendingCaptureMode = if (Build.VERSION.SDK_INT >= 34) captureMode else "FULL"
                    if (StreamService.studioPreviewReady.value) {
                        // A live session must begin from a clean MediaProjection and
                        // RootEncoder service instance, not from the Studio standby graph.
                        sendServiceAction(StreamService.ACTION_STOP_STUDIO_PREVIEW)
                        Handler(Looper.getMainLooper()).postDelayed({
                            if (!Settings.canDrawOverlays(this@MainActivity)) {
                                waitingForOverlayPermission = true
                                startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)), 7402)
                            } else {
                                beginBroadcastPermissions()
                            }
                        }, 700L)
                    } else if (!Settings.canDrawOverlays(this@MainActivity)) {
                        waitingForOverlayPermission = true
                        startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)), 7402)
                    } else beginBroadcastPermissions()
                },
                onPreparePreview = { width, height, fps, bitrate, captureMode ->
                    if (!StreamService.studioPreviewReady.value) {
                        pendingRecordingOnly = false
                        pendingStudioPreview = true
                        pendingEndpoint = ""
                        pendingWidth = width
                        pendingHeight = height
                        pendingFps = fps
                        pendingBitrate = bitrate
                        pendingCaptureMode = if (Build.VERSION.SDK_INT >= 34) captureMode else "FULL"
                        if (!Settings.canDrawOverlays(this@MainActivity)) {
                            waitingForOverlayPermission = true
                            startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)), 7402)
                        } else {
                            val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
                            if (Build.VERSION.SDK_INT >= 33) permissions += Manifest.permission.POST_NOTIFICATIONS
                            permissionLauncher.launch(permissions.toTypedArray())
                        }
                    }
                },
                onStopStudioPreview = { sendServiceAction(StreamService.ACTION_STOP_STUDIO_PREVIEW) },
                onChangeCaptureSource = { endpoint, width, height, fps, bitrate, captureMode ->
                    pendingRecordingOnly = false
                    pendingStudioPreview = false
                    pendingChangeCaptureSource = true
                    pendingEndpoint = endpoint
                    pendingWidth = width
                    pendingHeight = height
                    pendingFps = fps
                    pendingBitrate = bitrate
                    pendingCaptureMode = if (Build.VERSION.SDK_INT >= 34) captureMode else "FULL"
                    if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) requestScreenCapture()
                    else permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                },
                onStopStream = { sendServiceAction(StreamService.ACTION_STOP_STREAM) },
                onStartRecording = { width, height, fps, bitrate ->
                    sendTestingAnalyticsEvent("recording_start", 0)
                    if (StreamService.streaming.value) {
                        // Recording during LIVE deliberately follows the live encoder profile.
                        startRecordingWithCountdown {
                            sendServiceAction(StreamService.ACTION_START_RECORDING)
                        }
                    } else {
                        // A preview uses the stream profile. Stop it before preparing the
                        // dedicated local recorder with the resolution/FPS chosen in the
                        // recording setup, leaving the live pipeline untouched.
                        if (StreamService.studioPreviewReady.value) {
                            sendServiceAction(StreamService.ACTION_STOP_STUDIO_PREVIEW)
                            lifecycleScope.launch {
                                kotlinx.coroutines.delay(350)
                                beginStandaloneRecording(width, height, fps, bitrate)
                            }
                        } else {
                            beginStandaloneRecording(width, height, fps, bitrate)
                        }
                    }
                },
                onStopRecording = { sendServiceAction(StreamService.ACTION_STOP_RECORDING) },
                compactMode = false,
                initialCreatorId = creatorIdFromIntent(intent)
            )
                  CastDooGlobalCallOverlay()
                }
              }
            }
          }
        }
        creatorIdFromIntent(intent)?.let { CastDooChatBridge.openCreatorProfileId = it }
        partyRoomIdFromIntent(intent)?.let { CastDooChatBridge.openPartyRoomId = it }
        handleNotificationAction(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        creatorIdFromIntent(intent)?.let { CastDooChatBridge.openCreatorProfileId = it }
        partyRoomIdFromIntent(intent)?.let { CastDooChatBridge.openPartyRoomId = it }
        handleNotificationAction(intent)
    }

    private fun partyRoomIdFromIntent(source: Intent?): String? {
        val data = source?.data ?: return null
        val code = when {
            data.scheme == "castdoo" && data.host == "studio" && data.pathSegments.firstOrNull() == "party" ->
                data.pathSegments.getOrNull(1)
            data.scheme in listOf("http", "https") && data.host == "playovia.xyz" &&
                data.pathSegments.take(2) == listOf("castdoo", "party") ->
                data.getQueryParameter("code")
            else -> null
        }
        return code?.takeIf { it.matches(Regex("^[0-9]{6,7}$")) }
    }

    private fun creatorIdFromIntent(source: Intent?): String? {
        val data = source?.data ?: return null
        return when {
            data.scheme == "castdoo" && data.host == "studio" && data.pathSegments.firstOrNull() == "creator" ->
                data.pathSegments.getOrNull(1)?.takeIf { it.isNotBlank() }
            data.scheme in listOf("http", "https") && data.host == "playovia.xyz" &&
                data.pathSegments.take(2) == listOf("castdoo", "creator") ->
                data.getQueryParameter("id")?.takeIf { it.isNotBlank() }
            else -> null
        }
    }

    private fun handleNotificationAction(source: Intent?) {
        val roomId = source?.getStringExtra(CastDooUnifiedPushService.EXTRA_ROOM_ID).orEmpty()
        val kind = source?.getStringExtra(CastDooUnifiedPushService.EXTRA_KIND).orEmpty()
        val senderId = source?.getStringExtra(CastDooUnifiedPushService.EXTRA_SENDER_ID).orEmpty()
        val senderName = source?.getStringExtra(CastDooUnifiedPushService.EXTRA_SENDER_NAME).orEmpty()
        source?.removeExtra(CastDooUnifiedPushService.EXTRA_ROOM_ID)
        source?.removeExtra(CastDooUnifiedPushService.EXTRA_KIND)
        source?.removeExtra(CastDooUnifiedPushService.EXTRA_SENDER_ID)
        source?.removeExtra(CastDooUnifiedPushService.EXTRA_SENDER_NAME)
        val callAction = source?.getStringExtra(CastDooUnifiedPushService.EXTRA_CALL_ACTION).orEmpty()
        source?.removeExtra(CastDooUnifiedPushService.EXTRA_CALL_ACTION)
        if (roomId.isNotBlank() && kind == "incoming_call") {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
            CastDooChatBridge.pendingCallId = roomId
            CastDooChatBridge.pendingCallFromId = senderId
            CastDooChatBridge.pendingCallFromName = senderName
            CastDooChatBridge.pendingCallAction = callAction
            val notificationId = source?.getStringExtra(CastDooUnifiedPushService.EXTRA_CAMPAIGN_ID).orEmpty().hashCode()
            androidx.core.app.NotificationManagerCompat.from(this).cancel(notificationId)
        } else if (roomId.isNotBlank()) {
            CastDooChatBridge.pendingRoomId = roomId
            CastDooChatBridge.pendingRoomKind = kind
        }
        val actionUrl = source?.getStringExtra(CastDooUnifiedPushService.EXTRA_ACTION_URL).orEmpty()
        source?.removeExtra(CastDooUnifiedPushService.EXTRA_ACTION_URL)
        if (actionUrl.startsWith("https://")) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(actionUrl))) }
        }
    }

    override fun onStart() {
        super.onStart()
        getSharedPreferences("castdoo_app_state", MODE_PRIVATE).edit().putBoolean("foreground", true).apply()
        getSharedPreferences("castdoo_auth_state", MODE_PRIVATE)
            .registerOnSharedPreferenceChangeListener(analyticsAuthStateListener)
        trackAppSession()
    }

    override fun onStop() {
        getSharedPreferences("castdoo_auth_state", MODE_PRIVATE)
            .unregisterOnSharedPreferenceChangeListener(analyticsAuthStateListener)
        testingAnalyticsHandler.removeCallbacks(analyticsIdentityPoll)
        finishTestingAnalyticsSession()
        getSharedPreferences("castdoo_app_state", MODE_PRIVATE).edit().putBoolean("foreground", false).apply()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        CastDooChatBridge.refreshChats += 1
        CastDooPushRegistration.register(this)
        CastDooFcmRegistration.register(this)
        // Re-publish this device's E2EE public key on every foreground return.
        // This recovers from transient registration failures without opening Chat manually.
        val chatProvider = getSharedPreferences("castdoo_auth_state", MODE_PRIVATE)
            .getString("active_provider", "").orEmpty()
        if (chatProvider == "google" || chatProvider == "supabase") {
            lifecycleScope.launch {
                runCatching {
                    val id = CastDooChatNetwork.registerIdentity(this@MainActivity)
                    if (id.isNotBlank()) CastDooChatBridge.myProfileId = id
                    CastDooChatNetwork.warmChat(this@MainActivity)
                }.onFailure { android.util.Log.w("CastDooChat", "Secure chat prewarm failed", it) }
            }
        }
        trackAppSession()
        testingAnalyticsHandler.removeCallbacks(analyticsIdentityPoll)
        testingAnalyticsHandler.postDelayed(analyticsIdentityPoll, 5_000L)
        val keepAwake = getSharedPreferences("streamforge_studio", MODE_PRIVATE)
            .getBoolean("keep_screen_awake", true)
        if (keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun hasAnalyticsIdentity(): Boolean {
        val provider = getSharedPreferences("castdoo_auth_state", MODE_PRIVATE)
            .getString("active_provider", "").orEmpty()
        return if (provider == "supabase") {
            getCastDooSupabaseAccessToken(this) != null
        } else {
            FirebaseAuth.getInstance().currentUser != null
        }
    }

    private fun analyticsIdentityKey(): String {
        val provider = getSharedPreferences("castdoo_auth_state", MODE_PRIVATE)
            .getString("active_provider", "").orEmpty()
        return when (provider) {
            "supabase" -> {
                if (getCastDooSupabaseAccessToken(this) == null) return ""
                val profile = readCastDooSupabaseProfile(this)
                val id = profile?.optString("id").orEmpty()
                    .ifBlank { profile?.optString("email").orEmpty() }
                "supabase:" + id.ifBlank { "authenticated-session" }
            }
            "google" -> FirebaseAuth.getInstance().currentUser?.uid?.let { "google:$it" }.orEmpty()
            else -> ""
        }
    }

    private fun resetTestingAnalyticsSessionForIdentityChange() {
        testingAnalyticsSessionActive = false
        testingAnalyticsHeartbeat?.let(testingAnalyticsHandler::removeCallbacks)
        testingAnalyticsHeartbeat = null
        testingAnalyticsSessionId = ""
        testingAnalyticsLastHeartbeatElapsed = 0L
    }

    private fun trackAppSession() {
        val identityKey = analyticsIdentityKey()
        if (identityKey.isBlank()) {
            if (testingAnalyticsIdentityKey.isNotBlank()) {
                resetTestingAnalyticsSessionForIdentityChange()
                testingAnalyticsIdentityKey = ""
            }
            return
        }
        if (testingAnalyticsIdentityKey != identityKey) {
            resetTestingAnalyticsSessionForIdentityChange()
            testingAnalyticsIdentityKey = identityKey
            android.util.Log.i("CastDooTestingAnalytics", "Analytics identity detected: " + identityKey.substringBefore(":"))
        }
        val prefs = getSharedPreferences("castdoo_testing_analytics", MODE_PRIVATE)
        // Beta testing telemetry is enabled by default for this beta distribution.
        // Users can disable it from the app's testing analytics consent control.
        if (!prefs.contains("consent")) {
            prefs.edit()
                .putBoolean("consent", true)
                .putLong("consented_at", System.currentTimeMillis())
                .apply()
        }
        if (prefs.getBoolean("consent", true)) {
            sendAdminUsageSession(identityKey)
            beginTestingAnalyticsSession()
        }
    }

    private fun sendAdminUsageSession(identityKey: String) {
        val prefs = getSharedPreferences("castdoo_admin_usage", MODE_PRIVATE)
        val lastSent = prefs.getLong("last_sent_" + identityKey, 0L)
        if (System.currentTimeMillis() - lastSent < 10 * 60 * 1000L || adminSessionRequestInFlight) return
        val provider = identityKey.substringBefore(":")
        if (provider == "supabase") {
            val token = getCastDooSupabaseAccessToken(this) ?: return
            postAdminUsageSession(token, provider, identityKey)
            return
        }
        val user = FirebaseAuth.getInstance().currentUser ?: return
        user.getIdToken(false).addOnSuccessListener { result ->
            val token = result.token ?: return@addOnSuccessListener
            postAdminUsageSession(token, "firebase", identityKey)
        }.addOnFailureListener { error ->
            android.util.Log.w("CastDooAdminUsage", "Could not refresh app analytics token", error)
        }
    }

    private fun postAdminUsageSession(token: String, provider: String, identityKey: String) {
        if (token.isBlank() || adminSessionRequestInFlight) return
        adminSessionRequestInFlight = true
        Thread {
            var connection: HttpURLConnection? = null
            var accepted = false
            try {
                val requestUrl = "https://streamforge-admin-api-y6ie.onrender.com/api/usage/session"
                connection = (URL(requestUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("Authorization", "Bearer " + token)
                    setRequestProperty("X-CastDoo-Auth-Provider", provider)
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                }
                val payload = JSONObject()
                    .put("platform", "android")
                    .put("device", (Build.MANUFACTURER + " " + Build.MODEL).take(100))
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                accepted = connection.responseCode in 200..299
            } catch (error: Exception) {
                android.util.Log.w("CastDooAdminUsage", "App session analytics upload failed", error)
            } finally {
                connection?.disconnect()
                Handler(Looper.getMainLooper()).post {
                    if (accepted) {
                        getSharedPreferences("castdoo_admin_usage", MODE_PRIVATE).edit()
                            .putLong("last_sent_" + identityKey, System.currentTimeMillis()).apply()
                    }
                    adminSessionRequestInFlight = false
                }
            }
        }.start()
    }

    private fun beginTestingAnalyticsSession() {
        if (testingAnalyticsSessionActive) return
        if (!hasAnalyticsIdentity()) return
        testingAnalyticsSessionActive = true
        testingAnalyticsSessionId = java.util.UUID.randomUUID().toString()
        testingAnalyticsLastHeartbeatElapsed = SystemClock.elapsedRealtime()
        sendTestingAnalyticsEvent("app_session", 0)
        val heartbeat = object : Runnable {
            override fun run() {
                if (!testingAnalyticsSessionActive) return
                val now = SystemClock.elapsedRealtime()
                val seconds = ((now - testingAnalyticsLastHeartbeatElapsed) / 1000L).toInt().coerceIn(1, 90)
                testingAnalyticsLastHeartbeatElapsed = now
                sendTestingAnalyticsEvent("active_time", seconds)
                testingAnalyticsHandler.postDelayed(this, 60_000L)
            }
        }
        testingAnalyticsHeartbeat = heartbeat
        testingAnalyticsHandler.postDelayed(heartbeat, 60_000L)
    }

    fun setTestingAnalyticsConsent(enabled: Boolean) {
        val prefs = getSharedPreferences("castdoo_testing_analytics", MODE_PRIVATE)
        if (enabled) {
            prefs.edit().putBoolean("consent", true).putLong("consented_at", System.currentTimeMillis()).apply()
            beginTestingAnalyticsSession()
        } else {
            finishTestingAnalyticsSession()
            prefs.edit().putBoolean("consent", false).apply()
        }
    }

    private fun finishTestingAnalyticsSession() {
        if (!testingAnalyticsSessionActive) return
        testingAnalyticsSessionActive = false
        testingAnalyticsHeartbeat?.let(testingAnalyticsHandler::removeCallbacks)
        testingAnalyticsHeartbeat = null
        val now = SystemClock.elapsedRealtime()
        val seconds = ((now - testingAnalyticsLastHeartbeatElapsed) / 1000L).toInt().coerceIn(0, 3600)
        if (seconds > 0) sendTestingAnalyticsEvent("active_time", seconds)
        testingAnalyticsLastHeartbeatElapsed = 0L
    }

    private fun sendTestingAnalyticsEvent(type: String, durationSeconds: Int) {
        if (!getSharedPreferences("castdoo_testing_analytics", MODE_PRIVATE).getBoolean("consent", false)) return
        val provider = getSharedPreferences("castdoo_auth_state", MODE_PRIVATE)
            .getString("active_provider", "").orEmpty()
        if (provider == "supabase") {
            val token = getCastDooSupabaseAccessToken(this) ?: return
            val profile = readCastDooSupabaseProfile(this)
            val username = profile?.optString("username").orEmpty()
                .ifBlank { profile?.optString("display_name").orEmpty() }
                .ifBlank { profile?.optString("email")?.substringBefore("@").orEmpty() }
                .ifBlank { "CastDoo User" }
            postTestingAnalyticsEvent(token, "supabase", username, profile?.optString("email").orEmpty(), type, durationSeconds)
            return
        }
        val currentUser = FirebaseAuth.getInstance().currentUser ?: return
        currentUser.getIdToken(false).addOnSuccessListener { tokenResult ->
            val token = tokenResult.token ?: return@addOnSuccessListener
            postTestingAnalyticsEvent(
                token, "google",
                currentUser.displayName ?: currentUser.email?.substringBefore("@") ?: "CastDoo User",
                currentUser.email.orEmpty(), type, durationSeconds
            )
        }.addOnFailureListener { error ->
            android.util.Log.w("CastDooTestingAnalytics", "Could not authenticate testing event", error)
        }
    }

    private fun postTestingAnalyticsEvent(
        idToken: String,
        authProvider: String,
        username: String,
        email: String,
        type: String,
        durationSeconds: Int
    ) {
        Thread {
            var connection: HttpURLConnection? = null
            val requestUrl = "https://castdoo-testing-analytics.mranit66.workers.dev/v1/events"
            val requestStartedAt = SystemClock.elapsedRealtime()
            var statusCode = -1
            try {
                val payload = JSONObject()
                    .put("sessionId", testingAnalyticsSessionId)
                    .put("appVersion", BuildConfig.VERSION_NAME)
                    .put("deviceModel", (Build.MANUFACTURER + " " + Build.MODEL).take(100))
                    .put("username", username)
                    .put("email", email)
                    .put("events", org.json.JSONArray().put(
                        JSONObject().put("type", type)
                            .put("durationSeconds", durationSeconds)
                            .put("occurredAt", java.time.Instant.now().toString())
                            .put("metadata", JSONObject().put("releaseTrack", BuildConfig.APP_TRACK))
                    ))
                connection = (URL(requestUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 12000
                    readTimeout = 12000
                    setRequestProperty("Authorization", "Bearer " + idToken)
                    setRequestProperty("X-CastDoo-Auth-Provider", authProvider)
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                }
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                statusCode = status
                if (status in 200..299) {
                    android.util.Log.i("CastDooTestingAnalytics", "Event uploaded: $type ($status)")
                } else {
                    val error = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    android.util.Log.e("CastDooTestingAnalytics", "Event endpoint rejected ($status): $error")
                }
            } catch (error: Exception) {
                android.util.Log.w("CastDooTestingAnalytics", "Cloudflare event upload failed", error)
            } finally {
                ApiUsageMonitor.record("Testing analytics", "POST", requestUrl, statusCode,
                    SystemClock.elapsedRealtime() - requestStartedAt)
                connection?.disconnect()
            }
        }.start()
    }

    override fun onDestroy() {
        recordingCountdownTask?.let(recordingCountdownHandler::removeCallbacks)
        recordingCountdownOverlay?.let(::detachCountdownOverlay)
        recordingCountdownOverlay = null
        FirebaseAuth.getInstance().removeAuthStateListener(pushAuthListener)
        super.onDestroy()
    }

    private fun beginBroadcastPermissions() {
        val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) permissions += Manifest.permission.POST_NOTIFICATIONS
        permissionLauncher.launch(permissions.toTypedArray())
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 7402 && waitingForOverlayPermission) {
            waitingForOverlayPermission = false
            if (Settings.canDrawOverlays(this)) beginBroadcastPermissions()
            else StreamService.status.value = "Allow display over other apps to use floating stream controls"
        }
    }
    private fun sendServiceAction(action: String) {
        val intent = Intent(this, StreamService::class.java).setAction(action)
        if (Build.VERSION.SDK_INT >= 26) ContextCompat.startForegroundService(this, intent)
        else startService(intent)
    }

    /**
     * Transparent, touch-through countdown. The timer is the only visible overlay;
     * the app/game remains visible and interactive underneath it.
     */
    private fun startRecordingWithCountdown(start: () -> Unit) {
        val seconds = getSharedPreferences("streamforge_studio", MODE_PRIVATE)
            .getInt("record_countdown_seconds", 3).coerceIn(0, 60)
        if (seconds == 0) {
            start()
            return
        }

        val manager = getSystemService(android.app.ActivityManager::class.java)
        val memoryInfo = android.app.ActivityManager.MemoryInfo()
        manager?.getMemoryInfo(memoryInfo)
        val lowRam = manager?.isLowRamDevice == true ||
            (memoryInfo.totalMem > 0L && memoryInfo.totalMem <= 2_500_000_000L)

        recordingCountdownTask?.let(recordingCountdownHandler::removeCallbacks)
        recordingCountdownOverlay?.let(::detachCountdownOverlay)
        val root = findViewById<ViewGroup>(android.R.id.content) ?: run {
            start()
            return
        }
        val dp = { value: Int -> (value * resources.displayMetrics.density).toInt() }
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            isClickable = false
            isFocusable = false
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setOnTouchListener { _, _ -> false }
        }
        val badge = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xD9181818.toInt())
                setStroke(dp(2), 0xFF8065D8.toInt())
            }
            elevation = dp(8).toFloat()
        }
        val number = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 42f
            setTextColor(AndroidColor.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        badge.addView(number, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        val badgeSize = dp(116)
        overlay.addView(badge, FrameLayout.LayoutParams(badgeSize, badgeSize, Gravity.CENTER))

        val sparkles = listOf(
            Triple(-74, -48, 0xFFFF8ACB.toInt()),
            Triple(72, -52, 0xFFC2B5FF.toInt()),
            Triple(-76, 48, 0xFFC2B5FF.toInt()),
            Triple(76, 46, 0xFFFF8ACB.toInt())
        ).map { (x, y, color) ->
            TextView(this).apply {
                text = "✦"
                textSize = 17f
                setTextColor(color)
                gravity = Gravity.CENTER
                translationX = dp(x).toFloat()
                translationY = dp(y).toFloat()
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                overlay.addView(this, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            }
        }
        // Show the countdown above every app (game, home screen) when the overlay permission
        // is granted; otherwise fall back to showing it inside CastDoo only.
        val shownOverSystem = Settings.canDrawOverlays(this) && runCatching {
            val params = WindowManager.LayoutParams(
                dp(240), dp(240),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.CENTER }
            getSystemService(WindowManager::class.java).addView(overlay, params)
        }.isSuccess
        if (!shownOverSystem) root.addView(overlay, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        recordingCountdownOverlay = overlay

        val deadline = SystemClock.elapsedRealtime() + seconds * 1_000L
        var lastShown = -1
        val task = object : Runnable {
            override fun run() {
                val remainingMs = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                if (remainingMs == 0L) {
                    recordingCountdownTask = null
                    // Start the recorder on the exact countdown deadline. There is no
                    // extra REC hold frame or second countdown after this callback.
                    start()
                    detachCountdownOverlay(overlay)
                    if (recordingCountdownOverlay === overlay) recordingCountdownOverlay = null
                    return
                }
                val remaining = ((remainingMs + 999L) / 1_000L).toInt()
                if (remaining != lastShown) {
                    lastShown = remaining
                    number.text = remaining.toString()
                    if (lowRam) {
                        // Low memory mode animates one sparkle with opacity only.
                        val sparkle = sparkles[remaining % sparkles.size]
                        sparkle.alpha = .35f
                        sparkle.animate().alpha(1f).setDuration(180L).start()
                    } else {
                        badge.scaleX = .88f
                        badge.scaleY = .88f
                        badge.animate().scaleX(1f).scaleY(1f).setDuration(220L).start()
                        sparkles.forEachIndexed { index, sparkle ->
                            sparkle.alpha = .45f
                            sparkle.scaleX = .72f
                            sparkle.scaleY = .72f
                            sparkle.animate().alpha(1f).scaleX(1.12f).scaleY(1.12f)
                                .setStartDelay(index * 24L).setDuration(300L).start()
                        }
                    }
                }
                // A short clock check keeps the end instant accurate without a busy loop.
                recordingCountdownHandler.postDelayed(this, if (lowRam) 100L else 32L)
            }
        }
        number.text = seconds.toString()
        recordingCountdownTask = task
        recordingCountdownHandler.post(task)
    }

    private fun detachCountdownOverlay(view: android.view.View) {
        runCatching {
            val parent = view.parent
            if (parent is ViewGroup) parent.removeView(view)
            else if (view.isAttachedToWindow) getSystemService(WindowManager::class.java).removeViewImmediate(view)
        }
    }

    private fun beginStandaloneRecording(width: Int, height: Int, fps: Int, bitrate: Int) {
        StreamService.recordingPrepared.value = false
        pendingRecordingOnly = true
        pendingEndpoint = ""
        pendingWidth = width
        pendingHeight = height
        pendingFps = fps
        pendingBitrate = bitrate
        val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) permissions += Manifest.permission.POST_NOTIFICATIONS
        permissionLauncher.launch(permissions.toTypedArray())
    }

    private fun requestScreenCapture() {
        StreamService.status.value = when {
            pendingStudioPreview -> "Choose one app or the full display to preview before going live"
            pendingRecordingOnly -> "Choose the screen or app to record, then tap Start now"
            else -> "Choose what to share, then tap Start now"
        }
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val captureIntent = if (Build.VERSION.SDK_INT >= 34) {
            val config = if (!pendingRecordingOnly && pendingCaptureMode == "FULL") MediaProjectionConfig.createConfigForDefaultDisplay() else MediaProjectionConfig.createConfigForUserChoice()
            manager.createScreenCaptureIntent(config)
        } else {
            manager.createScreenCaptureIntent()
        }
        captureLauncher.launch(captureIntent)
    }
}
