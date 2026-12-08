package app.castdoo.admin

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat


@OptIn(ExperimentalTextApi::class)
private val AdminGoogleFontProvider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.com_google_android_gms_fonts_certs
)

@OptIn(ExperimentalTextApi::class)
private val AdminManrope = FontFamily(
    Font(GoogleFont("Manrope"), AdminGoogleFontProvider, FontWeight.Normal),
    Font(GoogleFont("Manrope"), AdminGoogleFontProvider, FontWeight.Medium),
    Font(GoogleFont("Manrope"), AdminGoogleFontProvider, FontWeight.SemiBold),
    Font(GoogleFont("Manrope"), AdminGoogleFontProvider, FontWeight.Bold)
)

private const val ADMIN_API = "https://streamforge-admin-api-y6ie.onrender.com"
private const val VERSION_API = "https://castdoo-version-api.mranit66.workers.dev"
private const val PREFS_NAME = "castdoo_admin_secure"
private val PRIVATE_ADMIN_PAIRING_CODE: String get() = BuildConfig.PRIVATE_ADMIN_PAIRING_CODE

class AdminMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        val masterKey = MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        val prefs = EncryptedSharedPreferences.create(
            this, PREFS_NAME, masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFF7865C9),
                background = Color(0xFF000000),
                surface = Color(0xFF181818)
            )) {
                CompositionLocalProvider(LocalTextStyle provides TextStyle(fontFamily = AdminManrope)) {
                AdminVersionGate {
                AdminRoot(
                    savedToken = prefs.getString("admin_device_token", "").orEmpty(),
                    saveToken = { prefs.edit().putString("admin_device_token", it).apply() },
                    clearToken = { prefs.edit().remove("admin_device_token").apply() },
                    savedTestingToken = prefs.getString("testing_analytics_token", "").orEmpty(),
                    saveTestingToken = { prefs.edit().putString("testing_analytics_token", it).apply() }
                )
                }
                }
            }
        }
    }
}


private const val ADMIN_RELEASE_PREFS = "castdoo_admin_release_policy"
private const val ADMIN_RELEASE_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L

@Composable
private fun AdminVersionGate(content: @Composable () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val releasePrefs = remember(context) {
        context.getSharedPreferences(ADMIN_RELEASE_PREFS, android.content.Context.MODE_PRIVATE)
    }
    var release by remember(context) {
        mutableStateOf(
            releasePrefs.getString("policy_cache", null)?.let { raw ->
                runCatching { JSONObject(raw) }.getOrNull()
            }
        )
    }
    var continueWithoutUpdate by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val lastAttempt = releasePrefs.getLong("last_attempt_at", 0L)
        val now = System.currentTimeMillis()
        // One request per day, including when the API is temporarily unavailable.
        if (lastAttempt == 0L || now - lastAttempt >= ADMIN_RELEASE_CHECK_INTERVAL_MS) {
            releasePrefs.edit().putLong("last_attempt_at", now).apply()
            val loaded = withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val connection = (URL("$VERSION_API/api/releases/admin").openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15000
                        readTimeout = 30000
                        requestMethod = "GET"
                    }
                    try {
                        if (connection.responseCode !in 200..299) null
                        else JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                    } finally {
                        connection.disconnect()
                    }
                }.getOrNull()
            }
            if (loaded != null && loaded.optLong("versionCode", 0L) > 0L) {
                releasePrefs.edit()
                    .putString("policy_cache", loaded.toString())
                    .putLong("last_success_at", System.currentTimeMillis())
                    .apply()
                release = loaded
            }
        }
    }

    val current = release
    val installedCode = BuildConfig.VERSION_CODE.toLong()
    val latestCode = current?.optLong("versionCode", 0L) ?: 0L
    val minimumCode = current?.optLong("minimumVersionCode", 1L) ?: 1L
    val optionalUpdate = current != null && latestCode > installedCode
    val updateType = current?.let { it.optString("updateType", if (it.optBoolean("forceUpdate", false)) "major" else "mini") } ?: "mini"
    val mandatory = current != null && (
        minimumCode > installedCode ||
            (optionalUpdate && (updateType == "major" || current.optBoolean("forceUpdate", false)))
        )
    val updateUrl = current?.optString("updateUrl").orEmpty()
    val validUrl = runCatching {
        val uri = android.net.Uri.parse(updateUrl)
        uri.scheme == "https" && !uri.host.isNullOrBlank()
    }.getOrDefault(false)

    when {
        mandatory -> AdminGateScreen(
            message = "This Admin build is no longer supported. Install the latest version to continue.",
            versionName = current!!.optString("versionName", "Admin update"),
            versionCode = latestCode,
            releaseNotes = current!!.optString("releaseNotes", "Security, stability and performance improvements."),
            mandatory = true,
            actionLabel = "Download Admin update",
            actionEnabled = validUrl,
            onAction = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(current!!.optString("updateUrl")))) }
        )
        optionalUpdate && !continueWithoutUpdate -> AdminGateScreen(
            message = "A newer Admin app version is available.",
            versionName = current!!.optString("versionName", "Admin update"),
            versionCode = latestCode,
            releaseNotes = current!!.optString("releaseNotes", "Security, stability and performance improvements."),
            mandatory = false,
            actionLabel = "Download Admin update",
            actionEnabled = validUrl,
            onAction = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(current!!.optString("updateUrl")))) },
            onContinue = { continueWithoutUpdate = true }
        )
        // Cached policy remains active offline. A first launch without cache stays usable.
        else -> content()
    }
}

