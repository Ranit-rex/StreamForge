package app.castdoo.admin

import android.os.Bundle
import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat

private const val ADMIN_API = "https://streamforge-admin-api-y6ie.onrender.com"
private val PRIVATE_ADMIN_PAIRING_CODE: String get() = BuildConfig.PRIVATE_ADMIN_PAIRING_CODE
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
    var section by remember { mutableStateOf("overview") }
    var pairError by remember { mutableStateOf("") }
    var pairing by remember { mutableStateOf(false) }
    var pairAttempt by remember { mutableIntStateOf(0) }
    var showTestingLogin by remember { mutableStateOf(false) }

    LaunchedEffect(pairAttempt) {
        if (token.isBlank() && !showTestingLogin) {
            pairing = true
            pairError = ""
            pairAdminDevice(PRIVATE_ADMIN_PAIRING_CODE) { ok, data ->
                pairing = false
                if (ok) {
                    val newToken = data.optString("token")
                    if (newToken.isNotBlank()) {
                        saveToken(newToken)
                        token = newToken
                    } else pairError = "The server did not return a device session."
                } else pairError = data.optString("error", "Private admin connection failed")
            }
        }
    }


    Surface(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), color = Color(0xFFE0EAF7)) {
        if (token.isBlank() && showTestingLogin) {
            AdminTesting(
                savedPassword = savedTestingPassword,
                savePassword = saveTestingPassword,
                onBack = { showTestingLogin = false; pairAttempt++ }
            )
        } else if (token.isBlank()) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text("CASTDOO", color = Color(0xFF246FE5), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text("Private Admin", color = Color(0xFF1E1F27), fontSize = 29.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (pairing) "Connecting this private device securely…" else "The admin service could not be reached.",
                    color = Color(0xFF53566A), fontSize = 14.sp, lineHeight = 21.sp
                )
                if (pairError.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(pairError, color = Color(0xFFB0384A), fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { pairAttempt++ }, modifier = Modifier.fillMaxWidth()) { Text("Retry connection") }
                }
                TextButton(onClick = { showTestingLogin = true }) { Text("Open Testing Analytics with password") }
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
                            "overview", "analytics" -> "overview"
                            "users" -> "users"
                            "push", "announcements", "campaigns" -> "push"
                            "reports", "devices", "audit" -> "reports"
                            "testing" -> "testing"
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
                    Text("PRIVATE DEVICE", color = Color(0xFF1F7157), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(18.dp))
                val activeRoot = when (section) {
                    "overview", "analytics" -> "overview"
                    "users" -> "users"
                    "push", "announcements", "campaigns" -> "push"
                    "reports", "devices", "audit" -> "reports"
                    "testing" -> "testing"
                    else -> "settings"
                }
                val subItems = when (activeRoot) {
                    "overview" -> listOf("overview" to "Overview", "analytics" to "Analytics")
                    "push" -> listOf("push" to "Push", "announcements" to "Announcements", "campaigns" to "Campaigns")
                    "reports" -> listOf("reports" to "Reports", "devices" to "Devices", "audit" to "Audit")
                    "settings" -> listOf("versions" to "Releases", "settings" to "System", "ai_ops" to "AI Ops", "infrastructure" to "Infrastructure", "actions" to "Action Info", "operations" to "Operations", "roles" to "Roles")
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
                    "users" -> AdminUsers(token)
                    "push" -> PushComposer(token)
                    "announcements" -> AdminAnnouncements(token)
                    "devices" -> AdminDevices(token)
                    "reports" -> AdminReports(token)
                    "campaigns" -> AdminCampaigns(token)
                    "versions" -> ReleaseManager(token)
                    "audit" -> AdminAudit(token)
                    "settings" -> AdminSystemSettings(token)
                    "ai_ops" -> AdminAiOps(token)
                    "infrastructure" -> AdminInfrastructure(token)
                    "actions" -> AdminActionInfo(token)
                    "operations" -> AdminOperations(token)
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
                    statusMessage = "App users: ${data.opt("totalUsers").let { if (it == JSONObject.NULL) "not synced" else it.toString() }} (${data.optString("totalUsersSource", "observed sessions")}) · Push users: ${data.optInt("registeredUsers", 0)} · Devices: $registeredDevices · FCM: ${data.optInt("fcmDevices", 0)} · UnifiedPush: ${data.optInt("unifiedPushDevices", 0)} · Firebase: ${if (firebaseReady) "ready" else "NOT CONFIGURED"} · ${if (pushConfigured) "delivery ready" else "delivery not configured"}"
                } else statusMessage = data.optString("error", "Could not check push status")
            }
            delay(20_000)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Send push notification", color = Color(0xFF1E1F27), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(statusMessage, color = if (pushConfigured && registeredDevices > 0) Color(0xFF1F7157) else Color(0xFF93551F), fontSize = 12.sp)
        Text("Broadcast mode: all registered CastDoo installs via Firebase Cloud Messaging, plus legacy UnifiedPush devices. New app builds register automatically.", color = Color(0xFF53566A), fontSize = 11.sp)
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
private fun AdminAnalytics(token: String) {
    var summary by remember { mutableStateOf(JSONObject()) }
    var status by remember { mutableStateOf("Loading analytics…") }
    var selected by remember { mutableIntStateOf(-1) }
    LaunchedEffect(token) {
        while (true) {
            adminRequest(token, "GET", "/api/analytics/summary", JSONObject()) { ok, data ->
                if (ok) {
                    summary = data
                    status = "Live refresh · " + java.text.SimpleDateFormat("h:mm:ss a", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata") }.format(java.util.Date())
                } else status = data.optString("error", "Analytics unavailable")
            }
            delay(30_000)
        }
    }
    val hourly = summary.optJSONArray("hourlyEvents")
    val values = (0 until (hourly?.length() ?: 0)).map { hourly!!.optJSONObject(it)?.optInt("events", 0)?.toFloat() ?: 0f }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Analytics overview", color = Color(0xFF1E1F27), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status + " · " + summary.optString("totalUsersSource", "waiting for data"), color = Color(0xFF53566A), fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Registered users", summary.optInt("totalUsers", 0).toString(), Modifier.weight(1f))
            MetricTile("Active 24h", summary.optInt("activeUsers24h", 0).toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Push users", summary.optInt("registeredUsers", 0).toString(), Modifier.weight(1f))
            MetricTile("Devices", summary.optInt("registeredDevices", 0).toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Observed accounts", summary.optInt("observedUsers", 0).toString(), Modifier.weight(1f))
            MetricTile("Open reports", summary.optInt("reportsOpen", 0).toString(), Modifier.weight(1f))
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("APP ACTIVITY · 24 HOURS", color = Color(0xFF1E1F27), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(if (selected in values.indices) "Selected hour: ${formatIstTime(hourly?.optJSONObject(selected)?.optString("hour", "—").orEmpty())} · ${values[selected].toInt()} events" else "Touch the graph to inspect an hour", color = Color(0xFF53566A), fontSize = 11.sp)
                if (values.isNotEmpty()) InteractiveActivityGraph(values, selected, { selected = it }, (0 until values.size).map { index -> formatIstTime(hourly?.optJSONObject(index)?.optString("hour", "—").orEmpty()) }, " events")
                else Text("Activity data will appear after signed-in devices report sessions.", color = Color(0xFF53566A), fontSize = 12.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Push sent 24h", summary.optInt("pushSent24h", 0).toString(), Modifier.weight(1f))
            MetricTile("Push failed 24h", summary.optInt("pushFailed24h", 0).toString(), Modifier.weight(1f))
        }
        AdminCard("Tracked events", "App sessions, device registrations, push campaigns, support reports and admin actions are counted from server-side records.")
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
                    status = "${rows.size} device record(s) · Firebase + Supabase ID mapping · refreshed " + java.text.SimpleDateFormat("h:mm:ss a", Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata") }.format(java.util.Date())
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Registered devices", color = Color(0xFF1E1F27), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF53566A), fontSize = 12.sp)
        Text(pushSetup, color = if (pushSetup.contains("NOT CONFIGURED")) Color(0xFF93551F) else Color(0xFF1F7157), fontSize = 11.sp)
        rows.forEach { row ->
            AdminCard(
                row.optString("platform", "Android").uppercase() + " · " + if (row.optBoolean("enabled")) "Enabled" else "Disabled",
                "${row.optString("displayName").ifBlank { "User" }} · Firebase: ${row.optString("firebaseUid").ifBlank { "—" }} · Supabase: ${row.optString("supabaseId").ifBlank { "—" }} · ${row.optString("transport", "UnifiedPush")} · Updated ${row.optString("updatedAt", "—")}"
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
                status = "${rows.size} account(s) · Firebase + Supabase directory" + (data.optJSONObject("errors")?.let { errors -> listOf("firebase" to "Firebase", "supabase" to "Supabase").filter { errors.optString(it.first).isNotBlank() }.joinToString(" · ") { "${it.second}: ${errors.optString(it.first)}" } }?.let { if (it.isNotBlank()) " · $it" else "" } ?: "")
            } else status = data.optString("error", "User directory unavailable")
            loading = false
        }
    }

    LaunchedEffect(token) { loadUsers("") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("User management", color = Color(0xFF1E1F27), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(status, color = Color(0xFF53566A), fontSize = 12.sp)
        OutlinedTextField(
            query, { query = it },
            label = { Text("Search Firebase ID, Supabase ID, email, username or name") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { loadUsers() }, enabled = !loading) { Text(if (loading) "Loading…" else "Search users") }
            OutlinedButton(onClick = { query = ""; loadUsers("") }, enabled = !loading) { Text("Reset") }
        }
        if (rows.isEmpty() && !loading) {
            AdminCard("No matching accounts", "Check the Firebase/Supabase connection status above, then search by Firebase ID, 7-character Supabase ID, username or display name.")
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
                    Text("Firebase ID: ${user.optString("firebaseUid").ifBlank { "—" }}\nSupabase ID: ${user.optString("supabaseId").ifBlank { "—" }}\nProvider: ${user.optString("authProvider", "firebase").uppercase()}${if (user.optString("username").isNotBlank()) "\nUsername: @${user.optString("username")}" else ""}", color = Color(0xFF53566A), fontSize = 10.sp)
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
    val context = LocalContext.current
    var servers by remember { mutableStateOf(org.json.JSONArray()) }
    var serverMetrics by remember { mutableStateOf(org.json.JSONArray()) }
    var metrics by remember { mutableStateOf(JSONObject()) }
    var providers by remember { mutableStateOf(org.json.JSONArray()) }
    var archives by remember { mutableStateOf(org.json.JSONArray()) }
    var providerConnections by remember { mutableStateOf(JSONObject()) }
    var renderWeight by remember { mutableStateOf("20") }
    var cf1Weight by remember { mutableStateOf("30") }
    var cf2Weight by remember { mutableStateOf("50") }
    var creationPaused by remember { mutableStateOf(false) }
    var autoMode by remember { mutableStateOf(false) }
    var selectedServerId by remember { mutableStateOf("") }
    var selectedProvider by remember { mutableStateOf("all") }
    var requestsTodayByServer by remember { mutableStateOf(JSONObject()) }
    var requestQuotaByServer by remember { mutableStateOf(JSONObject()) }
    var totalRequestQuota by remember { mutableLongStateOf(0L) }
    var canManageInfra by remember { mutableStateOf(false) }
    var selectedRange by remember { mutableStateOf("24h") }
    var deleteServerDataId by remember { mutableStateOf("") }
    var showDeleteServerData by remember { mutableStateOf(false) }
    var selectedRenderCpuIndex by remember { mutableIntStateOf(-1) }
    var selectedCloudflareCpuIndex by remember { mutableIntStateOf(-1) }
    var selectedRamIndex by remember { mutableIntStateOf(-1) }
    var selectedRequestIndex by remember { mutableIntStateOf(-1) }
    var selectedServerCpuIndex by remember { mutableIntStateOf(-1) }
    var selectedServerRamIndex by remember { mutableIntStateOf(-1) }
    var selectedServerRequestIndex by remember { mutableIntStateOf(-1) }
    var selectedServerLatencyIndex by remember { mutableIntStateOf(-1) }
    var loading by remember { mutableStateOf(false) }
    var metricsLoading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Loading infrastructure…") }
    var metricsMessage by remember { mutableStateOf("Waiting for provider metrics…") }
    var downloadMessage by remember { mutableStateOf("") }
    var downloadPath by remember { mutableStateOf("") }
    var lastMetricsAt by remember { mutableLongStateOf(0L) }
    val downloadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null && downloadPath.isNotBlank()) {
            adminDownload(token, downloadPath, context, uri) { ok, result ->
                downloadMessage = result
            }
        }
    }

    fun downloadReport(serverId: String? = null, date: String? = null) {
        val dateValue = date ?: java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
        }.format(java.util.Date())
        val query = buildString {
            append("/api/admin/infrastructure/export?date=")
            append(java.net.URLEncoder.encode(dateValue, "UTF-8"))
            if (!serverId.isNullOrBlank()) {
                append("&serverId=")
                append(java.net.URLEncoder.encode(serverId, "UTF-8"))
            }
        }
        downloadPath = query
        val suffix = if (serverId.isNullOrBlank()) "all-servers" else serverId
        downloadLauncher.launch("castdoo-infra-$dateValue-$suffix.csv")
    }

    fun refreshMetrics() {
        metricsLoading = true
        adminRequest(token, "GET", "/api/admin/infrastructure/metrics?range=$selectedRange", JSONObject()) { ok, data ->
            metricsLoading = false
            if (ok) {
                metrics = data.optJSONObject("metrics") ?: JSONObject()
                providers = data.optJSONArray("providers") ?: org.json.JSONArray()
                serverMetrics = data.optJSONArray("serverMetrics") ?: org.json.JSONArray()
                providerConnections = data.optJSONObject("providerConnections") ?: JSONObject()
                requestsTodayByServer = data.optJSONObject("requestsTodayByServer") ?: JSONObject().apply {
                    for (index in 0 until serverMetrics.length()) {
                        val item = serverMetrics.optJSONObject(index) ?: continue
                        val daily = item.optLong("dailyRequests", -1L)
                        if (daily >= 0) put(item.optString("id"), daily)
                    }
                }
                requestQuotaByServer = data.optJSONObject("requestQuotaByServer") ?: requestQuotaByServer
                val sampleTimes = (0 until serverMetrics.length()).mapNotNull { index ->
                    val timestamp = serverMetrics.optJSONObject(index)?.optJSONObject("latest")?.optString("captured_at").orEmpty()
                    runCatching {
                        java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
                            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                            .parse(timestamp.take(19))?.time
                    }.getOrNull()
                }
                lastMetricsAt = sampleTimes.maxOrNull() ?: 0L
                metricsMessage = data.optString("status", "Provider metrics received")
            } else {
                metricsMessage = data.optString("error", "Live provider metrics are not available")
            }
        }
    }

    fun refreshArchives() {
        adminRequest(token, "GET", "/api/admin/infrastructure/archives", JSONObject()) { ok, data ->
            if (ok) archives = data.optJSONArray("archives") ?: org.json.JSONArray()
        }
    }

    fun refresh() {
        loading = true
        adminRequest(token, "GET", "/api/admin/infrastructure/overview", JSONObject()) { ok, data ->
            loading = false
            if (ok) {
                servers = data.optJSONArray("servers") ?: org.json.JSONArray()
                canManageInfra = data.optBoolean("canManage", false)
                requestQuotaByServer = JSONObject()
                totalRequestQuota = 0L
                for (index in 0 until servers.length()) {
                    val server = servers.optJSONObject(index) ?: continue
                    val quota = server.optJSONObject("metadata")?.optLong("requestLimitPerDay", 0L) ?: 0L
                    if (quota > 0L) {
                        requestQuotaByServer.put(server.optString("id"), quota)
                        totalRequestQuota += quota
                    }
                }
                val config = data.optJSONObject("config")
                if (config != null) {
                    renderWeight = config.optDouble("render_weight", 20.0).toString().removeSuffix(".0")
                    cf1Weight = config.optDouble("cloudflare_1_weight", 30.0).toString().removeSuffix(".0")
                    cf2Weight = config.optDouble("cloudflare_2_weight", 50.0).toString().removeSuffix(".0")
                    creationPaused = config.optBoolean("creation_paused", false)
                    autoMode = config.optBoolean("auto_mode", false)
                }
                message = "Server health probes refreshed."
            } else message = data.optString("error", "Infrastructure could not be loaded.")
        }
        refreshMetrics()
        refreshArchives()
    }

    fun updateServer(serverId: String, patch: JSONObject) {
        adminRequest(token, "PATCH", "/api/admin/infrastructure/servers/$serverId", patch) { ok, data ->
            message = if (ok) "Server policy updated. New room creation will follow this policy." else data.optString("error", "Server update failed.")
            refresh()
        }
    }

    LaunchedEffect(selectedServerId, selectedRange) {
        selectedRenderCpuIndex = -1
        selectedCloudflareCpuIndex = -1
        selectedRamIndex = -1
        selectedRequestIndex = -1
        selectedServerCpuIndex = -1
        selectedServerRamIndex = -1
        selectedServerRequestIndex = -1
        selectedServerLatencyIndex = -1
    }

    LaunchedEffect(Unit) {
        refresh()
        while (true) {
            delay(15000)
            refreshMetrics()
        }
    }

    val ageSeconds = if (lastMetricsAt > 0L) ((System.currentTimeMillis() - lastMetricsAt).coerceAtLeast(0L) / 1000L) else -1L
    fun metricFor(id: String): JSONObject? {
        for (i in 0 until serverMetrics.length()) {
            val item = serverMetrics.optJSONObject(i) ?: continue
            if (item.optString("id") == id) return item
        }
        return null
    }
    fun numberText(value: Double?, suffix: String = ""): String =
        if (value == null || !value.isFinite() || value < 0) "—" else String.format(java.util.Locale.US, "%.1f%s", value, suffix)
    fun peakTime(series: org.json.JSONArray, key: String): String {
        var bestValue = -1.0
        var bestTime = ""
        for (i in 0 until series.length()) {
            val item = series.optJSONObject(i) ?: continue
            val value = item.optDouble(key, -1.0)
            if (value > bestValue) {
                bestValue = value
                bestTime = item.optString("captured_at")
            }
        }
        if (bestTime.isBlank()) return "No sample yet"
        return formatIstTime(bestTime)
    }

    fun trendPoints(key: String, providerFilter: String = "", divisor: Double = 1.0, sumValues: Boolean = false): List<Pair<String, Float>> {
        val buckets = sortedMapOf<String, MutableList<Double>>()
        for (i in 0 until serverMetrics.length()) {
            val server = serverMetrics.optJSONObject(i) ?: continue
            if (providerFilter.isNotBlank() && server.optString("provider") != providerFilter) continue
            val series = server.optJSONArray("series") ?: continue
            for (j in 0 until series.length()) {
                val sample = series.optJSONObject(j) ?: continue
                if (key == "requests" && sample.optJSONObject("metadata")?.optBoolean("requestsReported", true) == false) continue
                val value = sample.optDouble(key, -1.0)
                if (value < 0 || !value.isFinite()) continue
                val timestamp = sample.optString("captured_at")
                if (timestamp.isBlank()) continue
                buckets.getOrPut(timestamp) { mutableListOf() }.add(value / divisor)
            }
        }
        return buckets.map { (time, values) ->
            time to (if (sumValues) values.sum() else values.average()).toFloat()
        }
    }
    fun peakSummary(points: List<Pair<String, Float>>, suffix: String): String {
        val peak = points.maxByOrNull { it.second } ?: return "Waiting for samples"
        return "Peak ${String.format(java.util.Locale.US, "%.1f", peak.second)}$suffix at ${formatIstTime(peak.first)}"
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(if (selectedServerId.isBlank()) "All servers" else "Server details", color = Color(0xFF1E1F27), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("CastDoo infrastructure · live provider telemetry", color = Color(0xFF53566A), fontSize = 12.sp)
            }
            if (selectedServerId.isNotBlank()) {
                OutlinedButton(onClick = { selectedServerId = "" }) { Text("Back to provider") }
            } else if (selectedProvider != "all") {
                OutlinedButton(onClick = { selectedProvider = "all" }) { Text("All providers") }
            } else {
                OutlinedButton(onClick = { refresh() }, enabled = !loading) { Text(if (loading) "Loading" else "Refresh") }
            }
        }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F2FF)), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(if (ageSeconds in 0..90) Color(0xFF16865C) else Color(0xFFD18A24), RoundedCornerShape(50)))
                    Spacer(Modifier.width(8.dp))
                    Text(if (ageSeconds in 0..90) "LIVE TELEMETRY" else "TELEMETRY DELAYED", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                    Spacer(Modifier.weight(1f))
                    Text(if (ageSeconds >= 0) "${ageSeconds}s ago" else "No data", color = Color(0xFF53566A), fontSize = 11.sp)
                }
                Text(metricsMessage, color = Color(0xFF53566A), fontSize = 12.sp)
                Text("Provider metrics are sampled every 60 seconds · dashboard refreshes every 15 seconds", color = Color(0xFF53566A), fontSize = 11.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("1h", "24h", "7d", "30d").forEach { range ->
                val selected = selectedRange == range
                if (selected) Button(onClick = { selectedRange = range; refreshMetrics() }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) { Text(range.uppercase()) }
                else OutlinedButton(onClick = { selectedRange = range; refreshMetrics() }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) { Text(range.uppercase()) }
            }
        }

        if (selectedServerId.isBlank()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf("all" to "Overall", "render" to "Render", "cloudflare" to "Cloudflare").forEach { (key, label) ->
                    FilterChip(selected = selectedProvider == key, onClick = { selectedProvider = key }, label = { Text(label) })
                }
            }
            Text("PLATFORM OVERVIEW", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile("Active rooms", if (metrics.isNull("activeRooms")) "—" else metrics.optInt("activeRooms").toString(), Modifier.weight(1f))
                MetricTile("Polls / min", if (metrics.isNull("pollsPerMinute")) "—" else metrics.optInt("pollsPerMinute").toString(), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile("Requests today", metrics.optLong("dailyApiRequests", metrics.optLong("requestsToday", 0L)).toString(), Modifier.weight(1f))
                MetricTile("Daily quota", if (totalRequestQuota > 0) totalRequestQuota.toString() else "Not configured", Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile("Requests / 5m", if (metrics.isNull("requests5m")) "—" else metrics.optInt("requests5m").toString(), Modifier.weight(1f))
                MetricTile("Errors / 5m", if (metrics.isNull("errors5m")) "—" else metrics.optInt("errors5m").toString(), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile("p50 latency", if (metrics.optInt("latencyP50Ms", -1) >= 0) "${metrics.optInt("latencyP50Ms")} ms" else "—", Modifier.weight(1f))
                MetricTile("p95 latency", if (metrics.optInt("latencyP95Ms", -1) >= 0) "${metrics.optInt("latencyP95Ms")} ms" else "—", Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile("Stream traffic", if (metrics.isNull("streamBytes5m")) "—" else formatInfraBytes(metrics.optLong("streamBytes5m")), Modifier.weight(1f))
                MetricTile("Error rate", if (metrics.isNull("errorRatePercent")) "—" else "${metrics.optDouble("errorRatePercent")}%", Modifier.weight(1f))
            }
            Text("COMBINED LOAD TRENDS", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            val renderCpuTrend = trendPoints("cpu_percent", "render")
            val cloudflareCpuTrend = trendPoints("cpu_time_p99_us", "cloudflare", 1000.0)
            val ramTrend = trendPoints("memory_percent")
            val requestTrend = trendPoints("requests", sumValues = true)
            Text("Render CPU usage · ${peakSummary(renderCpuTrend, "%")}", color = Color(0xFF53566A), fontSize = 11.sp)
            if (renderCpuTrend.isNotEmpty()) InteractiveActivityGraph(renderCpuTrend.map { it.second }, selectedRenderCpuIndex, { selectedRenderCpuIndex = it }, renderCpuTrend.map { formatIstTime(it.first) }, "%") else AdminCard("Render CPU trend", "Waiting for the Render metrics connection.")
            Text("Cloudflare CPU time p99 · ${peakSummary(cloudflareCpuTrend, " ms")}", color = Color(0xFF53566A), fontSize = 11.sp)
            if (cloudflareCpuTrend.isNotEmpty()) InteractiveActivityGraph(cloudflareCpuTrend.map { it.second }, selectedCloudflareCpuIndex, { selectedCloudflareCpuIndex = it }, cloudflareCpuTrend.map { formatIstTime(it.first) }, " ms") else AdminCard("Cloudflare CPU trend", "Waiting for the Cloudflare Analytics API connection.")
            Text("Average RAM usage · ${peakSummary(ramTrend, "%")}", color = Color(0xFF53566A), fontSize = 11.sp)
            if (ramTrend.isNotEmpty()) InteractiveActivityGraph(ramTrend.map { it.second }, selectedRamIndex, { selectedRamIndex = it }, ramTrend.map { formatIstTime(it.first) }, "%") else AdminCard("RAM trend", "Waiting for provider memory samples.")
            Text("Combined requests per sample · ${peakSummary(requestTrend, " req")}", color = Color(0xFF53566A), fontSize = 11.sp)
            if (requestTrend.isNotEmpty()) InteractiveActivityGraph(requestTrend.map { it.second }, selectedRequestIndex, { selectedRequestIndex = it }, requestTrend.map { formatIstTime(it.first) }, " req") else AdminCard("Request trend", "Waiting for provider request samples.")
            Text("PROVIDER CONNECTIONS", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            AdminCard("Render metrics", providerConnections.optString("render", "Not checked"))
            AdminCard("Cloudflare account 1", providerConnections.optString("cloudflare1", "Not checked"))
            AdminCard("Cloudflare account 2", providerConnections.optString("cloudflare2", "Not checked"))
            Text("SERVER INVENTORY", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            var currentProvider = ""
            val visibleServers = (0 until servers.length()).mapNotNull { servers.optJSONObject(it) }
                .filter { selectedProvider == "all" || it.optString("provider").equals(selectedProvider, true) }
            for (server in visibleServers) {
                val id = server.optString("id")
                val providerName = server.optString("provider").lowercase()
                if (providerName != currentProvider) {
                    Text(if (providerName == "cloudflare") "CLOUDFLARE SERVERS" else "RENDER SERVERS", color = Color(0xFF246FE5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    currentProvider = providerName
                }
                val sample = metricFor(id)?.optJSONObject("latest") ?: JSONObject()
                val cpu = sample.optDouble("cpu_percent", -1.0)
                val ram = sample.optDouble("memory_percent", -1.0)
                val sampleRooms = if (sample.isNull("active_rooms")) -1 else sample.optInt("active_rooms", -1)
                val rooms = if (sampleRooms >= 0) sampleRooms else server.optInt("roomCount", -1)
                val health = server.optString("health", "unknown").uppercase()
                val ping = server.optInt("pingMs", server.optInt("latencyMs", -1))
                val dailyRequests = requestsTodayByServer.optLong(id, -1L)
                val dailyQuota = requestQuotaByServer.optLong(id, 0L)
                val isHealthy = health in setOf("REACHABLE", "HEALTHY", "OK", "LIVE")
                Card(Modifier.fillMaxWidth().clickable { selectedServerId = id }, colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(server.optString("name", id), color = Color(0xFF1E1F27), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text(if (id == "render-admin-api") "RENDER · CONTROL PLANE" else "${server.optString("provider").uppercase()} · ${id} · ${server.optDouble("weight", 0.0)}% share", color = Color(0xFF53566A), fontSize = 10.sp)
                            }
                            Text(health, color = if (isHealthy) Color(0xFF1F7157) else Color(0xFFB0384A), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            MetricTile("Ping", if (ping >= 0) ping.toString() + " ms" else "—", Modifier.weight(1f))
                            MetricTile("Rooms", if (rooms >= 0) rooms.toString() else "—", Modifier.weight(1f))
                            MetricTile("CPU", if (cpu >= 0) cpu.toInt().toString() + "%" else if (sample.optDouble("cpu_time_p99_us", -1.0) >= 0) (sample.optDouble("cpu_time_p99_us")/1000.0).toInt().toString() + " ms p99" else "—", Modifier.weight(1f))
                            MetricTile("RAM", if (ram >= 0) ram.toInt().toString() + "%" else "—", Modifier.weight(1f))
                        }
                        Text("Today: " + (if (dailyRequests >= 0) dailyRequests.toString() else "No per-server request data") +
                            (if (dailyQuota > 0) " / " + dailyQuota + " requests" else ""), color = Color(0xFF53566A), fontSize = 10.sp)
                        Text("Tap for full metrics, peak charts and server controls", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            AdminCard("Download today's report", "Export every server's live samples and app telemetry as a CSV file.")
            Button(onClick = { downloadReport() }, modifier = Modifier.fillMaxWidth()) { Text("Download all servers CSV") }
            Text("DAILY ARCHIVES", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            for (i in 0 until archives.length()) {
                val archive = archives.optJSONObject(i) ?: continue
                val date = archive.optString("archive_date")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(date, color = Color(0xFF1E1F27), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("${archive.optInt("metric_count")} provider samples · ${archive.optInt("telemetry_count")} app batches", color = Color(0xFF53566A), fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = { downloadReport(date = date) }) { Text("CSV") }
                }
            }
        } else {
            val selected = (0 until servers.length()).mapNotNull { servers.optJSONObject(it) }.firstOrNull { it.optString("id") == selectedServerId }
            val detail = metricFor(selectedServerId)
            val latest = detail?.optJSONObject("latest") ?: JSONObject()
            val peaks = detail?.optJSONObject("peaks") ?: JSONObject()
            val series = detail?.optJSONArray("series") ?: org.json.JSONArray()
            val isCloudflare = selected?.optString("provider") == "cloudflare"
            val cpuValue = if (isCloudflare) latest.optDouble("cpu_time_p99_us", -1.0) / 1000.0 else latest.optDouble("cpu_percent", -1.0)
            val cpuPeak = if (isCloudflare) {
                var max = -1.0
                for (i in 0 until series.length()) max = maxOf(max, (series.optJSONObject(i)?.optDouble("cpu_time_p99_us", -1.0) ?: -1.0) / 1000.0)
                max
            } else peaks.optDouble("cpuPercent", -1.0)
            Text(selected?.optString("name", selectedServerId) ?: selectedServerId, color = Color(0xFF1E1F27), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("${selected?.optString("provider")?.uppercase() ?: "SERVER"} · ${selected?.optString("endpoint").orEmpty()}", color = Color(0xFF53566A), fontSize = 10.sp)
            val serverDailyRequests = requestsTodayByServer.optLong(selectedServerId, detail?.optLong("dailyRequests", -1L) ?: -1L)
            val serverDailyQuota = requestQuotaByServer.optLong(selectedServerId, 0L)
            Text("Ping: " + (selected?.optInt("pingMs", selected?.optInt("latencyMs", -1) ?: -1)?.takeIf { it >= 0 }?.let { it.toString() + " ms" } ?: "—") +
                " · Requests today: " + (if (serverDailyRequests >= 0) serverDailyRequests.toString() else "No per-server data") +
                (if (serverDailyQuota > 0) " / " + serverDailyQuota else ""), color = Color(0xFF53566A), fontSize = 11.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile(if (isCloudflare) "CPU p99" else "CPU latest", if (cpuValue >= 0) if (isCloudflare) "${String.format(java.util.Locale.US, "%.1f", cpuValue)} ms" else "${cpuValue.toInt()}%" else "—", Modifier.weight(1f))
                MetricTile("RAM", if (latest.optDouble("memory_percent", -1.0) >= 0) "${latest.optDouble("memory_percent").toInt()}%" else "—", Modifier.weight(1f))
                MetricTile("Rooms", if (latest.isNull("active_rooms")) "—" else latest.optInt("active_rooms").toString(), Modifier.weight(1f))
            }
            val latestMetadata = latest.optJSONObject("metadata") ?: JSONObject()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile("Requests", if (latestMetadata.optBoolean("requestsReported", true)) latest.optLong("requests", 0L).toString() else "—", Modifier.weight(1f))
                MetricTile("Errors", if (latestMetadata.optBoolean("errorsReported", true)) latest.optLong("errors", 0L).toString() else "—", Modifier.weight(1f))
                MetricTile("p95 latency", latest.optDouble("latency_p95_ms", -1.0).takeIf { it >= 0 }?.let { "${it.toInt()} ms" } ?: "—", Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile("Peak CPU", if (cpuPeak >= 0) if (isCloudflare) "${String.format(java.util.Locale.US, "%.1f", cpuPeak)} ms" else "${cpuPeak.toInt()}%" else "—", Modifier.weight(1f))
                MetricTile("Peak RAM", peaks.optDouble("memoryPercent", -1.0).takeIf { it >= 0 }?.let { "${it.toInt()}%" } ?: "—", Modifier.weight(1f))
                MetricTile("Peak rooms", peaks.optInt("activeRooms", -1).takeIf { it >= 0 }?.toString() ?: "—", Modifier.weight(1f))
            }
            Text("CPU peak at ${peakTime(series, if (isCloudflare) "cpu_time_p99_us" else "cpu_percent")} · RAM peak at ${peakTime(series, "memory_percent")}", color = Color(0xFF53566A), fontSize = 10.sp)
            Text("Latest CPU sample: " + formatIstTime(latest.optString(if (isCloudflare) "cpu_time_p99_us_captured_at" else "cpu_percent_captured_at")) + " · RAM sample: " + formatIstTime(latest.optString("memory_percent_captured_at")), color = Color(0xFF53566A), fontSize = 10.sp)
            Text(if (isCloudflare) "CPU p99 is per-invocation CPU time; RAM is V8 isolate memory." else "CPU and RAM are measured from Render service metrics.", color = Color(0xFF53566A), fontSize = 11.sp)
            val cpuKey = if (isCloudflare) "cpu_time_p99_us" else "cpu_percent"
            val cpuSeries = (0 until series.length()).mapNotNull { index ->
                val item = series.optJSONObject(index) ?: return@mapNotNull null
                item.optDouble(cpuKey, -1.0).takeIf { it >= 0 }?.let { if (isCloudflare) (it/1000.0).toFloat() else it.toFloat() }
            }
            val ramSeries = (0 until series.length()).mapNotNull { index -> series.optJSONObject(index)?.optDouble("memory_percent", -1.0)?.takeIf { it >= 0 }?.toFloat() }
            val requestSeries = (0 until series.length()).mapNotNull { index ->
                val sample = series.optJSONObject(index) ?: return@mapNotNull null
                if (sample.optJSONObject("metadata")?.optBoolean("requestsReported", true) == false) return@mapNotNull null
                sample.optLong("requests", -1L).takeIf { it >= 0 }?.toFloat()
            }
            val latencySeries = (0 until series.length()).mapNotNull { index -> series.optJSONObject(index)?.optDouble("latency_p95_ms", -1.0)?.takeIf { it >= 0 }?.toFloat() }
            val cpuLabels = (0 until series.length()).mapNotNull { index ->
                val item = series.optJSONObject(index) ?: return@mapNotNull null
                val value = item.optDouble(cpuKey, -1.0)
                if (value >= 0) formatIstTime(item.optString("captured_at")) else null
            }
            val ramLabels = (0 until series.length()).mapNotNull { index ->
                val item = series.optJSONObject(index) ?: return@mapNotNull null
                if (item.optDouble("memory_percent", -1.0) >= 0) formatIstTime(item.optString("captured_at")) else null
            }
            val requestLabels = (0 until series.length()).mapNotNull { index ->
                val item = series.optJSONObject(index) ?: return@mapNotNull null
                if (item.optJSONObject("metadata")?.optBoolean("requestsReported", true) == false || item.optLong("requests", -1L) < 0) null
                else formatIstTime(item.optString("captured_at"))
            }
            val latencyLabels = (0 until series.length()).mapNotNull { index ->
                val item = series.optJSONObject(index) ?: return@mapNotNull null
                if (item.optDouble("latency_p95_ms", -1.0) >= 0) formatIstTime(item.optString("captured_at")) else null
            }
            Text(if (isCloudflare) "CPU time p99 · ms" else "CPU usage · %", color = Color(0xFF246FE5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            if (cpuSeries.isNotEmpty()) InteractiveActivityGraph(cpuSeries, selectedServerCpuIndex, { selectedServerCpuIndex = it }, cpuLabels, if (isCloudflare) " ms" else "%") else AdminCard("CPU history", "Waiting for provider metrics.")
            Text("RAM usage · %", color = Color(0xFF246FE5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            if (ramSeries.isNotEmpty()) InteractiveActivityGraph(ramSeries, selectedServerRamIndex, { selectedServerRamIndex = it }, ramLabels, "%") else AdminCard("RAM history", "Waiting for provider metrics.")
            Text("Requests per sample", color = Color(0xFF246FE5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            if (requestSeries.isNotEmpty()) InteractiveActivityGraph(requestSeries, selectedServerRequestIndex, { selectedServerRequestIndex = it }, requestLabels, " req") else AdminCard("Request history", "Waiting for provider metrics.")
            Text("p95 latency · ms", color = Color(0xFF246FE5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            if (latencySeries.isNotEmpty()) InteractiveActivityGraph(latencySeries, selectedServerLatencyIndex, { selectedServerLatencyIndex = it }, latencyLabels, " ms") else AdminCard("Latency history", "Waiting for provider metrics.")
            val storageBytes = latest.optLong("disk_used_bytes", -1L)
            val storageLabel = when {
                isCloudflare && storageBytes >= 0L -> "Account R2 usage: ${formatInfraBytes(storageBytes)}"
                isCloudflare -> latest.optJSONObject("metadata")?.optString("storageStatus")?.takeIf { it.isNotBlank() }
                    ?: "R2 usage unavailable. Enable R2 in this Cloudflare account."
                latest.optDouble("disk_percent", -1.0) >= 0.0 -> "${latest.optDouble("disk_percent").toInt()}% persistent disk used"
                else -> "No persistent disk metric is available for this service."
            }
            AdminCard("Storage", storageLabel)
            val isTrafficNode = selected?.optString("id") != "render-admin-api" && selected?.optString("role") != "admin-api"
            if (isTrafficNode && canManageInfra) {
                Text("Server policy", color = Color(0xFF246FE5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Accept new rooms", color = Color(0xFF1E1F27), fontSize = 13.sp)
                    Switch(checked = selected?.optBoolean("enabled", true) == true, enabled = canManageInfra, onCheckedChange = { updateServer(selectedServerId, JSONObject().put("enabled", it)) })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Pause this server", color = Color(0xFF1E1F27), fontSize = 13.sp)
                    Switch(checked = selected?.optBoolean("paused", false) == true, enabled = canManageInfra, onCheckedChange = { updateServer(selectedServerId, JSONObject().put("paused", it)) })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Drain new rooms", color = Color(0xFF1E1F27), fontSize = 13.sp)
                    Switch(checked = selected?.optBoolean("drain", false) == true, enabled = canManageInfra, onCheckedChange = { updateServer(selectedServerId, JSONObject().put("drain", it)) })
                }
                var nodeWeight by remember(selectedServerId, selected?.optDouble("weight", 0.0)) { mutableStateOf(selected?.optDouble("weight", 0.0)?.toString()?.removeSuffix(".0") ?: "0") }
                OutlinedTextField(value = nodeWeight, onValueChange = { nodeWeight = it.filter { ch -> ch.isDigit() || ch == '.' } }, label = { Text("Global traffic share (%)") }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = canManageInfra)
                Button(onClick = {
                    val weight = nodeWeight.toDoubleOrNull()
                    if (weight == null || weight !in 0.0..100.0) message = "Weight must be between 0 and 100."
                    else updateServer(selectedServerId, JSONObject().put("weight", weight))
                }, enabled = canManageInfra, modifier = Modifier.fillMaxWidth()) { Text("Save server policy") }
            } else if (!isTrafficNode) {
                AdminCard("Control plane", "This Admin API service is monitored here but does not receive Party room traffic.")
            } else {
                AdminCard("Read-only access", "Your Admin role can view this server but cannot change its room admission policy.")
            }
            Button(onClick = { downloadReport(serverId = selectedServerId) }, modifier = Modifier.fillMaxWidth()) { Text("Download this server CSV") }
            if (canManageInfra) OutlinedButton(onClick = { deleteServerDataId = selectedServerId; showDeleteServerData = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Delete this server's telemetry data", color = Color(0xFFB0384A))
            }
            Text("Archived server reports", color = Color(0xFF246FE5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            for (i in 0 until archives.length()) {
                val archive = archives.optJSONObject(i) ?: continue
                val date = archive.optString("archive_date")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(date, color = Color(0xFF53566A), fontSize = 12.sp)
                    OutlinedButton(onClick = { downloadReport(serverId = selectedServerId, date = date) }) { Text("CSV") }
                }
            }
        }

        if (showDeleteServerData) AlertDialog(
            onDismissRequest = { showDeleteServerData = false },
            title = { Text("Delete server telemetry?") },
            text = { Text("This permanently deletes saved metrics and request telemetry for " + deleteServerDataId + ". It does not stop the server or delete party data.") },
            confirmButton = { TextButton(onClick = {
                showDeleteServerData = false
                loading = true
                adminRequest(token, "DELETE", "/api/admin/infrastructure/servers/" + deleteServerDataId + "/data", JSONObject()) { ok, result ->
                    loading = false
                    message = if (ok) result.optString("message", "Server telemetry deleted.") else result.optString("error", "Telemetry deletion failed")
                    refreshMetrics(); refreshArchives()
                }
            }) { Text("Delete telemetry", color = Color(0xFFB0384A)) } },
            dismissButton = { TextButton(onClick = { showDeleteServerData = false }) { Text("Cancel") } }
        )
        if (selectedServerId.isBlank()) {
            AdminCard("Traffic allocation", "Current: Render $renderWeight% · Cloudflare account 1 $cf1Weight% · Cloudflare account 2 $cf2Weight%. Provider changes rebalance each provider's nodes.")
            OutlinedTextField(value = renderWeight, onValueChange = { renderWeight = it.filter { ch -> ch.isDigit() || ch == '.' } }, label = { Text("Render (%)") }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = canManageInfra)
            OutlinedTextField(value = cf1Weight, onValueChange = { cf1Weight = it.filter { ch -> ch.isDigit() || ch == '.' } }, label = { Text("Cloudflare account 1 (%)") }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = canManageInfra)
            OutlinedTextField(value = cf2Weight, onValueChange = { cf2Weight = it.filter { ch -> ch.isDigit() || ch == '.' } }, label = { Text("Cloudflare account 2 (%)") }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = canManageInfra)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Pause all new Party rooms", color = Color(0xFF1E1F27), fontSize = 13.sp)
                Switch(checked = creationPaused, enabled = canManageInfra, onCheckedChange = { creationPaused = it })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Automatic load balancing", color = Color(0xFF1E1F27), fontSize = 13.sp)
                Switch(checked = autoMode, enabled = canManageInfra, onCheckedChange = { autoMode = it })
            }
            Button(onClick = {
                val rw = renderWeight.toDoubleOrNull()
                val c1 = cf1Weight.toDoubleOrNull()
                val c2 = cf2Weight.toDoubleOrNull()
                if (rw == null || c1 == null || c2 == null || kotlin.math.abs(rw + c1 + c2 - 100.0) > 0.001) {
                    message = "Enter valid percentages that total exactly 100."
                } else {
                    loading = true
                    val payload = JSONObject().put("render_weight", rw).put("cloudflare_1_weight", c1)
                        .put("cloudflare_2_weight", c2).put("creation_paused", creationPaused).put("auto_mode", autoMode)
                    adminRequest(token, "PUT", "/api/admin/infrastructure/config", payload) { ok, data ->
                        loading = false
                        message = if (ok) data.optString("note", "Saved.") else data.optString("error", "Save failed.")
                        refresh()
                    }
                }
            }, enabled = !loading && canManageInfra, modifier = Modifier.fillMaxWidth()) { Text("Save routing configuration") }
            AdminCard("Control behaviour", "Changing one server to 80% automatically scales all other Party nodes to the remaining 20%. Pause blocks new rooms; drain leaves existing rooms active. Provider processes are not powered off.")
        }
        if (downloadMessage.isNotBlank()) Text(downloadMessage, color = Color(0xFF53566A), fontSize = 12.sp)
        if (metricsLoading || loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(message, color = Color(0xFF53566A), fontSize = 12.sp)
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
    var devices by remember { mutableStateOf(org.json.JSONArray()) }
    var permissions by remember { mutableStateOf(org.json.JSONArray()) }
    var status by remember { mutableStateOf("Loading admin roles…") }
    var roleName by remember { mutableStateOf("") }
    var selectedPermissions by remember { mutableStateOf(setOf<String>()) }
    var busy by remember { mutableStateOf(false) }
    var canManageRoles by remember { mutableStateOf(false) }
    var revokeId by remember { mutableStateOf("") }
    var showRevoke by remember { mutableStateOf(false) }
    fun refresh() {
        busy = true
        adminRequest(token, "GET", "/api/admin/roles", JSONObject()) { ok, data ->
            busy = false
            if (ok) {
                roles = data.optJSONArray("roles") ?: org.json.JSONArray()
                devices = data.optJSONArray("devices") ?: org.json.JSONArray()
                permissions = data.optJSONArray("permissions") ?: org.json.JSONArray()
                canManageRoles = data.optBoolean("canManage", false)
                status = roles.length().toString() + " roles · " + devices.length() + " active admin devices"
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
        Text("ACTIVE ADMIN DEVICES", color = Color(0xFF246FE5), fontSize = 11.sp, fontWeight = FontWeight.Black)
        if (devices.length() == 0) AdminCard("No admin devices", "Paired devices will appear here.")
        for (i in 0 until devices.length()) {
            val device = devices.optJSONObject(i) ?: continue
            val id = device.optString("id")
            val currentRole = device.optString("role", "viewer")
            var chosenRole by remember(id, currentRole) { mutableStateOf(currentRole) }
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F5FC)), shape = RoundedCornerShape(15.dp)) {
                Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(device.optString("label", "Admin device"), color = Color(0xFF1E1F27), fontWeight = FontWeight.Bold)
                    Text("Role: " + currentRole + " · Last active: " + formatIstTime(device.optString("lastSeenAt")), color = Color(0xFF53566A), fontSize = 10.sp)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (j in 0 until roles.length()) {
                            val role = roles.optJSONObject(j)?.optString("name").orEmpty()
                            if (role.isNotBlank()) FilterChip(selected = chosenRole == role, onClick = { chosenRole = role }, label = { Text(role) })
                        }
                    }
                    if (canManageRoles) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            busy = true
                            adminRequest(token, "PATCH", "/api/admin/admin-devices/" + id + "/role", JSONObject().put("role", chosenRole)) { ok, result ->
                                busy = false
                                status = if (ok) "Role updated" else result.optString("error", "Role update failed")
                                refresh()
                            }
                        }, enabled = !busy && chosenRole != currentRole, modifier = Modifier.weight(1f)) { Text("Save role") }
                        TextButton(onClick = { revokeId = id; showRevoke = true }, enabled = !busy) { Text("Revoke", color = Color(0xFFB0384A)) }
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
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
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
            title = { Text("Revoke admin device?") },
            text = { Text("This device will lose Admin access immediately. The last active Owner cannot be revoked.") },
            confirmButton = { TextButton(onClick = {
                showRevoke = false; busy = true
                adminRequest(token, "DELETE", "/api/admin/admin-devices/" + revokeId, JSONObject()) { ok, result ->
                    busy = false; status = if (ok) "Admin device revoked" else result.optString("error", "Revoke failed"); refresh()
                }
            }) { Text("Revoke device", color = Color(0xFFB0384A)) } },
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


private fun formatInfraBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> String.format(java.util.Locale.US, "%.2f GB", bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1_048_576.0)
    bytes >= 1024L -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}
