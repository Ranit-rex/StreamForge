package app.castdoo.admin

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.json.JSONArray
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat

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
                primary = Color(0xFF55D6FF),
                background = Color(0xFF0B1018),
                surface = Color(0xFF151F2B)
            )) {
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
    Surface(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), color = Color(0xFF0B1018)) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text("CASTDOO ADMIN", color = Color(0xFF55D6FF), fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            Spacer(Modifier.height(18.dp))
            Text(if (mandatory) "Update required" else "Update available", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(message, color = Color(0xFF9BAABD), fontSize = 14.sp, lineHeight = 21.sp)
            if (versionName.isNotBlank()) {
                Spacer(Modifier.height(22.dp))
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151F2B)), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("UPDATE DETAILS", color = Color(0xFF9BAABD), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Text(versionName, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text("Version code  $versionCode", color = Color(0xFF55D6FF), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Divider(color = Color(0xFF263445))
                        Text("WHAT'S NEW", color = Color(0xFF9BAABD), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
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
                TextButton(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text("Continue without updating", color = Color(0xFF9BAABD)) }
            } else if (mandatory) {
                Spacer(Modifier.height(8.dp))
                Text("This update is required. You cannot skip it.", color = Color(0xFF9BAABD), fontSize = 11.sp)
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

    Surface(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), color = Color(0xFF0B1018)) {
        if (token.isBlank()) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text("CASTDOO", color = Color(0xFF55D6FF), fontSize = 14.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(10.dp))
                Text("Private Admin", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (pairing) "Connecting this private device securely…" else "The admin service could not be reached.",
                    color = Color(0xFF9BAABD), fontSize = 14.sp, lineHeight = 21.sp
                )
                if (pairError.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(pairError, color = Color(0xFFFF8585), fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { pairAttempt++ }, modifier = Modifier.fillMaxWidth()) {
                        Text("Retry connection")
                    }
                }
            }
        } else {
            AdminSupportCallWatcher(token)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AdminBrandMark()
                        Column {
                            Text("CASTDOO ADMIN", color = Color(0xFF55D6FF), fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                            Text("Control Center", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text("PRIVATE DEVICE", color = Color(0xFF55D6A1), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(18.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "home" to "Home", "users" to "Users", "community" to "Servers", "growth" to "Analytics",
                        "rooms" to "Live rooms", "posters" to "Home posters", "support" to "Support calls", "safety" to "Safety", "testing" to "Testing", "settings" to "Settings"
                    ).forEach { (key, label) ->
                        FilterChip(selected = section == key, onClick = { section = key }, label = { Text(label) })
                    }
                }
                Spacer(Modifier.height(18.dp))
                when (section) {
                    "growth" -> AdminAnalytics(token)
                    "community" -> AdminCommunityServers(token)
                    "rooms" -> AdminRooms(token)
                    "posters" -> AdminHomePosters(token)
                    "support" -> AdminSupportCalls(token)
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
                        AdminCard("Welcome to CastDoo Admin", "Monitor users, growth, safety reports and beta testing from one control center.")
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
    Card(Modifier.fillMaxWidth().padding(bottom = 10.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF151F2B)), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.height(5.dp))
            Text(body, color = Color(0xFF9BAABD), fontSize = 13.sp)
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
    var registeredPushTokens by remember { mutableIntStateOf(-1) }
    var pushConfigured by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("Checking registered devices…") }
    var resultColor by remember { mutableStateOf(Color(0xFF55D6A1)) }
    LaunchedEffect(token) {
        while (true) {
            adminRequest(token, "GET", "/api/push/status", JSONObject()) { ok, data ->
                if (ok) {
                    registeredDevices = data.optInt("registeredDevices", 0)
                    registeredPushTokens = data.optInt("registeredPushTokens", 0)
                    pushConfigured = data.optBoolean("configured", false)
                    val firebaseReady = data.optBoolean("firebaseAdminConfigured")
                    statusMessage = "App users: ${data.opt("totalUsers").let { if (it == JSONObject.NULL) "not synced" else it.toString() }} (${data.optString("totalUsersSource", "observed sessions")}) · Push users: ${data.optInt("registeredUsers", 0)} · Known installs: $registeredDevices · Push tokens: ${data.optInt("registeredPushTokens", 0)} · Legacy tokens: ${data.optInt("legacyPushTokens", 0)} · Disabled tokens: ${data.optInt("disabledPushTokens", 0)} · Firebase: ${if (firebaseReady) "ready" else "NOT CONFIGURED"} · ${if (pushConfigured) "delivery ready" else "delivery not configured"}"
                } else statusMessage = data.optString("error", "Could not check push status")
            }
            delay(20_000)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Send push notification", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(statusMessage, color = if (pushConfigured && registeredPushTokens > 0) Color(0xFF55D6A1) else Color(0xFFFFC56B), fontSize = 12.sp)
        Text("Broadcast mode: all registered CastDoo installs via Firebase Cloud Messaging, plus legacy UnifiedPush devices. New app builds register automatically.", color = Color(0xFF9BAABD), fontSize = 11.sp)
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
                    resultColor = if (ok && data.optInt("sent") > 0) Color(0xFF55D6A1) else Color(0xFFFFC56B)
                    if (ok) {
                        registeredDevices = data.optInt("devices")
                        statusMessage = if (registeredDevices == 0) "No registered devices. Open CastDoo on a signed-in phone with notifications enabled." else "Push attempt completed for $registeredDevices device(s)."
                    }
                    sending = false
                }
            }, modifier = Modifier.fillMaxWidth()
        ) { Text(if (sending) "Sending…" else "Send notification") }
        if (resultText.isNotBlank()) Text(resultText, color = resultColor, fontSize = 13.sp)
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

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Release management", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Choose the Live or Test release feed. Both channels update the same CastDoo app package.", color = Color(0xFF9BAABD), fontSize = 12.sp, lineHeight = 18.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = selectedTrack == "stable", onClick = { selectedTrack = "stable" }, label = { Text("Stable · Live") })
            FilterChip(selected = selectedTrack == "beta", onClick = { selectedTrack = "beta" }, label = { Text("Beta · Test") })
        }
        Text(currentRelease, color = Color(0xFF55D6A1), fontSize = 12.sp)
        OutlinedTextField(versionName, { versionName = it }, label = { Text("Version name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(versionCode, { versionCode = it }, label = { Text("Version code from APK build") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(minimumVersionCode, { minimumVersionCode = it }, label = { Text("Minimum supported build") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(updateUrl, { updateUrl = it }, label = { Text("APK HTTPS download URL") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Text("Update type", color = Color(0xFF9BAABD), fontSize = 12.sp)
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
        if (resultText.isNotBlank()) Text(resultText, color = if (resultText.startsWith("Published successfully")) Color(0xFF55D6A1) else Color(0xFFFF8585), fontSize = 13.sp)

        Spacer(Modifier.height(18.dp))
        Divider(color = Color(0xFF263445))
        Text("Admin app version lock", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(adminReleaseStatus, color = Color(0xFF55D6A1), fontSize = 12.sp)
        OutlinedTextField(adminMinimumVersion, { adminMinimumVersion = it }, label = { Text("Admin minimum supported build") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(adminUpdateUrl, { adminUpdateUrl = it }, label = { Text("Latest Admin APK HTTPS URL") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Text("Admin update type", color = Color(0xFF9BAABD), fontSize = 12.sp)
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
        Text("C", color = Color(0xFF55D6FF), fontSize = 31.sp, fontWeight = FontWeight.Black)
        Box(
            Modifier.size(9.dp).background(Color(0xFF55D6A1), RoundedCornerShape(50))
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

    LaunchedEffect(token, range) {
        while (true) {
            adminRequest(token, "GET", "/api/analytics/summary", JSONObject()) { ok, data ->
                if (ok) summary = data else status = data.optString("error", "Analytics summary unavailable")
            }
            adminRequest(token, "GET", "/api/analytics/trends?range=" + range, JSONObject()) { ok, data ->
                if (ok) {
                    trends = data
                    status = "Live data · " + data.optString("timezone", "local time") + " · refreshed " +
                        java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
                } else status = data.optString("error", "Trend analytics unavailable")
            }
            delay(30_000)
        }
    }

    val totals = trends.optJSONObject("totals") ?: JSONObject()
    val series = trends.optJSONArray("series")
    fun values(key: String): List<Float> = (0 until (series?.length() ?: 0)).mapNotNull { index ->
        series?.optJSONObject(index)?.let { it.optDouble(key, 0.0).toFloat() }
    }
    val eventTypes = trends.optJSONArray("eventTypes")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text("Analytics", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(status, color = Color(0xFF9BAABD), fontSize = 11.sp)
            }
            Text("AUTO REFRESH", color = Color(0xFF55D6A1), fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf("7d" to "7 days", "30d" to "30 days", "90d" to "90 days").forEach { (key, label) ->
                FilterChip(selected = range == key, onClick = { range = key }, label = { Text(label) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("New users", totals.optInt("firstSeenUsers", 0).toString(), Modifier.weight(1f))
            MetricTile("Active users", totals.optInt("activeUsers", summary.optInt("activeUsers24h", 0)).toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("App events", totals.optInt("appEvents", 0).toString(), Modifier.weight(1f))
            MetricTile("Support reports", totals.optInt("supportReports", summary.optInt("reports24h", 0)).toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Push sent", totals.optInt("pushSent", summary.optInt("pushSent24h", 0)).toString(), Modifier.weight(1f))
            MetricTile("Push failed", totals.optInt("pushFailed", summary.optInt("pushFailed24h", 0)).toString(), Modifier.weight(1f))
        }
        TrendCard("New users per day", "First observed accounts · Asia/Kolkata", values("newUsers"), Color(0xFF55D6FF))
        TrendCard("Daily active users", "Distinct user IDs with recorded events", values("activeUsers"), Color(0xFF55D6A1))
        TrendCard("App event volume", "Sessions, Party events and recorded activity", values("appEvents"), Color(0xFFB49AFF))
        TrendCard("Support reports", "Reports created per day", values("supportReports"), Color(0xFFFFC56B))
        TrendCard("Push delivery", "Successful deliveries per day", values("pushSent"), Color(0xFF55D6FF))
        if (eventTypes != null && eventTypes.length() > 0) {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF151F2B)),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("EVENT BREAKDOWN", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    (0 until minOf(eventTypes.length(), 12)).forEach { index ->
                        val item = eventTypes.optJSONObject(index) ?: JSONObject()
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(item.optString("type", "unknown"), color = Color(0xFFDCE6F2), fontSize = 12.sp)
                            Text(item.optInt("count", 0).toString(), color = Color(0xFF55D6FF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        AdminCard(
            "How these numbers are counted",
            "New users are accounts first observed by app telemetry, not a guaranteed signup count. Active users are distinct IDs with recorded events. App events are event records, not session duration. Data coverage improves as signed in devices report sessions."
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Registered users", summary.optInt("totalUsers", 0).toString(), Modifier.weight(1f))
            MetricTile("Known installs", summary.optInt("registeredDevices", 0).toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Push tokens", summary.optInt("registeredPushTokens", 0).toString(), Modifier.weight(1f))
            MetricTile("Legacy tokens", summary.optInt("legacyPushTokens", 0).toString(), Modifier.weight(1f))
            MetricTile("Disabled tokens", summary.optInt("disabledPushTokens", 0).toString(), Modifier.weight(1f))
        }
    }
}

@Composable
private fun TrendCard(title: String, subtitle: String, values: List<Float>, accent: Color) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF151F2B)),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Color(0xFF9BAABD), fontSize = 10.sp)
            if (values.isEmpty()) {
                Text("Waiting for telemetry in this date range.", color = Color(0xFF9BAABD), fontSize = 12.sp, modifier = Modifier.padding(vertical = 18.dp))
            } else {
                val maxValue = (values.maxOrNull() ?: 1f).coerceAtLeast(1f)
                Canvas(Modifier.fillMaxWidth().height(112.dp)) {
                    val left = 4f
                    val right = size.width - 4f
                    val top = 8f
                    val bottom = size.height - 8f
                    repeat(3) { row ->
                        val y = top + (bottom - top) * row / 2f
                        drawLine(Color(0xFF29384A), Offset(left, y), Offset(right, y), 1f)
                    }
                    val points = values.mapIndexed { index, value ->
                        Offset(
                            left + (right - left) * (if (values.size <= 1) 0f else index.toFloat() / (values.size - 1)),
                            bottom - (bottom - top) * (value / maxValue).coerceIn(0f, 1f)
                        )
                    }
                    for (index in 1 until points.size) drawLine(accent, points[index - 1], points[index], 3.5f)
                    points.lastOrNull()?.let { drawCircle(accent, 5f, it) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Oldest", color = Color(0xFF77889D), fontSize = 9.sp)
                    Text("Peak " + maxValue.toInt(), color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text("Latest", color = Color(0xFF77889D), fontSize = 9.sp)
                }
            }
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Color(0xFF151F2B)), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(13.dp)) {
            Text(label, color = Color(0xFF9BAABD), fontSize = 11.sp)
            Text(value, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun InteractiveActivityGraph(values: List<Float>, selected: Int, onSelect: (Int) -> Unit) {
    val maxValue = (values.maxOrNull() ?: 1f).coerceAtLeast(1f)
    Canvas(
        Modifier.fillMaxWidth().height(176.dp).pointerInput(values) {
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
            drawLine(Color(0xFF29384A), Offset(left, y), Offset(right, y), 1f)
        }
        val points = values.mapIndexed { index, value ->
            Offset(
                left + (right - left) * (if (values.size <= 1) 0f else index.toFloat() / (values.size - 1)),
                bottom - (bottom - top) * (value / maxValue).coerceIn(0f, 1f)
            )
        }
        for (index in 1 until points.size) drawLine(Color(0xFF55D6FF), points[index - 1], points[index], 4f)
        if (selected in points.indices) {
            drawLine(Color(0xFF55D6A1), Offset(points[selected].x, top), Offset(points[selected].x, bottom), 2f)
            drawCircle(Color(0xFF55D6A1), 7f, points[selected])
        } else if (points.isNotEmpty()) {
            drawCircle(Color(0xFF55D6FF), 5f, points.last())
        }
    }
}

@Composable
private fun AdminCommunityServers(token: String) {
    var servers by remember { mutableStateOf(JSONArray()) }
    var serverCursor by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Loading community servers…") }
    var selectedId by remember { mutableStateOf("") }
    var details by remember { mutableStateOf<JSONObject?>(null) }
    var members by remember { mutableStateOf(JSONArray()) }
    var memberCursor by remember { mutableStateOf("") }
    var totalMembers by remember { mutableIntStateOf(0) }
    var detailStatus by remember { mutableStateOf("") }
    var loadingMembers by remember { mutableStateOf(false) }

    fun loadServers(cursor: String? = null, append: Boolean = false) {
        val path = "/api/admin/community/servers?limit=50" +
            if (!cursor.isNullOrBlank()) "&cursor=" + android.net.Uri.encode(cursor) else ""
        adminRequest(token, "GET", path, JSONObject()) { ok, response ->
            if (ok) {
                val page = response.optJSONArray("servers") ?: JSONArray()
                if (append) {
                    val combined = JSONArray()
                    for (i in 0 until servers.length()) combined.put(servers.opt(i))
                    for (i in 0 until page.length()) combined.put(page.opt(i))
                    servers = combined
                } else servers = page
                serverCursor = response.optString("nextCursor", "")
                status = servers.length().toString() + " community servers loaded" +
                    if (serverCursor.isNotBlank()) " · more available" else ""
            } else status = response.optString("error", "Community server directory unavailable")
        }
    }

    fun loadMembers(serverId: String, cursor: String? = null, append: Boolean = false) {
        loadingMembers = true
        val path = "/api/admin/community/servers/" + android.net.Uri.encode(serverId) +
            "/members?limit=50" +
            if (!cursor.isNullOrBlank()) "&cursor=" + android.net.Uri.encode(cursor) else ""
        adminRequest(token, "GET", path, JSONObject()) { ok, response ->
            loadingMembers = false
            if (ok) {
                val page = response.optJSONArray("members") ?: JSONArray()
                if (append) {
                    val combined = JSONArray()
                    for (i in 0 until members.length()) combined.put(members.opt(i))
                    for (i in 0 until page.length()) combined.put(page.opt(i))
                    members = combined
                } else members = page
                totalMembers = response.optInt("total", members.length())
                memberCursor = response.optString("nextCursor", "")
            } else detailStatus = response.optString("error", "Could not load members")
        }
    }

    fun selectServer(serverId: String) {
        selectedId = serverId
        details = null
        members = JSONArray()
        memberCursor = ""
        detailStatus = "Loading server details…"
        adminRequest(token, "GET", "/api/admin/community/servers/" + android.net.Uri.encode(serverId), JSONObject()) { ok, response ->
            if (ok) {
                details = response.optJSONObject("server")
                detailStatus = if (details == null) "Server details are unavailable." else ""
            } else detailStatus = response.optString("error", "Could not load server details")
        }
        loadMembers(serverId)
    }

    LaunchedEffect(token) { loadServers() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text("Community servers", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(status, color = Color(0xFF9BAABD), fontSize = 11.sp)
            }
            TextButton(onClick = { loadServers() }) { Text("Refresh") }
        }
        if (servers.length() == 0) AdminCard("No community servers", status)
        for (index in 0 until servers.length()) {
            val server = servers.optJSONObject(index) ?: continue
            val id = server.optString("id")
            val selected = selectedId == id
            Card(
                Modifier.fillMaxWidth().clickable { selectServer(id) },
                colors = CardDefaults.cardColors(containerColor = if (selected) Color(0xFF1C3448) else Color(0xFF151F2B)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(server.optString("name", "Untitled server"), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(server.optString("visibility", "unknown").uppercase(), color = Color(0xFF55D6FF), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        server.optString("slug") + " · " + server.optInt("member_count") + " members · " +
                            server.optInt("channel_count") + " channels · " + server.optInt("role_count") + " roles",
                        color = Color(0xFF9BAABD), fontSize = 11.sp
                    )
                    Text("ID  " + id, color = Color(0xFF73839A), fontSize = 9.sp)
                }
            }
        }
        if (serverCursor.isNotBlank()) {
            OutlinedButton(onClick = { loadServers(serverCursor, true) }, modifier = Modifier.fillMaxWidth()) {
                Text("Load more servers")
            }
        }

        if (selectedId.isNotBlank()) {
            Divider(color = Color(0xFF29384A))
            Text("SERVER DETAILS", color = Color(0xFF55D6FF), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            val server = details
            if (server == null) {
                Text(detailStatus.ifBlank { "Loading server information…" }, color = Color(0xFF9BAABD), fontSize = 12.sp)
            } else {
                AdminCard(server.optString("name"), server.optString("description").ifBlank { "No description" })
                AdminCard(
                    "Server information",
                    "Slug: " + server.optString("slug") +
                        "\nID: " + server.optString("id") +
                        "\nVisibility: " + server.optString("visibility") +
                        "\nDiscoverable: " + server.optBoolean("discoverable") +
                        "\nOwner profile: " + server.optString("owner_profile_id") +
                        "\nCreated: " + server.optString("created_at") +
                        "\nMembers: " + server.optInt("member_count")
                )
                val categories = server.optJSONArray("categories") ?: JSONArray()
                val channels = server.optJSONArray("channels") ?: JSONArray()
                val roles = server.optJSONArray("roles") ?: JSONArray()
                AdminCard("Structure", categories.length().toString() + " categories · " + channels.length() + " channels · " + roles.length() + " roles")
                for (i in 0 until categories.length()) {
                    val category = categories.optJSONObject(i) ?: continue
                    val categoryId = category.optString("id")
                    val channelNames = (0 until channels.length()).mapNotNull { j ->
                        channels.optJSONObject(j)?.takeIf { it.optString("category_id") == categoryId }?.optString("name")
                    }
                    Text(category.optString("name") + "  ·  " + channelNames.joinToString(", "), color = Color(0xFFDCE7F5), fontSize = 12.sp)
                }
                Text("Roles", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                for (i in 0 until roles.length()) {
                    val role = roles.optJSONObject(i) ?: continue
                    Text(
                        role.optString("name") + " · " + role.optString("color") + " · " +
                            (role.optJSONArray("permissions")?.length() ?: 0) + " permissions",
                        color = Color(0xFF9BAABD), fontSize = 11.sp
                    )
                }
            }

            Divider(color = Color(0xFF29384A))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Members", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(totalMembers.toString() + " total · " + members.length() + " loaded", color = Color(0xFF9BAABD), fontSize = 11.sp)
                }
                TextButton(onClick = { loadMembers(selectedId) }, enabled = !loadingMembers) { Text("Refresh") }
            }
            if (members.length() == 0 && !loadingMembers) {
                Text(detailStatus.ifBlank { "No members returned for this server." }, color = Color(0xFF9BAABD), fontSize = 12.sp)
            }
            for (i in 0 until members.length()) {
                val member = members.optJSONObject(i) ?: continue
                val profile = member.optJSONObject("profile")
                val displayName = member.optString("nickname").ifBlank {
                    profile?.optString("displayName").orEmpty().ifBlank {
                        profile?.optString("username").orEmpty().ifBlank { "CastDoo member" }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(displayName, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text(member.optString("role_name", "Member"), color = Color(0xFF55D6A1), fontSize = 11.sp)
                    }
                    Text(
                        (profile?.optString("publicId").orEmpty().takeIf { !it.isNullOrBlank() }?.let { "CastDoo ID $it · " } ?: "") +
                            (profile?.optString("username").orEmpty().let { if (it.isBlank()) "" else "@$it · " }) +
                            "Profile " + member.optString("profile_id"),
                        color = Color(0xFF9BAABD), fontSize = 10.sp
                    )
                    Text("Joined " + member.optString("joined_at") + " · Last seen " +
                        member.optString("last_seen_at", "unknown"), color = Color(0xFF73839A), fontSize = 9.sp)
                }
                if (i < members.length() - 1) Divider(color = Color(0xFF29384A))
            }
            if (memberCursor.isNotBlank()) {
                OutlinedButton(
                    onClick = { loadMembers(selectedId, memberCursor, true) },
                    enabled = !loadingMembers,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (loadingMembers) "Loading…" else "Load more members") }
            }
        }
    }
}

@Composable
private fun AdminRooms(token: String) {
    var data by remember { mutableStateOf(JSONObject()) }
    var status by remember { mutableStateOf("Loading live room directories…") }
    var providerFilter by remember { mutableStateOf("all") }
    var pendingAction by remember { mutableStateOf<JSONObject?>(null) }
    var actionBusy by remember { mutableStateOf(false) }

    fun loadRooms() {
        adminRequest(token, "GET", "/api/admin/operations/rooms", JSONObject()) { ok, response ->
            if (ok) {
                data = response
                status = response.optInt("availableServers").toString() + " servers connected · " +
                    response.optInt("unavailableServers") + " unavailable · refreshed " +
                    java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
            } else {
                status = response.optString("error", "Live room directory unavailable")
                data = JSONObject()
            }
        }
    }

    LaunchedEffect(token) {
        loadRooms()
        while (true) {
            delay(30_000)
            loadRooms()
        }
    }

    val servers = data.optJSONArray("servers")
    val filtered = (0 until (servers?.length() ?: 0)).mapNotNull { servers?.optJSONObject(it) }
        .filter { providerFilter == "all" || it.optString("provider").equals(providerFilter, true) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text("Live rooms", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(status, color = Color(0xFF9BAABD), fontSize = 11.sp)
            }
            TextButton(onClick = { loadRooms() }) { Text("Refresh") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf("all" to "All", "render" to "Render", "cloudflare" to "Cloudflare").forEach { (key, label) ->
                FilterChip(selected = providerFilter == key, onClick = { providerFilter = key }, label = { Text(label) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Active rooms", (data.optJSONArray("rooms")?.length() ?: 0).toString(), Modifier.weight(1f))
            MetricTile("Connected", data.optInt("availableServers").toString(), Modifier.weight(1f))
            MetricTile("Unavailable", data.optInt("unavailableServers").toString(), Modifier.weight(1f))
        }
        if (filtered.isEmpty()) {
            AdminCard("No server snapshot", "The Admin API has not returned any registered Party servers yet. Check the server inventory and Admin API connection.")
        }
        filtered.forEach { server ->
            val serverId = server.optString("serverId", "")
            val serverName = server.optString("serverName", serverId)
            val provider = server.optString("provider", "unknown")
            val available = server.optBoolean("available")
            val roomArray = server.optJSONArray("rooms")
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF151F2B)),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(serverName, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(provider + " · " + serverId, color = Color(0xFF9BAABD), fontSize = 10.sp)
                        }
                        Text(if (available) "ONLINE" else "UNAVAILABLE", color = if (available) Color(0xFF55D6A1) else Color(0xFFFFC56B), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                    if (!available) {
                        Text(server.optString("error", "Room control is unavailable on this server."), color = Color(0xFFFFC56B), fontSize = 11.sp)
                    } else if (roomArray == null || roomArray.length() == 0) {
                        Text("No active rooms on this server.", color = Color(0xFF9BAABD), fontSize = 12.sp)
                    } else {
                        (0 until roomArray.length()).forEach { index ->
                            val room = roomArray.optJSONObject(index) ?: JSONObject()
                            val roomId = room.optString("roomId").ifBlank { room.optString("id") }.ifBlank { room.optString("code") }
                            Row(
                                Modifier.fillMaxWidth().padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Room " + roomId.ifBlank { "unknown" }, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    Text(
                                        room.optString("status", "Active") + " · " +
                                            room.optInt("memberCount", room.optInt("members", 0)) + " members",
                                        color = Color(0xFF9BAABD), fontSize = 10.sp
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(
                                        enabled = roomId.isNotBlank() && !actionBusy,
                                        onClick = { pendingAction = JSONObject().put("serverId", serverId).put("roomId", roomId).put("action", "stop") }
                                    ) { Text("Stop", color = Color(0xFFFFC56B)) }
                                    TextButton(
                                        enabled = roomId.isNotBlank() && !actionBusy,
                                        onClick = { pendingAction = JSONObject().put("serverId", serverId).put("roomId", roomId).put("action", "delete") }
                                    ) { Text("Delete", color = Color(0xFFFF8585)) }
                                }
                            }
                            if (index < roomArray.length() - 1) Divider(color = Color(0xFF29384A))
                        }
                    }
                }
            }
        }
    }

    pendingAction?.let { action ->
        val actionName = action.optString("action")
        val roomId = action.optString("roomId")
        val serverId = action.optString("serverId")
        AlertDialog(
            onDismissRequest = { if (!actionBusy) pendingAction = null },
            title = { Text(if (actionName == "delete") "Delete room?" else "Stop room?") },
            text = { Text("Confirm " + actionName + " for room " + roomId + " on " + serverId + ". This action is recorded in the admin audit log.") },
            confirmButton = {
                TextButton(enabled = !actionBusy, onClick = {
                    actionBusy = true
                    val path = "/api/admin/operations/rooms/" + android.net.Uri.encode(serverId) + "/" +
                        android.net.Uri.encode(roomId) + "/" + actionName
                    adminRequest(token, "POST", path, JSONObject()) { ok, result ->
                        actionBusy = false
                        if (ok) {
                            status = "Room " + roomId + " " + actionName + " completed."
                            pendingAction = null
                            loadRooms()
                        } else {
                            status = result.optString("error", "Room action failed")
                        }
                    }
                }) { Text(if (actionBusy) "Working…" else "Confirm") }
            },
            dismissButton = {
                TextButton(enabled = !actionBusy, onClick = { pendingAction = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun AdminDevices(token: String) {
    var rows by remember { mutableStateOf(emptyList<JSONObject>()) }
    var status by remember { mutableStateOf("Loading CastDoo users…") }
    var search by remember { mutableStateOf("") }

    LaunchedEffect(token) {
        while (true) {
            adminRequest(token, "GET", "/api/admin/users", JSONObject()) { ok, data ->
                if (ok) {
                    val array = data.optJSONArray("users")
                    rows = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }
                    status = "${rows.size} registered profile(s) · Supabase · refreshed " +
                        java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
                } else {
                    status = data.optString("error", "User directory unavailable")
                }
            }
            delay(30000)
        }
    }

    val query = search.trim().lowercase()
    val filtered = rows.filter { user ->
        query.isBlank() ||
            user.optString("publicId").lowercase().contains(query) ||
            user.optString("username").lowercase().contains(query) ||
            user.optString("displayName").lowercase().contains(query) ||
            user.optString("authProvider").lowercase().contains(query) ||
            user.optString("firebaseUid").lowercase().contains(query) ||
            user.optString("authUserId").lowercase().contains(query) ||
            user.optString("email").lowercase().contains(query)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Users", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF9BAABD), fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("All profiles", rows.size.toString(), Modifier.weight(1f))
            MetricTile("Online now", rows.count { it.optBoolean("isOnline") }.toString(), Modifier.weight(1f))
        }
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            label = { Text("Search ID, username or name") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        filtered.forEach { user ->
            val publicId = user.optString("publicId", "—")
            val username = user.optString("username").ifBlank { "No username" }
            val displayName = user.optString("displayName").ifBlank { "CastDoo User" }
            val provider = user.optString("authProvider", "unknown").uppercase()
            val online = user.optBoolean("isOnline")
            AdminCard(
                "$displayName · ${if (online) "ONLINE" else "OFFLINE"}",
                "CastDoo ID: $publicId\n@$username · $provider\nEmail: " + user.optString("email").ifBlank { "No email address" } +
                    "\nFirebase ID: " + user.optString("firebaseUid").ifBlank { "—" } +
                    "\nSupabase ID: " + user.optString("authUserId").ifBlank { "—" } +
                    "\nJoined: " + user.optString("createdAt", "—").take(10) +
                    "\nLast seen: " + user.optString("lastSeenAt", "—")
            )
        }
        if (filtered.isEmpty()) {
            Text(
                if (rows.isEmpty()) "No user profiles were returned by the Admin API. Check the API status above."
                else "No users match this search.",
                color = Color(0xFFFFC56B),
                fontSize = 12.sp
            )
        }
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Support reports", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF9BAABD), fontSize = 12.sp)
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Push campaigns", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF9BAABD), fontSize = 12.sp)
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Admin audit log", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF9BAABD), fontSize = 12.sp)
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
                delay(120000)
            }
        }
    }

    LaunchedEffect(token, selectedUser) {
        if (token.isNotBlank() && selectedUser.isNotBlank()) {
            val userId = selectedUser
            while (true) {
                loadTesterDetail(token, userId)
                delay(60000)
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
        Text("Unlimited testers · D1–D20 · Cloudflare D1 · 5 minutes foreground activity to pass · 15-minute daily log cap", color = Color(0xFF9BAABD), fontSize = 12.sp)
        if (token.isBlank()) {
            Text("Sign in to the private testing dashboard. The password is exchanged for a short-lived read-only session token.", color = Color(0xFF9BAABD), fontSize = 13.sp)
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
            Text(status, color = Color(0xFF55D6A1), fontSize = 12.sp)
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
                Text(user?.optString("email", "Email unavailable") ?: "Email unavailable", color = Color(0xFF9BAABD), fontSize = 12.sp)
                Text("D1–D20 status · Select a day to inspect its activity", color = Color(0xFF9BAABD), fontSize = 12.sp)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                            Text("D$dayNumber", color = if (selectedDay == dayNumber) Color(0xFF55D6FF) else Color(0xFF9BAABD), fontSize = 10.sp)
                        }
                    }
                }
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151F2B)), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("D$selectedDay · ${selectedMeta?.optString("date", "Date unavailable")}", color = Color.White, fontWeight = FontWeight.Bold)
                        Text(
                            "${seconds / 60}m ${seconds % 60}s foreground · ${if (dayState == "PASS") "PASSED" else if (dayState == "WORKING") "IN PROGRESS" else if (dayState == "FAIL") "FAILED" else "NOT STARTED"}",
                            color = stateColor(dayState), fontWeight = FontWeight.Bold, fontSize = 13.sp
                        )
                        Text(
                            "Sessions ${dayRow?.optInt("sessions") ?: 0} · Streams ${dayRow?.optInt("streamStarts") ?: 0} · Recordings ${dayRow?.optInt("recordingStarts") ?: 0} · Chat ${dayRow?.optInt("chatMessages") ?: 0} · Party joins ${dayRow?.optInt("partyJoins") ?: 0} · Party hosts ${dayRow?.optInt("partyHosts") ?: 0} · Crashes ${dayRow?.optInt("crashes") ?: 0}",
                            color = Color(0xFF9BAABD), fontSize = 11.sp
                        )
                        TextButton(onClick = { showLogs = true }) { Text("Open D$selectedDay activity logs") }
                    }
                }
                Text("Legend: green passed · red failed · blue working · grey not started", color = Color(0xFF9BAABD), fontSize = 11.sp)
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
                                    if (dayEvents.isEmpty()) Text("No event logs for this day.", color = Color(0xFF9BAABD), fontSize = 13.sp)
                                    dayEvents.forEach { event ->
                                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2938)), shape = RoundedCornerShape(10.dp)) {
                                            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Text(event.optString("type", "event"), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                                Text(event.optString("occurredAt") + " · " + event.optInt("durationSeconds") + " sec", color = Color(0xFF9BAABD), fontSize = 10.sp)
                                                Text(event.optString("metadata", "{}").take(240), color = Color(0xFF9BAABD), fontSize = 10.sp)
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
                            Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color(0xFF151F2B)), shape = RoundedCornerShape(14.dp)) {
                                Column(Modifier.padding(13.dp)) {
                                    Text(metric.second.toString(), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                    Text(metric.first, color = Color(0xFF9BAABD), fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
                Text("All Testers · scroll horizontally for D1–D20", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Username", Modifier.width(142.dp), color = Color(0xFF9BAABD), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("Email", Modifier.width(190.dp), color = Color(0xFF9BAABD), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    (1..20).forEach { Text("D$it", Modifier.width(42.dp), color = Color(0xFF9BAABD), fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                }
                users.forEach { user ->
                    val userDays = user.optJSONArray("days")
                    val dayObjects = (0 until (userDays?.length() ?: 0)).mapNotNull { userDays?.optJSONObject(it) }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).background(Color(0xFF151F2B), RoundedCornerShape(10.dp)).padding(8.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Column(Modifier.width(142.dp)) {
                            Text(user.optString("username", "CastDoo User"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                            Text("Open details", color = Color(0xFF55D6FF), fontSize = 9.sp,
                                modifier = Modifier.clickable { openTester(user.optString("userId"), 1) })
                        }
                        Text(user.optString("email", "—"), Modifier.width(190.dp), color = Color(0xFF9BAABD), fontSize = 10.sp, maxLines = 1)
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
                if (users.isEmpty()) Text("No tester sessions recorded yet. Sign in to CastDoo and keep the app in the foreground for testing activity to be counted.", color = Color(0xFF9BAABD), fontSize = 13.sp)
            }
        }
    }
}


@Composable
private fun AdminHomePosters(token: String) {
    var title by remember { mutableStateOf("") }
    var subtitle by remember { mutableStateOf("") }
    var targetTab by remember { mutableIntStateOf(0) }
    var priority by remember { mutableStateOf("100") }
    var rows by remember { mutableStateOf(listOf<JSONObject>()) }
    var status by remember { mutableStateOf("Loading home posters…") }
    var saving by remember { mutableStateOf(false) }

    fun refresh() {
        adminRequest(token, "GET", "/api/admin/home-posters", JSONObject()) { ok, data ->
            if (ok) {
                val array = data.optJSONArray("posters") ?: JSONArray()
                rows = (0 until array.length()).mapNotNull { array.optJSONObject(it) }
                status = "${rows.size} poster(s) configured"
            } else status = data.optString("error", "Could not load posters")
        }
    }
    LaunchedEffect(token) { refresh() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Home posters", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Publish promotional cards to CastDoo Home. Changes are served from the backend and refresh in the app.", color = Color(0xFF9BAABD), fontSize = 12.sp)
        OutlinedTextField(title, { title = it.take(90) }, label = { Text("Poster title") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(subtitle, { subtitle = it.take(160) }, label = { Text("Subtitle") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        Text("Destination", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0 to "Studio", 2 to "Scenes", 3 to "Recordings", 9 to "Party", 17 to "Plans", 18 to "Creator", 19 to "Help").forEach { (id, label) ->
                FilterChip(selected = targetTab == id, onClick = { targetTab = id }, label = { Text(label) })
            }
        }
        OutlinedTextField(priority, { priority = it.filter(Char::isDigit).take(4) }, label = { Text("Priority (lower appears first)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Button(enabled = !saving && title.isNotBlank() && subtitle.isNotBlank(), onClick = {
            saving = true
            val payload = JSONObject().put("title", title.trim()).put("subtitle", subtitle.trim())
                .put("targetTab", targetTab).put("priority", priority.toIntOrNull() ?: 100).put("active", true)
            adminRequest(token, "POST", "/api/admin/home-posters", payload) { ok, data ->
                saving = false
                status = if (ok) "Poster published." else data.optString("error", "Poster publish failed")
                if (ok) { title = ""; subtitle = ""; refresh() }
            }
        }, modifier = Modifier.fillMaxWidth()) { Text(if (saving) "Publishing…" else "Publish poster") }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(status, color = Color(0xFF55D6A1), fontSize = 12.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { refresh() }) { Text("Refresh") }
        }
        rows.forEach { poster ->
            var enabled by remember(poster.optString("id")) { mutableStateOf(poster.optBoolean("active", true)) }
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF151F2B)), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(poster.optString("title"), color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(poster.optString("subtitle"), color = Color(0xFF9BAABD), fontSize = 12.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Priority ${poster.optInt("priority", 100)}", color = Color(0xFF9BAABD), fontSize = 11.sp, modifier = Modifier.weight(1f))
                        Text(if (enabled) "Visible" else "Hidden", color = if (enabled) Color(0xFF55D6A1) else Color(0xFFFFC56B), fontSize = 11.sp)
                        Switch(checked = enabled, onCheckedChange = { next ->
                            enabled = next
                            adminRequest(token, "PATCH", "/api/admin/home-posters/${poster.optString("id")}", JSONObject().put("active", next)) { ok, data ->
                                if (!ok) { enabled = !next; status = data.optString("error", "Could not update poster") } else refresh()
                            }
                        })
                    }
                }
            }
        }
    }
}


@Composable
private fun AdminSupportCalls(token: String) {
    var enabled by remember { mutableStateOf(false) }
    var calls by remember { mutableStateOf(listOf<JSONObject>()) }
    var status by remember { mutableStateOf("Checking this device…") }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(token) {
        adminRequest(token, "GET", "/api/admin/support/calling", JSONObject()) { ok, data ->
            if (ok) {
                enabled = data.optBoolean("enabled", false)
                status = if (enabled) "This device is available for support calls." else "Calling is off on this admin device."
            } else status = data.optString("error", "Could not load calling preference")
        }
    }
    LaunchedEffect(token, enabled) {
        if (enabled) {
            while (true) {
                adminRequest(token, "GET", "/api/admin/support/calls", JSONObject()) { ok, data ->
                    if (ok) {
                        val array = data.optJSONArray("calls") ?: org.json.JSONArray()
                        val fresh = (0 until array.length()).mapNotNull { array.optJSONObject(it) }
                        calls = fresh
                        status = if (fresh.isEmpty()) "Waiting for incoming support requests…" else "${fresh.size} incoming request(s)"
                    } else status = data.optString("error", "Could not check incoming calls")
                }
                delay(3500)
            }
        } else {
            calls = emptyList()
            status = "Calling is off on this admin device."
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Support calls", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Only admin devices with this switch enabled are included in the incoming support request queue.", color = Color(0xFF9BAABD), fontSize = 12.sp)
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF151F2B)), shape = RoundedCornerShape(16.dp)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Accept support call requests", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(if (enabled) "This admin device is opted in." else "This device will not receive requests.", color = Color(0xFF9BAABD), fontSize = 11.sp)
                }
                Switch(checked = enabled, enabled = !busy, onCheckedChange = { next ->
                    busy = true
                    adminRequest(token, "POST", "/api/admin/support/calling", JSONObject().put("enabled", next)) { ok, data ->
                        busy = false
                        if (ok) { enabled = next; status = if (next) "Calling enabled on this device." else "Calling disabled on this device." }
                        else status = data.optString("error", "Could not update calling preference")
                    }
                })
            }
        }
        Text(status, color = if (enabled) Color(0xFF55D6A1) else Color(0xFFFFC56B), fontSize = 12.sp)
        if (enabled && calls.isEmpty()) AdminCard("You're on standby", "Incoming requests will appear here while this admin screen is open.")
        calls.forEach { call ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF182637)), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Incoming support request", color = Color(0xFF55D6FF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(call.optString("displayName").ifBlank { "CastDoo user" }, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("User ID: ${call.optString("uid")}", color = Color(0xFF9BAABD), fontSize = 11.sp)
                    Text(call.optString("topic", "General support"), color = Color(0xFFCBD7E5), fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            adminRequest(token, "POST", "/api/admin/support/calls/${call.optString("id")}/answer", JSONObject().put("accept", true)) { ok, data ->
                                status = if (ok) "Request accepted. Contact the user using the support email or your approved channel." else data.optString("error", "Could not accept request")
                                calls = calls.filterNot { it.optString("id") == call.optString("id") }
                            }
                        }, modifier = Modifier.weight(1f)) { Text("Accept") }
                        OutlinedButton(onClick = {
                            adminRequest(token, "POST", "/api/admin/support/calls/${call.optString("id")}/answer", JSONObject().put("accept", false)) { ok, data ->
                                status = if (ok) "Request declined." else data.optString("error", "Could not decline request")
                                calls = calls.filterNot { it.optString("id") == call.optString("id") }
                            }
                        }, modifier = Modifier.weight(1f)) { Text("Decline") }
                    }
                }
            }
        }
        Text("Note: requests currently ring with an in app alert while this Admin screen is active. Background push and live voice transport are separate integrations.", color = Color(0xFF9BAABD), fontSize = 11.sp, lineHeight = 16.sp)
    }
}


@Composable
private fun AdminSupportCallWatcher(token: String) {
    val seen = remember { mutableSetOf<String>() }
    LaunchedEffect(token) {
        while (true) {
            adminRequest(token, "GET", "/api/admin/support/calls", JSONObject()) { ok, data ->
                if (ok && data.optBoolean("callingEnabled", false)) {
                    val array = data.optJSONArray("calls") ?: org.json.JSONArray()
                    for (index in 0 until array.length()) {
                        val call = array.optJSONObject(index) ?: continue
                        val id = call.optString("id")
                        if (id.isNotBlank() && seen.add(id)) {
                            runCatching {
                                val tone = android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 88)
                                tone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 900)
                                Handler(Looper.getMainLooper()).postDelayed({ tone.release() }, 1100)
                            }
                        }
                    }
                }
            }
            delay(4000)
        }
    }
}
