package app.castdoo.admin
import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
private const val ADMIN_API = "https://castdoo-admin-api.gameyt444.workers.dev"
private const val VERSION_API = "https://castdoo-version-api.mranit66.workers.dev"
private const val PREFS_NAME = "castdoo_admin_secure"
class AdminMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = android.graphics.Color.rgb(224, 234, 247)
            window.navigationBarColor = android.graphics.Color.rgb(224, 234, 247)
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        val masterKey = MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        val prefs = EncryptedSharedPreferences.create(
            this, PREFS_NAME, masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(
                primary = Color(0xFF246FE5),
                onPrimary = Color.White,
                secondary = Color(0xFFD96A9D),
                background = Color(0xFFE0EAF7),
                surface = Color(0xFFF0F5FC),
                onSurface = Color(0xFF1E1F27),
                surfaceVariant = Color(0xFFDCE9F8),
                onSurfaceVariant = Color(0xFF53566A),
                outline = Color(0xFFBDCEE3),
                error = Color(0xFFB0384A)
            )) {
                val baseDensity = androidx.compose.ui.platform.LocalDensity.current
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(
                        density = baseDensity.density * 0.96f,
                        fontScale = baseDensity.fontScale
                    )
                ) {
                AdminVersionGate {
                AdminRoot(
                    savedToken = prefs.getString("admin_device_token", "").orEmpty(),
                    saveToken = { prefs.edit().putString("admin_device_token", it).apply() },
                    clearToken = { prefs.edit().remove("admin_device_token").apply() },
                    savedTestingPassword = prefs.getString("testing_password", "").orEmpty(),
                    saveTestingPassword = { value ->
                        if (value.isBlank()) prefs.edit().remove("testing_password").apply()
                        else prefs.edit().putString("testing_password", value).apply()
                    }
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
    Surface(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), color = Color(0xFFE0EAF7)) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text("CASTDOO ADMIN", color = Color(0xFF246FE5), fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            Spacer(Modifier.height(18.dp))
            Text(if (mandatory) "Update required" else "Update available", color = Color(0xFF1E1F27), fontSize = 27.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(message, color = Color(0xFF53566A), fontSize = 14.sp, lineHeight = 21.sp)
            if (versionName.isNotBlank()) {
                Spacer(Modifier.height(22.dp))
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("UPDATE DETAILS", color = Color(0xFF53566A), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Text(versionName, color = Color(0xFF1E1F27), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text("Version code  $versionCode", color = Color(0xFF246FE5), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Divider(color = Color(0xFFBDCEE3))
                        Text("WHAT'S NEW", color = Color(0xFF53566A), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Text(releaseNotes, color = Color(0xFF1E1F27), fontSize = 14.sp, lineHeight = 21.sp)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            if (actionLabel != null && onAction != null) {
                Button(onClick = onAction, enabled = actionEnabled, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(actionLabel) }
            }
            if (!actionEnabled && actionLabel != null) {
                Spacer(Modifier.height(8.dp))
                Text("Update link is not available yet.", color = Color(0xFF93551F), fontSize = 12.sp)
            }
            if (!mandatory && onContinue != null) {
                TextButton(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text("Continue without updating", color = Color(0xFF53566A)) }
            } else if (mandatory) {
                Spacer(Modifier.height(8.dp))
                Text("This update is required. You cannot skip it.", color = Color(0xFF53566A), fontSize = 11.sp)
            }
        }
    }
}
@Composable
private fun AdminRoot(
    savedToken: String,
    saveToken: (String) -> Unit,
    clearToken: () -> Unit,
    savedTestingPassword: String,
    saveTestingPassword: (String) -> Unit
) {
    var token by remember { mutableStateOf(savedToken) }
    var sessionVerified by remember { mutableStateOf(savedToken.isBlank()) }
    LaunchedEffect(token) {
        if (token.isBlank()) {
            sessionVerified = true
        } else {
            sessionVerified = false
            adminRequest(token, "GET", "/api/overview", JSONObject()) { ok, _ ->
                if (ok) {
                    sessionVerified = true
                } else {
                    clearToken()
                    token = ""
                    sessionVerified = true
                }
            }
        }
    }
    var section by remember { mutableStateOf("overview") }
    var showTestingLogin by remember { mutableStateOf(false) }
    var loginEmail by remember { mutableStateOf("") }
    var loginPassword by remember { mutableStateOf("") }
    var loginStatus by remember { mutableStateOf("") }
    var loginBusy by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), color = Color(0xFFE0EAF7)) {
        if (token.isNotBlank() && !sessionVerified) {
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Color(0xFF246FE5))
                Spacer(Modifier.height(12.dp))
                Text("Verifying Admin access…", color = Color(0xFF53566A), fontSize = 13.sp)
            }
        } else if (token.isBlank() && showTestingLogin) {
            AdminTesting(
                savedPassword = savedTestingPassword,
                savePassword = saveTestingPassword,
                onBack = { showTestingLogin = false }
            )
        } else if (token.isBlank()) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text("CASTDOO ADMIN", color = Color(0xFF246FE5), fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                Spacer(Modifier.height(10.dp))
                Text("Sign in", color = Color(0xFF1E1F27), fontSize = 29.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("Sign in with your CastDoo Firebase account. The Owner assigns Admin access by email.", color = Color(0xFF53566A), fontSize = 13.sp, lineHeight = 20.sp)
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(value = loginEmail, onValueChange = { loginEmail = it }, label = { Text("CastDoo email") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Spacer(Modifier.height(9.dp))
                OutlinedTextField(value = loginPassword, onValueChange = { loginPassword = it }, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true)
                if (loginStatus.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(loginStatus, color = Color(0xFFB0384A), fontSize = 12.sp)
                }
                Spacer(Modifier.height(12.dp))
                Button(onClick = {
                    loginBusy = true
                    loginStatus = ""
                    adminRequest("", "POST", "/api/admin/email-login", JSONObject().put("email", loginEmail.trim()).put("password", loginPassword)) { ok, data ->
                        loginBusy = false
                        if (ok && data.optString("token").isNotBlank()) {
                            saveToken(data.optString("token"))
                            token = data.optString("token")
                            loginPassword = ""
                        } else loginStatus = data.optString("error", "Sign in failed")
                    }
                }, enabled = !loginBusy && loginEmail.contains("@") && loginPassword.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                    Text(if (loginBusy) "Signing in…" else "Sign in securely")
                }
                TextButton(onClick = { showTestingLogin = true }, modifier = Modifier.fillMaxWidth()) { Text("Testing Analytics login") }
            }
        } else {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = Color(0xFFE0EAF7),
                bottomBar = {
                    NavigationBar(containerColor = Color(0xFFF0F5FC), tonalElevation = 0.dp) {
                        val rootItems = listOf(
                            Triple("overview", "Home", Icons.Filled.Home),
                            Triple("users", "Users", Icons.Filled.People),
                            Triple("push", "Growth", Icons.Filled.Campaign),
                            Triple("reports", "Safety", Icons.Filled.Shield),
                            Triple("testing", "Testing", Icons.Filled.BugReport),
                            Triple("settings", "Settings", Icons.Filled.Settings)
                        )
                        val activeRoot = when (section) {
                            "overview", "analytics", "kpis" -> "overview"
                            "users", "subscriptions", "max_memberships", "membership_access" -> "users"
                            "push", "announcements", "campaigns" -> "push"
                            "reports", "devices", "audit", "support", "support_calls" -> "reports"
                            "testing" -> "testing"
                            "community" -> "settings"
                            else -> "settings"
                        }
                        rootItems.forEach { (key, label, icon) ->
                            NavigationBarItem(
                                selected = activeRoot == key,
                                onClick = { section = key },
                                icon = { Icon(icon, contentDescription = label) },
                                label = { Text(label, fontSize = 10.sp) },
                                alwaysShowLabel = true
                            )
                        }
                    }
                }
            ) { navPadding ->
            Column(Modifier.fillMaxSize().padding(navPadding).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AdminBrandMark()
                        Column {
                            Text("CASTDOO ADMIN", color = Color(0xFF246FE5), fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                            Text("Control Center", color = Color(0xFF1E1F27), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text("ADMIN ACCOUNT", color = Color(0xFF1F7157), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(18.dp))
                val activeRoot = when (section) {
                    "overview", "analytics" -> "overview"
                    "users", "subscriptions", "max_memberships", "membership_access" -> "users"
                    "push", "announcements", "campaigns" -> "push"
                    "reports", "devices", "audit", "support_calls" -> "reports"
                    "testing" -> "testing"
                    else -> "settings"
                }
                val subItems = when (activeRoot) {
                    "overview" -> listOf("overview" to "Overview", "kpis" to "KPI Dashboard", "analytics" to "Analytics")
                    "users" -> listOf("users" to "Accounts", "subscriptions" to "Plus", "max_memberships" to "Max", "membership_access" to "Access")
                    "push" -> listOf("push" to "Push", "announcements" to "Announcements", "campaigns" to "Campaigns")
                    "reports" -> listOf("reports" to "Reports", "support" to "Support chat", "support_calls" to "Call support", "devices" to "Devices", "audit" to "Audit")
                    "settings" -> listOf("versions" to "Releases", "settings" to "System", "ai_ops" to "AI Ops", "infrastructure" to "Infrastructure", "community" to "Servers", "actions" to "Action Info", "operations" to "Operations", "rooms" to "Live rooms", "roles" to "Roles")
                    else -> emptyList()
                }
                if (subItems.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        subItems.forEach { (key, label) ->
                            FilterChip(selected = section == key, onClick = { section = key }, label = { Text(label) })
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
                when (section) {
                    "analytics" -> AdminAnalytics(token)
                    "kpis" -> AdminKpiDashboard(token)
                    "community" -> AdminCommunityServers(token)
                    "users" -> AdminUsers(token)
                    "subscriptions" -> AdminSubscriptions(token)
                    "max_memberships" -> AdminMaxMemberships(token)
                    "membership_access" -> AdminMembershipAccess(token)
                    "push" -> PushComposer(token)
                    "announcements" -> AdminAnnouncements(token)
                    "devices" -> AdminDevices(token)
                    "reports" -> AdminReports(token)
                    "support" -> AdminSupportInbox(token)
                    "support_calls" -> AdminSupportCalls(token)
                    "campaigns" -> AdminCampaigns(token)
                    "versions" -> ReleaseManager(token)
                    "audit" -> AdminAudit(token)
                    "settings" -> AdminSystemSettings(token)
                    "ai_ops" -> AdminAiOps(token)
                    "infrastructure" -> AdminInfrastructure(token)
                    "actions" -> AdminActionInfo(token)
                    "operations" -> AdminOperations(token)
                    "rooms" -> AdminRooms(token)
                    "roles" -> AdminRoles(token)
                    "testing" -> AdminTesting(savedPassword = savedTestingPassword, savePassword = saveTestingPassword, onBack = { section = "overview" })
                    else -> {
                        AdminCard("Live analytics", "Interactive 24-hour usage graph, active users, registered devices and delivery trends.")
                        AdminCard("User operations", "Search CastDoo accounts and suspend or restore access with a recorded audit trail.")
                        AdminCard("Growth and notifications", "Manage announcements, push campaigns and app releases.")
                        AdminCard("Safety and security", "Review reports, inspect registered devices and trace admin actions.")
                    }
                }
            }
            }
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
                Text("Community servers", color = Color(0xFF1E1F27), fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(status, color = Color(0xFF53566A), fontSize = 11.sp)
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
                colors = CardDefaults.cardColors(containerColor = if (selected) Color(0xFFDCE9F8) else Color.White),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(server.optString("name", "Untitled server"), color = Color(0xFF1E1F27), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(server.optString("visibility", "unknown").uppercase(), color = Color(0xFF246FE5), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        server.optString("slug") + " · " + server.optInt("member_count") + " members · " +
                            server.optInt("channel_count") + " channels · " + server.optInt("role_count") + " roles",
                        color = Color(0xFF53566A), fontSize = 11.sp
                    )
                    Text("ID  " + id, color = Color(0xFF718096), fontSize = 9.sp)
                }
            }
        }
        if (serverCursor.isNotBlank()) {
            OutlinedButton(onClick = { loadServers(serverCursor, true) }, modifier = Modifier.fillMaxWidth()) {
                Text("Load more servers")
            }
        }
        if (selectedId.isNotBlank()) {
            Divider(color = Color(0xFFBDCEE3))
            Text("SERVER DETAILS", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            val server = details
            if (server == null) {
                Text(detailStatus.ifBlank { "Loading server information…" }, color = Color(0xFF53566A), fontSize = 12.sp)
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
                    Text(category.optString("name") + "  ·  " + channelNames.joinToString(", "), color = Color(0xFF1E1F27), fontSize = 12.sp)
                }
                Text("Roles", color = Color(0xFF1E1F27), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                for (i in 0 until roles.length()) {
                    val role = roles.optJSONObject(i) ?: continue
                    Text(
                        role.optString("name") + " · " + role.optString("color") + " · " +
                            (role.optJSONArray("permissions")?.length() ?: 0) + " permissions",
                        color = Color(0xFF53566A), fontSize = 11.sp
                    )
                }
            }
            Divider(color = Color(0xFFBDCEE3))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Members", color = Color(0xFF1E1F27), fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(totalMembers.toString() + " total · " + members.length() + " loaded", color = Color(0xFF53566A), fontSize = 11.sp)
                }
                TextButton(onClick = { loadMembers(selectedId) }, enabled = !loadingMembers) { Text("Refresh") }
            }
            if (members.length() == 0 && !loadingMembers) {
                Text(detailStatus.ifBlank { "No members returned for this server." }, color = Color(0xFF53566A), fontSize = 12.sp)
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
                        Text(displayName, color = Color(0xFF1E1F27), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text(member.optString("role_name", "Member"), color = Color(0xFF1F8A61), fontSize = 11.sp)
                    }
                    Text(
                        (profile?.optString("publicId").orEmpty().takeIf { !it.isNullOrBlank() }?.let { "CastDoo ID $it · " } ?: "") +
                            (profile?.optString("username").orEmpty().let { if (it.isBlank()) "" else "@$it · " }) +
                            "Profile " + member.optString("profile_id"),
                        color = Color(0xFF53566A), fontSize = 10.sp
                    )
                    Text("Joined " + member.optString("joined_at") + " · Last seen " +
                        member.optString("last_seen_at", "unknown"), color = Color(0xFF718096), fontSize = 9.sp)
                }
                if (i < members.length() - 1) Divider(color = Color(0xFFBDCEE3))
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
private fun AdminCard(title: String, body: String) {
    Card(Modifier.fillMaxWidth().padding(bottom = 10.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, color = Color(0xFF1E1F27), fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.height(5.dp))
            Text(body, color = Color(0xFF53566A), fontSize = 13.sp)
        }
    }
}
@Composable
private fun AdminAiOps(token: String) {
    var provider by remember { mutableStateOf("openai") }
    var baseUrl by remember { mutableStateOf("https://api.openai.com/v1") }
    var model by remember { mutableStateOf("gpt-4o-mini") }
    var apiKey by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var reply by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Configure a provider to begin.") }
    var busy by remember { mutableStateOf(false) }
    var providers by remember { mutableStateOf("No providers configured") }
    var history by remember { mutableStateOf(org.json.JSONArray()) }
    val providerOptions = listOf("openai","gemini","anthropic","groq","openrouter","custom")
    LaunchedEffect(token) {
        adminRequest(token,"GET","/api/ai/providers",JSONObject()) { ok,data ->
            if(ok) {
                val rows=data.optJSONArray("providers") ?: org.json.JSONArray()
                providers=if(rows.length()==0) "No providers configured" else (0 until rows.length()).map { rows.getJSONObject(it).optString("provider")+" · "+rows.getJSONObject(it).optString("model") }.joinToString("\n")
            } else status=data.optString("error","Could not load providers")
        }
    }
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("AI Operations Assistant",fontSize=21.sp,fontWeight=FontWeight.Bold,color=Color(0xFF1E1F27))
        Text("Connect your own AI provider. API keys are encrypted on the server and never stored in this APK.",fontSize=12.sp,color=Color(0xFF53566A))
        AdminCard("Provider vault", "Configured: $providers")
        Text("Provider",fontWeight=FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            providerOptions.forEach { p -> FilterChip(selected=provider==p,onClick={
                provider=p
                when(p) {
                    "openai" -> {baseUrl="https://api.openai.com/v1";model="gpt-4o-mini"}
                    "gemini" -> {baseUrl="https://generativelanguage.googleapis.com/v1beta/openai";model="gemini-2.5-flash"}
                    "anthropic" -> {baseUrl="https://api.anthropic.com/v1";model="claude-3-5-haiku-latest"}
                    "groq" -> {baseUrl="https://api.groq.com/openai/v1";model="llama-3.3-70b-versatile"}
                    "openrouter" -> {baseUrl="https://openrouter.ai/api/v1";model="openai/gpt-4o-mini"}
                }
            },label={Text(p.replaceFirstChar { it.uppercase() })}) }
        }
        OutlinedTextField(baseUrl,{baseUrl=it},label={Text("API base URL (HTTPS)")},modifier=Modifier.fillMaxWidth(),singleLine=true)
        OutlinedTextField(model,{model=it},label={Text("Model ID")},modifier=Modifier.fillMaxWidth(),singleLine=true)
        OutlinedTextField(apiKey,{apiKey=it},label={Text("API key (leave blank to keep saved key)")},modifier=Modifier.fillMaxWidth(),singleLine=true,visualTransformation=PasswordVisualTransformation())
        Button(enabled=!busy && baseUrl.startsWith("https://") && model.isNotBlank() && (apiKey.isNotBlank() || providers.contains(provider)),onClick={
            busy=true; status="Saving provider securely…"
            adminRequest(token,"POST","/api/ai/providers",JSONObject().put("provider",provider).put("baseUrl",baseUrl).put("model",model).put("apiKey",apiKey).put("keepExistingKey",apiKey.isBlank())) { ok,data ->
                busy=false; status=if(ok) "Provider saved. Test the connection next." else data.optString("error","Save failed")
                if(ok) { apiKey=""; providers="$provider · $model" }
            }
        },modifier=Modifier.fillMaxWidth()) { Text(if(busy) "Please wait…" else "Save provider") }
        OutlinedButton(enabled=!busy && providers.contains(provider),onClick={
            busy=true;status="Testing provider connection…"
            adminRequest(token,"POST","/api/ai/test",JSONObject().put("provider",provider)) { ok,data ->
                busy=false;status=if(ok) "Connection successful · HTTP "+data.optInt("status") else data.optString("error","Connection test failed")
            }
        },modifier=Modifier.fillMaxWidth()) { Text("Test connection") }
        Divider(color=Color(0xFFBDCEE3))
        Text("Operations chat",fontSize=18.sp,fontWeight=FontWeight.Bold)
        Text("Read-only assistant chat is enabled. Infrastructure actions are not yet wired to live service controls.",fontSize=12.sp,color=Color(0xFF93551F))
        OutlinedTextField(message,{message=it},label={Text("Ask about CastDoo operations…")},modifier=Modifier.fillMaxWidth(),minLines=3)
        Button(enabled=!busy && message.isNotBlank(),onClick={
            val prompt=message.trim();message="";busy=true;reply="Thinking…"
            adminRequest(token,"POST","/api/ai/chat",JSONObject().put("provider",provider).put("message",prompt).put("history",history)) { ok,data ->
                busy=false
                reply=if(ok) data.optString("answer","No response") else data.optString("error","AI request failed")
                if(ok) { history.put(JSONObject().put("role","user").put("content",prompt));history.put(JSONObject().put("role","assistant").put("content",reply)) }
            }
        },modifier=Modifier.fillMaxWidth()) { Text(if(busy) "Working…" else "Send message") }
        if(reply.isNotBlank()) AdminCard("Assistant",reply)
        Text(status,fontSize=12.sp,color=Color(0xFF53566A))
        Text("Security: keys are AES-256-GCM encrypted at rest. Do not paste passwords or unrelated secrets.",fontSize=11.sp,color=Color(0xFF53566A))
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
    var resultColor by remember { mutableStateOf(Color(0xFF1F7157)) }
    LaunchedEffect(token) {
        while (true) {
            adminRequest(token, "GET", "/api/push/status", JSONObject()) { ok, data ->
                if (ok) {
                    registeredDevices = data.optInt("registeredDevices", 0)
                    pushConfigured = data.optBoolean("configured", false)
                    val firebaseReady = data.optBoolean("firebaseAdminConfigured")
                    statusMessage = "App users: ${data.opt("totalUsers").let { if (it == JSONObject.NULL) "not synced" else it.toString() }} (${data.optString("totalUsersSource", "observed sessions")}) · Push users: ${data.optInt("registeredUsers", 0)} · Devices: $registeredDevices · FCM: ${data.optInt("fcmDevices", 0)} · Firebase: ${if (firebaseReady) "ready" else "NOT CONFIGURED"} · ${if (pushConfigured) "delivery ready" else "delivery not configured"}"
                } else statusMessage = data.optString("error", "Could not check push status")
            }
            delay(20_000)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Send push notification", color = Color(0xFF1E1F27), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(statusMessage, color = if (pushConfigured && registeredDevices > 0) Color(0xFF1F7157) else Color(0xFF93551F), fontSize = 12.sp)
        Text("Broadcast mode: Firebase Cloud Messaging only. Legacy UnifiedPush registrations are not sent. New app builds register automatically.", color = Color(0xFF53566A), fontSize = 11.sp)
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
                    resultColor = if (ok && data.optInt("sent") > 0) Color(0xFF1F7157) else Color(0xFF93551F)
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
                                currentRelease = "Auto-detection unavailable: ${build.optString("error", "No tagged APK release")}. Enter build details manually below."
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
        Text("Release management", color = Color(0xFF1E1F27), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Choose the Live or Test release feed. Both channels update the same CastDoo app package.", color = Color(0xFF53566A), fontSize = 12.sp, lineHeight = 18.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = selectedTrack == "stable", onClick = { selectedTrack = "stable" }, label = { Text("Stable · Live") })
            FilterChip(selected = selectedTrack == "beta", onClick = { selectedTrack = "beta" }, label = { Text("Beta · Test") })
        }
        Text(currentRelease, color = Color(0xFF1F7157), fontSize = 12.sp)
        OutlinedTextField(versionName, { versionName = it }, label = { Text("Version name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(versionCode, { versionCode = it }, label = { Text("Version code from APK build") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(minimumVersionCode, { minimumVersionCode = it }, label = { Text("Minimum supported build") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(updateUrl, { updateUrl = it }, label = { Text("APK HTTPS download URL") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Text("Update type", color = Color(0xFF53566A), fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = updateType == "major", onClick = { updateType = "major" }, label = { Text("Major · Mandatory") })
            FilterChip(selected = updateType == "mini", onClick = { updateType = "mini" }, label = { Text("Mini · Optional") })
        }
        OutlinedTextField(notes, { notes = it }, label = { Text("Release notes") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
        Button(
            enabled = !publishing && validReleaseNumbers && updateUrl.trim().startsWith("https://") && versionName.isNotBlank(),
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
        if (resultText.isNotBlank()) Text(resultText, color = if (resultText.startsWith("Published successfully")) Color(0xFF1F7157) else Color(0xFFB0384A), fontSize = 13.sp)
        Spacer(Modifier.height(18.dp))
        Divider(color = Color(0xFFBDCEE3))
        Text("Admin app version lock", color = Color(0xFF1E1F27), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(adminReleaseStatus, color = Color(0xFF1F7157), fontSize = 12.sp)
        OutlinedTextField(adminMinimumVersion, { adminMinimumVersion = it }, label = { Text("Admin minimum supported build") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(adminUpdateUrl, { adminUpdateUrl = it }, label = { Text("Latest Admin APK HTTPS URL") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Text("Admin update type", color = Color(0xFF53566A), fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = adminUpdateType == "major", onClick = { adminUpdateType = "major" }, label = { Text("Major update") })
            FilterChip(selected = adminUpdateType == "mini", onClick = { adminUpdateType = "mini" }, label = { Text("Mini update") })
        }
        val adminMinimum = adminMinimumVersion.toIntOrNull()
        Button(
            enabled = !publishingAdminPolicy && adminMinimum != null && adminMinimum > 0 &&
                adminUpdateUrl.trim().startsWith("https://"),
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
        Modifier.size(46.dp).background(Color(0xFFD0E3FC), RoundedCornerShape(15.dp)),
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        Text("C", color = Color(0xFF246FE5), fontSize = 31.sp, fontWeight = FontWeight.Black)
        Box(
            Modifier.size(9.dp).background(Color(0xFF1F7157), RoundedCornerShape(50))
                .align(androidx.compose.ui.Alignment.BottomEnd)
        )
    }
}
@Composable
private fun AdminKpiDashboard(token: String) {
    var summary by remember { mutableStateOf(JSONObject()) }
    var trends by remember { mutableStateOf(JSONObject()) }
    var summaryLoaded by remember { mutableStateOf(false) }
    var trendsLoaded by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Loading live KPI sources…") }
    var range by remember { mutableStateOf("7d") }
    LaunchedEffect(token, range) {
        while (true) {
            adminRequest(token, "GET", "/api/analytics/summary", JSONObject()) { ok, data ->
                summaryLoaded = ok
                if (ok) summary = data else status = "Summary unavailable: " + data.optString("error", "API error")
            }
            adminRequest(token, "GET", "/api/analytics/trends?range=" + range, JSONObject()) { ok, data ->
                trendsLoaded = ok
                if (ok) {
                    trends = data
                    status = "Live backend · refreshed " + java.text.SimpleDateFormat("hh:mm a", Locale.US).apply {
                        timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
                    }.format(java.util.Date()) + " IST"
                } else status = "Trends unavailable: " + data.optString("error", "API error")
            }
            delay(30_000)
        }
    }
    val totals = trends.optJSONObject("totals") ?: JSONObject()
    val series = trends.optJSONArray("series") ?: JSONArray()
    val totalUsers = if (summaryLoaded && summary.has("totalUsers")) summary.optInt("totalUsers") else null
    val activeUsers = if (trendsLoaded && totals.has("activeUsers")) totals.optInt("activeUsers") else null
    val newUsers = if (trendsLoaded && totals.has("firstSeenUsers")) totals.optInt("firstSeenUsers") else null
    val sent = if (trendsLoaded && totals.has("pushSent")) totals.optInt("pushSent") else null
    val failed = if (trendsLoaded && totals.has("pushFailed")) totals.optInt("pushFailed") else null
    fun value(number: Int?) = number?.toString() ?: "—"
    fun ratio(n: Int?, d: Int?) = if (n == null || d == null || d <= 0) "—" else String.format(Locale.US, "%.1f%%", n * 100.0 / d)
    val labels = (0 until series.length()).map { series.optJSONObject(it)?.optString("label", "") ?: "" }
    fun values(key: String) = (0 until series.length()).map { series.optJSONObject(it)?.optDouble(key, 0.0)?.toFloat() ?: 0f }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("KPI Dashboard", color = Color(0xFF1E1F27), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF53566A), fontSize = 11.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("7d", "30d", "90d").forEach { key ->
                FilterChip(selected = range == key, onClick = { range = key }, label = { Text(key) })
            }
        }
        Text("AUDIENCE", color = Color(0xFF246FE5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Registered users", value(totalUsers), Modifier.weight(1f))
            MetricTile("Active users", value(activeUsers), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("New users", value(newUsers), Modifier.weight(1f))
            MetricTile("Active / registered", ratio(activeUsers, totalUsers), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Observed users", if (summaryLoaded && summary.has("observedUsers")) summary.optInt("observedUsers").toString() else "—", Modifier.weight(1f))
            MetricTile("24h active", if (summaryLoaded && summary.has("activeUsers24h")) summary.optInt("activeUsers24h").toString() else "—", Modifier.weight(1f))
        }
        Text("ENGAGEMENT", color = Color(0xFF246FE5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("App events", if (trendsLoaded && totals.has("appEvents")) totals.optInt("appEvents").toString() else "—", Modifier.weight(1f))
            MetricTile("Events / active", if (activeUsers != null && activeUsers > 0 && totals.has("appEvents"))
                String.format(Locale.US, "%.1f", totals.optDouble("appEvents") / activeUsers) else "—", Modifier.weight(1f))
        }
        Text("NOTIFICATIONS", color = Color(0xFF246FE5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Push sent", value(sent), Modifier.weight(1f))
            MetricTile("Push failed", value(failed), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Recorded send rate", ratio(sent, if (sent != null && failed != null) sent + failed else null), Modifier.weight(1f))
            MetricTile("Push tokens", if (summaryLoaded && summary.has("registeredPushTokens")) summary.optInt("registeredPushTokens").toString() else "—", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Registered devices", if (summaryLoaded && summary.has("registeredDevices")) summary.optInt("registeredDevices").toString() else "—", Modifier.weight(1f))
            MetricTile("Disabled tokens", if (summaryLoaded && summary.has("disabledPushTokens")) summary.optInt("disabledPushTokens").toString() else "—", Modifier.weight(1f))
        }
        Text("SUPPORT", color = Color(0xFF246FE5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Reports in range", if (trendsLoaded && totals.has("supportReports")) totals.optInt("supportReports").toString() else "—", Modifier.weight(1f))
            MetricTile("Open reports", if (summaryLoaded && summary.has("reportsOpen")) summary.optInt("reportsOpen").toString() else "—", Modifier.weight(1f))
        }
        if (trendsLoaded && series.length() > 0) {
            TrendCard("Active users", "Distinct users with recorded activity", values("activeUsers"), labels, "users", Color(0xFF1F7157))
            TrendCard("New users", "First observed by telemetry", values("newUsers"), labels, "users", Color(0xFF246FE5))
            TrendCard("App events", "Recorded events, not time spent", values("appEvents"), labels, "events", Color(0xFF93551F))
        }
        AdminCard("Data quality", "All KPI values come from the existing authenticated analytics APIs. A dash means data unavailable, not zero. Active / registered is a period activity ratio, not retention. Push send rate uses recorded sent and failed deliveries, not guaranteed device receipt. Total users source: " + (if (summaryLoaded) summary.optString("totalUsersSource", "unspecified") else "unavailable") + ".")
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
                    val refreshed = java.text.SimpleDateFormat("hh:mm a", java.util.Locale.US).apply {
                        timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
                    }.format(java.util.Date())
                    status = "IST · refreshed $refreshed"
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
    fun labels(): List<String> = (0 until (series?.length() ?: 0)).map { index ->
        val item = series?.optJSONObject(index) ?: JSONObject()
        item.optString("label", item.optString("date", item.optString("hour", "Point ${index + 1}")))
    }
    val pointLabels = labels()
    val eventTypes = trends.optJSONArray("eventTypes")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text("Analytics", color = Color(0xFF1E1F27), fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(status, color = Color(0xFF53566A), fontSize = 11.sp)
            }
            Text("AUTO REFRESH", color = Color(0xFF1F7157), fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf("24h" to "Last 24 hours", "7d" to "7 days", "30d" to "30 days").forEach { (key, label) ->
                FilterChip(selected = range == key, onClick = { range = key }, label = { Text(label) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Total users", summary.optInt("totalUsers", 0).toString(), Modifier.weight(1f))
            MetricTile("Active users", totals.optInt("activeUsers", summary.optInt("activeUsers24h", 0)).toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("New users", totals.optInt("firstSeenUsers", 0).toString(), Modifier.weight(1f))
            MetricTile("App events", totals.optInt("appEvents", 0).toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Support reports", totals.optInt("supportReports", summary.optInt("reports24h", 0)).toString(), Modifier.weight(1f))
            MetricTile("Devices", summary.optInt("registeredDevices", 0).toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Push sent", totals.optInt("pushSent", summary.optInt("pushSent24h", 0)).toString(), Modifier.weight(1f))
            MetricTile("Push failed", totals.optInt("pushFailed", summary.optInt("pushFailed24h", 0)).toString(), Modifier.weight(1f))
        }
        TrendCard("New users", "First observed accounts · Asia/Kolkata", values("newUsers"), pointLabels, "users", Color(0xFF246FE5))
        TrendCard("Active users", "Distinct user IDs with recorded events", values("activeUsers"), pointLabels, "users", Color(0xFF1F7157))
        TrendCard("App event volume", "Recorded sessions, Party events and activity", values("appEvents"), pointLabels, "events", Color(0xFFD96A9D))
        TrendCard("Support reports", "Reports created in the selected period", values("supportReports"), pointLabels, "reports", Color(0xFF93551F))
        TrendCard("Push sent", "Successful notification deliveries", values("pushSent"), pointLabels, "sent", Color(0xFF246FE5))
        TrendCard("Push failed", "Failed notification deliveries", values("pushFailed"), pointLabels, "failed", Color(0xFFB0384A))
        if (eventTypes != null && eventTypes.length() > 0) {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("EVENT BREAKDOWN", color = Color(0xFF1E1F27), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    (0 until minOf(eventTypes.length(), 12)).forEach { index ->
                        val item = eventTypes.optJSONObject(index) ?: JSONObject()
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(item.optString("type", "unknown"), color = Color(0xFF53566A), fontSize = 12.sp)
                            Text(item.optInt("count", 0).toString(), color = Color(0xFF246FE5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        AdminCard(
            "How these numbers are counted",
            "Total users is the registered Firebase account count when available. New users are accounts first observed by app telemetry in this range. Active users are distinct IDs with recorded events. App events are event records, not session duration."
        )
    }
}
@Composable
private fun TrendCard(
    title: String,
    subtitle: String,
    values: List<Float>,
    labels: List<String>,
    unit: String,
    accent: Color
) {
    var selectedIndex by remember(values, labels) { mutableIntStateOf(-1) }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(title, color = Color(0xFF1E1F27), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Color(0xFF53566A), fontSize = 10.sp)
            if (values.isEmpty()) {
                Text("Waiting for telemetry in this date range.", color = Color(0xFF53566A), fontSize = 12.sp, modifier = Modifier.padding(vertical = 18.dp))
            } else {
                InteractiveActivityGraph(
                    values = values,
                    selected = selectedIndex,
                    onSelect = { selectedIndex = it },
                    pointLabels = labels,
                    valueSuffix = " $unit"
                )
                if (selectedIndex in values.indices) {
                    Divider(color = Color(0xFFBDCEE3))
                    Text(
                        "DETAIL · ${labels.getOrNull(selectedIndex) ?: "Selected point"}",
                        color = accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "${values[selectedIndex].toInt()} $unit",
                        color = Color(0xFF1E1F27),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(labels.firstOrNull().orEmpty(), color = Color(0xFF53566A), fontSize = 9.sp)
                    Text("Peak ${values.maxOrNull()?.toInt() ?: 0}", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text(labels.lastOrNull().orEmpty(), color = Color(0xFF53566A), fontSize = 9.sp)
                }
            }
        }
    }
}
@Composable
private fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(13.dp)) {
            Text(label, color = Color(0xFF53566A), fontSize = 11.sp)
            Text(value, color = Color(0xFF1E1F27), fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
    }
}
@Composable
private fun InteractiveActivityGraph(
    values: List<Float>,
    selected: Int,
    onSelect: (Int) -> Unit,
    pointLabels: List<String> = emptyList(),
    valueSuffix: String = ""
) {
    val maxValue = (values.maxOrNull() ?: 1f).coerceAtLeast(1f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            if (selected in values.indices) {
                val label = pointLabels.getOrNull(selected) ?: "Point ${selected + 1}"
                "Selected · $label · ${String.format(Locale.US, "%.1f", values[selected])}$valueSuffix"
            } else "Touch any point to inspect its exact time and value",
            color = Color(0xFF53566A), fontSize = 10.sp
        )
        Canvas(
            Modifier.fillMaxWidth().height(176.dp).pointerInput(values) {
                detectTapGestures { point ->
                    if (values.isNotEmpty() && size.width > 0) {
                        onSelect((point.x / size.width * (values.lastIndex.coerceAtLeast(0))).toInt().coerceIn(values.indices))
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
                drawLine(Color(0xFFBDCEE3), Offset(left, y), Offset(right, y), 1f)
            }
            val points = values.mapIndexed { index, value ->
                Offset(
                    left + (right - left) * (if (values.size <= 1) 0f else index.toFloat() / (values.size - 1)),
                    bottom - (bottom - top) * (value / maxValue).coerceIn(0f, 1f)
                )
            }
            for (index in 1 until points.size) drawLine(Color(0xFF246FE5), points[index - 1], points[index], 4f)
            if (selected in points.indices) {
                drawLine(Color(0xFF1F7157), Offset(points[selected].x, top), Offset(points[selected].x, bottom), 2f)
                drawCircle(Color(0xFF1F7157), 7f, points[selected])
            } else if (points.isNotEmpty()) {
                drawCircle(Color(0xFF246FE5), 5f, points.last())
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
                    java.text.SimpleDateFormat("hh:mm a", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata") }.format(java.util.Date())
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
                Text("Live rooms", color = Color(0xFF1E1F27), fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(status, color = Color(0xFF53566A), fontSize = 11.sp)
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
                colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(serverName, color = Color(0xFF1E1F27), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(provider + " · " + serverId, color = Color(0xFF53566A), fontSize = 10.sp)
                        }
                        Text(if (available) "ONLINE" else "UNAVAILABLE", color = if (available) Color(0xFF1F7157) else Color(0xFF93551F), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                    if (!available) {
                        Text(server.optString("error", "Room control is unavailable on this server."), color = Color(0xFF93551F), fontSize = 11.sp)
                    } else if (roomArray == null || roomArray.length() == 0) {
                        Text("No active rooms on this server.", color = Color(0xFF53566A), fontSize = 12.sp)
                    } else {
                        (0 until roomArray.length()).forEach { index ->
                            val room = roomArray.optJSONObject(index) ?: JSONObject()
                            val roomId = room.optString("roomId").ifBlank { room.optString("id") }.ifBlank { room.optString("code") }
                            Row(
                                Modifier.fillMaxWidth().padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Room " + roomId.ifBlank { "unknown" }, color = Color(0xFF1E1F27), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    Text(
                                        room.optString("status", "Active") + " · " +
                                            room.optInt("memberCount", room.optInt("members", 0)) + " members",
                                        color = Color(0xFF53566A), fontSize = 10.sp
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(
                                        enabled = roomId.isNotBlank() && !actionBusy,
                                        onClick = { pendingAction = JSONObject().put("serverId", serverId).put("roomId", roomId).put("action", "stop") }
                                    ) { Text("Stop", color = Color(0xFF93551F)) }
                                    TextButton(
                                        enabled = roomId.isNotBlank() && !actionBusy,
                                        onClick = { pendingAction = JSONObject().put("serverId", serverId).put("roomId", roomId).put("action", "delete") }
                                    ) { Text("Delete", color = Color(0xFFB0384A)) }
                                }
                            }
                            if (index < roomArray.length() - 1) Divider(color = Color(0xFFBDCEE3))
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
    var status by remember { mutableStateOf("Loading registered devices…") }
    var pushSetup by remember { mutableStateOf("Checking Firebase push configuration…") }
    LaunchedEffect(token) {
        while (true) {
            adminRequest(token, "GET", "/api/admin/devices", JSONObject()) { ok, data ->
                if (ok) {
                    val array = data.optJSONArray("devices")
                    rows = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }
                val diagnostics = data.optJSONObject("diagnostics") ?: JSONObject()
                val authCount = diagnostics.optInt("firebaseAuthUsers", -1)
                val profileCount = diagnostics.optInt("firestoreProfilesLoaded", -1)
                val sessionCount = diagnostics.optInt("observedSessionRecords", -1)
                val firebaseError = diagnostics.optString("firebaseError")
                val firestoreError = diagnostics.optString("firestoreError")
                status = buildString {
                    append("${rows.size} account(s) · Firebase Auth directory")
                    if (authCount >= 0) append(" · Auth $authCount")
                    if (profileCount >= 0) append(" · Profiles $profileCount")
                    if (sessionCount >= 0) append(" · Sessions $sessionCount")
                    if (firebaseError.isNotBlank() && firebaseError != "null") append(" · Auth error: $firebaseError")
                    if (firestoreError.isNotBlank() && firestoreError != "null") append(" · Firestore error: $firestoreError")
                }
                } else status = data.optString("error", "Device list unavailable")
            }
            adminRequest(token, "GET", "/api/push/status", JSONObject()) { ok, data ->
                if (ok) {
                    pushSetup = if (data.optBoolean("firebaseAdminConfigured")) {
                        "Firebase Admin ready · FCM devices: ${data.optInt("fcmDevices", 0)}"
                    } else {
                        "Firebase Admin NOT CONFIGURED on Render · FCM registration and delivery will fail until service-account JSON is added."
                    }
                } else pushSetup = data.optString("error", "Push configuration status unavailable")
            }
            delay(20_000)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Registered devices", color = Color(0xFF1E1F27), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF53566A), fontSize = 12.sp)
        Text(pushSetup, color = if (pushSetup.contains("NOT CONFIGURED")) Color(0xFF93551F) else Color(0xFF1F7157), fontSize = 11.sp)
        rows.forEach { row ->
            AdminCard(
                row.optString("platform", "Android").uppercase() + " · " + if (row.optBoolean("enabled")) "Enabled" else "Disabled",
                "Firebase account · " + row.optString("firebaseUid") + " · " + row.optString("transport", "FCM"),
            )
        }
        if (rows.isEmpty()) Text("No device token has reached the server yet. Open the signed-in CastDoo app with internet and Firebase Cloud Messaging enabled. This list refreshes every 20 seconds.", color = Color(0xFF93551F), fontSize = 12.sp)
    }
}
@Composable
private fun AdminReports(token: String) {
    var rows by remember { mutableStateOf(emptyList<JSONObject>()) }
    var status by remember { mutableStateOf("Loading reports…") }
    var busyId by remember { mutableStateOf("") }
    fun refresh() {
        adminRequest(token, "GET", "/api/admin/reports", JSONObject()) { ok, data ->
            if (ok) {
                val array = data.optJSONArray("reports")
                rows = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }
                status = "${rows.size} report(s) · refreshed " + java.text.SimpleDateFormat("h:mm:ss a", Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata") }.format(java.util.Date())
            } else status = data.optString("error", "Report inbox unavailable")
        }
    }
    fun updateReport(id: String, nextStatus: String) {
        if (id.isBlank()) return
        busyId = id
        adminRequest(token, "PATCH", "/api/admin/reports/$id", JSONObject().put("status", nextStatus)) { ok, data ->
            busyId = ""
            if (ok) refresh() else status = data.optString("error", "Report update failed")
        }
    }
    LaunchedEffect(token) {
        refresh()
        while (true) {
            delay(30_000)
            refresh()
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Support reports", color = Color(0xFF1E1F27), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF53566A), fontSize = 12.sp)
        if (rows.isEmpty()) {
            AdminCard("No reports yet", "User submitted problem reports will appear here. No GitHub account or public issue tracker is exposed in the app.")
        } else rows.forEach { row ->
            val id = row.optString("reportId")
            val currentStatus = row.optString("status", "open")
            val created = row.optString("createdAt", "")
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(row.optString("category", "General").uppercase() + " · " + currentStatus.uppercase(), color = Color(0xFF1E1F27), fontWeight = FontWeight.Bold)
                    Text(row.optString("description", "No description") + "\n\nUser: " + row.optString("email", row.optString("uid", "—")) + "\nReceived: " + created, color = Color(0xFF53566A), fontSize = 12.sp)
                    if (id.isNotBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (currentStatus != "in_review") OutlinedButton(onClick = { updateReport(id, "in_review") }, enabled = busyId != id) { Text("Review") }
                            if (currentStatus != "resolved") Button(onClick = { updateReport(id, "resolved") }, enabled = busyId != id) { Text(if (busyId == id) "Saving…" else "Resolve") }
                            if (currentStatus != "rejected") TextButton(onClick = { updateReport(id, "rejected") }, enabled = busyId != id) { Text("Reject", color = Color(0xFFB0384A)) }
                        }
                    }
                }
            }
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
        Text("Push campaigns", color = Color(0xFF1E1F27), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF53566A), fontSize = 12.sp)
        rows.forEach { row ->
            AdminCard(
                row.optString("title", "Notification"),
                "${row.optString("status", "—")} · sent ${row.optInt("sent", 0)} · failed ${row.optInt("failed", 0)} · devices ${row.optInt("deviceCount", 0)}"
            )
        }
    }
}
private fun subscriptionDurationLabel(ms: Long): String {
    if (ms <= 0L) return "Expired"
    val days = ms / 86_400_000L
    val hours = (ms % 86_400_000L) / 3_600_000L
    val minutes = (ms % 3_600_000L) / 60_000L
    return when {
        days > 0 -> "${days}d ${hours}h"
        hours > 0 -> "${hours}h ${minutes}m"
        else -> "${minutes.coerceAtLeast(1)}m"
    }
}
private fun subscriptionDateLabel(value: String): String {
    val millis = runCatching { Instant.parse(value).toEpochMilli() }.getOrDefault(0L)
    if (millis <= 0L) return "Not available"
    return java.text.SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).apply {
        timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
    }.format(java.util.Date(millis))
}
@Composable
private fun AdminSubscriptions(token: String) {
    var creditPublicId by remember { mutableStateOf("") }
    var creditAmount by remember { mutableStateOf("500") }
    var creditStatus by remember { mutableStateOf("") }
    var creditBusy by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf(emptyList<JSONObject>()) }
    var counts by remember { mutableStateOf(JSONObject()) }
    var status by remember { mutableStateOf("Loading subscription records…") }
    var loading by remember { mutableStateOf(false) }
    var busyUid by remember { mutableStateOf("") }
    var targetUid by remember { mutableStateOf("") }
    var selectedPlan by remember { mutableStateOf("monthly") }
    var customDays by remember { mutableStateOf("30") }
    var grantMode by remember { mutableStateOf("extend") }
    var note by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("active") }

    fun refresh() {
        loading = true
        adminRequest(token, "GET", "/api/admin/subscriptions", JSONObject()) { ok, data ->
            if (ok) {
                val array = data.optJSONArray("subscriptions") ?: JSONArray()
                rows = (0 until array.length()).mapNotNull { array.optJSONObject(it) }
                counts = data.optJSONObject("counts") ?: JSONObject()
                status = "Firebase Firestore · refreshed " + subscriptionDateLabel(data.optString("generatedAt"))
            } else status = data.optString("error", "Subscription records unavailable")
            loading = false
        }
    }
    LaunchedEffect(token) { refresh() }

    val presetDays = when (selectedPlan) {
        "monthly" -> 30
        "quarterly" -> 90
        "half-yearly" -> 180
        "yearly" -> 365
        else -> customDays.toIntOrNull() ?: 0
    }
    val visibleRows = rows.filter { row ->
        val active = row.optBoolean("active")
        val remaining = row.optLong("remainingMs", 0L)
        when (filter) {
            "active" -> active
            "expiring" -> active && remaining in 1..(7L * 86_400_000L)
            "expired" -> !active && row.optString("expiryTime").isNotBlank()
            else -> true
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Subscriptions", color = Color(0xFF1E1F27), fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(status, color = Color(0xFF53566A), fontSize = 10.sp)
            }
            OutlinedButton(onClick = { refresh() }, enabled = !loading) { Text(if (loading) "Syncing…" else "Sync Firestore") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            MetricTile("Active", counts.optInt("active").toString(), Modifier.weight(1f))
            MetricTile("Expired", counts.optInt("expired").toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            MetricTile("Purchases", counts.optInt("purchases").toString(), Modifier.weight(1f))
            MetricTile("Buyers", counts.optInt("uniqueBuyers").toString(), Modifier.weight(1f))
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("AI credit grants", color = Color(0xFF1E1F27), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("Grant purchased-style credits using a user's 5- or 6-character CastDoo ID. Credits do not expire on weekly reset.",
                    color = Color(0xFF53566A), fontSize = 11.sp)
                OutlinedTextField(creditPublicId,
                    { creditPublicId = it.uppercase(Locale.ROOT).filter { ch -> ch.isLetterOrDigit() }.take(6) },
                    label = { Text("CastDoo ID (5–6 characters)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(creditAmount,
                    { creditAmount = it.filter(Char::isDigit).take(6) },
                    label = { Text("Credits to add") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(enabled = !creditBusy && creditPublicId.length in 5..6 &&
                    (creditAmount.toIntOrNull() ?: 0) in 1..100000,
                    onClick = {
                        creditBusy = true
                        val requestId = java.util.UUID.randomUUID().toString()
                        Thread {
                            var conn: HttpURLConnection? = null
                            try {
                                conn = (URL("https://castdoo-ai.castdoowork-ai.workers.dev/v1/ai/admin/credits/grant")
                                    .openConnection() as HttpURLConnection).apply {
                                    requestMethod = "POST"; connectTimeout = 15000; readTimeout = 20000
                                    setRequestProperty("Authorization", "Bearer $token")
                                    setRequestProperty("Content-Type", "application/json")
                                    doOutput = true
                                }
                                val body = JSONObject().put("public_id", creditPublicId)
                                    .put("amount", creditAmount.toInt()).put("grant_id", requestId)
                                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                                val code = conn.responseCode
                                val payload = (if (code in 200..299) conn.inputStream else conn.errorStream)
                                    ?.bufferedReader()?.use { it.readText() } ?: "{}"
                                val response = JSONObject(payload)
                                Handler(Looper.getMainLooper()).post {
                                    creditBusy = false
                                    creditStatus = if (code in 200..299)
                                        "Credit grant processed" else response.optString("error", "Grant failed")
                                }
                            } catch (e: Exception) {
                                Handler(Looper.getMainLooper()).post {
                                    creditBusy = false
                                    creditStatus = e.message ?: "Grant failed"
                                }
                            } finally { conn?.disconnect() }
                        }.start()
                    }) { Text(if (creditBusy) "Granting…" else "Grant AI credits") }
                if (creditStatus.isNotBlank()) Text(creditStatus, color = Color(0xFF53566A), fontSize = 12.sp)
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("Grant subscription", color = Color(0xFF1E1F27), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("Enter the user's Firebase UID. The account must already exist.", color = Color(0xFF53566A), fontSize = 11.sp)
                OutlinedTextField(
                    value = targetUid,
                    onValueChange = { targetUid = it.trim() },
                    label = { Text("CastDoo Firebase UID") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Text("Pack", color = Color(0xFF53566A), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    FilterChip(selected = true, onClick = {}, label = { Text("CastDoo Plus") })
                }
                Text("Plan duration", color = Color(0xFF53566A), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("monthly" to "30 days", "quarterly" to "90 days", "half-yearly" to "180 days", "yearly" to "1 year", "custom" to "Custom", "lifetime" to "Lifetime").forEach { (key, label) ->
                        FilterChip(selected = selectedPlan == key, onClick = { selectedPlan = key }, label = { Text(label, fontSize = 10.sp) })
                    }
                }
                if (selectedPlan == "custom") {
                    OutlinedTextField(
                        value = customDays,
                        onValueChange = { customDays = it.filter(Char::isDigit).take(5) },
                        label = { Text("Duration in days") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                } else {
                    Text(if (selectedPlan == "lifetime") "Lifetime access · no scheduled expiry" else "Access duration: $presetDays days", color = Color(0xFF53566A), fontSize = 11.sp)
                }
                Text("Grant behaviour", color = Color(0xFF53566A), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    FilterChip(selected = grantMode == "extend", onClick = { grantMode = "extend" }, label = { Text("Add after current expiry") })
                    FilterChip(selected = grantMode == "replace", onClick = { grantMode = "replace" }, label = { Text("Start from now") })
                }
                OutlinedTextField(note, { note = it.take(300) }, label = { Text("Admin note (optional)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Button(
                    enabled = !loading && busyUid.isBlank() && targetUid.trim().length >= 6 && (selectedPlan == "lifetime" || presetDays in 1..36500),
                    onClick = {
                        val uid = targetUid.trim()
                        busyUid = uid
                        val payload = JSONObject()
                            .put("packId", "castdoo_plus")
                            .put("basePlanId", selectedPlan)
                            .put("durationDays", presetDays)
                            .put("lifetime", selectedPlan == "lifetime")
                            .put("mode", grantMode)
                            .put("note", note.trim())
                        adminRequest(token, "POST", "/api/admin/subscriptions/" + android.net.Uri.encode(uid), payload) { ok, data ->
                            busyUid = ""
                            status = if (ok) {
                                "Plus granted · expires " + if (data.optBoolean("lifetime")) "never" else subscriptionDateLabel(data.optString("expiryTime"))
                            } else data.optString("error", "Could not grant subscription")
                            if (ok) { note = ""; refresh() }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (busyUid.isNotBlank()) "Granting…" else "Grant CastDoo Plus") }
            }
        }

        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf("active" to "Active", "expiring" to "Expiring soon", "expired" to "Expired", "all" to "All").forEach { (key, label) ->
                FilterChip(selected = filter == key, onClick = { filter = key }, label = { Text(label) })
            }
        }
        Text("${visibleRows.size} subscription record(s)", color = Color(0xFF53566A), fontSize = 11.sp)
        if (visibleRows.isEmpty() && !loading) {
            AdminCard("No subscriptions here", if (filter == "active") "Active CastDoo Plus subscribers will appear here." else "No records match this filter.")
        }
        visibleRows.forEach { row ->
            val uid = row.optString("uid")
            val expiry = row.optString("expiryTime")
            val lifetime = expiry.startsWith("9999-")
            val source = if (row.optBoolean("adminGrantActive")) "Admin grant" else if (row.optString("source") == "google_play") "Google Play" else row.optString("source", "Subscription")
            val plan = row.optString("basePlanId").ifBlank { "Plus" }
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(row.optString("displayName").ifBlank { "CastDoo user" }, color = Color(0xFF1E1F27), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text(row.optString("email").ifBlank { uid }, color = Color(0xFF53566A), fontSize = 10.sp)
                        }
                        Text(if (row.optBoolean("active")) "ACTIVE" else "EXPIRED", color = if (row.optBoolean("active")) Color(0xFF1F7157) else Color(0xFFB0384A), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("UID: $uid", color = Color(0xFF53566A), fontSize = 9.sp)
                    Text("CastDoo Plus · $plan · $source", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    val usedMs = row.optLong("usedMs", 0L)
                    val remainingMs = row.optLong("remainingMs", 0L)
                    Text("Used: ${subscriptionDurationLabel(usedMs)}   ·   Remaining: ${if (lifetime) "Lifetime" else subscriptionDurationLabel(remainingMs)}", color = Color(0xFF53566A), fontSize = 10.sp)
                    Text("Started: ${subscriptionDateLabel(if (row.optBoolean("adminGrantActive")) row.optString("grantedAt") else row.optString("purchaseDate"))}", color = Color(0xFF53566A), fontSize = 10.sp)
                    Text("Expires: ${if (lifetime) "Never" else subscriptionDateLabel(expiry)}", color = Color(0xFF53566A), fontSize = 10.sp)
                    Text("Purchases: ${row.optInt("purchaseCount")}   ·   Auto renew: ${if (row.optBoolean("autoRenewEnabled")) "On" else "Off"}", color = Color(0xFF53566A), fontSize = 9.sp)
                    val providerLabel = when (row.optString("provider")) { "revenuecat" -> "RevenueCat"; "google_play" -> "Google Play"; else -> source }
                    Text("Provider: $providerLabel   ·   Sync: ${row.optString("statusSource").ifBlank { "Firestore record" }}", color = Color(0xFF53566A), fontSize = 9.sp)
                    if (row.optString("verifiedAt").isNotBlank()) Text("Verified: ${subscriptionDateLabel(row.optString("verifiedAt"))}", color = Color(0xFF53566A), fontSize = 9.sp)
                    if (row.optString("revenueCatEventId").isNotBlank()) Text("RevenueCat event: ${row.optString("revenueCatEventId")}", color = Color(0xFF53566A), fontSize = 9.sp)
                    if (row.optString("latestSuccessfulOrderId").isNotBlank()) Text("Latest order: ${row.optString("latestSuccessfulOrderId")}", color = Color(0xFF53566A), fontSize = 9.sp)
                    if (row.optString("grantNote").isNotBlank()) Text("Admin note: ${row.optString("grantNote")}", color = Color(0xFF53566A), fontSize = 9.sp)
                    if (row.optBoolean("adminGrantActive")) {
                        OutlinedButton(
                            enabled = busyUid != uid,
                            onClick = {
                                busyUid = uid
                                adminRequest(token, "POST", "/api/admin/subscriptions/" + android.net.Uri.encode(uid) + "/revoke", JSONObject()) { ok, data ->
                                    busyUid = ""
                                    status = if (ok) "Admin grant revoked for $uid" else data.optString("error", "Revoke failed")
                                    refresh()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (busyUid == uid) "Revoking…" else "Revoke Admin grant") }
                    }
                }
            }
        }
    }
}
@Composable
private fun AdminMaxMemberships(token: String) {
    var rows by remember { mutableStateOf(emptyList<JSONObject>()) }
    var status by remember { mutableStateOf("Loading Max entitlements…") }
    var loading by remember { mutableStateOf(false) }
    var uid by remember { mutableStateOf("") }
    var fieldsJson by remember { mutableStateOf("{}") }
    var busy by remember { mutableStateOf(false) }

    fun refresh() {
        loading = true
        adminRequest(token, "GET", "/api/admin/max-memberships", JSONObject()) { ok, data ->
            loading = false
            if (ok) {
                val array = data.optJSONArray("maxMemberships") ?: JSONArray()
                rows = (0 until array.length()).mapNotNull { array.optJSONObject(it) }
                status = "${rows.size} Max entitlement record(s) · Firestore"
            } else status = data.optString("error", "Max entitlements unavailable")
        }
    }
    LaunchedEffect(token) { refresh() }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("CastDoo Max", color = Color(0xFF1E1F27), fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(status, color = Color(0xFF53566A), fontSize = 10.sp)
            }
            OutlinedButton(onClick = { refresh() }, enabled = !loading) { Text(if (loading) "Loading…" else "Refresh") }
        }
        AdminCard("Raw entitlement editor", "Max uses creator_entitlements/{Firebase UID}. The app has no fixed Max field schema yet, so this editor preserves your existing document structure. Use ISO timestamps as { \"__timestamp\": \"2026-12-22T00:00:00.000Z\" } when a field must be a Firestore timestamp.")
        OutlinedTextField(uid, { uid = it.trim() }, label = { Text("Firebase UID") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(fieldsJson, { fieldsJson = it }, label = { Text("Max entitlement fields · JSON") }, modifier = Modifier.fillMaxWidth(), minLines = 5, maxLines = 12)
        Button(
            enabled = !busy && uid.length >= 6 && runCatching { JSONObject(fieldsJson) }.isSuccess,
            onClick = {
                val target = uid.trim()
                val fields = runCatching { JSONObject(fieldsJson) }.getOrNull() ?: return@Button
                busy = true
                adminRequest(token, "PUT", "/api/admin/max-memberships/" + android.net.Uri.encode(target), JSONObject().put("fields", fields)) { ok, data ->
                    busy = false
                    status = if (ok) "Max entitlement saved for $target" else data.optString("error", "Could not save Max entitlement")
                    if (ok) refresh()
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "Saving…" else "Save Max entitlement") }

        Text("EXISTING MAX RECORDS", color = Color(0xFF246FE5), fontSize = 10.sp, fontWeight = FontWeight.Black)
        if (rows.isEmpty() && !loading) AdminCard("No Max records", "No documents exist in creator_entitlements yet.")
        rows.forEach { row ->
            val rowUid = row.optString("uid")
            val fields = row.optJSONObject("fields") ?: JSONObject()
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(row.optString("displayName").ifBlank { "CastDoo creator" }, color = Color(0xFF1E1F27), fontWeight = FontWeight.Bold)
                    Text(row.optString("email").ifBlank { rowUid }, color = Color(0xFF53566A), fontSize = 10.sp)
                    Text("UID: $rowUid", color = Color(0xFF53566A), fontSize = 9.sp)
                    Text(fields.toString(), color = Color(0xFF53566A), fontSize = 10.sp, maxLines = 5)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { uid = rowUid; fieldsJson = fields.toString(2) }, modifier = Modifier.weight(1f)) { Text("Edit") }
                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                busy = true
                                adminRequest(token, "DELETE", "/api/admin/max-memberships/" + android.net.Uri.encode(rowUid), JSONObject()) { ok, data ->
                                    busy = false
                                    status = if (ok) "Max entitlement deleted for $rowUid" else data.optString("error", "Delete failed")
                                    if (ok) refresh()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Delete", color = Color(0xFFB0384A)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminMembershipAccess(token: String) {
    val keys = listOf(
        "usersRead" to "View all users",
        "usersWrite" to "Suspend / restore users",
        "membershipRead" to "View Plus and Max",
        "plusWrite" to "Manage Plus",
        "maxWrite" to "Manage Max"
    )
    var rows by remember { mutableStateOf(emptyList<JSONObject>()) }
    var status by remember { mutableStateOf("Loading Firestore permissions…") }
    var uid by remember { mutableStateOf("") }
    var values by remember { mutableStateOf(keys.associate { it.first to false }) }
    var busy by remember { mutableStateOf(false) }

    fun refresh() {
        adminRequest(token, "GET", "/api/admin/membership-permissions", JSONObject()) { ok, data ->
            if (ok) {
                val array = data.optJSONArray("permissions") ?: JSONArray()
                rows = (0 until array.length()).mapNotNull { array.optJSONObject(it) }
                status = "${rows.size} admin permission document(s) · Owner controlled"
            } else status = data.optString("error", "Permission list unavailable")
        }
    }
    LaunchedEffect(token) { refresh() }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Admin access permissions", color = Color(0xFF1E1F27), fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF53566A), fontSize = 11.sp)
        AdminCard("Permission security", "Only the two trusted Owner accounts can grant or revoke these permissions. Each document ID must be the admin's Firebase Auth UID.")
        OutlinedTextField(uid, { uid = it.trim() }, label = { Text("Admin Firebase UID") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        keys.forEach { (key, label) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label, color = Color(0xFF1E1F27), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(key, color = Color(0xFF53566A), fontSize = 10.sp)
                }
                Switch(checked = values[key] == true, onCheckedChange = { checked -> values = values + (key to checked) })
            }
        }
        Button(
            enabled = !busy && uid.length >= 6,
            onClick = {
                val permissionObject = JSONObject()
                keys.forEach { (key, _) -> permissionObject.put(key, values[key] == true) }
                busy = true
                adminRequest(token, "POST", "/api/admin/membership-permissions", JSONObject().put("uid", uid.trim()).put("permissions", permissionObject)) { ok, data ->
                    busy = false
                    status = if (ok) "Permissions saved for ${uid.trim()}" else data.optString("error", "Permission update failed")
                    if (ok) refresh()
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "Saving…" else "Save permissions") }
        rows.forEach { row ->
            val rowUid = row.optString("uid")
            val isSelected = rowUid == uid
            Card(
                modifier = Modifier.fillMaxWidth().clickable {
                    uid = rowUid
                    values = keys.associate { (key, _) -> key to row.optBoolean(key, false) }
                },
                colors = CardDefaults.cardColors(containerColor = if (isSelected) Color(0xFFDCE9F8) else Color(0xFFF0F5FC)),
                shape = RoundedCornerShape(13.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(rowUid, color = Color(0xFF1E1F27), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    Text(keys.filter { row.optBoolean(it.first, false) }.joinToString(" · ") { it.second }.ifBlank { "No permissions enabled" }, color = Color(0xFF53566A), fontSize = 10.sp)
                    Text("Tap to edit", color = Color(0xFF246FE5), fontSize = 9.sp)
                }
            }
        }
        if (uid.isNotBlank()) {
            OutlinedButton(
                enabled = !busy,
                onClick = {
                    busy = true
                    adminRequest(token, "DELETE", "/api/admin/membership-permissions/" + android.net.Uri.encode(uid.trim()), JSONObject()) { ok, data ->
                        busy = false
                        status = if (ok) "All custom permissions revoked for ${uid.trim()}" else data.optString("error", "Permission revoke failed")
                        if (ok) { uid = ""; values = keys.associate { it.first to false }; refresh() }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Revoke all permissions", color = Color(0xFFB0384A)) }
        }
    }
}

@Composable
private fun AdminUsers(token: String) {
    var query by remember { mutableStateOf("") }
    var rows by remember { mutableStateOf(emptyList<JSONObject>()) }
    var status by remember { mutableStateOf("Loading users…") }
    var loading by remember { mutableStateOf(false) }
    var actionUid by remember { mutableStateOf("") }
    fun loadUsers(search: String = query) {
        loading = true
        val encoded = android.net.Uri.encode(search.trim())
        adminRequest(token, "GET", "/api/admin/users?q=$encoded", JSONObject()) { ok, data ->
            if (ok) {
                val array = data.optJSONArray("users")
                rows = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }
                val providers = data.optJSONObject("providers") ?: JSONObject()
                val diagnostics = data.optJSONObject("diagnostics") ?: JSONObject()
                status = buildString {
                    append("${rows.size} account(s) · ")
                    append(if (providers.optBoolean("firebase", false)) "Firebase Auth + Firestore" else "Firestore profiles")
                    if (!providers.optBoolean("firebase", false)) {
                        val authError = diagnostics.optString("firebaseError")
                        if (authError.isNotBlank() && authError != "null") append(" · Auth lookup unavailable: ").append(authError)
                    }
                    val firestoreError = diagnostics.optString("firestoreError")
                    if (firestoreError.isNotBlank() && firestoreError != "null") append(" · Firestore: ").append(firestoreError)
                }
            } else status = data.optString("error", "User directory unavailable")
            loading = false
        }
    }
    LaunchedEffect(token) { loadUsers("") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("User management", color = Color(0xFF1E1F27), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF53566A), fontSize = 12.sp)
        if (status.contains("Auth lookup unavailable", true)) {
            AdminCard("Firebase Auth directory unavailable", "Users are being listed from Firestore profiles. Suspend / restore still requires the Firebase Auth Admin API to be reachable; this is separate from Firestore Rules.")
        }
        OutlinedTextField(
            query, { query = it },
            label = { Text("Search Firebase ID, email, username or name") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { loadUsers() }, enabled = !loading) { Text(if (loading) "Loading…" else "Search users") }
            OutlinedButton(onClick = { query = ""; loadUsers("") }, enabled = !loading) { Text("Reset") }
        }
        if (rows.isEmpty() && !loading) {
            AdminCard("No matching accounts", "Search by Firebase ID, email, username or display name.")
        }
        rows.forEach { user ->
            val uid = user.optString("uid")
            val disabled = user.optBoolean("disabled")
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(user.optString("displayName").ifBlank { "CastDoo user" }, color = Color(0xFF1E1F27), fontWeight = FontWeight.Bold)
                    Text(user.optString("email").ifBlank { "No email address" }, color = Color(0xFF53566A), fontSize = 12.sp)
                    Text("Firebase ID: " + user.optString("firebaseUid") + "\nProvider: FIREBASE", color = Color(0xFF53566A), fontSize = 10.sp)
                    Text(if (disabled) "Suspended" else "Active", color = if (disabled) Color(0xFFB0384A) else Color(0xFF1F7157), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Button(
                        enabled = actionUid != uid,
                        onClick = {
                            actionUid = uid
                            val payload = JSONObject().put("disabled", !disabled)
                            adminRequest(token, "PATCH", "/api/admin/users/${android.net.Uri.encode(uid)}", payload) { ok, data ->
                                actionUid = ""
                                if (ok) loadUsers() else status = data.optString("error", "Account update failed")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (actionUid == uid) "Saving…" else if (disabled) "Restore account" else "Suspend account") }
                }
            }
        }
    }
}
@Composable
private fun AdminAnnouncements(token: String) {
    var rows by remember { mutableStateOf(emptyList<JSONObject>()) }
    var title by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var audience by remember { mutableStateOf("all") }
    var status by remember { mutableStateOf("Loading announcements…") }
    var saving by remember { mutableStateOf(false) }
    fun refresh() {
        adminRequest(token, "GET", "/api/admin/announcements", JSONObject()) { ok, data ->
            if (ok) {
                val array = data.optJSONArray("announcements")
                rows = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }
                status = "${rows.size} announcement(s)"
            } else status = data.optString("error", "Announcement list unavailable")
        }
    }
    LaunchedEffect(token) { refresh() }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Announcements", color = Color(0xFF1E1F27), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF53566A), fontSize = 12.sp)
        OutlinedTextField(title, { title = it }, label = { Text("Announcement title") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(message, { message = it }, label = { Text("Message") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = audience == "all", onClick = { audience = "all" }, label = { Text("All users") })
            FilterChip(selected = audience == "android", onClick = { audience = "android" }, label = { Text("Android only") })
        }
        Button(
            enabled = !saving && title.isNotBlank() && message.isNotBlank(),
            onClick = {
                saving = true
                adminRequest(token, "POST", "/api/admin/announcements", JSONObject().put("title", title.trim()).put("message", message.trim()).put("audience", audience)) { ok, data ->
                    saving = false
                    if (ok) {
                        title = ""; message = ""
                        status = "Announcement published"
                        refresh()
                    } else status = data.optString("error", "Could not publish announcement")
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (saving) "Publishing…" else "Publish announcement") }
        rows.forEach { row ->
            val id = row.optString("id")
            AdminCard(row.optString("title", "Announcement"), row.optString("message", "") + "\n" + row.optString("audience", "all").uppercase())
            if (id.isNotBlank()) {
                TextButton(onClick = {
                    adminRequest(token, "DELETE", "/api/admin/announcements/$id", JSONObject()) { ok, data ->
                        if (ok) refresh() else status = data.optString("error", "Could not delete announcement")
                    }
                }) { Text("Delete announcement", color = Color(0xFFB0384A)) }
            }
        }
    }
}
@Composable
private fun AdminSystemSettings(token: String) {
    var loaded by remember { mutableStateOf(false) }
    var maintenance by remember { mutableStateOf(false) }
    var maintenanceMessage by remember { mutableStateOf("") }
    var announcementsEnabled by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("Loading system settings…") }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(token) {
        adminRequest(token, "GET", "/api/config", JSONObject()) { ok, data ->
            if (ok) {
                maintenance = data.optBoolean("maintenanceMode")
                maintenanceMessage = data.optString("maintenanceMessage")
                announcementsEnabled = data.optJSONObject("features")?.optBoolean("announcements", true) ?: true
                status = "Settings loaded"
                loaded = true
            } else status = data.optString("error", "System settings unavailable")
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("System settings", color = Color(0xFF1E1F27), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF53566A), fontSize = 12.sp)
        if (loaded) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Maintenance mode flag", color = Color(0xFF1E1F27), fontWeight = FontWeight.SemiBold)
                    Text("Save the central maintenance state and message.", color = Color(0xFF53566A), fontSize = 11.sp)
                }
                Switch(maintenance, { maintenance = it })
            }
            OutlinedTextField(maintenanceMessage, { maintenanceMessage = it }, label = { Text("Maintenance message") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Announcements feature flag", color = Color(0xFF1E1F27), fontWeight = FontWeight.SemiBold)
                    Text("Stored in central config for app rollout.", color = Color(0xFF53566A), fontSize = 11.sp)
                }
                Switch(announcementsEnabled, { announcementsEnabled = it })
            }
            Button(
                enabled = !saving,
                onClick = {
                    saving = true
                    val payload = JSONObject()
                        .put("maintenanceMode", maintenance)
                        .put("maintenanceMessage", maintenanceMessage.trim())
                        .put("features", JSONObject().put("announcements", announcementsEnabled))
                    adminRequest(token, "PATCH", "/api/config", payload) { ok, data ->
                        status = if (ok) "Settings saved" else data.optString("error", "Settings could not be saved")
                        saving = false
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (saving) "Saving…" else "Save system settings") }
            AdminCard("Runtime note", "These settings are stored centrally. The main CastDoo app still needs matching runtime checks before maintenance mode or feature flags can affect users.")
            AdminCard("Security roadmap", "Sub admin roles, granular permissions, MFA and IP allowlists are not enabled yet. The current private device pairing remains the only admin entry path.")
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
        Text("Admin audit log", color = Color(0xFF1E1F27), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF53566A), fontSize = 12.sp)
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
internal fun testingCloudflareLogin(password: String, done: (Boolean, JSONObject) -> Unit) {
    Thread {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL("https://castdoo-testing-analytics.mranit66.workers.dev/testing/login").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }
            connection.outputStream.use { it.write(JSONObject().put("password", password).toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: "{}"
            val data = runCatching { JSONObject(body) }.getOrElse { JSONObject().put("error", "Invalid Cloudflare response") }
            Handler(Looper.getMainLooper()).post { done(code in 200..299, data) }
        } catch (error: Exception) {
            Handler(Looper.getMainLooper()).post { done(false, JSONObject().put("error", error.message ?: "Cloudflare login failed")) }
        } finally { connection?.disconnect() }
    }.start()
}
internal fun testingCloudflareRequest(token: String, method: String, path: String, done: (Boolean, JSONObject) -> Unit) {
    Thread {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL("https://castdoo-testing-analytics.mranit66.workers.dev" + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15000
                readTimeout = 20000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/json")
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: "{}"
            val data = runCatching { JSONObject(body) }.getOrElse { JSONObject().put("error", "Invalid Cloudflare response") }
            Handler(Looper.getMainLooper()).post { done(code in 200..299, data) }
        } catch (error: Exception) {
            Handler(Looper.getMainLooper()).post { done(false, JSONObject().put("error", error.message ?: "Cloudflare request failed")) }
        } finally { connection?.disconnect() }
    }.start()
}
internal fun adminRequest(token: String, method: String, path: String, payload: JSONObject, done: (Boolean, JSONObject) -> Unit) {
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
private fun adminDownload(token: String, path: String, context: Context, uri: android.net.Uri, done: (Boolean, String) -> Unit) {
    Thread {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(ADMIN_API + path).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15000
                readTimeout = 30000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "text/csv")
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                val detail = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw IllegalStateException(runCatching { JSONObject(detail).optString("error") }.getOrNull().orEmpty().ifBlank { "Report download failed ($code)" })
            }
            val csv = connection.inputStream.bufferedReader().use { it.readText() }
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(csv) }
                ?: throw IllegalStateException("Could not open the selected file location.")
            Handler(Looper.getMainLooper()).post { done(true, "Report saved successfully.") }
        } catch (error: Exception) {
            Handler(Looper.getMainLooper()).post { done(false, error.message ?: "Report download failed.") }
        } finally { connection?.disconnect() }
    }.start()
}
@Composable
private fun AdminInfrastructure(token: String) {
    var servers by remember { mutableStateOf(org.json.JSONArray()) }
    var serverMetrics by remember { mutableStateOf(org.json.JSONArray()) }
    var metrics by remember { mutableStateOf(JSONObject()) }
    var selectedProvider by remember { mutableStateOf("all") }
    var selectedServerId by remember { mutableStateOf("") }
    var selectedRange by remember { mutableStateOf("24h") }
    var canManageInfra by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Loading infrastructure…") }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var lastMetricsAt by remember { mutableLongStateOf(0L) }
    var selectedCpu by remember { mutableIntStateOf(-1) }
    var selectedRam by remember { mutableIntStateOf(-1) }
    var selectedRequests by remember { mutableIntStateOf(-1) }
    var selectedLatency by remember { mutableIntStateOf(-1) }
    var selectedOverviewCpu by remember { mutableIntStateOf(-1) }
    var selectedOverviewRam by remember { mutableIntStateOf(-1) }
    var selectedOverviewRequests by remember { mutableIntStateOf(-1) }
    var selectedOverviewLatency by remember { mutableIntStateOf(-1) }
    var busyServer by remember { mutableStateOf("") }
    var deleteServerDataId by remember { mutableStateOf("") }
    var showDeleteServerData by remember { mutableStateOf(false) }
    fun serverList(): List<JSONObject> = (0 until servers.length()).mapNotNull { servers.optJSONObject(it) }
    fun metricFor(id: String): JSONObject? = (0 until serverMetrics.length()).mapNotNull { serverMetrics.optJSONObject(it) }.firstOrNull { it.optString("id") == id }
    fun dailyRequests(server: JSONObject): Long = metricFor(server.optString("id"))?.optLong("dailyRequests", -1L) ?: -1L
    fun quota(server: JSONObject): Long = server.optJSONObject("metadata")?.optLong("requestLimitPerDay", 0L) ?: 0L
    fun accountQuota(rows: List<JSONObject>): Long = rows.groupBy { it.optString("account_slot", it.optString("provider")) }.values.sumOf { group -> group.maxOfOrNull { quota(it) } ?: 0L }
    fun providerRequests(rows: List<JSONObject>): Long? {
        val values = rows.map { dailyRequests(it) }.filter { it >= 0L }
        return if (values.isEmpty()) null else values.sum()
    }
    fun resetCountdown(): String {
        val next = java.time.LocalDate.now(java.time.ZoneOffset.UTC).plusDays(1).atStartOfDay().toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
        val seconds = ((next - now).coerceAtLeast(0L) / 1000L)
        return String.format(Locale.US, "%02d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60)
    }
    fun refreshMetrics() {
        adminRequest(token, "GET", "/api/admin/infrastructure/metrics?range=" + selectedRange, JSONObject()) { ok, data ->
            if (ok) {
                metrics = data.optJSONObject("metrics") ?: JSONObject()
                lastMetricsAt = data.optLong("generatedAt", System.currentTimeMillis())
                serverMetrics = data.optJSONArray("serverMetrics") ?: org.json.JSONArray()
                status = data.optString("status", "Infrastructure metrics refreshed")
            } else status = data.optString("error", "Metrics unavailable")
        }
    }
    fun refresh() {
        loading = true
        adminRequest(token, "GET", "/api/admin/infrastructure/overview", JSONObject()) { ok, data ->
            loading = false
            if (ok) {
                servers = data.optJSONArray("servers") ?: org.json.JSONArray()
                canManageInfra = data.optBoolean("canManage", false)
                status = "Updated · " + java.text.SimpleDateFormat("h:mm:ss a", Locale.US)
                    .apply { timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata") }.format(java.util.Date())
            } else status = data.optString("error", "Infrastructure unavailable")
        }
        refreshMetrics()
    }
    fun updateServer(id: String, patch: JSONObject) {
        busyServer = id
        adminRequest(token, "PATCH", "/api/admin/infrastructure/servers/" + id, patch) { ok, result ->
            busyServer = ""
            status = if (ok) "Server settings saved" else result.optString("error", "Server update failed")
            refresh()
        }
    }
    LaunchedEffect(Unit) {
        refresh()
        while (true) {
            delay(15000)
            now = System.currentTimeMillis()
            refreshMetrics()
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    LaunchedEffect(selectedServerId, selectedRange) {
        selectedCpu = -1
        selectedRam = -1
        selectedRequests = -1
        selectedLatency = -1
    }
    val allServers = serverList()
    val renderServers = allServers.filter { it.optString("provider").equals("render", true) }
    val cloudflareServers = allServers.filter { it.optString("provider").equals("cloudflare", true) }
    val providerRows = if (selectedProvider == "render") renderServers else cloudflareServers
    val selectedServer = allServers.firstOrNull { it.optString("id") == selectedServerId }
    val selectedMetric = if (selectedServerId.isNotBlank()) metricFor(selectedServerId) else null
    val latest = selectedMetric?.optJSONObject("latest") ?: JSONObject()
    val series = selectedMetric?.optJSONArray("series") ?: org.json.JSONArray()
    val age = if (lastMetricsAt > 0L) (now - lastMetricsAt).coerceAtLeast(0L) / 1000L else Long.MAX_VALUE
    val overallQuota = accountQuota(allServers)
    val overallRequests = providerRequests(allServers)
    fun combinedTrend(key: String, providerFilter: String = "", divisor: Double = 1.0, sumValues: Boolean = false): Pair<List<Float>, List<String>> {
        val buckets = sortedMapOf<String, MutableList<Double>>()
        for (item in (0 until serverMetrics.length()).mapNotNull { serverMetrics.optJSONObject(it) }) {
            if (providerFilter.isNotBlank() && !item.optString("provider").equals(providerFilter, true)) continue
            val points = item.optJSONArray("series") ?: continue
            for (j in 0 until points.length()) {
                val point = points.optJSONObject(j) ?: continue
                if (key == "requests" && point.optJSONObject("metadata")?.optBoolean("requestsReported", true) == false) continue
                val value = point.optDouble(key, -1.0)
                val stamp = point.optString("captured_at")
                if (value < 0.0 || !value.isFinite() || stamp.isBlank()) continue
                buckets.getOrPut(stamp) { mutableListOf() }.add(value / divisor)
            }
        }
        val rows = buckets.map { (stamp, values) -> stamp to (if (sumValues) values.sum() else values.average()).toFloat() }
        return rows.map { it.second } to rows.map { formatIstTime(it.first) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Infrastructure", color = Color(0xFF1E1F27), fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Text("Provider groups · live server health · daily usage", color = Color(0xFF53566A), fontSize = 11.sp)
            }
            OutlinedButton(onClick = { refresh() }, enabled = !loading) { Text(if (loading) "Loading" else "Refresh") }
        }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F2FF)), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(if (age <= 90L) Color(0xFF16865C) else Color(0xFFD18A24), RoundedCornerShape(50)))
                    Spacer(Modifier.width(8.dp))
                    Text(if (age <= 90L) "LIVE DATA" else "DATA DELAYED", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.weight(1f))
                    Text(if (age < 90000L) "Updated " + age + "s ago" else "Waiting for samples", color = Color(0xFF53566A), fontSize = 10.sp)
                }
                Text(status, color = Color(0xFF53566A), fontSize = 11.sp)
                Text("Daily counters reset at 12:00 AM UTC · countdown " + resetCountdown(), color = Color(0xFF53566A), fontSize = 11.sp)
            }
        }
        if (selectedServerId.isBlank() && selectedProvider == "all") {
            Text("OVERALL · ALL PROVIDERS", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile("Servers", allServers.size.toString(), Modifier.weight(1f))
                MetricTile("Active rooms", if (metrics.isNull("activeRooms")) "—" else metrics.optInt("activeRooms").toString(), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile("API requests today", overallRequests?.toString() ?: "—", Modifier.weight(1f))
                MetricTile("Configured quota", if (overallQuota > 0L) String.format(Locale.US, "%,d", overallQuota) else "Not set", Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile("p50 latency", if (metrics.optInt("latencyP50Ms", -1) >= 0) metrics.optInt("latencyP50Ms").toString() + " ms" else "—", Modifier.weight(1f))
                MetricTile("p95 latency", if (metrics.optInt("latencyP95Ms", -1) >= 0) metrics.optInt("latencyP95Ms").toString() + " ms" else "—", Modifier.weight(1f))
            }
            if (overallQuota > 0L) {
                Text("ALL SERVERS · " + (overallRequests?.let { String.format(Locale.US, "%,d", it) } ?: "—") + " / " + String.format(Locale.US, "%,d", overallQuota) + " requests today", color = Color(0xFF1E1F27), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                LinearProgressIndicator(progress = { ((overallRequests ?: 0L).toFloat() / overallQuota.toFloat()).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                Text("Quota countdown " + resetCountdown() + " · " + String.format(Locale.US, "%,d", (overallQuota - (overallRequests ?: 0L)).coerceAtLeast(0L)) + " remaining", color = Color(0xFF53566A), fontSize = 10.sp)
            }
            Text("PROVIDERS", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            listOf("render" to renderServers, "cloudflare" to cloudflareServers).forEach { pair ->
                val provider = pair.first
                val rows = pair.second
                val label = if (provider == "render") "Render" else "Cloudflare"
                val requests = providerRequests(rows)
                val limit = accountQuota(rows)
                val healthy = rows.count { it.optString("health").lowercase() in setOf("reachable", "healthy", "ok", "live") }
                Card(Modifier.fillMaxWidth().clickable { selectedProvider = provider }, colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, color = Color(0xFF1E1F27), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            Text(rows.size.toString() + " servers  ›", color = Color(0xFF246FE5), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Text(healthy.toString() + " / " + rows.size + " reachable · " + (requests?.let { String.format(Locale.US, "%,d", it) } ?: "No request samples") + " requests today", color = Color(0xFF53566A), fontSize = 11.sp)
                        if (limit > 0L) {
                            Text(String.format(Locale.US, "%,d", requests ?: 0L) + " / " + String.format(Locale.US, "%,d", limit) + " requests · resets in " + resetCountdown(), color = Color(0xFF1E1F27), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            LinearProgressIndicator(progress = { ((requests ?: 0L).toFloat() / limit.toFloat()).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        } else Text("Daily request quota not configured for this provider", color = Color(0xFF53566A), fontSize = 10.sp)
                        Text("Tap to view all " + label + " servers", color = Color(0xFF246FE5), fontSize = 11.sp)
                    }
                }
            }
            Text("LIVE LOAD", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile("CPU", if (metrics.isNull("cpuPercent")) "—" else metrics.optDouble("cpuPercent").toInt().toString() + "%", Modifier.weight(1f))
                MetricTile("RAM", if (metrics.isNull("ramPercent")) "—" else metrics.optDouble("ramPercent").toInt().toString() + "%", Modifier.weight(1f))
                MetricTile("Errors / 5m", if (metrics.isNull("errors5m")) "—" else metrics.optInt("errors5m").toString(), Modifier.weight(1f))
            }
            Text("OVERALL LOAD GRAPHS · TOUCH ANY POINT", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
            val renderCpuTrend = combinedTrend("cpu_percent", "render")
            val cloudflareCpuTrend = combinedTrend("cpu_time_p99_us", "cloudflare", 1000.0)
            val ramTrend = combinedTrend("memory_percent")
            val requestTrend = combinedTrend("requests", sumValues = true)
            val latencyTrend = combinedTrend("latency_p95_ms")
            Text("Render CPU · %", color = Color(0xFF53566A), fontSize = 11.sp)
            if (renderCpuTrend.first.isNotEmpty()) InteractiveActivityGraph(renderCpuTrend.first, selectedOverviewCpu, { selectedOverviewCpu = it }, renderCpuTrend.second, "%") else AdminCard("Render CPU", "Waiting for Render CPU samples.")
            Text("Cloudflare CPU time p99 · ms", color = Color(0xFF53566A), fontSize = 11.sp)
            if (cloudflareCpuTrend.first.isNotEmpty()) InteractiveActivityGraph(cloudflareCpuTrend.first, selectedOverviewCpu, { selectedOverviewCpu = it }, cloudflareCpuTrend.second, " ms") else AdminCard("Cloudflare CPU", "Waiting for Cloudflare CPU samples.")
            Text("Average RAM · %", color = Color(0xFF53566A), fontSize = 11.sp)
            if (ramTrend.first.isNotEmpty()) InteractiveActivityGraph(ramTrend.first, selectedOverviewRam, { selectedOverviewRam = it }, ramTrend.second, "%") else AdminCard("RAM", "Waiting for RAM samples.")
            Text("Total API requests per sample", color = Color(0xFF53566A), fontSize = 11.sp)
            if (requestTrend.first.isNotEmpty()) InteractiveActivityGraph(requestTrend.first, selectedOverviewRequests, { selectedOverviewRequests = it }, requestTrend.second, " req") else AdminCard("API requests", "Waiting for request samples.")
            Text("Latency p95 · ms", color = Color(0xFF53566A), fontSize = 11.sp)
            if (latencyTrend.first.isNotEmpty()) InteractiveActivityGraph(latencyTrend.first, selectedOverviewLatency, { selectedOverviewLatency = it }, latencyTrend.second, " ms") else AdminCard("Latency", "Waiting for latency samples.")
        } else if (selectedServerId.isBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { selectedProvider = "all" }) { Text("‹ Overall") }
                Text(if (selectedProvider == "render") "RENDER SERVERS" else "CLOUDFLARE SERVERS", color = Color(0xFF246FE5), fontSize = 12.sp, fontWeight = FontWeight.Black)
            }
            val providerRequestsToday = providerRequests(providerRows)
            val providerQuotaTotal = accountQuota(providerRows)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile("Servers", providerRows.size.toString(), Modifier.weight(1f))
                MetricTile("Requests today", providerRequestsToday?.let { String.format(Locale.US, "%,d", it) } ?: "—", Modifier.weight(1f))
            }
            if (providerQuotaTotal > 0L) {
                Text(String.format(Locale.US, "%,d", providerRequestsToday ?: 0L) + " / " + String.format(Locale.US, "%,d", providerQuotaTotal) + " · " + resetCountdown() + " until UTC reset", color = Color(0xFF1E1F27), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                LinearProgressIndicator(progress = { ((providerRequestsToday ?: 0L).toFloat() / providerQuotaTotal.toFloat()).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            }
            for (server in providerRows) {
                val id = server.optString("id")
                val sample = metricFor(id)?.optJSONObject("latest") ?: JSONObject()
                val ping = server.optInt("latencyMs", -1)
                val reqs = dailyRequests(server)
                val accountRows = if (server.optString("provider").equals("cloudflare", true)) providerRows.filter { it.optString("account_slot") == server.optString("account_slot") } else listOf(server)
                val displayedRequests = if (server.optString("provider").equals("cloudflare", true)) providerRequests(accountRows) ?: reqs.takeIf { it >= 0L } ?: -1L else reqs
                val limit = if (server.optString("provider").equals("cloudflare", true)) accountQuota(accountRows) else quota(server)
                val sharedWith = server.optJSONObject("metadata")?.optString("quotaSharedWith").orEmpty()
                val health = server.optString("health", "unknown")
                Card(Modifier.fillMaxWidth().clickable { selectedServerId = id }, colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(15.dp)) {
                    Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(server.optString("name", id), color = Color(0xFF1E1F27), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(server.optString("role").replace("-", " ") + " · " + id, color = Color(0xFF53566A), fontSize = 10.sp)
                            }
                            Text(health.uppercase(), color = if (health.equals("reachable", true)) Color(0xFF1F7157) else Color(0xFFB0384A), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MetricTile("Ping", if (ping >= 0) ping.toString() + " ms" else "—", Modifier.weight(1f))
                            MetricTile("Rooms", if (sample.isNull("active_rooms")) "—" else sample.optInt("active_rooms").toString(), Modifier.weight(1f))
                            MetricTile("CPU", if (!sample.isNull("cpu_percent")) sample.optDouble("cpu_percent").toInt().toString() + "%" else if (!sample.isNull("cpu_time_p99_us")) (sample.optDouble("cpu_time_p99_us") / 1000.0).toInt().toString() + " ms" else "—", Modifier.weight(1f))
                            MetricTile("RAM", if (sample.isNull("memory_percent")) "—" else sample.optDouble("memory_percent").toInt().toString() + "%", Modifier.weight(1f))
                        }
                        when {
                            limit > 0L -> {
                                Text((if (displayedRequests >= 0L) String.format(Locale.US, "%,d", displayedRequests) else "—") + " / " + String.format(Locale.US, "%,d", limit) + " requests today · resets in " + resetCountdown() + if (sharedWith.isNotBlank()) " · shared account usage" else "", color = Color(0xFF1E1F27), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                LinearProgressIndicator(progress = { (displayedRequests.coerceAtLeast(0L).toFloat() / limit.toFloat()).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            }
                            else -> Text("Requests today: " + (if (reqs >= 0L) String.format(Locale.US, "%,d", reqs) else "No samples") + " · quota not configured", color = Color(0xFF53566A), fontSize = 10.sp)
                        }
                        Text("Tap for full server details  ›", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { selectedServerId = "" }) { Text("‹ " + if (selectedProvider == "render") "Render servers" else "Cloudflare servers") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { selectedProvider = "all"; selectedServerId = "" }) { Text("Overall") }
            }
            Text(selectedServer?.optString("name", selectedServerId) ?: selectedServerId, color = Color(0xFF1E1F27), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text((selectedServer?.optString("provider") ?: "server").uppercase() + " · " + selectedServer?.optString("role") + " · " + selectedServer?.optString("endpoint"), color = Color(0xFF53566A), fontSize = 10.sp)
            val reqs = selectedServer?.let { dailyRequests(it) } ?: -1L
            val selectedAccountRows = if (selectedServer?.optString("provider") == "cloudflare") allServers.filter { it.optString("account_slot") == selectedServer.optString("account_slot") } else listOfNotNull(selectedServer)
            val displayRequests = if (selectedServer?.optString("provider") == "cloudflare") providerRequests(selectedAccountRows) ?: reqs else reqs
            val limit = if (selectedServer?.optString("provider") == "cloudflare") accountQuota(selectedAccountRows) else selectedServer?.let { quota(it) } ?: 0L
            val shared = selectedServer?.optJSONObject("metadata")?.optString("quotaSharedWith").orEmpty()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                MetricTile("Health", selectedServer?.optString("health", "—")?.uppercase() ?: "—", Modifier.weight(1f))
                MetricTile("Ping", selectedServer?.optInt("latencyMs", -1)?.let { if (it >= 0) it.toString() + " ms" else "—" } ?: "—", Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                MetricTile("Active rooms", if (latest.isNull("active_rooms")) "—" else latest.optInt("active_rooms").toString(), Modifier.weight(1f))
                MetricTile("Connected members", if (latest.isNull("connected_members")) "—" else latest.optInt("connected_members").toString(), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                MetricTile("CPU / CPU time", if (!latest.isNull("cpu_percent")) latest.optDouble("cpu_percent").toInt().toString() + "%" else if (!latest.isNull("cpu_time_p99_us")) (latest.optDouble("cpu_time_p99_us") / 1000.0).toInt().toString() + " ms p99" else "—", Modifier.weight(1f))
                MetricTile("RAM", if (latest.isNull("memory_percent")) "—" else latest.optDouble("memory_percent").toInt().toString() + "%", Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                MetricTile("Disk", if (latest.isNull("disk_percent")) "—" else latest.optDouble("disk_percent").toInt().toString() + "%", Modifier.weight(1f))
                MetricTile("Errors today", selectedMetric?.optLong("dailyErrors")?.toString() ?: "—", Modifier.weight(1f))
            }
            if (limit > 0L) {
                Text("DAILY API REQUESTS" + if (shared.isNotBlank()) " · SHARED ACCOUNT" else "", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
                Text((if (displayRequests >= 0L) String.format(Locale.US, "%,d", displayRequests) else "—") + " / " + String.format(Locale.US, "%,d", limit) + " requests · " + String.format(Locale.US, "%,d", (limit - displayRequests.coerceAtLeast(0L)).coerceAtLeast(0L)) + " remaining", color = Color(0xFF1E1F27), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                LinearProgressIndicator(progress = { (displayRequests.coerceAtLeast(0L).toFloat() / limit.toFloat()).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                Text("Live reset countdown " + resetCountdown() + " · UTC day" + if (shared.isNotBlank()) " · shared with " + shared else "", color = Color(0xFF53566A), fontSize = 10.sp)
            } else {
                AdminCard("Daily API requests", if (reqs >= 0L) String.format(Locale.US, "%,d", reqs) + " requests recorded today" else "No per-server request sample yet. The count appears when the server reports it.")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("1h", "24h", "7d", "30d").forEach { range ->
                    if (selectedRange == range) Button(onClick = { selectedRange = range; refreshMetrics() }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 5.dp, vertical = 7.dp)) { Text(range) }
                    else OutlinedButton(onClick = { selectedRange = range; refreshMetrics() }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 5.dp, vertical = 7.dp)) { Text(range) }
                }
            }
            fun graph(key: String, divisor: Double = 1.0): Pair<List<Float>, List<String>> {
                val values = mutableListOf<Float>()
                val labels = mutableListOf<String>()
                for (i in 0 until series.length()) {
                    val point = series.optJSONObject(i) ?: continue
                    val value = point.optDouble(key, -1.0)
                    if (value < 0.0 || !value.isFinite()) continue
                    values.add((value / divisor).toFloat())
                    labels.add(formatIstTime(point.optString("captured_at")))
                }
                return values to labels
            }
            val isCloudflare = selectedServer?.optString("provider") == "cloudflare"
            val cpu = graph(if (isCloudflare) "cpu_time_p99_us" else "cpu_percent", if (isCloudflare) 1000.0 else 1.0)
            val ram = graph("memory_percent")
            val requests = graph("requests")
            val latency = graph("latency_p95_ms")
            Text("SERVER LOAD HISTORY · " + selectedRange.uppercase(), color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
            Text(if (isCloudflare) "CPU time p99 · ms" else "CPU usage · %", color = Color(0xFF53566A), fontSize = 11.sp)
            if (cpu.first.isNotEmpty()) InteractiveActivityGraph(cpu.first, selectedCpu, { selectedCpu = it }, cpu.second, if (isCloudflare) " ms" else "%") else AdminCard("CPU history", "No CPU samples have been recorded for this server.")
            Text("RAM usage · %", color = Color(0xFF53566A), fontSize = 11.sp)
            if (ram.first.isNotEmpty()) InteractiveActivityGraph(ram.first, selectedRam, { selectedRam = it }, ram.second, "%") else AdminCard("RAM history", "No RAM samples have been recorded for this server.")
            Text("API requests per sample", color = Color(0xFF53566A), fontSize = 11.sp)
            if (requests.first.isNotEmpty()) InteractiveActivityGraph(requests.first, selectedRequests, { selectedRequests = it }, requests.second, " req") else AdminCard("Request history", "No request samples have been recorded for this server.")
            Text("Latency p95 · ms", color = Color(0xFF53566A), fontSize = 11.sp)
            if (latency.first.isNotEmpty()) InteractiveActivityGraph(latency.first, selectedLatency, { selectedLatency = it }, latency.second, " ms") else AdminCard("Latency history", "No latency samples have been recorded for this server.")
            if (canManageInfra && selectedServer != null) {
                Divider(color = Color(0xFFBDCEE3))
                Text("SERVER CONTROLS", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Accept new rooms / traffic", color = Color(0xFF1E1F27), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        Text("Disable to stop new traffic being routed here", color = Color(0xFF53566A), fontSize = 10.sp)
                    }
                    Switch(checked = selectedServer.optBoolean("enabled", true), enabled = busyServer != selectedServerId, onCheckedChange = { updateServer(selectedServerId, JSONObject().put("enabled", it)) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Pause new room creation", color = Color(0xFF1E1F27), fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = selectedServer.optBoolean("paused", false), enabled = busyServer != selectedServerId, onCheckedChange = { updateServer(selectedServerId, JSONObject().put("paused", it)) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Drain server", color = Color(0xFF1E1F27), fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = selectedServer.optBoolean("drain", false), enabled = busyServer != selectedServerId, onCheckedChange = { updateServer(selectedServerId, JSONObject().put("drain", it)) })
                }
                OutlinedButton(onClick = { deleteServerDataId = selectedServerId; showDeleteServerData = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Delete this server's saved data", color = Color(0xFFB0384A))
                }
            }
        }
        if (showDeleteServerData) AlertDialog(
            onDismissRequest = { showDeleteServerData = false },
            title = { Text("Delete server telemetry?") },
            text = { Text("This permanently removes live and archived metrics for " + deleteServerDataId + ". It does not stop or delete the actual server.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteServerData = false
                    busyServer = deleteServerDataId
                    adminRequest(token, "DELETE", "/api/admin/infrastructure/servers/" + deleteServerDataId + "/data", JSONObject()) { ok, result ->
                        busyServer = ""
                        status = if (ok) "Saved telemetry deleted" else result.optString("error", "Delete failed")
                        refresh()
                    }
                }, enabled = busyServer.isBlank()) { Text("Delete data", color = Color(0xFFB0384A)) }
            },
            dismissButton = { TextButton(onClick = { showDeleteServerData = false }) { Text("Cancel") } }
        )
    }
}
private fun formatIstTime(raw: String): String {
    if (raw.isBlank() || raw == "—") return "—"
    val instant = runCatching { Instant.parse(raw) }.getOrElse {
        runCatching { OffsetDateTime.parse(raw).toInstant() }.getOrElse {
            runCatching { LocalDateTime.parse(raw).toInstant(java.time.ZoneOffset.UTC) }.getOrNull()
        }
    } ?: return raw
    return instant.atZone(ZoneId.of("Asia/Kolkata")).format(DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US))
}
@Composable
private fun AdminActionInfo(token: String) {
    var data by remember { mutableStateOf(JSONObject()) }
    var status by remember { mutableStateOf("Loading today's action telemetry…") }
    var busy by remember { mutableStateOf(false) }
    fun refresh() {
        busy = true
        adminRequest(token, "GET", "/api/admin/actions/summary", JSONObject()) { ok, result ->
            busy = false
            if (ok) {
                data = result
                status = "Today · IST · refreshed " + java.text.SimpleDateFormat("h:mm:ss a", Locale.US)
                    .apply { timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata") }.format(java.util.Date())
            } else status = result.optString("error", "Action information unavailable")
        }
    }
    LaunchedEffect(token) { refresh(); while (true) { delay(30000); refresh() } }
    val totals = data.optJSONObject("totals") ?: JSONObject()
    val coverage = data.optJSONObject("coverage") ?: JSONObject()
    val eventRows = data.optJSONArray("eventTypes") ?: org.json.JSONArray()
    val auditRows = data.optJSONArray("auditActions") ?: org.json.JSONArray()
    val serverRows = data.optJSONArray("serverStats") ?: org.json.JSONArray()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Action information", color = Color(0xFF1E1F27), fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(status, color = Color(0xFF53566A), fontSize = 11.sp)
            }
            OutlinedButton(onClick = { refresh() }, enabled = !busy) { Text(if (busy) "Loading…" else "Refresh") }
        }
        Text("DAILY TOTALS · ALL SERVERS", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("API requests", totals.optLong("apiRequests", 0).toString(), Modifier.weight(1f))
            MetricTile("API errors", totals.optLong("apiErrors", 0).toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("App events", totals.optInt("appEvents", 0).toString(), Modifier.weight(1f))
            MetricTile("Token / auth", if (coverage.optBoolean("tokens")) totals.optInt("tokenRequests", 0).toString() else "Not tracked", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Party / room", if (coverage.optBoolean("parties")) totals.optInt("parties", 0).toString() else "Not tracked", Modifier.weight(1f))
            MetricTile("Calling", if (coverage.optBoolean("calls")) totals.optInt("calls", 0).toString() else "Not tracked", Modifier.weight(1f))
            MetricTile("Messaging", if (coverage.optBoolean("messages")) totals.optInt("messages", 0).toString() else "Not tracked", Modifier.weight(1f))
        }
        Text("PER-SERVER ACTIVITY", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
        if (serverRows.length() == 0) AdminCard("No per-server request telemetry", "Current telemetry batches do not include server IDs. Attribution appears when each server reports its own ID.")
        else for (i in 0 until serverRows.length()) {
            val row = serverRows.optJSONObject(i) ?: continue
            val latency = row.optDouble("latencyP95Ms", -1.0)
            AdminCard(row.optString("serverId", "Unknown server"),
                row.optString("provider", "unknown").uppercase() + " · " + row.optLong("requests") + " requests today · " +
                    row.optLong("errors") + " errors · p95 " + (if (latency >= 0) latency.toInt().toString() + " ms" else "—") +
                    " · active rooms " + row.optInt("activeRooms"))
        }
        Text("EVENT BREAKDOWN", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
        if (eventRows.length() == 0) AdminCard("No action events recorded", "Calling, messaging and party actions need explicit server-side event instrumentation.")
        else for (i in 0 until eventRows.length()) {
            val row = eventRows.optJSONObject(i) ?: continue
            AdminCard(row.optString("_id", "Unknown event"), row.optInt("count").toString() + " event(s) today")
        }
        AdminCard("Coverage note", "Uninstrumented calling, messaging or party actions are labelled Not tracked instead of showing a misleading zero.")
        Text("ADMIN ACTION HISTORY", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
        if (auditRows.length() == 0) AdminCard("No admin actions recorded today", "Role changes, telemetry deletion and room control actions will appear here after they occur.")
        else for (i in 0 until auditRows.length()) {
            val row = auditRows.optJSONObject(i) ?: continue
            AdminCard(row.optString("_id", "Admin action"), row.optInt("count").toString() + " action(s) today")
        }
    }
}
@Composable
private fun AdminRoles(token: String) {
    var roles by remember { mutableStateOf(org.json.JSONArray()) }
    var assignments by remember { mutableStateOf(org.json.JSONArray()) }
    var permissions by remember { mutableStateOf(org.json.JSONArray()) }
    var status by remember { mutableStateOf("Loading email-based admin roles…") }
    var roleName by remember { mutableStateOf("") }
    var targetEmail by remember { mutableStateOf("") }
    var selectedRole by remember { mutableStateOf("viewer") }
    var selectedPermissions by remember { mutableStateOf(setOf<String>()) }
    var busy by remember { mutableStateOf(false) }
    var canManageRoles by remember { mutableStateOf(false) }
    var revokeEmail by remember { mutableStateOf("") }
    var showRevoke by remember { mutableStateOf(false) }
    fun refresh() {
        busy = true
        adminRequest(token, "GET", "/api/admin/roles", JSONObject()) { ok, data ->
            busy = false
            if (ok) {
                roles = data.optJSONArray("roles") ?: org.json.JSONArray()
                assignments = data.optJSONArray("assignments") ?: org.json.JSONArray()
                permissions = data.optJSONArray("permissions") ?: org.json.JSONArray()
                canManageRoles = data.optBoolean("canManage", false)
                status = assignments.length().toString() + " email account(s) · Owner controlled"
                if ((0 until roles.length()).none { roles.optJSONObject(it)?.optString("name") == selectedRole }) selectedRole = "viewer"
            } else status = data.optString("error", "Role list unavailable")
        }
    }
    LaunchedEffect(token) { refresh() }
    Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text("Admin roles & access", color = Color(0xFF1E1F27), fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(status, color = Color(0xFF53566A), fontSize = 11.sp)
            }
            OutlinedButton(onClick = { refresh() }, enabled = !busy) { Text("Refresh") }
        }
        AdminCard("Owner account", "mranit66@gmail.com · Full access · Protected primary Owner")
        Text("ASSIGN ROLE BY EMAIL", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
        if (canManageRoles) {
            OutlinedTextField(
                value = targetEmail,
                onValueChange = { targetEmail = it.trimStart() },
                label = { Text("Admin email address") },
                placeholder = { Text("person@example.com") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Text("Choose permissions preset", color = Color(0xFF53566A), fontSize = 11.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in 0 until roles.length()) {
                    val name = roles.optJSONObject(i)?.optString("name").orEmpty()
                    if (name.isNotBlank()) FilterChip(selected = selectedRole == name, onClick = { selectedRole = name }, label = { Text(name.replaceFirstChar { it.uppercase() }) })
                }
            }
            Button(
                onClick = {
                    busy = true
                    val payload = JSONObject().put("email", targetEmail.trim().lowercase()).put("role", selectedRole)
                    adminRequest(token, "POST", "/api/admin/roles/assignments", payload) { ok, result ->
                        busy = false
                        status = if (ok) "Role assigned to " + result.optString("email") else result.optString("error", "Role assignment failed")
                        if (ok) targetEmail = ""
                        refresh()
                    }
                },
                enabled = !busy && targetEmail.contains("@") && selectedRole.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "Saving…" else "Assign role") }
        } else {
            AdminCard("Read only", "Only the primary Owner can assign, change or revoke email-based admin access.")
        }
        Divider(color = Color(0xFFBDCEE3))
        Text("ADMIN EMAIL ACCOUNTS", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
        if (assignments.length() == 0) AdminCard("No admin assignments", "Add an email address above to grant access.")
        for (i in 0 until assignments.length()) {
            val assignment = assignments.optJSONObject(i) ?: continue
            val email = assignment.optString("email")
            val role = assignment.optString("role", "viewer")
            val protectedOwner = assignment.optBoolean("protected", false)
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(email, color = Color(0xFF1E1F27), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(if (protectedOwner) "PRIMARY OWNER · FULL ACCESS" else "ROLE · " + role.uppercase(), color = Color(0xFF246FE5), fontWeight = FontWeight.Bold, fontSize = 10.sp)
                        }
                        if (protectedOwner) Text("OWNER", color = Color(0xFF1F7157), fontSize = 10.sp, fontWeight = FontWeight.Black)
                    }
                    if (!protectedOwner && canManageRoles) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            var changeRole by remember(email, role) { mutableStateOf(role) }
                            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (j in 0 until roles.length()) {
                                    val name = roles.optJSONObject(j)?.optString("name").orEmpty()
                                    if (name.isNotBlank()) FilterChip(selected = changeRole == name, onClick = { changeRole = name }, label = { Text(name) })
                                }
                            }
                            TextButton(enabled = !busy && changeRole != role, onClick = {
                                busy = true
                                adminRequest(token, "POST", "/api/admin/roles/assignments", JSONObject().put("email", email).put("role", changeRole)) { ok, result ->
                                    busy = false
                                    status = if (ok) "Updated " + email else result.optString("error", "Role update failed")
                                    refresh()
                                }
                            }) { Text("Save") }
                        }
                        TextButton(onClick = { revokeEmail = email; showRevoke = true }, enabled = !busy) {
                            Text("Revoke access", color = Color(0xFFB0384A))
                        }
                    }
                }
            }
        }
        Divider(color = Color(0xFFBDCEE3))
        Text("ROLE PERMISSIONS", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
        for (i in 0 until roles.length()) {
            val role = roles.optJSONObject(i) ?: continue
            val names = role.optJSONArray("permissions") ?: org.json.JSONArray()
            AdminCard(role.optString("name").uppercase(), (0 until names.length()).map { names.optString(it) }.joinToString(" · "))
        }
        if (canManageRoles) {
            Divider(color = Color(0xFFBDCEE3))
            Text("CREATE CUSTOM ROLE", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
            OutlinedTextField(roleName, { roleName = it }, label = { Text("Role name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            for (i in 0 until permissions.length()) {
                val permission = permissions.optString(i)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = permission in selectedPermissions, onCheckedChange = { checked ->
                        selectedPermissions = if (checked) selectedPermissions + permission else selectedPermissions - permission
                    })
                    Text(permission, color = Color(0xFF1E1F27), fontSize = 12.sp)
                }
            }
            Button(enabled = !busy && roleName.trim().length >= 2 && selectedPermissions.isNotEmpty(), onClick = {
                busy = true
                adminRequest(token, "POST", "/api/admin/roles", JSONObject().put("name", roleName.trim()).put("permissions", org.json.JSONArray(selectedPermissions.toList()))) { ok, result ->
                    busy = false
                    status = if (ok) "Custom role saved" else result.optString("error", "Role creation failed")
                    if (ok) { roleName = ""; selectedPermissions = emptySet(); refresh() }
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("Create custom role") }
        }
        if (showRevoke) AlertDialog(
            onDismissRequest = { showRevoke = false },
            title = { Text("Revoke admin access?") },
            text = { Text("The email " + revokeEmail + " will no longer be able to access CastDoo Admin.") },
            confirmButton = { TextButton(onClick = {
                showRevoke = false
                busy = true
                adminRequest(token, "DELETE", "/api/admin/roles/assignments/" + java.net.URLEncoder.encode(revokeEmail, "UTF-8"), JSONObject()) { ok, result ->
                    busy = false
                    status = if (ok) "Admin access revoked" else result.optString("error", "Revoke failed")
                    refresh()
                }
            }) { Text("Revoke", color = Color(0xFFB0384A)) } },
            dismissButton = { TextButton(onClick = { showRevoke = false }) { Text("Cancel") } }
        )
    }
}
@Composable
private fun AdminOperations(token: String) {
    var canManageInfra by remember { mutableStateOf(false) }
    var servers by remember { mutableStateOf(org.json.JSONArray()) }
    var rooms by remember { mutableStateOf(org.json.JSONArray()) }
    var serverResults by remember { mutableStateOf(org.json.JSONArray()) }
    var status by remember { mutableStateOf("Checking live party infrastructure…") }
    var roomsStatus by remember { mutableStateOf("Loading live rooms…") }
    var canManage by remember { mutableStateOf(false) }
    var busyServer by remember { mutableStateOf("") }
    var roomActionBusy by remember { mutableStateOf(false) }
    var pendingRoom by remember { mutableStateOf<JSONObject?>(null) }
    var pendingAction by remember { mutableStateOf("stop") }
    fun refresh() {
        adminRequest(token, "GET", "/api/admin/infrastructure/overview", JSONObject()) { ok, data ->
            if (ok) {
                servers = data.optJSONArray("servers") ?: org.json.JSONArray()
                canManageInfra = data.optBoolean("canManage", false)
                status = servers.length().toString() + " infrastructure servers · live health checks"
            } else status = data.optString("error", "Infrastructure status unavailable")
        }
        adminRequest(token, "GET", "/api/admin/operations/rooms", JSONObject()) { ok, data ->
            if (ok) {
                rooms = data.optJSONArray("rooms") ?: org.json.JSONArray()
                serverResults = data.optJSONArray("servers") ?: org.json.JSONArray()
                canManage = data.optBoolean("canManage", false)
                roomsStatus = rooms.length().toString() + " active rooms · " + data.optInt("availableServers") + " servers connected · " + data.optInt("unavailableServers") + " unavailable"
            } else {
                rooms = org.json.JSONArray()
                roomsStatus = data.optString("error", "Live room directory unavailable")
            }
        }
    }
    LaunchedEffect(token) { refresh(); while (true) { delay(20000); refresh() } }
    Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Text("Live operations", color = Color(0xFF1E1F27), fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF53566A), fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Active rooms", rooms.length().toString(), Modifier.weight(1f))
            MetricTile("Party servers", servers.length().toString(), Modifier.weight(1f))
        }
        Text("LIVE PARTIES & CALL ROOMS", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
        Text(roomsStatus, color = Color(0xFF53566A), fontSize = 11.sp)
        OutlinedButton(onClick = { refresh() }, modifier = Modifier.fillMaxWidth()) { Text("Refresh live rooms") }
        if (rooms.length() == 0) AdminCard("No active rooms returned", "If some servers are marked unavailable below, their admin control route or shared control token still needs deployment.")
        for (i in 0 until rooms.length()) {
            val room = rooms.optJSONObject(i) ?: continue
            val roomId = room.optString("roomId")
            val serverId = room.optString("serverId")
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(15.dp)) {
                Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(room.optString("name", "Party room"), color = Color(0xFF1E1F27), fontWeight = FontWeight.Bold)
                            Text(roomId + " · " + room.optString("visibility", "unknown").uppercase(), color = Color(0xFF53566A), fontSize = 10.sp)
                        }
                        Text(room.optInt("memberCount").toString() + "/" + room.optInt("maxMembers", 6), color = Color(0xFF246FE5), fontWeight = FontWeight.Bold)
                    }
                    Text(room.optString("serverName", serverId) + " · " + room.optString("provider").uppercase(), color = Color(0xFF53566A), fontSize = 11.sp)
                    val members = room.optJSONArray("members") ?: org.json.JSONArray()
                    if (members.length() > 0) {
                        Text("Members: " + (0 until members.length()).mapNotNull { members.optJSONObject(it)?.optString("displayName") }.joinToString(", "), color = Color(0xFF53566A), fontSize = 10.sp)
                    }
                    if (canManage) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { pendingRoom = room; pendingAction = "stop" }, enabled = !roomActionBusy, modifier = Modifier.weight(1f)) { Text("Stop call / room", color = Color(0xFFB0384A)) }
                        OutlinedButton(onClick = { pendingRoom = room; pendingAction = "delete" }, enabled = !roomActionBusy, modifier = Modifier.weight(1f)) { Text("Delete room", color = Color(0xFFB0384A)) }
                    }
                }
            }
        }
        if (serverResults.length() > 0) {
            Text("SERVER CONTROL COVERAGE", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
            for (i in 0 until serverResults.length()) {
                val item = serverResults.optJSONObject(i) ?: continue
                if (!item.optBoolean("available")) AdminCard(item.optString("serverName", item.optString("serverId")), "Room control unavailable · " + item.optString("error", "Not connected"))
            }
        }
        if (pendingRoom != null) {
            val room = pendingRoom!!
            val roomId = room.optString("roomId")
            val serverId = room.optString("serverId")
            AlertDialog(
                onDismissRequest = { if (!roomActionBusy) pendingRoom = null },
                title = { Text(if (pendingAction == "stop") "Stop this live room?" else "Delete this live room?") },
                text = { Text(if (pendingAction == "stop") "This ends active call connections in room " + roomId + " but keeps the party room available." else "This permanently deletes party room " + roomId + " and disconnects all members. This cannot be undone.") },
                confirmButton = { TextButton(onClick = {
                    roomActionBusy = true
                    adminRequest(token, "POST", "/api/admin/operations/rooms/" + serverId + "/" + roomId + "/" + pendingAction, JSONObject()) { ok, result ->
                        roomActionBusy = false
                        pendingRoom = null
                        roomsStatus = if (ok) "Room " + roomId + " " + pendingAction + " completed." else result.optString("error", "Room action failed")
                        refresh()
                    }
                }, enabled = !roomActionBusy) { Text(if (pendingAction == "stop") "Stop room" else "Delete room", color = Color(0xFFB0384A)) } },
                dismissButton = { TextButton(onClick = { pendingRoom = null }, enabled = !roomActionBusy) { Text("Cancel") } }
            )
        }
        Text("SERVER ADMISSION CONTROLS", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
        for (i in 0 until servers.length()) {
            val server = servers.optJSONObject(i) ?: continue
            val id = server.optString("id")
            val ping = server.optInt("pingMs", server.optInt("latencyMs", -1))
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(15.dp)) {
                Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(server.optString("name", id), color = Color(0xFF1E1F27), fontWeight = FontWeight.Bold)
                    Text(server.optString("provider").uppercase() + " · " + server.optString("health") + " · Ping " + if (ping >= 0) ping.toString() + " ms" else "unavailable", color = Color(0xFF53566A), fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = canManageInfra && busyServer != id && server.optString("role") != "admin-api", onClick = {
                            busyServer = id
                            adminRequest(token, "PATCH", "/api/admin/infrastructure/servers/" + id, JSONObject().put("paused", !server.optBoolean("paused"))) { ok, result ->
                                busyServer = ""; status = if (ok) "Server room admission updated" else result.optString("error", "Update failed"); refresh()
                            }
                        }, modifier = Modifier.weight(1f)) { Text(if (server.optBoolean("paused")) "Resume rooms" else "Pause new rooms") }
                        OutlinedButton(enabled = busyServer != id && server.optString("role") != "admin-api", onClick = {
                            busyServer = id
                            adminRequest(token, "PATCH", "/api/admin/infrastructure/servers/" + id, JSONObject().put("drain", !server.optBoolean("drain"))) { ok, result ->
                                busyServer = ""; status = if (ok) "Server drain policy updated" else result.optString("error", "Update failed"); refresh()
                            }
                        }, modifier = Modifier.weight(1f)) { Text(if (server.optBoolean("drain")) "Stop draining" else "Drain") }
                    }
                }
            }
        }
    }
}
@Composable
private fun AdminSupportInbox(token: String) {
    var conversations by remember { mutableStateOf(emptyList<JSONObject>()) }
    var selectedId by remember { mutableStateOf("") }
    var selectedConversation by remember { mutableStateOf<JSONObject?>(null) }
    var messages by remember { mutableStateOf(emptyList<JSONObject>()) }
    var draft by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Loading support inbox…") }
    var sending by remember { mutableStateOf(false) }
    fun refreshInbox() {
        adminRequest(token, "GET", "/api/admin/support/conversations", JSONObject()) { ok, data ->
            if (ok) {
                val arr = data.optJSONArray("conversations")
                conversations = (0 until (arr?.length() ?: 0)).mapNotNull { arr?.optJSONObject(it) }
                status = "${conversations.size} support conversation(s) · live refresh"
                if (selectedId.isBlank() && conversations.isNotEmpty()) selectedId = conversations.first().optString("id")
            } else status = data.optString("error", "Support inbox unavailable")
        }
    }
    fun refreshMessages(id: String) {
        if (id.isBlank()) return
        adminRequest(token, "GET", "/api/admin/support/conversations/$id/messages", JSONObject()) { ok, data ->
            if (ok) {
                selectedConversation = data.optJSONObject("conversation")
                val arr = data.optJSONArray("messages")
                messages = (0 until (arr?.length() ?: 0)).mapNotNull { arr?.optJSONObject(it) }
            } else status = data.optString("error", "Could not load conversation")
        }
    }
    fun sendReply() {
        val id = selectedId
        val value = draft.trim()
        if (id.isBlank() || value.isBlank() || sending) return
        sending = true
        adminRequest(token, "POST", "/api/admin/support/conversations/$id/messages", JSONObject().put("message", value)) { ok, data ->
            sending = false
            if (ok) { draft = ""; refreshMessages(id); refreshInbox() }
            else status = data.optString("error", "Reply failed")
        }
    }
    LaunchedEffect(token) {
        refreshInbox()
        while (true) { delay(8000); refreshInbox() }
    }
    LaunchedEffect(selectedId) {
        if (selectedId.isNotBlank()) {
            refreshMessages(selectedId)
            while (true) { delay(2500); refreshMessages(selectedId) }
        } else {
            selectedConversation = null
            messages = emptyList()
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Support inbox", color = Color(0xFF1E1F27), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF53566A), fontSize = 11.sp)
        OutlinedButton(onClick = { refreshInbox() }, modifier = Modifier.fillMaxWidth()) { Text("Refresh inbox") }
        if (conversations.isEmpty()) {
            AdminCard("No support chats yet", "Messages sent from CastDoo Help & Support will appear here.")
        }
        conversations.forEach { item ->
            val id = item.optString("id")
            val active = id == selectedId
            Card(
                modifier = Modifier.fillMaxWidth().clickable { selectedId = id },
                colors = CardDefaults.cardColors(containerColor = if (active) Color(0xFFDCE9F8) else Color(0xFFF0F5FC)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(item.optString("displayName").ifBlank { "CastDoo user" }, color = Color(0xFF1E1F27), fontWeight = FontWeight.Bold)
                    Text(item.optString("lastMessagePreview").ifBlank { "No message preview" }, color = Color(0xFF53566A), fontSize = 11.sp, maxLines = 2)
                    Text("CastDoo UID: ${item.optString("uid")} · ${item.optString("identityProvider").uppercase()} · ${item.optString("status").uppercase()}", color = Color(0xFF246FE5), fontSize = 9.sp)
                    if (item.optString("device").isNotBlank()) Text("Device: ${item.optString("device")}", color = Color(0xFF53566A), fontSize = 9.sp)
                    if (item.optString("email").isNotBlank()) Text(item.optString("email"), color = Color(0xFF53566A), fontSize = 10.sp)
                }
            }
        }
        val person = selectedConversation
        if (person != null) {
            Divider(color = Color(0xFFBDCEE3))
            Text("Conversation details", color = Color(0xFF1E1F27), fontSize = 17.sp, fontWeight = FontWeight.Bold)
            AdminCard(person.optString("displayName").ifBlank { "CastDoo user" }, "UID: ${person.optString("uid")} · Email: ${person.optString("email").ifBlank { "Not provided" }} · Provider: ${person.optString("identityProvider").uppercase()} · Device: ${person.optString("device").ifBlank { "Unknown" }} · Platform: ${person.optString("platform").ifBlank { "Android" }} · Status: ${person.optString("status")}")
            Text("MESSAGE HISTORY", color = Color(0xFF246FE5), fontSize = 10.sp, fontWeight = FontWeight.Black)
            messages.forEach { msg ->
                val fromAdmin = msg.optString("sender") == "admin"
                Card(colors = CardDefaults.cardColors(containerColor = if (fromAdmin) Color(0xFFDCE9F8) else Color(0xFFF0F5FC)), shape = RoundedCornerShape(12.dp)) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(if (fromAdmin) "ADMIN" else "USER", color = Color(0xFF246FE5), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Text(msg.optString("message"), color = Color(0xFF1E1F27), fontSize = 13.sp)
                        Text(msg.optString("createdAt"), color = Color(0xFF53566A), fontSize = 9.sp)
                    }
                }
            }
            OutlinedTextField(value = draft, onValueChange = { draft = it }, label = { Text("Reply to user") }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4)
            Button(onClick = { sendReply() }, enabled = draft.isNotBlank() && !sending, modifier = Modifier.fillMaxWidth()) { Text(if (sending) "Sending…" else "Send reply") }
        }
    }
}
@Composable
private fun AdminSupportCalls(token: String) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(false) }
    var calls by remember { mutableStateOf(JSONArray()) }
    var status by remember { mutableStateOf("Checking support line…") }
    var busyId by remember { mutableStateOf("") }
    var refreshing by remember { mutableStateOf(false) }
    var pendingAcceptId by remember { mutableStateOf("") }
    var activeCallId by remember { mutableStateOf("") }
    var voiceEngine by remember { mutableStateOf<SupportVoiceEngine?>(null) }
    var voiceStatus by remember { mutableStateOf("No active voice call") }
    var micMuted by remember { mutableStateOf(false) }
    var speakerEnabled by remember { mutableStateOf(true) }
    fun refreshCalls() {
        if (!enabled) return
        refreshing = true
        adminRequest(token, "GET", "/api/admin/support/calls", JSONObject()) { ok, data ->
            refreshing = false
            if (ok) {
                calls = data.optJSONArray("calls") ?: JSONArray()
                status = if (calls.length() == 0) "No pending callback requests." else "${calls.length()} request(s) waiting or active."
            } else status = data.optString("error", "Callback inbox unavailable.")
        }
    }
    fun loadSettings() {
        adminRequest(token, "GET", "/api/admin/support/calling", JSONObject()) { ok, data ->
            if (ok) {
                enabled = data.optBoolean("enabled", false)
                status = if (enabled) "This admin device is receiving callback requests." else "Enable the support line to receive requests."
            } else status = data.optString("error", "Could not check support calling.")
        }
    }
    fun setEnabled(value: Boolean) {
        status = if (value) "Enabling support line…" else "Pausing support line…"
        adminRequest(token, "POST", "/api/admin/support/calling", JSONObject().put("enabled", value)) { ok, data ->
            if (ok) {
                enabled = data.optBoolean("enabled", value)
                status = if (enabled) "Support line is on." else "Support line is paused."
                if (enabled) refreshCalls() else calls = JSONArray()
            } else status = data.optString("error", "Could not update support line.")
        }
    }
    fun decline(id: String) {
        if (id.isBlank()) return
        busyId = id
        adminRequest(token, "POST", "/api/admin/support/calls/$id/answer", JSONObject().put("accept", false)) { ok, data ->
            busyId = ""
            status = if (ok) "Support call declined." else data.optString("error", "Request expired or could not be updated.")
            refreshCalls()
        }
    }
    fun startAccept(id: String) {
        if (id.isBlank() || activeCallId.isNotBlank()) return
        busyId = id
        voiceStatus = "Preparing microphone and WebRTC…"
        val engine = SupportVoiceEngine(context, id, token) { next ->
            voiceStatus = next
            if (next == "Call ended" || next == "Support call was declined") {
                activeCallId = ""
                voiceEngine = null
            }
        }
        voiceEngine?.close()
        voiceEngine = engine
        activeCallId = id
        engine.start()
        status = "Answering creator's support call…"
        busyId = ""
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val id = pendingAcceptId
        pendingAcceptId = ""
        if (granted && id.isNotBlank()) startAccept(id)
        else if (!granted) status = "Microphone permission is required to answer a support call."
    }
    fun accept(id: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startAccept(id)
        } else {
            pendingAcceptId = id
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    fun endCall() {
        voiceEngine = null
        activeCallId = ""
        voiceStatus = "Call ended"
        status = "Support call ended."
        refreshCalls()
    }
    DisposableEffect(voiceEngine) {
        onDispose { voiceEngine?.endCall() }
    }
    LaunchedEffect(token) {
        loadSettings()
        while (true) {
            delay(5000)
            if (enabled) refreshCalls() else loadSettings()
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Call support", color = Color(0xFF1E1F27), fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Text("Answer creators directly with in-app two-way voice audio.", color = Color(0xFF53566A), fontSize = 12.sp)
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(16.dp)) {
            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Receive support calls", color = Color(0xFF1E1F27), fontWeight = FontWeight.SemiBold)
                    Text("Keep this switch on while an admin is available.", color = Color(0xFF53566A), fontSize = 11.sp)
                }
                Switch(checked = enabled, onCheckedChange = ::setEnabled)
            }
        }
        Text(status, color = if (status.contains("could not", true) || status.contains("unavailable", true)) Color(0xFFB0384A) else Color(0xFF53566A), fontSize = 11.sp)
        if (activeCallId.isNotBlank()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFDCE9F8)), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("LIVE SUPPORT CALL", color = Color(0xFF246FE5), fontSize = 10.sp, fontWeight = FontWeight.Black)
                    Text(voiceStatus, color = Color(0xFF1E1F27), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { micMuted = !micMuted; voiceEngine?.setMuted(micMuted) }, modifier = Modifier.weight(1f)) {
                            Text(if (micMuted) "Unmute" else "Mute")
                        }
                        OutlinedButton(onClick = { speakerEnabled = !speakerEnabled; voiceEngine?.setSpeaker(speakerEnabled) }, modifier = Modifier.weight(1f)) {
                            Text(if (speakerEnabled) "Speaker on" else "Speaker off")
                        }
                        Button(onClick = ::endCall, modifier = Modifier.weight(1f)) { Text("End call") }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Waiting requests", color = Color(0xFF1E1F27), fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = ::refreshCalls, enabled = enabled && !refreshing) { Text(if (refreshing) "Refreshing…" else "Refresh") }
        }
        if (!enabled) {
            AdminCard("Support line is paused", "Turn on Receive support calls to show the pending queue on this admin device.")
        } else if (calls.length() == 0) {
            AdminCard("No one is waiting", "New voice requests will appear here automatically.")
        } else {
            for (index in 0 until calls.length()) {
                val item = calls.optJSONObject(index) ?: continue
                val id = item.optString("id")
                val displayName = item.optString("displayName").ifBlank { "CastDoo creator" }
                val uid = item.optString("uid")
                val email = item.optString("email").ifBlank { "Not provided" }
                val provider = item.optString("identityProvider").ifBlank { "unknown" }
                val device = item.optString("device").ifBlank { "Unknown device" }
                val hasOffer = item.optBoolean("hasOffer")
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(displayName, color = Color(0xFF1E1F27), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(item.optString("topic").ifBlank { "General support" }, color = Color(0xFF53566A), fontSize = 12.sp)
                        Text("User ID: $uid\nEmail: $email\nSign-in: $provider\nDevice: $device\nRequested: ${item.optString("createdAt")}", color = Color(0xFF53566A), fontSize = 10.sp, lineHeight = 15.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { accept(id) }, enabled = busyId != id && hasOffer && activeCallId.isBlank(), modifier = Modifier.weight(1f)) {
                                Text(if (busyId == id) "Connecting…" else if (hasOffer) "Accept & connect" else "Preparing call…")
                            }
                            OutlinedButton(onClick = { decline(id) }, enabled = busyId != id && activeCallId.isBlank(), modifier = Modifier.weight(1f)) { Text("Decline") }
                        }
                    }
                }
            }
        }
    }
}
private fun formatInfraBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> String.format(java.util.Locale.US, "%.2f GB", bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1_048_576.0)
    bytes >= 1024L -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}