@Composable
private fun AdminGateScreen(
    message: String,
    versionName: String = "",
    versionCode: Long = 0,
    releaseNotes: String = "",
    mandatory: Boolean = true,
    actionLabel: String? = null,
    actionEnabled: Boolean = true,
    onAction: (() -> Unit)? = null,
    onContinue: (() -> Unit)? = null
) {
    Surface(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), color = Color(0xFF000000)) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text("CASTDOO ADMIN", color = Color(0xFF7865C9), fontSize = 14.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            Spacer(Modifier.height(18.dp))
            Text(if (mandatory) "Update required" else "Update available", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(message, color = Color(0xFFA1A1AA), fontSize = 14.sp, lineHeight = 21.sp)
            if (versionName.isNotBlank()) {
                Spacer(Modifier.height(22.dp))
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF181818)), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("UPDATE DETAILS", color = Color(0xFFA1A1AA), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Text(versionName, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text("Version code  $versionCode", color = Color(0xFF7865C9), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Divider(color = Color(0xFF263445))
                        Text("WHAT'S NEW", color = Color(0xFFA1A1AA), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Text(releaseNotes, color = Color(0xFFE1EAF4), fontSize = 14.sp, lineHeight = 21.sp)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            if (actionLabel != null && onAction != null) {
                Button(onClick = onAction, enabled = actionEnabled, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(actionLabel) }
            }
            if (!actionEnabled && actionLabel != null) {
                Spacer(Modifier.height(8.dp))
                Text("Update link is not available yet.", color = Color(0xFFFFC56B), fontSize = 12.sp)
            }
            if (!mandatory && onContinue != null) {
                TextButton(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text("Continue without updating", color = Color(0xFFA1A1AA)) }
            } else if (mandatory) {
                Spacer(Modifier.height(8.dp))
                Text("This update is required. You cannot skip it.", color = Color(0xFFA1A1AA), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun AdminRoot(savedToken: String, saveToken: (String) -> Unit, clearToken: () -> Unit, savedTestingToken: String, saveTestingToken: (String) -> Unit) {
    var token by remember { mutableStateOf(savedToken) }
    var section by remember { mutableStateOf("home") }
    var settingsSection by remember { mutableStateOf("push") }
    var pairError by remember { mutableStateOf("") }
    var pairing by remember { mutableStateOf(false) }
    var pairAttempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(pairAttempt) {
        if (token.isBlank()) {
            pairing = true
            pairError = ""
            pairAdminDevice(PRIVATE_ADMIN_PAIRING_CODE) { ok, data ->
                pairing = false
                if (ok) {
                    val newToken = data.optString("token")
                    if (newToken.isNotBlank()) {
                        saveToken(newToken)
                        token = newToken
                    } else {
                        pairError = "The server did not return a device session."
                    }
                } else {
                    pairError = data.optString("error", "Private admin connection failed")
                }
            }
        }
    }

    Surface(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), color = Color(0xFF000000)) {
        if (token.isBlank()) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text("CASTDOO", color = Color(0xFF7865C9), fontSize = 14.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(10.dp))
                Text("Private Admin", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (pairing) "Connecting this private device securely…" else "The admin service could not be reached.",
                    color = Color(0xFFA1A1AA), fontSize = 14.sp, lineHeight = 21.sp
                )
                if (pairError.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(pairError, color = Color(0xFFB34E5A), fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { pairAttempt++ }, modifier = Modifier.fillMaxWidth()) {
                        Text("Retry connection")
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AdminBrandMark()
                        Column {
                            Text("CASTDOO ADMIN", color = Color(0xFF7865C9), fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                            Text("Control Center", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text("PRIVATE DEVICE", color = Color(0xFF28765D), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(18.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "home" to "Home", "users" to "Users", "growth" to "Analytics", "infra" to "Infrastructure", "rooms" to "Live Rooms",
                        "safety" to "Safety", "testing" to "Testing", "settings" to "Settings"
                    ).forEach { (key, label) ->
                        FilterChip(selected = section == key, onClick = { section = key }, label = { Text(label) })
                    }
                }
                Spacer(Modifier.height(18.dp))
                when (section) {
                    "growth" -> AdminAnalytics(token)
                    "infra" -> AdminInfrastructure(token)
                    "rooms" -> AdminLiveRooms(token)
                    "users" -> AdminDevices(token)
                    "safety" -> AdminReports(token)
                    "testing" -> TestingAnalytics(savedTestingToken, saveTestingToken)
                    "settings" -> {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("push" to "Push", "campaigns" to "Campaigns", "versions" to "Releases", "audit" to "Audit").forEach { (key, label) ->
                                FilterChip(selected = settingsSection == key, onClick = { settingsSection = key }, label = { Text(label) })
                            }
                        }
                        when (settingsSection) {
                            "campaigns" -> AdminCampaigns(token)
                            "versions" -> ReleaseManager(token)
                            "audit" -> AdminAudit(token)
                            else -> PushComposer(token)
                        }
                    }
                    else -> {
                        AdminCard("Welcome to CastDoo Admin", "Monitor users, product analytics, Render and Cloudflare infrastructure, safety reports and beta testing from one control center.")
                        AdminCard("Testing progress", "D1–D20 completion is based on five minutes of foreground app activity per day.")
                        AdminCard("Operations", "Push notifications, release controls and audit history are grouped under Settings.")
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminCard(title: String, body: String) {
    Card(Modifier.fillMaxWidth().padding(bottom = 12.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF181818)), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.height(4.dp))
            Text(body, color = Color(0xFFA1A1AA), fontSize = 14.sp)
        }
    }
}

@Composable
private fun PushComposer(token: String) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var target by remember { mutableStateOf("all") }
    var userIds by remember { mutableStateOf("") }
    var priority by remember { mutableStateOf("normal") }
    var actionUrl by remember { mutableStateOf("") }
    var resultText by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var registeredDevices by remember { mutableIntStateOf(-1) }
    var pushConfigured by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("Checking registered devices…") }
    var resultColor by remember { mutableStateOf(Color(0xFF28765D)) }
    LaunchedEffect(token) {
        while (true) {
            adminRequest(token, "GET", "/api/push/status", JSONObject()) { ok, data ->
                if (ok) {
                    registeredDevices = data.optInt("registeredDevices", 0)
                    pushConfigured = data.optBoolean("configured", false)
                    val firebaseReady = data.optBoolean("firebaseAdminConfigured")
                    statusMessage = "App users: ${data.opt("totalUsers").let { if (it == JSONObject.NULL) "not synced" else it.toString() }} (${data.optString("totalUsersSource", "observed sessions")}) · Push users: ${data.optInt("registeredUsers", 0)} · Devices: $registeredDevices · FCM: ${data.optInt("fcmDevices", 0)} · UnifiedPush: ${data.optInt("unifiedPushDevices", 0)} · Firebase: ${if (firebaseReady) "ready" else "NOT CONFIGURED"} · ${if (pushConfigured) "delivery ready" else "delivery not configured"}"
                } else statusMessage = data.optString("error", "Could not check push status")
            }
            delay(20_000)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Send push notification", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(statusMessage, color = if (pushConfigured && registeredDevices > 0) Color(0xFF28765D) else Color(0xFFFFC56B), fontSize = 12.sp)
        Text("Broadcast mode: all registered CastDoo installs via Firebase Cloud Messaging, plus legacy UnifiedPush devices. New app builds register automatically.", color = Color(0xFFA1A1AA), fontSize = 12.sp)
        OutlinedTextField(title, { title = it }, label = { Text("Notification title") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(body, { body = it }, label = { Text("Message") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(target == "all", { target = "all" }, label = { Text("All users") })
            FilterChip(target == "selected", { target = "selected" }, label = { Text("Selected users") })
        }
        if (target == "selected") OutlinedTextField(userIds, { userIds = it }, label = { Text("User UIDs (comma separated)") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        OutlinedTextField(actionUrl, { actionUrl = it }, label = { Text("Optional HTTPS action URL") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(priority == "normal", { priority = "normal" }, label = { Text("Normal") })
            FilterChip(priority == "important", { priority = "important" }, label = { Text("Important") })
        }
        Button(
            enabled = !sending && title.isNotBlank() && body.isNotBlank() && (target == "all" || userIds.isNotBlank()),
            onClick = {
                sending = true
                resultText = ""
                val ids = userIds.split(",", "\n").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                val json = JSONObject().put("title", title.trim()).put("message", body.trim())
                    .put("audience", target).put("priority", priority).put("targetUids", org.json.JSONArray(ids))
                    .put("actionUrl", actionUrl.trim())
                adminRequest(token, "POST", "/api/push/send", json) { ok, data ->
                    resultText = if (ok) "Sent: ${data.optInt("sent")} · Failed: ${data.optInt("failed")} · Devices: ${data.optInt("devices")}" else data.optString("error", "Send failed")
                    resultColor = if (ok && data.optInt("sent") > 0) Color(0xFF28765D) else Color(0xFFFFC56B)
                    if (ok) {
                        registeredDevices = data.optInt("devices")
                        statusMessage = if (registeredDevices == 0) "No registered devices. Open CastDoo on a signed-in phone with notifications enabled." else "Push attempt completed for $registeredDevices device(s)."
                    }
                    sending = false
                }
            }, modifier = Modifier.fillMaxWidth()
        ) { Text(if (sending) "Sending…" else "Send notification") }
        if (resultText.isNotBlank()) Text(resultText, color = resultColor, fontSize = 14.sp)
    }
}

@Composable
private fun ReleaseManager(token: String) {
    var selectedTrack by remember { mutableStateOf("stable") }
    var versionCode by remember { mutableStateOf("") }
    var minimumVersionCode by remember { mutableStateOf("1") }
    var versionName by remember { mutableStateOf("") }
    var updateUrl by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var updateType by remember { mutableStateOf("mini") }
    var resultText by remember { mutableStateOf("") }
    var publishing by remember { mutableStateOf(false) }
    var loadingRelease by remember { mutableStateOf(true) }
    var currentRelease by remember { mutableStateOf("Loading current Stable release…") }
    var adminMinimumVersion by remember { mutableStateOf("1") }
    var adminUpdateUrl by remember { mutableStateOf("") }
    var adminUpdateType by remember { mutableStateOf("mini") }
    var adminReleaseStatus by remember { mutableStateOf("Loading Admin app policy…") }
    var publishingAdminPolicy by remember { mutableStateOf(false) }

    LaunchedEffect(token, selectedTrack) {
        val requestedTrack = selectedTrack
        loadingRelease = true
        versionName = ""
        versionCode = ""
        minimumVersionCode = "1"
        updateUrl = ""
        notes = ""
        updateType = "mini"
        currentRelease = "Loading current ${if (requestedTrack == "stable") "Stable · Live" else "Beta · Test"} release…"
        resultText = ""
        versionRequest(token, "GET", "/api/releases/$requestedTrack", JSONObject()) { ok, data ->
            if (selectedTrack == requestedTrack) {
                if (ok && data.optString("updateUrl").startsWith("https://")) {
                    val url = data.optString("updateUrl")
                    versionName = data.optString("versionName", "")
                    versionCode = data.optInt("versionCode", 0).takeIf { it > 0 }?.toString().orEmpty()
                    minimumVersionCode = data.optInt("minimumVersionCode", 1).toString()
                    updateUrl = url
                    notes = data.optString("releaseNotes", "")
                    updateType = data.optString("updateType", if (data.optBoolean("forceUpdate", false)) "major" else "mini")
                    currentRelease = "Published ${requestedTrack.uppercase()}: ${data.optString("versionName")} · build ${data.optInt("versionCode")} · minimum ${data.optInt("minimumVersionCode")}"
                    loadingRelease = false
                } else {
                    versionRequest(token, "GET", "/api/releases/builds/$requestedTrack", JSONObject()) { buildOk, build ->
                        if (selectedTrack == requestedTrack) {
                            if (buildOk) {
                                versionName = build.optString("versionName")
                                versionCode = build.optInt("versionCode", 0).takeIf { it > 0 }?.toString().orEmpty()
                                updateUrl = build.optString("updateUrl")
                                notes = build.optString("releaseNotes", "")
                                minimumVersionCode = "1"
                                updateType = "mini"
                                currentRelease = "Latest APK found: build ${build.optInt("versionCode")} · review details and publish"
                            } else {
                                currentRelease = "No published ${requestedTrack.uppercase()} APK build found. Build that channel APK first."
                            }
                            loadingRelease = false
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(token) {
        versionRequest(token, "GET", "/api/releases/admin", JSONObject()) { ok, data ->
            if (ok) {
                adminMinimumVersion = data.optInt("minimumVersionCode", 1).toString()
                adminUpdateUrl = data.optString("updateUrl", "")
                adminUpdateType = data.optString("updateType", if (data.optBoolean("forceUpdate", false)) "major" else "mini")
                adminReleaseStatus = "Admin policy · minimum build ${data.optInt("minimumVersionCode", 1)}"
            } else adminReleaseStatus = data.optString("error", "Could not load Admin app policy")
        }
    }

    val parsedVersionCode = versionCode.toIntOrNull()
    val parsedMinimumCode = minimumVersionCode.toIntOrNull()
    val validReleaseNumbers = parsedVersionCode != null && parsedMinimumCode != null &&
        parsedVersionCode > 0 && parsedMinimumCode > 0 && parsedMinimumCode <= parsedVersionCode

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Release management", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Choose the Live or Test release feed. Both channels update the same CastDoo app package.", color = Color(0xFFA1A1AA), fontSize = 12.sp, lineHeight = 18.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = selectedTrack == "stable", onClick = { selectedTrack = "stable" }, label = { Text("Stable · Live") })
            FilterChip(selected = selectedTrack == "beta", onClick = { selectedTrack = "beta" }, label = { Text("Beta · Test") })
        }
        Text(currentRelease, color = Color(0xFF28765D), fontSize = 12.sp)
        OutlinedTextField(versionName, { versionName = it }, label = { Text("Version name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(versionCode, { versionCode = it }, label = { Text("Version code from APK build") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(minimumVersionCode, { minimumVersionCode = it }, label = { Text("Minimum supported build") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(updateUrl, { updateUrl = it }, label = { Text("APK HTTPS download URL") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Text("Update type", color = Color(0xFFA1A1AA), fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = updateType == "major", onClick = { updateType = "major" }, label = { Text("Major · Mandatory") })
            FilterChip(selected = updateType == "mini", onClick = { updateType = "mini" }, label = { Text("Mini · Optional") })
        }
        OutlinedTextField(notes, { notes = it }, label = { Text("Release notes") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
        Button(
            enabled = !loadingRelease && !publishing && validReleaseNumbers && updateUrl.startsWith("https://") && versionName.isNotBlank(),
            onClick = {
                publishing = true
                val json = JSONObject()
                    .put("versionCode", parsedVersionCode ?: 1)
                    .put("minimumVersionCode", parsedMinimumCode ?: 1)
                    .put("versionName", versionName.trim())
                    .put("updateUrl", updateUrl.trim())
                    .put("releaseNotes", notes.trim())
                    .put("updateType", updateType)
                    .put("forceUpdate", updateType == "major")
                val publishingTrack = selectedTrack
                versionRequest(token, "POST", "/api/releases/$publishingTrack", json) { ok, data ->
                    resultText = if (ok) "Published successfully · build ${data.optInt("versionCode")}" else data.optString("error", "Publish failed")
                    if (ok) currentRelease = "Published ${publishingTrack.uppercase()}: ${data.optString("versionName")} · build ${data.optInt("versionCode")} · minimum ${data.optInt("minimumVersionCode")}"
                    publishing = false
                }
            }, modifier = Modifier.fillMaxWidth()
        ) { Text(if (publishing) "Publishing…" else "Publish ${selectedTrack.uppercase()} release") }
        if (resultText.isNotBlank()) Text(resultText, color = if (resultText.startsWith("Published successfully")) Color(0xFF28765D) else Color(0xFFB34E5A), fontSize = 14.sp)

        Spacer(Modifier.height(18.dp))
        Divider(color = Color(0xFF263445))
        Text("Admin app version lock", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(adminReleaseStatus, color = Color(0xFF28765D), fontSize = 12.sp)
        OutlinedTextField(adminMinimumVersion, { adminMinimumVersion = it }, label = { Text("Admin minimum supported build") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(adminUpdateUrl, { adminUpdateUrl = it }, label = { Text("Latest Admin APK HTTPS URL") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Text("Admin update type", color = Color(0xFFA1A1AA), fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = adminUpdateType == "major", onClick = { adminUpdateType = "major" }, label = { Text("Major update") })
            FilterChip(selected = adminUpdateType == "mini", onClick = { adminUpdateType = "mini" }, label = { Text("Mini update") })
        }
        val adminMinimum = adminMinimumVersion.toIntOrNull()
        Button(
            enabled = !publishingAdminPolicy && adminMinimum != null && adminMinimum > 0 &&
                adminMinimum <= BuildConfig.VERSION_CODE && adminUpdateUrl.startsWith("https://"),
            onClick = {
                publishingAdminPolicy = true
                val currentAdminCode = BuildConfig.VERSION_CODE
                val json = JSONObject()
                    .put("versionCode", currentAdminCode)
                    .put("minimumVersionCode", adminMinimum ?: 1)
                    .put("versionName", "Admin build $currentAdminCode")
                    .put("updateUrl", adminUpdateUrl.trim())
                    .put("releaseNotes", "CastDoo Admin app update")
                    .put("updateType", adminUpdateType)
                    .put("forceUpdate", adminUpdateType == "major")
                versionRequest(token, "POST", "/api/releases/admin", json) { ok, data ->
                    adminReleaseStatus = if (ok) "Admin policy published · minimum build ${data.optInt("minimumVersionCode")}" else data.optString("error", "Admin policy publish failed")
                    publishingAdminPolicy = false
                }
            }, modifier = Modifier.fillMaxWidth()
        ) { Text(if (publishingAdminPolicy) "Publishing…" else "Publish Admin version policy") }
    }
}


@Composable
private fun AdminBrandMark() {
    Box(
        Modifier.size(46.dp).background(Color(0xFF142C3C), RoundedCornerShape(15.dp)),
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        Text("C", color = Color(0xFF7865C9), fontSize = 31.sp, fontWeight = FontWeight.Black)
        Box(
            Modifier.size(9.dp).background(Color(0xFF28765D), RoundedCornerShape(50))
                .align(androidx.compose.ui.Alignment.BottomEnd)
        )
    }
}

@Composable
private fun AdminAnalytics(token: String) {
    var summary by remember { mutableStateOf(JSONObject()) }
    var trends by remember { mutableStateOf(JSONObject()) }
    var status by remember { mutableStateOf("Loading analytics…") }
    var range by remember { mutableStateOf("7d") }
    var platform by remember { mutableStateOf("all") }
    var provider by remember { mutableStateOf("all") }
    var releaseTrack by remember { mutableStateOf("all") }
    var appVersion by remember { mutableStateOf("all") }
    var screen by remember { mutableStateOf("all") }
    var feature by remember { mutableStateOf("all") }
    var metric by remember { mutableStateOf("activeUsers") }
    var selectedIndex by remember(range, platform, provider, releaseTrack, appVersion, screen, feature, metric) { mutableIntStateOf(-1) }

    val metricOptions = listOf(
        "newUsers" to "First-seen users",
        "activeUsers" to "Daily active users",
        "sessions" to "Opt-in sessions",
        "activeMinutes" to "Foreground minutes",
        "screenViews" to "Screen views",
        "featureUses" to "Feature uses",
        "streamStarts" to "Stream starts",
        "streamMinutes" to "Streaming minutes",
        "recordingStarts" to "Recording starts",
        "recordingMinutes" to "Recording minutes",
        "partyJoins" to "Party joins",
        "partyHosts" to "Party hosts",
        "chatMessages" to "Chat messages",
        "supportReports" to "Support reports",
        "pushSent" to "Push sent",
        "pushFailed" to "Push failed",
        "apiErrors" to "API errors"
    )

    LaunchedEffect(token, range, platform, provider, releaseTrack, appVersion, screen, feature) {
        while (true) {
            adminRequest(token, "GET", "/api/analytics/summary", JSONObject()) { ok, data ->
                if (ok) summary = data
            }
            val filters = listOf(
                "range" to range, "platform" to platform, "provider" to provider,
                "releaseTrack" to releaseTrack, "appVersion" to appVersion,
                "screen" to screen, "feature" to feature
            )
            val query = filters.joinToString("&") {
                it.first + "=" + java.net.URLEncoder.encode(it.second, "UTF-8")
            }
            adminRequest(token, "GET", "/api/analytics/trends?" + query, JSONObject()) { ok, data ->
                if (ok) {
                    trends = data
                    status = "Live · " + data.optInt("days", 7) + " days · " +
                        java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
                } else status = data.optString("error", "Analytics unavailable")
            }
            delay(60_000)
        }
    }

    val totals = trends.optJSONObject("totals") ?: JSONObject()
    val series = trends.optJSONArray("series") ?: org.json.JSONArray()
    val dimensions = trends.optJSONObject("dimensions") ?: JSONObject()
    fun dimension(name: String, fallback: List<String> = emptyList()): List<Pair<String, String>> {
        val values = dimensions.optJSONArray(name)
        val result = (0 until (values?.length() ?: 0)).mapNotNull { values?.optString(it)?.takeIf { value -> value.isNotBlank() } }
        return (result.ifEmpty { fallback }).distinct().map { it to it }
    }
    val selectedMetricLabel = metricOptions.firstOrNull { it.first == metric }?.second ?: "Daily active users"

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Product analytics", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(status, color = Color(0xFFA1A1AA), fontSize = 12.sp)
            }
            Text("17 metrics", color = Color(0xFF7865C9), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }

        Surface(color = Color(0xFF181818), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("DATE RANGE", color = Color(0xFFA1A1AA), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("7d" to "7 days", "30d" to "30 days", "90d" to "90 days").forEach { (key, label) ->
                        FilterChip(selected = range == key, onClick = { range = key }, label = { Text(label) })
                    }
                }
                Text("FILTER DIMENSIONS", color = Color(0xFFA1A1AA), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnalyticsFilterDropdown("Platform", platform, dimension("platforms", listOf("android"))) { platform = it }
                    AnalyticsFilterDropdown("Provider", provider, dimension("providers", listOf("firebase", "supabase"))) { provider = it }
                    AnalyticsFilterDropdown("Track", releaseTrack, dimension("releaseTracks")) { releaseTrack = it }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnalyticsFilterDropdown("Version", appVersion, dimension("appVersions")) { appVersion = it }
                    AnalyticsFilterDropdown("Screen", screen, dimension("screens")) { screen = it }
                    AnalyticsFilterDropdown("Feature", feature, dimension("features")) { feature = it }
                }
                Text("Built for hundreds of combinations as app versions, screens and features accumulate across 17 metrics and 3 date ranges. Screen and feature filters apply to detailed usage events.", color = Color(0xFFA1A1AA), fontSize = 12.sp, lineHeight = 16.sp)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("First-seen users", totals.optInt("firstSeenUsers").toString(), Modifier.weight(1f))
            MetricTile("Active users", totals.optInt("activeUsers").toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Repeat active", if (totals.isNull("retentionPercent")) "—" else totals.optString("retentionPercent") + "%", Modifier.weight(1f))
            MetricTile("Opt-in sessions", totals.optInt("optInSessions").toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Foreground min", totals.optInt("activeMinutes").toString(), Modifier.weight(1f))
            MetricTile("Avg session min", if (totals.isNull("averageSessionMinutes")) "—" else totals.optString("averageSessionMinutes"), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Stream min", totals.optInt("streamMinutes").toString(), Modifier.weight(1f))
            MetricTile("Recording min", totals.optInt("recordingMinutes").toString(), Modifier.weight(1f))
        }

        TrendGraphCard("New users · first observed", series, "newUsers", selectedIndex) { selectedIndex = it }
        TrendGraphCard("Daily active users", series, "activeUsers", selectedIndex) { selectedIndex = it }

        Surface(color = Color(0xFF181818), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("USAGE GRAPH", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                AnalyticsFilterDropdown("Metric", metric, metricOptions) { metric = it }
                TrendGraphCard(selectedMetricLabel, series, metric, selectedIndex) { selectedIndex = it }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Stream starts", totals.optInt("streamStarts").toString(), Modifier.weight(1f))
            MetricTile("Recording starts", totals.optInt("recordingStarts").toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Party joins", totals.optInt("partyJoins").toString(), Modifier.weight(1f))
            MetricTile("Party hosts", totals.optInt("partyHosts").toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Screen views", totals.optInt("screenViews").toString(), Modifier.weight(1f))
            MetricTile("Feature uses", totals.optInt("featureUses").toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Chat actions", totals.optInt("chatMessages").toString(), Modifier.weight(1f))
            MetricTile("API errors", totals.optInt("apiErrors").toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Support reports", totals.optInt("supportReports").toString(), Modifier.weight(1f))
            MetricTile("Push sent", totals.optInt("pushSent").toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Registered users", summary.optInt("totalUsers").toString(), Modifier.weight(1f))
            MetricTile("Active 24h", summary.optInt("activeUsers24h").toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Push sent 24h", summary.optInt("pushSent24h").toString(), Modifier.weight(1f))
            MetricTile("Push failed 24h", summary.optInt("pushFailed24h").toString(), Modifier.weight(1f))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AnalyticsBreakdown("TOP SCREENS", trends.optJSONArray("topScreens"), "screen", Modifier.weight(1f))
            AnalyticsBreakdown("TOP FEATURES", trends.optJSONArray("topFeatures"), "feature", Modifier.weight(1f))
        }
        AnalyticsBreakdown("EVENT TYPES", trends.optJSONArray("eventTypes"), "type")
        AdminCard(
            "Data definitions",
            "First-seen users are accounts first observed by CastDoo telemetry, not verified signup dates. Active users use authenticated session pings. Detailed feature, screen and duration metrics include only users who explicitly enabled optional analytics in Settings."
        )
    }
}

@Composable
private fun AnalyticsFilterDropdown(
    label: String,
    selected: String,
    options: List<Pair<String, String>>,
    onSelected: (String) -> Unit
) {
    var expanded by remember(label, selected, options) { mutableStateOf(false) }
    val display = options.firstOrNull { it.first == selected }?.second ?: if (selected == "all") "All" else selected
    Box {
        FilterChip(selected = selected != "all", onClick = { expanded = true }, label = { Text(label + ": " + display) })
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("All") }, onClick = { onSelected("all"); expanded = false })
            options.filter { it.first != "all" }.forEach { option ->
                DropdownMenuItem(text = { Text(option.second) }, onClick = { onSelected(option.first); expanded = false })
            }
        }
    }
}

@Composable
private fun TrendGraphCard(
    title: String,
    rows: org.json.JSONArray,
    key: String,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    val values = (0 until rows.length()).map { rows.optJSONObject(it)?.optDouble(key, 0.0)?.toFloat() ?: 0f }
    val safeIndex = if (selected in values.indices) selected else values.lastIndex
    val selectedRow = rows.optJSONObject(safeIndex)
    val selectedDate = selectedRow?.optString("date", "—") ?: "No data yet"
    val selectedValue = selectedRow?.optDouble(key, 0.0) ?: 0.0
    Surface(color = Color(0xFF181818), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(selectedDate + " · " + selectedValue.toInt().toString(), color = Color(0xFFA1A1AA), fontSize = 12.sp)
            if (values.isNotEmpty()) InteractiveActivityGraph(values, selected, onSelect)
            else Text("Waiting for telemetry. Signed-in sessions will populate account metrics; detailed usage needs opt-in.", color = Color(0xFFA1A1AA), fontSize = 12.sp)
            if (values.size > 1) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(rows.optJSONObject(0)?.optString("date", "")?.takeLast(5).orEmpty(), color = Color(0xFFA1A1AA), fontSize = 12.sp)
                    Text(rows.optJSONObject(rows.length() - 1)?.optString("date", "")?.takeLast(5).orEmpty(), color = Color(0xFFA1A1AA), fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun AnalyticsBreakdown(title: String, rows: org.json.JSONArray?, key: String, modifier: Modifier = Modifier) {
    Surface(color = Color(0xFF181818), shape = RoundedCornerShape(16.dp), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            if (rows == null || rows.length() == 0) {
                Text("No events yet", color = Color(0xFFA1A1AA), fontSize = 12.sp)
            } else {
                for (index in 0 until minOf(rows.length(), 8)) {
                    val row = rows.optJSONObject(index) ?: continue
                    val name = row.optString(key, "unknown")
                    val count = row.optInt("count", 0)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(name, color = Color(0xFFA1A1AA), fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text(count.toString(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminInfrastructure(token: String) {
    var data by remember { mutableStateOf(JSONObject()) }
    var status by remember { mutableStateOf("Loading provider metrics…") }
    var range by remember { mutableStateOf("24h") }
    LaunchedEffect(token, range) {
        while (true) {
            adminRequest(token, "GET", "/api/admin/infrastructure/metrics?range=" + range, JSONObject()) { ok, result ->
                if (ok) {
                    data = result
                    status = result.optString("status", "Provider metrics loaded") + " · " +
                        java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
                } else status = result.optString("error", "Infrastructure metrics unavailable")
            }
            delay(60_000)
        }
    }
    val metrics = data.optJSONObject("metrics") ?: JSONObject()
    val servers = data.optJSONArray("serverMetrics")
    val rows = (0 until (servers?.length() ?: 0)).mapNotNull { servers?.optJSONObject(it) }
    val renderCount = rows.count { it.optString("provider") == "render" }
    val cloudflareCount = rows.count { it.optString("provider") == "cloudflare" }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Infrastructure", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFFA1A1AA), fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("1h", "24h", "7d", "30d").forEach { value ->
                FilterChip(selected = range == value, onClick = { range = value }, label = { Text(value) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Render servers", renderCount.toString(), Modifier.weight(1f))
            MetricTile("Cloudflare workers", cloudflareCount.toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("CPU average", metricText(metrics, "cpuPercent", "%"), Modifier.weight(1f))
            MetricTile("RAM peak", metricText(metrics, "ramPercent", "%"), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Storage peak", metricText(metrics, "storagePercent", "%"), Modifier.weight(1f))
            MetricTile("Active rooms", metricText(metrics, "activeRooms"), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Requests · 5m", metricText(metrics, "requests5m"), Modifier.weight(1f))
            MetricTile("Errors · 5m", metricText(metrics, "errors5m"), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("P95 latency", metricText(metrics, "latencyP95Ms", " ms"), Modifier.weight(1f))
            MetricTile("Error rate", metricText(metrics, "errorRatePercent", "%"), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Requests today", metricText(metrics, "dailyApiRequests"), Modifier.weight(1f))
            MetricTile("Daily request limit", metricText(metrics, "dailyApiRequestLimit"), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Daily errors", metricText(metrics, "dailyApiErrors"), Modifier.weight(1f))
            MetricTile("Polls / minute", metricText(metrics, "pollsPerMinute"), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Network · 5m", formatBytesMetric(metrics.optDouble("streamBytes5m", Double.NaN)), Modifier.weight(1f))
            MetricTile("Unassigned requests", metricText(metrics, "dailyUnassignedRequests"), Modifier.weight(1f))
        }
        ProviderBreakdown(data.optJSONArray("providers"))

        Text("Server fleet · " + rows.size + " registered servers", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        rows.forEach { server ->
            val latest = server.optJSONObject("latest")
            val series = server.optJSONArray("series") ?: org.json.JSONArray()
            Surface(color = Color(0xFF181818), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(server.optString("name", server.optString("id", "Server")), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text(server.optString("provider", "unknown").uppercase() + " · " + server.optString("role", "service") + " · " + server.optString("account_slot", "default"), color = Color(0xFFA1A1AA), fontSize = 12.sp)
                        }
                        Text(server.optString("dailyRequestStatus", "telemetry pending"), color = if (server.optString("dailyRequestStatus") == "live") Color(0xFF28765D) else Color(0xFFA1A1AA), fontSize = 12.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile("CPU", metricText(latest, "cpu_percent", "%"), Modifier.weight(1f))
                        MetricTile("Memory", metricText(latest, "memory_percent", "%"), Modifier.weight(1f))
                        MetricTile("Disk", metricText(latest, "disk_percent", "%"), Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile("Requests/day", metricText(server, "dailyRequests"), Modifier.weight(1f))
                        MetricTile("Errors/day", metricText(server, "dailyErrors"), Modifier.weight(1f))
                        MetricTile("P95", metricText(latest, "latency_p95_ms", " ms"), Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile("Active rooms", metricText(latest, "active_rooms"), Modifier.weight(1f))
                        MetricTile("Connected", metricText(latest, "connected_members"), Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MiniMetricChart("CPU history", series, "cpu_percent", Modifier.weight(1f))
                        MiniMetricChart("Memory history", series, "memory_percent", Modifier.weight(1f))
                    }
                    if (latest == null || series.length() == 0) {
                        Text("No provider sample recorded for this range yet. Metrics will appear when the provider reports them.", color = Color(0xFFA1A1AA), fontSize = 12.sp)
                    }
                }
            }
        }
        if (rows.isEmpty()) AdminCard("Waiting for provider telemetry", "The server registry is available, but no provider metric samples have been returned for this range yet.")
    }
}

@Composable
private fun ProviderBreakdown(rows: org.json.JSONArray?) {
    if (rows == null || rows.length() == 0) return
    Surface(color = Color(0xFF181818), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("PROVIDER TOTALS", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(row.optString("provider", "unknown").uppercase(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text("P95 " + metricText(row, "latencyP95Ms", " ms"), color = Color(0xFFA1A1AA), fontSize = 12.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(metricText(row, "requests") + " requests", color = Color.White, fontSize = 12.sp)
                        Text(metricText(row, "errors") + " errors", color = Color(0xFFA1A1AA), fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

private fun formatBytesMetric(bytes: Double): String {
    if (!bytes.isFinite() || bytes < 0.0) return "—"
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return String.format(java.util.Locale.US, if (index == 0) "%.0f %s" else "%.1f %s", value, units[index])
}

private fun metricText(source: JSONObject?, key: String, suffix: String = ""): String {
    if (source == null || source.isNull(key)) return "—"
    val value = source.optDouble(key, Double.NaN)
    if (!value.isFinite() || value < 0.0) return "—"
    val display = if (value >= 1000.0 && suffix.isEmpty()) java.text.NumberFormat.getIntegerInstance().format(value.toLong())
        else if (value % 1.0 == 0.0) value.toLong().toString()
        else String.format(java.util.Locale.US, "%.1f", value)
    return display + suffix
}

@Composable
private fun MiniMetricChart(title: String, rows: org.json.JSONArray, key: String, modifier: Modifier = Modifier) {
    val values = (0 until rows.length()).mapNotNull { index ->
        val value = rows.optJSONObject(index)?.optDouble(key, Double.NaN) ?: Double.NaN
        if (value.isFinite() && value >= 0.0) value.toFloat() else null
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = Color(0xFFA1A1AA), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        if (values.isNotEmpty()) InteractiveActivityGraph(values, -1) {}
        else Text("No samples", color = Color(0xFFA1A1AA), fontSize = 12.sp)
    }
}

@Composable
private fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, color = Color(0xFF1F1F1F), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, color = Color(0xFFA1A1AA), fontSize = 12.sp)
            Text(value, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun InteractiveActivityGraph(values: List<Float>, selected: Int, onSelect: (Int) -> Unit) {
    val maxValue = (values.maxOrNull() ?: 1f).coerceAtLeast(1f)
    Canvas(
        Modifier.fillMaxWidth().height(156.dp).pointerInput(values) {
            detectTapGestures { point ->
                if (values.isNotEmpty() && size.width > 0) {
                    onSelect((point.x / size.width * values.size).toInt().coerceIn(values.indices))
                }
            }
        }
    ) {
        val left = 8f
        val right = size.width - 8f
        val top = 12f
        val bottom = size.height - 14f
        repeat(4) { row ->
            val y = top + (bottom - top) * row / 3f
            drawLine(Color(0xFF313131), Offset(left, y), Offset(right, y), 1f)
        }
        val points = values.mapIndexed { index, value ->
            Offset(
                left + (right - left) * (if (values.size <= 1) 0f else index.toFloat() / (values.size - 1)),
                bottom - (bottom - top) * (value / maxValue).coerceIn(0f, 1f)
            )
        }
        for (index in 1 until points.size) drawLine(Color(0xFF7865C9), points[index - 1], points[index], 3f)
        if (selected in points.indices) {
            drawLine(Color(0xFF7865C9), Offset(points[selected].x, top), Offset(points[selected].x, bottom), 2f)
            drawCircle(Color(0xFF7865C9), 6f, points[selected])
        } else if (points.isNotEmpty()) {
            drawCircle(Color(0xFF7865C9), 5f, points.last())
        }
    }
}

@Composable
private fun AdminLiveRooms(token: String) {
    var data by remember { mutableStateOf(JSONObject()) }
    var status by remember { mutableStateOf("Checking Party servers…") }
    var loading by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<Triple<String, String, String>?>(null) }

    fun refresh() {
        if (loading) return
        loading = true
        adminRequest(token, "GET", "/api/admin/operations/rooms", JSONObject()) { ok, result ->
            loading = false
            if (ok) {
                data = result
                status = (result.optJSONArray("rooms")?.length() ?: 0).toString() +
                    " live room(s) · refreshed " +
                    java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
            } else status = result.optString("error", "Live room service unavailable")
        }
    }

    LaunchedEffect(token) {
        while (true) {
            refresh()
            delay(30_000)
        }
    }

    val servers = data.optJSONArray("servers")
    val rooms = data.optJSONArray("rooms")
    val canManage = data.optBoolean("canManage", false)
    val roomCount = rooms?.length() ?: 0

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Live rooms", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(status, color = Color(0xFFA1A1AA), fontSize = 12.sp)
            }
            OutlinedButton(onClick = { refresh() }, enabled = !loading) { Text(if (loading) "Loading…" else "Refresh") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Active rooms", roomCount.toString(), Modifier.weight(1f))
            MetricTile("Servers online", data.optInt("availableServers").toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Servers unavailable", data.optInt("unavailableServers").toString(), Modifier.weight(1f))
            MetricTile("Controls", if (canManage) "Enabled" else "Read only", Modifier.weight(1f))
        }
        if (!canManage) {
            Text("Room actions are read-only for this admin role.", color = Color(0xFFA1A1AA), fontSize = 12.sp)
        }
        for (index in 0 until (servers?.length() ?: 0)) {
            val server = servers?.optJSONObject(index) ?: continue
            val serverId = server.optString("serverId")
            val serverRooms = server.optJSONArray("rooms")
            val available = server.optBoolean("available", false)
            Surface(color = Color(0xFF181818), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(server.optString("serverName", serverId), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text(server.optString("provider", "unknown").uppercase() + " · " + serverId, color = Color(0xFFA1A1AA), fontSize = 12.sp)
                        }
                        Text(if (available) "ONLINE" else "UNAVAILABLE", color = if (available) Color(0xFF28765D) else Color(0xFFB34E5A), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    if (!available) {
                        val error = server.optString("error", "Server unavailable")
                        Text(error, color = Color(0xFFB34E5A), fontSize = 12.sp)
                        if (server.optInt("status", 0) == 401 || error.contains("401")) {
                            Text("Fix: set CASTDOO_ADMIN_CONTROL_TOKEN on this Worker to exactly match CASTDOO_ADMIN_CONTROL_TOKEN on the Render Admin API.", color = Color(0xFFA1A1AA), fontSize = 12.sp, lineHeight = 16.sp)
                        }
                    } else if (serverRooms == null || serverRooms.length() == 0) {
                        Text("No active rooms reported by this server.", color = Color(0xFFA1A1AA), fontSize = 12.sp)
                    } else {
                        for (roomIndex in 0 until serverRooms.length()) {
                            val room = serverRooms.optJSONObject(roomIndex) ?: continue
                            val roomId = room.optString("roomId", room.optString("id", ""))
                            val members = room.optJSONArray("members")?.length()
                                ?: room.optJSONObject("members")?.length()
                                ?: room.optInt("memberCount", 0)
                            val host = room.optString("hostName", room.optString("host", "Host unavailable"))
                            val game = room.optString("gameName", room.optString("game", "Party room"))
                            val validRoomId = roomId.matches(Regex("[0-9]{5,6}"))
                            Divider(color = Color(0xFF313131))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(game + " · " + roomId, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text(host + " · " + members + " member(s) · " + room.optString("visibility", "room"), color = Color(0xFFA1A1AA), fontSize = 12.sp)
                                }
                                if (canManage && validRoomId) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        OutlinedButton(onClick = { pendingAction = Triple("stop", serverId, roomId) }) { Text("Stop") }
                                        TextButton(onClick = { pendingAction = Triple("delete", serverId, roomId) }) { Text("Delete", color = Color(0xFFB34E5A)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (servers == null || servers.length() == 0) {
            AdminCard("No Party servers registered", "Check the CastDoo infrastructure server registry. The Live Rooms page reads the same registered server list.")
        }
    }

    pendingAction?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingAction = null },
            title = { Text(if (action.first == "delete") "Delete room?" else "Stop room?") },
            text = { Text("This will " + action.first + " room " + action.third + " on server " + action.second + ".") },
            confirmButton = {
                TextButton(onClick = {
                    pendingAction = null
                    status = "Sending " + action.first + " command…"
                    adminRequest(token, "POST", "/api/admin/operations/rooms/" + action.second + "/" + action.third + "/" + action.first, JSONObject()) { ok, result ->
                        status = if (ok) "Room " + action.third + " " + action.first + " command accepted" else result.optString("error", "Room action failed")
                        refresh()
                    }
                }) { Text("Confirm") }
            },
            dismissButton = { TextButton(onClick = { pendingAction = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun AdminDevices(token: String) {
    var rows by remember { mutableStateOf(emptyList<JSONObject>()) }
    var status by remember { mutableStateOf("Loading registered devices…") }
    var pushSetup by remember { mutableStateOf("Checking Firebase push configuration…") }
    LaunchedEffect(token) {
        while (true) {
            adminRequest(token, "GET", "/api/admin/devices", JSONObject()) { ok, data ->
                if (ok) {
                    val array = data.optJSONArray("devices")
                    rows = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }
                    status = "${rows.size} device record(s) · refreshed " + java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
                } else status = data.optString("error", "Device list unavailable")
            }
            adminRequest(token, "GET", "/api/push/status", JSONObject()) { ok, data ->
                if (ok) {
                    pushSetup = if (data.optBoolean("firebaseAdminConfigured")) {
                        "Firebase Admin ready · FCM devices: ${data.optInt("fcmDevices", 0)} · Web Push: ${data.optInt("unifiedPushDevices", 0)}"
                    } else {
                        "Firebase Admin NOT CONFIGURED on Render · FCM registration and delivery will fail until service-account JSON is added."
                    }
                } else pushSetup = data.optString("error", "Push configuration status unavailable")
            }
            delay(20_000)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Registered devices", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFFA1A1AA), fontSize = 12.sp)
        Text(pushSetup, color = if (pushSetup.contains("NOT CONFIGURED")) Color(0xFFFFC56B) else Color(0xFF28765D), fontSize = 12.sp)
        rows.forEach { row ->
            AdminCard(
                row.optString("platform", "Android").uppercase() + " · " + if (row.optBoolean("enabled")) "Enabled" else "Disabled",
                "User ${row.optString("uid", "—").take(12)} · ${row.optString("transport", "UnifiedPush")} · Updated ${row.optString("updatedAt", "—")}"
            )
        }
        if (rows.isEmpty()) Text("No device token has reached the server yet. Open the signed-in CastDoo app with internet and Firebase Cloud Messaging enabled. This list refreshes every 20 seconds.", color = Color(0xFFFFC56B), fontSize = 12.sp)
    }
}

@Composable
private fun AdminReports(token: String) {
    var rows by remember { mutableStateOf(emptyList<JSONObject>()) }
    var status by remember { mutableStateOf("Loading reports…") }
    LaunchedEffect(token) {
        while (true) {
            adminRequest(token, "GET", "/api/admin/reports", JSONObject()) { ok, data ->
                if (ok) {
                    val array = data.optJSONArray("reports")
                    rows = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }
                    status = "${rows.size} report(s) · refreshed " + java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
                } else status = data.optString("error", "Report inbox unavailable")
            }
            delay(30_000)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Support reports", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFFA1A1AA), fontSize = 12.sp)
        if (rows.isEmpty()) {
            AdminCard("No reports yet", "User submitted problem reports will appear here. No GitHub account or public issue tracker is exposed in the app.")
        } else rows.forEach { row ->
            val created = row.optString("createdAt", "")
            AdminCard(
                row.optString("category", "General").uppercase() + " · " + row.optString("status", "open").uppercase(),
                row.optString("description", "No description") + "\n\nUser: " + row.optString("email", row.optString("uid", "—")) + "\nReceived: " + created
            )
        }
    }
}

@Composable
private fun AdminCampaigns(token: String) {
    var rows by remember { mutableStateOf(emptyList<JSONObject>()) }
    var status by remember { mutableStateOf("Loading campaigns…") }
    LaunchedEffect(token) {
        adminRequest(token, "GET", "/api/admin/campaigns", JSONObject()) { ok, data ->
            if (ok) {
                val array = data.optJSONArray("campaigns")
                rows = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }
                status = "${rows.size} recent campaign(s)"
            } else status = data.optString("error", "Campaign history unavailable")
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Push campaigns", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFFA1A1AA), fontSize = 12.sp)
        rows.forEach { row ->
            AdminCard(
                row.optString("title", "Notification"),
                "${row.optString("status", "—")} · sent ${row.optInt("sent", 0)} · failed ${row.optInt("failed", 0)} · devices ${row.optInt("deviceCount", 0)}"
            )
        }
    }
}

@Composable
private fun AdminAudit(token: String) {
    var rows by remember { mutableStateOf(emptyList<JSONObject>()) }
    var status by remember { mutableStateOf("Loading audit log…") }
    LaunchedEffect(token) {
        adminRequest(token, "GET", "/api/admin/audit", JSONObject()) { ok, data ->
            if (ok) {
                val array = data.optJSONArray("entries")
                rows = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }
                status = "${rows.size} recent audit event(s)"
            } else status = data.optString("error", "Audit log unavailable")
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Admin audit log", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFFA1A1AA), fontSize = 12.sp)
        rows.forEach { row ->
            AdminCard(row.optString("action", "Action"), "${row.optString("track", "")} · ${row.optString("campaignId", "")} · ${row.optString("createdAt", "—")}")
        }
    }
}


private fun versionRequest(token: String, method: String, path: String, payload: JSONObject, done: (Boolean, JSONObject) -> Unit) {
    Thread {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(VERSION_API + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method; connectTimeout = 15000; readTimeout = 20000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                doOutput = method != "GET"
            }
            if (method != "GET") connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val contentType = connection.contentType ?: "unknown content type"
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val data = runCatching { JSONObject(responseText) }.getOrElse {
                val preview = responseText.replace(Regex("\\s+"), " ").take(240)
                JSONObject().put("error", "Version API HTTP $code ($contentType)" + if (preview.isNotBlank()) ": $preview" else "")
            }
            Handler(Looper.getMainLooper()).post { done(code in 200..299, data) }
        } catch (error: Exception) {
            Handler(Looper.getMainLooper()).post { done(false, JSONObject().put("error", error.message ?: "Network request failed")) }
        } finally { connection?.disconnect() }
    }.start()
}

private fun pairAdminDevice(code: String, done: (Boolean, JSONObject) -> Unit) {
    Thread {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL("$ADMIN_API/api/admin/pair").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; connectTimeout = 20000; readTimeout = 60000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json"); doOutput = true
            }
            val payload = JSONObject().put("code", code).put("label", "CastDoo Admin Android")
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: "{}"
            val data = runCatching { JSONObject(text) }.getOrElse { JSONObject().put("error", "Pairing server returned HTTP $status (${connection.contentType ?: "unknown content type"}). Please retry.") }
            Handler(Looper.getMainLooper()).post { done(status in 200..299, data) }
        } catch (error: Exception) {
            Handler(Looper.getMainLooper()).post { done(false, JSONObject().put("error", error.message ?: "Network request failed")) }
        } finally { connection?.disconnect() }
    }.start()
}

private fun adminRequest(token: String, method: String, path: String, payload: JSONObject, done: (Boolean, JSONObject) -> Unit) {
    Thread {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(ADMIN_API + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method; connectTimeout = 15000; readTimeout = 20000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "application/json")
                doOutput = method != "GET"
            }
            if (method != "GET") connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: "{}"
            val data = runCatching { JSONObject(text) }.getOrElse { JSONObject().put("error", "Invalid server response") }
            Handler(Looper.getMainLooper()).post { done(code in 200..299, data) }
        } catch (error: Exception) {
            Handler(Looper.getMainLooper()).post { done(false, JSONObject().put("error", error.message ?: "Network request failed")) }
        } finally { connection?.disconnect() }
    }.start()
}

private const val TESTING_ANALYTICS_API = "https://castdoo-testing-analytics.mranit66.workers.dev"

private fun testingRequest(token: String, method: String, path: String, payload: JSONObject, done: (Boolean, JSONObject) -> Unit) {
    Thread {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(TESTING_ANALYTICS_API + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15000
                readTimeout = 25000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json")
                if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer " + token)
                doOutput = method != "GET"
            }
            if (method != "GET") connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val statusCode = connection.responseCode
            val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val data = runCatching { JSONObject(raw) }.getOrElse { JSONObject().put("error", "Invalid analytics response") }
            Handler(Looper.getMainLooper()).post { done(statusCode in 200..299, data) }
        } catch (error: Exception) {
            Handler(Looper.getMainLooper()).post { done(false, JSONObject().put("error", error.message ?: "Cloudflare analytics unavailable")) }
        } finally { connection?.disconnect() }
    }.start()
}

@Composable
private fun TestingAnalytics(savedToken: String, saveToken: (String) -> Unit) {
    var token by remember { mutableStateOf(savedToken) }
    var pairingCode by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Cloudflare D1 · persistent testing history") }
    var pairing by remember { mutableStateOf(false) }
    var overview by remember { mutableStateOf(JSONObject()) }
    var users by remember { mutableStateOf(emptyList<JSONObject>()) }
    var selectedUser by remember { mutableStateOf("") }
    var selectedDay by remember { mutableIntStateOf(1) }
    var detail by remember { mutableStateOf(JSONObject()) }
    var showLogs by remember { mutableStateOf(false) }

    fun loadUsers(activeToken: String) {
        testingRequest(activeToken, "GET", "/admin/overview?days=20", JSONObject()) { ok, data ->
            if (ok) overview = data else status = data.optString("error", "Overview unavailable")
        }
        testingRequest(activeToken, "GET", "/admin/users?days=20", JSONObject()) { ok, data ->
            if (ok) {
                val array = data.optJSONArray("users")
                users = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }
                status = "Cloudflare D1 · ${users.size} tester records · 20-day history"
            } else status = data.optString("error", "Tester list unavailable")
        }
    }

    fun loadTesterDetail(activeToken: String, userId: String) {
        testingRequest(activeToken, "GET", "/admin/users/" + java.net.URLEncoder.encode(userId, "UTF-8"), JSONObject()) { ok, data ->
            if (ok && selectedUser == userId) detail = data
            else if (!ok && selectedUser == userId) status = data.optString("error", "Could not load tester history")
        }
    }

    fun openTester(userId: String, day: Int) {
        selectedUser = userId
        selectedDay = day.coerceIn(1, 20)
        detail = JSONObject()
        loadTesterDetail(token, userId)
    }

    LaunchedEffect(token) {
        if (token.isNotBlank()) {
            while (true) {
                loadUsers(token)
                delay(30000)
            }
        }
    }

    LaunchedEffect(token, selectedUser) {
        if (token.isNotBlank() && selectedUser.isNotBlank()) {
            val userId = selectedUser
            while (true) {
                loadTesterDetail(token, userId)
                delay(15000)
            }
        }
    }

    val passColor = Color(0xFF176B45)
    val failColor = Color(0xFF7B3038)
    val workingColor = Color(0xFF245A91)
    val idleColor = Color(0xFF394553)
    fun stateColor(state: String): Color = when (state) {
        "PASS" -> passColor
        "FAIL" -> failColor
        "WORKING" -> workingColor
        else -> idleColor
    }
    fun stateMark(state: String): String = when (state) {
        "PASS" -> "✓"
        "FAIL" -> "×"
        "WORKING" -> "…"
        else -> "·"
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Testing Analytics", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Text("Unlimited testers · D1–D20 · Cloudflare D1 · 5 minutes foreground activity to pass · 15-minute daily log cap", color = Color(0xFFA1A1AA), fontSize = 12.sp)
        if (token.isBlank()) {
            Text("Sign in to the private testing dashboard. The password is exchanged for a short-lived read-only session token.", color = Color(0xFFA1A1AA), fontSize = 14.sp)
            OutlinedTextField(pairingCode, { pairingCode = it }, label = { Text("Private testing pairing code") }, modifier = Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation())
            Button(
                enabled = !pairing && pairingCode.isNotBlank(),
                onClick = {
                    pairing = true
                    testingRequest("", "POST", "/testing/login", JSONObject().put("password", pairingCode)) { ok, data ->
                        pairing = false
                        if (ok && data.optString("token").isNotBlank()) {
                            token = data.optString("token")
                            saveToken(token)
                            pairingCode = ""
                            status = "Private testing dashboard connected"
                        } else status = data.optString("error", "Testing login failed")
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (pairing) "Connecting…" else "Connect Admin") }
            Text(status, color = Color(0xFFFFC56B), fontSize = 12.sp)
        } else {
            Text(status, color = Color(0xFF28765D), fontSize = 12.sp)
            if (selectedUser.isNotBlank()) {
                val user = detail.optJSONObject("user")
                val daily = detail.optJSONArray("daily")
                val dailyRows = (0 until (daily?.length() ?: 0)).mapNotNull { daily?.optJSONObject(it) }
                val events = detail.optJSONArray("events")
                val dayRow = dailyRows.firstOrNull { it.optString("day").take(10) == users.firstOrNull { u -> u.optString("userId") == selectedUser }?.optJSONArray("days")?.let { ds -> (0 until ds.length()).mapNotNull { ds.optJSONObject(it) }.firstOrNull { it.optInt("day") == selectedDay }?.optString("date") } }
                val selectedDayMeta = users.firstOrNull { it.optString("userId") == selectedUser }?.optJSONArray("days")
                val selectedMeta = (0 until (selectedDayMeta?.length() ?: 0)).mapNotNull { selectedDayMeta?.optJSONObject(it) }.firstOrNull { it.optInt("day") == selectedDay }
                val seconds = dayRow?.optInt("activeSeconds") ?: selectedMeta?.optInt("activeSeconds") ?: 0
                val dayState = selectedMeta?.optString("state").orEmpty().ifBlank {
                    if (seconds >= 300) "PASS" else if (selectedMeta?.optString("date").orEmpty() > java.time.LocalDate.now().toString() || (selectedMeta?.optString("date").orEmpty() == java.time.LocalDate.now().toString() && seconds == 0)) "NOT_STARTED" else if (selectedMeta?.optString("date").orEmpty() == java.time.LocalDate.now().toString()) "WORKING" else "FAIL"
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { selectedUser = ""; detail = JSONObject(); showLogs = false }) { Text("← All testers") }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { loadTesterDetail(token, selectedUser) }) { Text("Refresh") }
                        TextButton(onClick = { showLogs = true }, enabled = detail.has("events")) { Text("View logs") }
                    }
                }
                Text(user?.optString("username", "Tester") ?: "Tester", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(user?.optString("email", "Email unavailable") ?: "Email unavailable", color = Color(0xFFA1A1AA), fontSize = 12.sp)
                Text("D1–D20 status · Select a day to inspect its activity", color = Color(0xFFA1A1AA), fontSize = 12.sp)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..20).forEach { dayNumber ->
                        val metaArray = users.firstOrNull { it.optString("userId") == selectedUser }?.optJSONArray("days")
                        val meta = (0 until (metaArray?.length() ?: 0)).mapNotNull { metaArray?.optJSONObject(it) }.firstOrNull { it.optInt("day") == dayNumber }
                        val daySeconds = meta?.optInt("activeSeconds") ?: 0
                        val state = meta?.optString("state").orEmpty().ifBlank {
                            if (daySeconds >= 300) "PASS" else if (meta?.optString("date").orEmpty() > java.time.LocalDate.now().toString() || (meta?.optString("date").orEmpty() == java.time.LocalDate.now().toString() && daySeconds == 0)) "NOT_STARTED" else if (meta?.optString("date").orEmpty() == java.time.LocalDate.now().toString()) "WORKING" else "FAIL"
                        }
                        Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                            Box(
                                Modifier.width(42.dp).height(36.dp).background(stateColor(state), RoundedCornerShape(8.dp))
                                    .clickable { selectedDay = dayNumber },
                                contentAlignment = androidx.compose.ui.Alignment.Center
                            ) { Text(stateMark(state), color = Color.White, fontWeight = FontWeight.Bold) }
                            Text("D$dayNumber", color = if (selectedDay == dayNumber) Color(0xFF7865C9) else Color(0xFFA1A1AA), fontSize = 12.sp)
                        }
                    }
                }
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF181818)), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("D$selectedDay · ${selectedMeta?.optString("date", "Date unavailable")}", color = Color.White, fontWeight = FontWeight.Bold)
                        Text(
                            "${seconds / 60}m ${seconds % 60}s foreground · ${if (dayState == "PASS") "PASSED" else if (dayState == "WORKING") "IN PROGRESS" else if (dayState == "FAIL") "FAILED" else "NOT STARTED"}",
                            color = stateColor(dayState), fontWeight = FontWeight.Bold, fontSize = 14.sp
                        )
                        Text(
                            "Sessions ${dayRow?.optInt("sessions") ?: 0} · Streams ${dayRow?.optInt("streamStarts") ?: 0} · Recordings ${dayRow?.optInt("recordingStarts") ?: 0} · Chat ${dayRow?.optInt("chatMessages") ?: 0} · Party joins ${dayRow?.optInt("partyJoins") ?: 0} · Party hosts ${dayRow?.optInt("partyHosts") ?: 0} · Crashes ${dayRow?.optInt("crashes") ?: 0}",
                            color = Color(0xFFA1A1AA), fontSize = 12.sp
                        )
                        TextButton(onClick = { showLogs = true }) { Text("Open D$selectedDay activity logs") }
                    }
                }
                Text("Legend: green passed · red failed · blue working · grey not started", color = Color(0xFFA1A1AA), fontSize = 12.sp)
                if (showLogs) {
                    Dialog(onDismissRequest = { showLogs = false }) {
                        Card(Modifier.fillMaxWidth().heightIn(max = 560.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF111B27)), shape = RoundedCornerShape(18.dp)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("D$selectedDay activity logs", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                    TextButton(onClick = { showLogs = false }) { Text("Close") }
                                }
                                val selectedDate = selectedMeta?.optString("date").orEmpty()
                                val dayEvents = (0 until (events?.length() ?: 0)).mapNotNull { events?.optJSONObject(it) }
                                    .filter { it.optString("day").take(10) == selectedDate }
                                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    if (dayEvents.isEmpty()) Text("No event logs for this day.", color = Color(0xFFA1A1AA), fontSize = 14.sp)
                                    dayEvents.forEach { event ->
                                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2938)), shape = RoundedCornerShape(10.dp)) {
                                            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Text(event.optString("type", "event"), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                                Text(event.optString("occurredAt") + " · " + event.optInt("durationSeconds") + " sec", color = Color(0xFFA1A1AA), fontSize = 12.sp)
                                                Text(event.optString("metadata", "{}").take(240), color = Color(0xFFA1A1AA), fontSize = 12.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                val metrics = listOf(
                    "All users" to overview.optInt("totalUsers"),
                    "Passed testers" to overview.optInt("testersWithActivity"),
                    "Active today" to overview.optInt("activeToday"),
                    "Sessions" to overview.optInt("sessions"),
                    "Foreground minutes" to (overview.optLong("activeSeconds") / 60).toInt(),
                    "Streams / recordings" to (overview.optInt("streamStarts") + overview.optInt("recordingStarts"))
                )
                metrics.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { metric ->
                            Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color(0xFF181818)), shape = RoundedCornerShape(14.dp)) {
                                Column(Modifier.padding(13.dp)) {
                                    Text(metric.second.toString(), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                                    Text(metric.first, color = Color(0xFFA1A1AA), fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
                Text("All Testers · scroll horizontally for D1–D20", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Username", Modifier.width(142.dp), color = Color(0xFFA1A1AA), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text("Email", Modifier.width(190.dp), color = Color(0xFFA1A1AA), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    (1..20).forEach { Text("D$it", Modifier.width(42.dp), color = Color(0xFFA1A1AA), fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                }
                users.forEach { user ->
                    val userDays = user.optJSONArray("days")
                    val dayObjects = (0 until (userDays?.length() ?: 0)).mapNotNull { userDays?.optJSONObject(it) }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).background(Color(0xFF181818), RoundedCornerShape(10.dp)).padding(8.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Column(Modifier.width(142.dp)) {
                            Text(user.optString("username", "CastDoo User"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                            Text("Open details", color = Color(0xFF7865C9), fontSize = 9.sp,
                                modifier = Modifier.clickable { openTester(user.optString("userId"), 1) })
                        }
                        Text(user.optString("email", "—"), Modifier.width(190.dp), color = Color(0xFFA1A1AA), fontSize = 12.sp, maxLines = 1)
                        (1..20).forEach { dayNumber ->
                            val meta = dayObjects.firstOrNull { it.optInt("day") == dayNumber }
                            val state = meta?.optString("state").orEmpty().ifBlank {
                                val secs = meta?.optInt("activeSeconds") ?: 0
                                if (secs >= 300) "PASS" else if (meta?.optString("date").orEmpty() > java.time.LocalDate.now().toString() || (meta?.optString("date").orEmpty() == java.time.LocalDate.now().toString() && secs == 0)) "NOT_STARTED" else if (meta?.optString("date").orEmpty() == java.time.LocalDate.now().toString()) "WORKING" else "FAIL"
                            }
                            Box(
                                Modifier.width(42.dp).height(32.dp).padding(end = 3.dp)
                                    .background(stateColor(state), RoundedCornerShape(6.dp))
                                    .clickable { openTester(user.optString("userId"), dayNumber) },
                                contentAlignment = androidx.compose.ui.Alignment.Center
                            ) { Text(stateMark(state), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                        }
                    }
                }
                if (users.isEmpty()) Text("No tester sessions recorded yet. Sign in to CastDoo and keep the app in the foreground for testing activity to be counted.", color = Color(0xFFA1A1AA), fontSize = 14.sp)
            }
        }
    }
}
