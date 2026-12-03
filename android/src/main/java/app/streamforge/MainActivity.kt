package app.streamforge

import android.Manifest
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.media.projection.MediaProjectionConfig
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.gms.ads.MobileAds
import com.google.firebase.auth.FirebaseAuth
import app.streamforge.stream.StreamService
import app.streamforge.ui.StreamForgeApp
import app.streamforge.ui.CastDooAuthGate
import app.streamforge.ui.EditorAssetDownloads
import app.streamforge.ui.CastDooReleaseGate
import app.streamforge.ui.CastDooReleaseChannel
import app.streamforge.notifications.CastDooUnifiedPushService
import app.streamforge.notifications.CastDooFcmRegistration
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

class MainActivity : ComponentActivity() {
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
    private val betaUsageHandler = Handler(Looper.getMainLooper())
    private var betaSessionId: String? = null
    private var betaLastHeartbeatAt = 0L
    private var betaConsentDialogShowing = false
    private val betaUsageHeartbeat = object : Runnable {
        override fun run() {
            sendBetaUsageHeartbeat()
            betaUsageHandler.postDelayed(this, 60_000L)
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    private val pushAuthListener = FirebaseAuth.AuthStateListener { auth ->
        if (auth.currentUser != null) { CastDooFcmRegistration.register(this); ensureBetaAnalyticsConsent() }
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
                ContextCompat.startForegroundService(this, serviceIntent)
            } catch (error: Exception) {
                StreamService.status.value = "Could not launch capture service: ${error.message ?: error.javaClass.simpleName}"
            }
        } else {
            pendingStudioPreview = false
            pendingChangeCaptureSource = false
            pendingRecordingOnly = false
            StreamService.status.value = "Screen sharing was cancelled or permission was denied"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FirebaseAuth.getInstance().addAuthStateListener(pushAuthListener)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            val notificationPrefs = getSharedPreferences("castdoo_notifications", MODE_PRIVATE)
            if (!notificationPrefs.getBoolean("permission_prompted", false)) {
                notificationPrefs.edit().putBoolean("permission_prompted", true).apply()
                window.decorView.post { runCatching { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) } }
            }
        }
        CastDooReleaseChannel.initialize(this)
        EditorAssetDownloads.schedule(this)
        MobileAds.initialize(this)
        // Android 15 enforces edge-to-edge for targetSdk 35. Compose applies system-bar
        // insets to the content so the app header never sits underneath the status bar.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        // Match the Android gesture/navigation region to the app bottom navigation.
        @Suppress("DEPRECATION")
        run { window.navigationBarColor = android.graphics.Color.rgb(21, 25, 29) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        setContent {
            CastDooAuthGate {
              CastDooReleaseGate {
            StreamForgeApp(
                onStartStream = { endpoint, width, height, fps, bitrate, captureMode ->
                    trackBetaEvent("stream_start")
                    pendingRecordingOnly = false
                    pendingStudioPreview = false
                    pendingEndpoint = endpoint
                    pendingWidth = width
                    pendingHeight = height
                    pendingFps = fps
                    pendingBitrate = bitrate
                    pendingCaptureMode = if (Build.VERSION.SDK_INT >= 34) captureMode else "FULL"
                    if (StreamService.studioPreviewReady.value) {
                        ContextCompat.startForegroundService(this, Intent(this, StreamService::class.java).apply {
                            action = StreamService.ACTION_START_STREAM
                            putExtra(StreamService.EXTRA_ENDPOINT, endpoint)
                            putExtra(StreamService.EXTRA_WIDTH, width)
                            putExtra(StreamService.EXTRA_HEIGHT, height)
                            putExtra(StreamService.EXTRA_FPS, fps)
                            putExtra(StreamService.EXTRA_BITRATE, bitrate)
                        })
                    } else if (!Settings.canDrawOverlays(this)) {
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
                        if (!Settings.canDrawOverlays(this)) {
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
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) requestScreenCapture()
                    else permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                },
                onStopStream = { trackBetaEvent("stream_end"); sendServiceAction(StreamService.ACTION_STOP_STREAM) },
                onStartRecording = { width, height, fps, bitrate ->
                    trackBetaEvent("recording_start")
                    if (StreamService.streaming.value || StreamService.studioPreviewReady.value) {
                        sendServiceAction(StreamService.ACTION_START_RECORDING)
                    } else {
                        beginStandaloneRecording(width, height, fps, bitrate)
                    }
                },
                onStopRecording = { trackBetaEvent("recording_end"); sendServiceAction(StreamService.ACTION_STOP_RECORDING) },
                compactMode = false
            )
              }
            }
        }
        handleNotificationAction(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationAction(intent)
    }

    private fun handleNotificationAction(source: Intent?) {
        val actionUrl = source?.getStringExtra(CastDooUnifiedPushService.EXTRA_ACTION_URL).orEmpty()
        source?.removeExtra(CastDooUnifiedPushService.EXTRA_ACTION_URL)
        if (actionUrl.startsWith("https://")) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(actionUrl))) }
        }
    }

    override fun onResume() {
        super.onResume()
        CastDooFcmRegistration.register(this)
        ensureBetaAnalyticsConsent()
        val keepAwake = getSharedPreferences("streamforge_studio", MODE_PRIVATE)
            .getBoolean("keep_screen_awake", true)
        if (keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun ensureBetaAnalyticsConsent() {
        if (FirebaseAuth.getInstance().currentUser == null || betaConsentDialogShowing) return
        val prefs = getSharedPreferences("castdoo_beta_analytics", MODE_PRIVATE)
        if (prefs.contains("consent")) {
            if (prefs.getBoolean("consent", false)) trackAppSession()
            return
        }
        betaConsentDialogShowing = true
        android.app.AlertDialog.Builder(this)
            .setTitle("Help improve CastDoo beta")
            .setMessage("If you agree, CastDoo will record app open/close times, active minutes, app version, device model, and stream/recording action counts for beta testing. Screen content and recordings are not collected. Beta analytics records are automatically deleted after 20 days.")
            .setPositiveButton("Agree") { _, _ ->
                prefs.edit().putBoolean("consent", true).apply()
                betaConsentDialogShowing = false
                trackAppSession()
            }
            .setNegativeButton("Not now") { _, _ ->
                prefs.edit().putBoolean("consent", false).apply()
                betaConsentDialogShowing = false
            }
            .setOnCancelListener { betaConsentDialogShowing = false }
            .show()
    }

    private fun trackAppSession() {
        if (betaSessionId != null) return
        val currentUser = FirebaseAuth.getInstance().currentUser ?: return
        val sessionId = UUID.randomUUID().toString()
        betaSessionId = sessionId
        betaLastHeartbeatAt = System.currentTimeMillis()
        currentUser.getIdToken(false).addOnSuccessListener { tokenResult ->
            val idToken = tokenResult.token ?: return@addOnSuccessListener
            sendBetaSessionRequest(idToken, "start", sessionId, 0)
            betaUsageHandler.removeCallbacks(betaUsageHeartbeat)
            betaUsageHandler.postDelayed(betaUsageHeartbeat, 60_000L)
        }.addOnFailureListener { error ->
            betaSessionId = null
            android.util.Log.e("CastDooAnalytics", "Could not authenticate beta session", error)
        }
    }

    private fun sendBetaSessionRequest(idToken: String, action: String, sessionId: String, activeSecondsDelta: Int) {
        Thread {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL("https://streamforge-admin-api-y6ie.onrender.com/api/usage/session").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 12000; readTimeout = 12000
                    setRequestProperty("Authorization", "Bearer $idToken")
                    setRequestProperty("Content-Type", "application/json"); doOutput = true
                }
                val packageInfo = packageManager.getPackageInfo(packageName, 0)
                @Suppress("DEPRECATION")
                val versionCode = if (Build.VERSION.SDK_INT >= 28) packageInfo.longVersionCode else packageInfo.versionCode.toLong()
                val device = "${Build.MANUFACTURER} ${Build.MODEL}".take(100)
                val payload = JSONObject().put("action", action).put("sessionId", sessionId)
                    .put("activeSecondsDelta", activeSecondsDelta).put("platform", "android")
                    .put("device", device).put("appVersion", packageInfo.versionName ?: "").put("versionCode", versionCode)
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                if (status !in 200..299) {
                    val error = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    android.util.Log.e("CastDooAnalytics", "Beta session $action rejected ($status): $error")
                }
            } catch (error: Exception) {
                android.util.Log.e("CastDooAnalytics", "Beta session $action failed", error)
            } finally { connection?.disconnect() }
        }.start()
    }

    private fun sendBetaUsageHeartbeat() {
        val sessionId = betaSessionId ?: return
        val currentUser = FirebaseAuth.getInstance().currentUser ?: return
        val now = System.currentTimeMillis()
        val delta = ((now - betaLastHeartbeatAt) / 1000L).toInt().coerceIn(0, 90)
        betaLastHeartbeatAt = now
        currentUser.getIdToken(false).addOnSuccessListener { tokenResult ->
            tokenResult.token?.let { sendBetaSessionRequest(it, "heartbeat", sessionId, delta) }
        }
    }

    private fun endBetaUsageSession() {
        betaUsageHandler.removeCallbacks(betaUsageHeartbeat)
        val sessionId = betaSessionId ?: return
        betaSessionId = null
        val now = System.currentTimeMillis()
        val delta = ((now - betaLastHeartbeatAt) / 1000L).toInt().coerceIn(0, 90)
        val currentUser = FirebaseAuth.getInstance().currentUser ?: return
        currentUser.getIdToken(false).addOnSuccessListener { tokenResult ->
            tokenResult.token?.let { sendBetaSessionRequest(it, "end", sessionId, delta) }
        }
    }

    private fun trackBetaEvent(type: String) {
        if (!getSharedPreferences("castdoo_beta_analytics", MODE_PRIVATE).getBoolean("consent", false)) return
        val currentUser = FirebaseAuth.getInstance().currentUser ?: return
        val sessionId = betaSessionId.orEmpty()
        currentUser.getIdToken(false).addOnSuccessListener { tokenResult ->
            val idToken = tokenResult.token ?: return@addOnSuccessListener
            Thread {
                var connection: HttpURLConnection? = null
                try {
                    connection = (URL("https://streamforge-admin-api-y6ie.onrender.com/api/usage/event").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"; connectTimeout = 10000; readTimeout = 10000
                        setRequestProperty("Authorization", "Bearer $idToken")
                        setRequestProperty("Content-Type", "application/json"); doOutput = true
                    }
                    val payload = JSONObject().put("type", type).put("sessionId", sessionId)
                    connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                    if (connection.responseCode !in 200..299) android.util.Log.w("CastDooAnalytics", "Beta event was not accepted: $type")
                } catch (error: Exception) {
                    android.util.Log.w("CastDooAnalytics", "Beta event failed: $type", error)
                } finally { connection?.disconnect() }
            }.start()
        }
    }
    override fun onPause() {
        endBetaUsageSession()
        super.onPause()
    }

    override fun onDestroy() {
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

    private fun beginStandaloneRecording(width: Int, height: Int, fps: Int, bitrate: Int) {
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
