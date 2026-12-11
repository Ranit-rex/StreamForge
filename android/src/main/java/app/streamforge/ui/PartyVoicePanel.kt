package app.streamforge.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import com.google.firebase.auth.FirebaseAuth
import app.streamforge.CrashDiagnostics
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

private const val CLOUDFLARE_VOICE_API = "https://streamforge-cloudflare-voice.mranit66.workers.dev"
private const val CLOUDFLARE_CF1_API = "https://castdoo-party-cf1.mranit66.workers.dev"
private const val CLOUDFLARE_CF2_API = "https://castdoo-party-cf2.castdoo-party-edge.workers.dev"
private const val CLOUDFLARE_SENTINEL_API = "https://castdoo-party-sentinel.castdoo-sentinel.workers.dev"
private const val VOICE_API = "https://streamforge-chat-api.onrender.com"
private const val PARTY_CONTROL_API = "https://streamforge-admin-api-y6ie.onrender.com"
private val RENDER_VOICE_POOL = listOf(
    VOICE_API,
    "https://streamforge-signal-a.onrender.com",
    "https://streamforge-signal-b.onrender.com",
    "https://streamforge-signal-c.onrender.com",
    "https://streamforge-signal-d.onrender.com",
    "https://streamforge-signal-e.onrender.com",
    "https://streamforge-signal-f.onrender.com"
)
private val VOICE_FALLBACK_POOL = RENDER_VOICE_POOL
private suspend fun voiceServerCandidates(preferred: String): List<String> =
    (listOf(preferred, CLOUDFLARE_VOICE_API, CLOUDFLARE_CF1_API, CLOUDFLARE_CF2_API, CLOUDFLARE_SENTINEL_API) + RENDER_VOICE_POOL)
        .map { it.trim().trimEnd('/') }.filter { it.startsWith("https://") }.distinct()

private suspend fun voiceRequestAcross(
    preferred: String,
    path: String,
    method: String = "GET",
    payload: JSONObject? = null
): Pair<JSONObject, String> {
    var lastError: Throwable? = null
    for (endpoint in voiceServerCandidates(preferred)) {
        try {
            return voiceRequest(endpoint, path, method, payload) to endpoint
        } catch (error: Throwable) {
            lastError = error
        }
    }
    // Keep internal hostnames out of user-facing error text.
    throw IllegalStateException("Voice network is temporarily unavailable. Please retry.")
}
private val VoiceBg = Color(0xFFE8EBF1)
private val VoiceCard = Color(0xFFF5F6FA)
private val VoiceRaised = Color(0xFFE1E5ED)
private val VoiceText = Color(0xFF252B36)
private val VoiceMuted = Color(0xFF687283)
private val VoiceAccent = Color(0xFF477FEA)
private val PARTY_NAME_PRESETS = listOf(
    "Gaming Party", "After Hours", "Pixel Lounge", "Squad Central", "The Drop Zone",
    "Victory Room", "Late Night Lobby", "Respawn Station", "Team Orbit", "Level Up Lounge",
    "Neon Hangout", "The Chill Queue", "Final Circle", "Creator Corner", "Party Base",
    "GG Gathering", "Midnight Arena", "Co Op Club", "The Loading Bay", "Quest Crew",
    "Clutch Zone", "The Hangout Hub", "Next Match", "Power Up Room", "Side Quest Squad",
    "Blue Screen Social", "The Play Deck", "Checkpoint Cafe", "Boss Level Lounge", "Squad Station"
)
private data class VoiceMember(
    val id: String,
    val name: String,
    val muted: Boolean = false,
    val profileId: String = "",
    val handRaised: Boolean = false,
    val speaker: Boolean = false
)

private data class VoiceRoom(
    val id: String,
    val name: String,
    val visibility: String,
    val count: Int,
    val members: List<VoiceMember>,
    val voiceToken: String = "",
    val serverUrl: String = "",
    val hostMemberId: String = "",
    val handQueue: List<VoiceMember> = emptyList(),
    val speakers: List<VoiceMember> = emptyList()
)

private suspend fun voiceRequest(baseUrl: String, path: String, method: String = "GET", payload: JSONObject? = null, authorizationToken: String? = null): JSONObject = withContext(Dispatchers.IO) {
    val requestUrl = baseUrl.trim().trimEnd('/') + path
    val startedAt = android.os.SystemClock.elapsedRealtime()
    var statusCode = -1
    val connection = URL(requestUrl).openConnection() as HttpURLConnection
    try {
        connection.requestMethod = method
        connection.connectTimeout = 10000
        connection.readTimeout = 75000
        connection.setRequestProperty("Accept", "application/json")
        if (!authorizationToken.isNullOrBlank()) connection.setRequestProperty("Authorization", "Bearer $authorizationToken")
        if (payload != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        }
        statusCode = connection.responseCode
        val body = (if (statusCode in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        val json = runCatching { JSONObject(body) }.getOrElse { JSONObject().put("error", "Invalid response from voice server") }
        if (statusCode !in 200..299) throw IllegalStateException(json.optString("error").ifBlank { "Voice server error ($statusCode)" })
        json
    } finally {
        ApiUsageMonitor.record("Party", method, requestUrl, statusCode,
            android.os.SystemClock.elapsedRealtime() - startedAt)
        connection.disconnect()
    }
}

private fun parseVoiceRoom(json: JSONObject): VoiceRoom {
    val room = json.optJSONObject("room") ?: JSONObject()
    val members = room.optJSONArray("members")
    val parsedMembers = mutableListOf<VoiceMember>()
    if (members != null) for (i in 0 until members.length()) {
        val item = members.optJSONObject(i) ?: continue
        parsedMembers.add(VoiceMember(
            item.optString("memberId"), item.optString("displayName", "Guest"),
            item.optBoolean("muted"), item.optString("profileId"),
            item.optBoolean("handRaised"), item.optBoolean("speaker")
        ))
    }
    val you = json.optJSONObject("you") ?: JSONObject()
    return VoiceRoom(
        room.optString("roomId"), room.optString("name", "Voice Room"),
        room.optString("visibility", "public"), room.optInt("memberCount", parsedMembers.size),
        parsedMembers, you.optString("voiceToken"), hostMemberId = room.optString("hostMemberId"),
        handQueue = room.optJSONArray("handQueue")?.let { array ->
            (0 until array.length()).mapNotNull { index -> array.optJSONObject(index)?.let { VoiceMember(it.optString("memberId"), it.optString("displayName", "Guest"), handRaised = true) } }
        }.orEmpty(),
        speakers = room.optJSONArray("speakers")?.let { array ->
            (0 until array.length()).mapNotNull { index -> array.optJSONObject(index)?.let { VoiceMember(it.optString("memberId"), it.optString("displayName", "Guest"), speaker = true) } }
        }.orEmpty()
    )
}

@Composable
fun PartyVoicePanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("streamforge_party", 0) }
    val firebaseUser = FirebaseAuth.getInstance().currentUser
    val authStatePrefs = remember { context.getSharedPreferences("castdoo_auth_state", 0) }
    val activeProvider = authStatePrefs.getString("active_provider", "").orEmpty()
    val storedSupabaseProfile = remember { readCastDooSupabaseProfile(context) }
    val useSupabaseIdentity = activeProvider == "supabase" ||
        (activeProvider.isBlank() && firebaseUser == null && storedSupabaseProfile != null)
    val supabaseProfile = if (useSupabaseIdentity) storedSupabaseProfile else null
    val isPlayHubOwner = castDooIsOwner(context)
    val supabaseUsername = supabaseProfile?.optString("username")?.takeIf { it.isNotBlank() }
    val supabaseDisplayName = supabaseUsername
        ?: supabaseProfile?.optString("display_name")?.takeIf { it.isNotBlank() }
        ?: supabaseProfile?.optString("displayName")?.takeIf { it.isNotBlank() }
    val accountKey = when {
        useSupabaseIdentity -> "supabase_" + (supabaseProfile?.optString("public_id")?.takeIf { it.isNotBlank() }
            ?: supabaseProfile?.optString("publicId")?.takeIf { it.isNotBlank() }
            ?: supabaseProfile?.optString("username")?.takeIf { it.isNotBlank() } ?: "account")
        firebaseUser != null -> "google_" + firebaseUser.uid
        else -> "guest"
    }
    val memberIdKey = "member_id_$accountKey"
    val displayNameKey = "display_name_$accountKey"
    val memberId = remember(accountKey) {
        prefs.getString(memberIdKey, null)
            ?: UUID.randomUUID().toString().also { prefs.edit().putString(memberIdKey, it).apply() }
    }
    var socialProfileId by remember(accountKey) {
        mutableStateOf(CastDooChatBridge.myProfileId.ifBlank {
            context.getSharedPreferences("castdoo_chat_identity", Context.MODE_PRIVATE)
                .getString("profile_id", "").orEmpty()
        })
    }
    LaunchedEffect(accountKey) {
        if (socialProfileId.isBlank()) {
            runCatching { CastDooChatNetwork.registerIdentity(context) }
                .onSuccess { resolved -> socialProfileId = resolved; CastDooChatBridge.myProfileId = resolved }
        }
    }
    val displayName = remember(accountKey, supabaseDisplayName, firebaseUser?.displayName) {
        when {
            useSupabaseIdentity -> supabaseDisplayName?.trim()?.takeIf { it.isNotBlank() } ?: "CastDoo User"
            firebaseUser != null -> firebaseUser.displayName?.trim()?.takeIf { it.isNotBlank() } ?: "Google User"
            else -> prefs.getString(displayNameKey, null)?.trim()?.takeIf { it.isNotBlank() } ?: "Guest"
        }
    }
    var networkAvailable by remember { mutableStateOf(true) }
    LaunchedEffect(accountKey, displayName) {
        prefs.edit().putString(displayNameKey, displayName).apply()
    }

    // A validated active network is required for room discovery and voice signaling.
    // Poll lightly so airplane-mode changes update the screen without a restart.
    LaunchedEffect(Unit) {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        while (true) {
            val network = connectivity?.activeNetwork
            val capabilities = network?.let { connectivity.getNetworkCapabilities(it) }
            networkAvailable = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            delay(2_500)
        }
    }
    var serverUrl by remember { mutableStateOf(prefs.getString("server_url", null)?.trim()?.takeIf { it.startsWith("https://") } ?: VoiceServerStore.read(context, VOICE_API)) }
    var roomName by remember { mutableStateOf(PARTY_NAME_PRESETS.random()) }
    var roomIdInput by remember { mutableStateOf("") }
    var visibility by remember { mutableStateOf("public") }
    var rooms by remember { mutableStateOf<List<VoiceRoom>>(emptyList()) }
    var joined by remember { mutableStateOf<VoiceRoom?>(null) }
    var pendingVoiceRoom by remember { mutableStateOf<VoiceRoom?>(null) }
    val voiceState by PartyVoiceService.state.collectAsState()
    val voiceActive by PartyVoiceService.active.collectAsState()
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var refreshingRooms by remember { mutableStateOf(false) }
    var serverReady by remember { mutableStateOf(true) }
    var showCreate by remember { mutableStateOf(false) }
    var selectedCreateServerId by remember { mutableStateOf("auto") }
    var serverMenuExpanded by remember { mutableStateOf(false) }
    var showRoomCode by remember { mutableStateOf(false) }
    var showInviteDialog by remember { mutableStateOf(false) }
    var selectedMember by remember { mutableStateOf<VoiceMember?>(null) }
    var selectedMemberVolume by remember { mutableStateOf(1f) }
    var memberActionBusy by remember { mutableStateOf(false) }

    fun startVoice(room: VoiceRoom) {
        val roomServer = room.serverUrl.ifBlank { serverUrl }
        serverUrl = roomServer
        prefs.edit()
            .putString("server_url", roomServer)
            .putString("room_id", room.id)
            .putString("room_name", room.name)
            .putString("room_visibility", room.visibility)
            .putString("voice_token", room.voiceToken)
            .putString("display_name", displayName)
            .apply()
        PartyVoiceService.join(
            context, roomServer, room.id, memberId, room.voiceToken,
            displayName.ifBlank { "Guest" }, room.name
        )
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val granted = result[Manifest.permission.RECORD_AUDIO] == true || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val target = pendingVoiceRoom
        if (granted && target != null) {
            startVoice(target)
        } else {
            error = "Microphone permission is required for voice chat"
        }
        pendingVoiceRoom = null
    }

    fun requestVoice(room: VoiceRoom) {
        pendingVoiceRoom = room
        val needsMic = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        val needsNotifications = Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (!needsMic && !needsNotifications) {
            startVoice(room)
            pendingVoiceRoom = null
        } else {
            val permissions = mutableListOf<String>()
            if (needsMic) permissions += Manifest.permission.RECORD_AUDIO
            if (needsNotifications) permissions += Manifest.permission.POST_NOTIFICATIONS
            micPermission.launch(permissions.toTypedArray())
        }
    }

    suspend fun findRoomOwner(roomId: String): String {
        // Room IDs encode their owner. Route directly and let the single join POST
        // validate the room; do not issue one or more preliminary room-info GETs.
        val known = rooms.firstOrNull { it.id == roomId }?.serverUrl.orEmpty()
        if (known.startsWith("https://")) return known
        val firstDigit = roomId.firstOrNull()?.digitToIntOrNull()
        return when {
            roomId.startsWith("10") -> CLOUDFLARE_SENTINEL_API
            roomId.startsWith("11") -> PARTY_CONTROL_API
            firstDigit != null && firstDigit in 1..7 -> RENDER_VOICE_POOL[firstDigit - 1]
            firstDigit == 8 -> CLOUDFLARE_CF1_API
            firstDigit == 9 -> CLOUDFLARE_CF2_API
            else -> throw IllegalStateException("Room code is invalid or its server is unavailable.")
        }
    }

    suspend fun nextVoiceServerAndRoomCode(preferredServerId: String? = null): Pair<String, String> {
        // Always read the live control-plane policy. Never fall back to a hardcoded
        // distribution: a failed control read must not bypass an administrator pause.
        val control = voiceRequest(PARTY_CONTROL_API, "/api/public/party/control")
        if (!control.optBoolean("ok")) {
            throw IllegalStateException("Party server policy is temporarily unavailable. Please retry.")
        }
        val config = control.optJSONObject("config") ?: JSONObject()
        if (config.optBoolean("creation_paused")) {
            throw IllegalStateException("Party room creation is paused by the administrator.")
        }
        val prefixByServerId = mapOf(
            "render-chat-api" to "1",
            "render-signal-a" to "2",
            "render-signal-b" to "3",
            "render-signal-c" to "4",
            "render-signal-d" to "5",
            "render-signal-e" to "6",
            "render-signal-f" to "7",
            "cf-party-1" to "8",
            "cf-party-2" to "9",
            "cf-party-sentinel" to "10",
            "firebase-party-s4" to "11"
        )
        val servers = control.optJSONArray("servers") ?: JSONArray()
        val eligible = mutableListOf<Triple<String, String, Double>>()
        val cloudflarePartyIds = setOf("cf-party-1", "cf-party-2", "cf-party-sentinel", "firebase-party-s4")
        for (index in 0 until servers.length()) {
            val server = servers.optJSONObject(index) ?: continue
            val id = server.optString("id")
            if (id !in cloudflarePartyIds) continue
            val prefix = prefixByServerId[id] ?: continue
            if (server.optString("role") != "party-rooms") continue
            if ((!server.optBoolean("enabled", true) && id != preferredServerId) || server.optBoolean("paused") || server.optBoolean("drain")) continue
            val weight = server.optDouble("weight", 0.0).coerceAtLeast(0.0)
            val endpoint = server.optString("endpoint").trim().trimEnd('/')
            if ((weight <= 0.0 && id != preferredServerId) || !endpoint.startsWith("https://")) continue
            eligible.add(Triple(endpoint, prefix, weight))
        }
        if (preferredServerId == null && (eligible.size != 3 || kotlin.math.abs(eligible.sumOf { it.third } - 100.0) > 0.05)) {
            throw IllegalStateException("Cloudflare Party routing must be configured as 30% / 35% / 35% before creating rooms.")
        }
        if (preferredServerId != null) {
            val manual = eligible.firstOrNull { candidate ->
                (0 until servers.length()).mapNotNull { servers.optJSONObject(it) }
                    .any { it.optString("id") == preferredServerId && it.optString("endpoint").trim().trimEnd('/') == candidate.first }
            } ?: throw IllegalStateException("The selected Party server is unavailable.")
            val digits = if (manual.second == "10" || manual.second == "11") (0..9999).random().toString().padStart(4, '0') else (10000..99999).random().toString()
            return manual.first to (manual.second + digits)
        }
        val totalWeight = eligible.sumOf { it.third }
        if (totalWeight <= 0.0) {
            throw IllegalStateException("No Party servers are currently accepting new rooms.")
        }
        val ticket = kotlin.random.Random.nextDouble(0.0, totalWeight)
        var cumulative = 0.0
        val selected = eligible.firstOrNull { candidate ->
            cumulative += candidate.third
            ticket < cumulative
        } ?: eligible.last()
        val randomDigits = if (selected.second == "10" || selected.second == "11") (0..9999).random().toString().padStart(4, '0') else (10000..99999).random().toString()
        return selected.first to (selected.second + randomDigits)
    }

    suspend fun refreshRooms() {
        if (refreshingRooms) return
        refreshingRooms = true
        try {
            val pollStartedAt = System.currentTimeMillis()
            // One lobby snapshot comes from the central API; joins go directly to the owning server.
            val result = runCatching {
                // One lobby request to the control plane; it aggregates server indexes.
                val aggregate = voiceRequest(PARTY_CONTROL_API, "/api/public/party/rooms")
                val indexes = listOf(PARTY_CONTROL_API to aggregate)
                val parsedRooms = mutableListOf<VoiceRoom>()
                for ((indexEndpoint, response) in indexes) {
                    val array = response.optJSONArray("rooms") ?: continue
                    for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        if (item.optString("visibility", "public").lowercase() == "private") continue
                        val parsedMembers = mutableListOf<VoiceMember>()
                        val members = item.optJSONArray("members")
                        if (members != null) for (j in 0 until members.length()) {
                            val member = members.optJSONObject(j) ?: continue
                            parsedMembers.add(VoiceMember(
                                member.optString("memberId"),
                                member.optString("displayName", "Guest"),
                                member.optBoolean("muted"),
                                member.optString("profileId")
                            ))
                        }
                        val id = item.optString("roomId")
                        val firstDigit = id.firstOrNull()?.digitToIntOrNull()
                        val inferredOwner = when {
                            id.startsWith("10") -> CLOUDFLARE_SENTINEL_API
                            firstDigit == 8 -> CLOUDFLARE_CF1_API
                            firstDigit == 9 -> CLOUDFLARE_CF2_API
                            else -> if (firstDigit != null && firstDigit in 1..7) RENDER_VOICE_POOL[firstDigit - 1] else indexEndpoint
                        }
                        val ownerEndpoint = item.optString("endpoint")
                            .trim().trimEnd('/')
                            .ifBlank { inferredOwner }
                        val validRoomId = (id.length == 6 && id.firstOrNull()?.let { it in '1'..'9' } == true) || (id.startsWith("10") && id.length == 7 && id.drop(3).all { it.isDigit() })
                        if (validRoomId && ownerEndpoint.startsWith("https://")) {
                            parsedRooms.add(VoiceRoom(
                                id,
                                item.optString("name", "Party Room"),
                                "public",
                                item.optInt("memberCount", parsedMembers.size),
                                parsedMembers,
                                serverUrl = ownerEndpoint,
                                hostMemberId = item.optString("hostMemberId")
                            ))
                        }
                    }
                }
                parsedRooms.distinctBy { it.id }.filter { it.count > 0 }
            }
            serverReady = result.isSuccess
            if (result.isSuccess) {
                // Always replace the lobby snapshot, including an empty snapshot.
                // A room removed on its owner server must not survive in the phone's old UI state.
                rooms = result.getOrThrow().distinctBy { it.id }
                error = ""
            } else {
                // Never leave stale, non-joinable cards visible when the authoritative
                // room directory cannot be refreshed.
                rooms = emptyList()
                error = "Public rooms are temporarily unavailable. Retrying automatically…"
            }
            val provider = when {
                rooms.any { it.serverUrl == CLOUDFLARE_CF1_API } -> "cloudflare_cf1"
                rooms.any { it.serverUrl == CLOUDFLARE_CF2_API } -> "cloudflare_cf2"
                rooms.any { it.serverUrl == CLOUDFLARE_SENTINEL_API } -> "cloudflare_sentinel"
                else -> "render_or_aggregate"
            }
            InfraTelemetry.recordLobbyPoll(result.isSuccess, System.currentTimeMillis() - pollStartedAt)
        } finally {
            refreshingRooms = false
        }
    }

    suspend fun joinRoom(id: String) {
        if (loading) return
        loading = true
        error = ""
        runCatching {
            val body = JSONObject().put("roomId", id).put("memberId", memberId).put("displayName", displayName.ifBlank { "Guest" }).put("profileId", socialProfileId)
            val ownerEndpoint = findRoomOwner(id)
            val s4Token = if (id.startsWith("11")) CastDooChatNetwork.currentAccessToken(context) else null
            // A lobby snapshot can contain an old or stale endpoint during server
            // rotation. Try the advertised owner first, then fall back to the
            // deterministic room-code owner used by manual-code joins.
            val joinJson = runCatching {
                voiceRequest(ownerEndpoint, "/api/voice/rooms/join", "POST", body, s4Token)
            }.recoverCatching { firstError ->
                val firstDigit = id.firstOrNull()?.digitToIntOrNull()
                val fallbackEndpoint = when {
                    id.startsWith("10") -> CLOUDFLARE_SENTINEL_API
                    id.startsWith("11") -> PARTY_CONTROL_API
                    firstDigit != null && firstDigit in 1..7 -> RENDER_VOICE_POOL[firstDigit - 1]
                    firstDigit == 8 -> CLOUDFLARE_CF1_API
                    firstDigit == 9 -> CLOUDFLARE_CF2_API
                    else -> ownerEndpoint
                }
                if (!fallbackEndpoint.startsWith("https://") || fallbackEndpoint == ownerEndpoint) throw firstError
                voiceRequest(fallbackEndpoint, "/api/voice/rooms/join", "POST", body, s4Token)
            }.getOrThrow()
            val room = parseVoiceRoom(joinJson).copy(serverUrl = ownerEndpoint)
            if (room.voiceToken.isBlank()) throw IllegalStateException("Voice security token missing. Update the voice server.")
            serverUrl = ownerEndpoint
            joined = room
            prefs.edit().putString("display_name", displayName).putString("room_id", id).putString("room_name", room.name).putString("room_visibility", room.visibility).putString("server_url", ownerEndpoint).putString("voice_token", room.voiceToken).apply()
            requestVoice(room)
            CastDooTestingAnalytics.track(context, "party_join")
            roomIdInput = ""
        }.onFailure { failure ->
            val failureMessage = failure.message ?: "Could not join room"
            val roomNoLongerExists = failureMessage.contains("not found", true) ||
                failureMessage.contains("expired", true) ||
                failureMessage.contains("no longer exists", true)
            if (roomNoLongerExists) {
                rooms = rooms.filterNot { it.id == id }
                error = "That room has already closed. The room list has been refreshed."
                scope.launch {
                    delay(250)
                    refreshRooms()
                }
            } else {
                error = failureMessage
            }
        }
        loading = false
    }

    LaunchedEffect(CastDooChatBridge.openPartyRoomId) {
        val inviteRoom = CastDooChatBridge.openPartyRoomId
        if (inviteRoom.isNotBlank()) {
            joinRoom(inviteRoom)
            if (CastDooChatBridge.openPartyRoomId == inviteRoom) CastDooChatBridge.openPartyRoomId = ""
        }
    }

    // Never auto-rejoin a persisted voice session after the app process has died.
    // A failed WebRTC/native startup must not trap the user in a launch-crash loop.
    // If the service is already alive, restore only the room UI; the service keeps owning audio.
    LaunchedEffect(Unit) {
        if (PartyVoiceService.active.value) {
            val savedId = prefs.getString("room_id", "").orEmpty()
            val savedToken = prefs.getString("voice_token", "").orEmpty()
            val savedServer = prefs.getString("server_url", "").orEmpty().trim().trimEnd('/')
            if (savedServer.startsWith("https://")) serverUrl = savedServer
            if (savedId.isNotBlank() && savedToken.isNotBlank()) {
                val savedName = prefs.getString("room_name", "Voice Room") ?: "Voice Room"
                val savedVisibility = prefs.getString("room_visibility", "public") ?: "public"
                joined = VoiceRoom(
                    savedId, savedName, savedVisibility, 1,
                    listOf(VoiceMember(memberId, displayName.ifBlank { "You" })),
                    savedToken, savedServer.ifBlank { serverUrl }
                )
            }
        } else {
            // A stale token/room from a process crash is not a valid active session.
            prefs.edit()
                .remove("room_id")
                .remove("room_name")
                .remove("room_visibility")
                .remove("voice_token")
                .apply()
            joined = null
        }
    }

    LaunchedEffect(voiceActive, voiceState.status) {
        if (!voiceActive && voiceState.status == "Left voice room") {
            joined = null
            prefs.edit().remove("room_id").remove("voice_token").remove("room_name").apply()
        }
    }

    // Flush one compact telemetry batch per minute; never emit an event per poll.
    LaunchedEffect(Unit) {
        while (true) {
            delay(300_000)
            InfraTelemetry.flush(if (joined != null) 1 else rooms.size, "party")
        }
    }

    // Lobby and member metadata are refreshed at a low cadence. WebSocket signaling
    // provides live peer changes, so HTTP is only needed for profile metadata snapshots.
    LaunchedEffect(joined?.id) {
        if (joined == null) {
            while (true) {
                if (!networkAvailable) {
                    delay(2_500)
                    continue
                }
                refreshRooms()
                delay(20_000)
            }
        } else {
            while (joined != null) {
                delay(5_000)
                if (!networkAvailable) continue
                val room = joined ?: break
                runCatching {
                    val roomServer = room.serverUrl.ifBlank { serverUrl }
                    val s4Token = if (room.id.startsWith("11")) CastDooChatNetwork.currentAccessToken(context) else null
                    val updated = parseVoiceRoom(voiceRequest(roomServer, "/api/voice/rooms/${room.id}", authorizationToken = s4Token))
                    joined = updated.copy(voiceToken = room.voiceToken, serverUrl = roomServer)
                }.onFailure { error = it.message ?: "Room update failed" }
            }
        }
    }
    Column(modifier.fillMaxWidth().fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
            PartyMark(Modifier.size(42.dp))
            Column(Modifier.weight(1f).padding(start = 11.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Party", color = VoiceText, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
                Text("Your people. One room.", color = VoiceMuted, fontSize = 11.sp)
            }
            Surface(color = Color(0xFFDDEFE6), shape = CircleShape) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(6.dp).background(Color(0xFF68D6A2), CircleShape))
                    Text(if (joined != null) "IN PARTY" else "LOBBY", color = Color(0xFF287A58), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (joined == null) {
            if (!networkAvailable) {
                Surface(color = Color(0xFFFFF0EE), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("No internet access", color = Color(0xFF9B3F38), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("Party rooms and voice need an internet connection. Reconnect and this lobby will refresh automatically.", color = Color(0xFF754B48), fontSize = 11.sp)
                    }
                }
            }
            Surface(color = VoiceCard, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Jump into a room", color = VoiceText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text("Join people with a code or start your own.", color = VoiceMuted, fontSize = 11.sp)
                        }
                        PartyGlyph("spark", Modifier.size(28.dp), VoiceAccent)
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = roomIdInput, onValueChange = { roomIdInput = it.filter(Char::isDigit).take(6) }, modifier = Modifier.weight(1f), label = { Text("6-digit room code") }, singleLine = true, enabled = networkAvailable, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        Button(onClick = { scope.launch { joinRoom(roomIdInput) } }, enabled = networkAvailable && roomIdInput.length == 6 && !loading, shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = VoiceAccent)) {
                            Text(if (loading) "…" else "Join", fontWeight = FontWeight.Bold)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Public rooms", color = VoiceText, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { scope.launch { refreshRooms() } }, enabled = networkAvailable && !refreshingRooms) { Text("Refresh", color = VoiceMuted) }
                        if (isPlayHubOwner) {
                            TextButton(onClick = { CrashDiagnostics.copyToClipboard(context) }) { Text("Copy logs", color = VoiceMuted) }
                        }
                        Button(onClick = { roomName = PARTY_NAME_PRESETS.random(); showCreate = true }, enabled = networkAvailable, shape = RoundedCornerShape(13.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF1E5EA))) {
                            Text("+ Create", color = VoiceAccent, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            if (!serverReady) {
                Surface(color = VoiceCard, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                        androidx.compose.material3.CircularProgressIndicator(modifier = Modifier.size(22.dp), color = VoiceAccent, strokeWidth = 2.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Connecting to Party", color = VoiceText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text("The room list will appear when the server is ready.", color = VoiceMuted, fontSize = 10.sp)
                        }
                    }
                }
            } else if (rooms.isEmpty()) {
                Surface(color = VoiceCard, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        PartyMark(Modifier.size(58.dp))
                        Text("Public rooms are not loaded yet", color = VoiceText, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("Tap Refresh to discover rooms across the seven independent nodes.", color = VoiceMuted, fontSize = 11.sp)
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rooms.asReversed().take(20).forEach { room ->
                        Surface(color = VoiceCard, shape = RoundedCornerShape(17.dp), modifier = Modifier.fillMaxWidth().clickable { scope.launch { joinRoom(room.id) } }) {
                            Row(Modifier.padding(horizontal = 13.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                                PartyMark(Modifier.size(40.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(room.name, color = VoiceText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    val creatorName = room.members.firstOrNull { it.id == room.hostMemberId }?.name ?: "Host"
                                    Text("${room.count} here  ·  ${room.visibility.replaceFirstChar { it.uppercase() }}  ·  by $creatorName", color = VoiceMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Surface(color = Color(0xFFF6E4ED), shape = CircleShape) {
                                    Text("Join  ↗", color = VoiceAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp))
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val room = joined!!
            Column(modifier = Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!networkAvailable) CastDooOfflineBanner("Party connection lost", "Reconnect to the internet. Voice and room updates will recover when your connection returns.")
                Surface(color = VoiceCard, shape = RoundedCornerShape(17.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PartyMark(Modifier.size(32.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(room.name, color = VoiceText, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (voiceState.connected) "Connected · ${room.visibility}" else voiceState.status, color = if (voiceState.connected) Color(0xFF287A58) else VoiceMuted, fontSize = 9.sp, maxLines = 1)
                        }
                        Surface(color = VoiceRaised, shape = RoundedCornerShape(9.dp), modifier = Modifier.clickable { showRoomCode = !showRoomCode }) {
                            Text(if (showRoomCode) room.id else "ID ······", color = VoiceText, fontWeight = FontWeight.Bold, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp))
                        }
                        Surface(color = VoiceAccent, shape = RoundedCornerShape(10.dp), modifier = Modifier.size(width = 66.dp, height = 34.dp).clickable { showInviteDialog = true }) {
                            Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                PartyGlyph("share", Modifier.size(13.dp), Color.White)
                                Text("Share", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Surface(color = Color(0xFFDDEFE6), shape = CircleShape) {
                            Text("${room.count}/6", color = Color(0xFF287A58), fontWeight = FontWeight.Bold, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp))
                        }
                    }
                }

                val memberMetadata = room.members.associateBy { it.id }
                val liveMembers = voiceState.participants.map { participant ->
                    val metadata = memberMetadata[participant.id]
                    VoiceMember(participant.id, participant.name, participant.muted, metadata?.profileId.orEmpty(), metadata?.handRaised == true, metadata?.speaker == true)
                }
                val displayMembers = liveMembers.ifEmpty {
                    room.members.ifEmpty { listOf(VoiceMember(memberId, displayName.ifBlank { "You" })) }
                }
                var handStatusOverride by remember(room.id) { mutableStateOf<Boolean?>(null) }
                var handRequestBusy by remember(room.id) { mutableStateOf(false) }
                val ownHandRaised = handStatusOverride ?: (room.members.firstOrNull { it.id == memberId }?.handRaised == true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("People here", color = VoiceText, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text("Tap a member for volume and mute controls.", color = VoiceMuted, fontSize = 10.sp)
                    }
                    Text("${displayMembers.size} / 6", color = VoiceMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                if (room.handQueue.isNotEmpty() && room.hostMemberId == memberId) {
                    Surface(color = VoiceCard, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Speaker requests · ${room.handQueue.size}", color = VoiceText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            room.handQueue.forEach { requester ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(requester.name, color = VoiceText, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1)
                                    TextButton(onClick = {
                                        scope.launch {
                                            runCatching {
                                                voiceRequest(room.serverUrl.ifBlank { serverUrl }, "/api/voice/rooms/control", "POST",
                                                    JSONObject().put("roomId", room.id).put("memberId", memberId)
                                                        .put("voiceToken", room.voiceToken).put("action", "promote")
                                                        .put("targetMemberId", requester.id))
                                            }.onSuccess { joined = parseVoiceRoom(it).copy(voiceToken = room.voiceToken, serverUrl = room.serverUrl) }
                                                .onFailure { error = it.message ?: "Could not promote speaker." }
                                        }
                                    }) { Text("Make speaker", color = VoiceAccent, fontSize = 11.sp) }
                                    TextButton(onClick = {
                                        scope.launch {
                                            runCatching {
                                                voiceRequest(room.serverUrl.ifBlank { serverUrl }, "/api/voice/rooms/control", "POST",
                                                    JSONObject().put("roomId", room.id).put("memberId", memberId)
                                                        .put("voiceToken", room.voiceToken).put("action", "reject-hand")
                                                        .put("targetMemberId", requester.id))
                                            }.onSuccess { joined = parseVoiceRoom(it).copy(voiceToken = room.voiceToken, serverUrl = room.serverUrl) }
                                                .onFailure { error = it.message ?: "Could not reject request." }
                                        }
                                    }) { Text("Reject", color = VoiceMuted, fontSize = 11.sp) }
                                }
                            }
                        }
                    }
                }
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    displayMembers.chunked(3).forEach { group ->
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
                            group.forEach { member ->
                                val own = member.id == memberId
                                val active = if (own) voiceState.localSpeaking else member.id in voiceState.speaking
                                val muted = if (own) !voiceState.micEnabled else member.id in voiceState.mutedMembers || member.muted
                                Surface(
                                    color = if (active) Color(0xFFDDEFE6) else VoiceCard,
                                    shape = RoundedCornerShape(15.dp),
                                    modifier = Modifier.weight(1f).aspectRatio(1f)
                                        .border(if (active) 2.dp else 1.dp, if (active) Color(0xFF65D99D) else Color(0xFFCBD2DE), RoundedCornerShape(15.dp))
                                        .clickable {
                                            if (!own) {
                                                selectedMember = member
                                                selectedMemberVolume = 1f
                                            }
                                        }
                                ) {
                                    Column(Modifier.fillMaxSize().padding(5.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Surface(color = if (active) Color(0xFFCBE8DA) else Color(0xFFE8EAF0), shape = RoundedCornerShape(13.dp), modifier = Modifier.size(40.dp)) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Text(member.name.take(1).uppercase(), color = if (active) Color(0xFF287A58) else Color(0xFFD96A9D), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                                                }
                                            }
                                            if (muted) {
                                                Surface(color = Color(0xFFF7E3E8), shape = CircleShape, modifier = Modifier.align(Alignment.BottomEnd).size(17.dp)) {
                                                    Box(contentAlignment = Alignment.Center) { PartyGlyph("mute", Modifier.size(10.dp), Color(0xFFFFC3BD)) }
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(5.dp))
                                        Text(member.name + if (own) " (you)" else "", color = VoiceText, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                        val meterLevel = if (own) voiceState.localLevel.coerceIn(0f, 1f) else if (active) 0.82f else 0.06f
                                        Box(
                                            Modifier.fillMaxWidth(0.82f).height(3.dp)
                                                .background(Color(0xFFDCE2EA), CircleShape)
                                        ) {
                                            Box(
                                                Modifier.fillMaxWidth(meterLevel.coerceAtLeast(if (active) 0.08f else 0f))
                                                    .height(3.dp)
                                                    .background(if (active) Color(0xFF36B879) else VoiceAccent, CircleShape)
                                            )
                                        }
                                        Text(if (muted) "Muted" else if (active) "Speaking" else "In voice", color = if (active) Color(0xFF287A58) else VoiceMuted, fontSize = 8.sp, maxLines = 1)
                                    }
                                }
                            }
                            repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                Surface(color = VoiceCard, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        PartyDockButton("Mic", active = voiceState.micEnabled, glyph = "mic") {
                            PartyVoiceService.setMicEnabled(context, !voiceState.micEnabled)
                        }
                        PartyDockButton(if (handRequestBusy) "Sending…" else if (ownHandRaised) "Lower hand" else "Raise hand", active = ownHandRaised, glyph = "hand") {
                            if (!handRequestBusy) scope.launch {
                                val nextRaised = !ownHandRaised
                                handRequestBusy = true
                                runCatching {
                                    val (response, activeEndpoint) = voiceRequestAcross(
                                        room.serverUrl.ifBlank { serverUrl }, "/api/voice/rooms/hand", "POST",
                                        JSONObject().put("roomId", room.id).put("memberId", memberId)
                                            .put("voiceToken", room.voiceToken).put("raised", nextRaised)
                                    )
                                    response to activeEndpoint
                                }.onSuccess { (result, activeEndpoint) ->
                                    handStatusOverride = null
                                    joined = parseVoiceRoom(result).copy(voiceToken = room.voiceToken, serverUrl = activeEndpoint)
                                    error = ""
                                }.onFailure { failure ->
                                    error = failure.message ?: "Raise hand is not available on this Party server yet."
                                }
                                handRequestBusy = false
                            }
                        }
                        PartyDockButton("Speaker", active = voiceState.speakerEnabled, glyph = "speaker") {
                            PartyVoiceService.setSpeakerEnabled(context, !voiceState.speakerEnabled)
                        }
                        PartyDockButton("Leave", active = false, glyph = "leave") {
                            PartyVoiceService.leave(context)
                            joined = null
                            showRoomCode = false
                            prefs.edit().remove("room_id").remove("voice_token").remove("room_name").apply()
                            scope.launch {
                                // The service performs the authenticated leave on its own
                                // worker thread. Let the owner server commit deletion before
                                // fetching the next authoritative lobby snapshot.
                                delay(1_500)
                                refreshRooms()
                            }
                        }
                    }
                }
            }
        }
        if (joined == null && error.isNotBlank()) Text(error, color = Color(0xFFB0384A), fontSize = 11.sp)
        if (joined == null) Text("Rooms and live connection state are temporary. A server restart clears them.", color = VoiceMuted, fontSize = 10.sp)
    }

    if (selectedMember != null) {
        val member = selectedMember!!
        Dialog(onDismissRequest = { selectedMember = null }) {
            Surface(color = VoiceCard, shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PartyMark(Modifier.size(38.dp))
                        Text(member.name, color = VoiceText, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 10.dp))
                        TextButton(onClick = { selectedMember = null }) { Text("Close", color = VoiceMuted) }
                    }
                    Text("Individual volume", color = VoiceMuted, fontSize = 11.sp)
                    Slider(value = selectedMemberVolume, onValueChange = {
                        selectedMemberVolume = it
                        PartyVoiceService.setRemoteVolume(context, member.id, it)
                    }, valueRange = 0f..1f)
                    Text("${(selectedMemberVolume * 100).toInt()}%", color = VoiceText, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Button(
                        onClick = {
                            val currentlyMuted = member.id in voiceState.mutedMembers
                            PartyVoiceService.setRemoteMuted(context, member.id, !currentlyMuted)
                            selectedMember = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(15.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF1E5EA))
                    ) { Text(if (member.id in voiceState.mutedMembers || member.muted) "Unmute for me" else "Mute for me", color = VoiceAccent) }
                    val currentRoom = joined
                    val isHost = currentRoom?.hostMemberId == memberId
                    if (isHost && currentRoom != null) {
                        Button(
                            onClick = {
                                scope.launch {
                                    memberActionBusy = true
                                    runCatching {
                                        voiceRequest(currentRoom.serverUrl.ifBlank { serverUrl }, "/api/voice/rooms/control", "POST",
                                            JSONObject().put("roomId", currentRoom.id).put("memberId", memberId)
                                                .put("voiceToken", currentRoom.voiceToken)
                                                .put("action", if (member.muted) "unmute" else "mute")
                                                .put("targetMemberId", member.id))
                                    }.onSuccess { joined = parseVoiceRoom(it).copy(voiceToken = currentRoom.voiceToken, serverUrl = currentRoom.serverUrl) }
                                        .onFailure { error = it.message ?: "Could not update member mute." }
                                    memberActionBusy = false
                                }
                            },
                            enabled = !memberActionBusy,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = VoiceAccent)
                        ) { Text(if (memberActionBusy) "Please wait…" else if (member.muted) "Unmute member" else "Mute member") }
                        if (member.speaker && member.id != currentRoom.hostMemberId) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        memberActionBusy = true
                                        runCatching {
                                            voiceRequest(currentRoom.serverUrl.ifBlank { serverUrl }, "/api/voice/rooms/control", "POST",
                                                JSONObject().put("roomId", currentRoom.id).put("memberId", memberId)
                                                    .put("voiceToken", currentRoom.voiceToken).put("action", "remove-speaker")
                                                    .put("targetMemberId", member.id))
                                        }.onSuccess { joined = parseVoiceRoom(it).copy(voiceToken = currentRoom.voiceToken, serverUrl = currentRoom.serverUrl) }
                                            .onFailure { error = it.message ?: "Could not remove speaker." }
                                        memberActionBusy = false
                                    }
                                },
                                enabled = !memberActionBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Remove speaker role", color = VoiceAccent) }
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    memberActionBusy = true
                                    runCatching {
                                        voiceRequest(currentRoom.serverUrl.ifBlank { serverUrl }, "/api/voice/rooms/control", "POST",
                                            JSONObject().put("roomId", currentRoom.id).put("memberId", memberId)
                                                .put("voiceToken", currentRoom.voiceToken).put("action", "kick")
                                                .put("targetMemberId", member.id))
                                    }.onSuccess {
                                        joined = parseVoiceRoom(it).copy(voiceToken = currentRoom.voiceToken, serverUrl = currentRoom.serverUrl)
                                        selectedMember = null
                                    }.onFailure { error = it.message ?: "Could not remove member." }
                                    memberActionBusy = false
                                }
                            },
                            enabled = !memberActionBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Remove from party", color = Color(0xFFB94150)) }
                    }
                    if (member.profileId.isNotBlank()) {
                        var followingMember by remember(member.profileId) { mutableStateOf(false) }
                        TextButton(
                            onClick = {
                                scope.launch {
                                    memberActionBusy = true
                                    runCatching { castDooFollowUser(context, member.profileId, true) }
                                        .onSuccess {
                                            followingMember = true
                                            CastDooChatBridge.messageContactsLoaded = false
                                            error = "Following ${member.name} on CastDoo."
                                        }
                                        .onFailure { error = it.message ?: "Could not follow this account." }
                                    memberActionBusy = false
                                }
                            },
                            enabled = !memberActionBusy && !followingMember,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (followingMember) "Following on CastDoo" else "Follow on CastDoo", color = VoiceAccent) }
                        CastDooUserSafetyActions(member.profileId, member.name, "voice_party")
                    } else {
                        Text("Profile actions are unavailable for this older room member.", color = VoiceMuted, fontSize = 10.sp)
                    }
                }
            }
        }
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Create voice room") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = roomName, onValueChange = { roomName = it.take(32) }, label = { Text("Room name") }, singleLine = true)
                    Text("Room visibility", fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = visibility == "public", onClick = { visibility = "public" })
                        Text("Public lobby")
                        RadioButton(selected = visibility == "private", onClick = { visibility = "private" })
                        Text("Private")
                    }
                    if (isPlayHubOwner) {
                        Text("Server selection (owner only)", fontWeight = FontWeight.Bold)
                        Box {
                            OutlinedButton(onClick = { serverMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                                val selectedLabel = when (selectedCreateServerId) {
                                    "render-chat-api" -> "Render 1"
                                    "render-signal-a" -> "Render 2"
                                    "render-signal-b" -> "Render 3"
                                    "render-signal-c" -> "Render 4"
                                    "render-signal-d" -> "Render 5"
                                    "render-signal-e" -> "Render 6"
                                    "render-signal-f" -> "Render 7"
                                    "cf-party-1" -> "Cloudflare 1 (8)"
                                    "cf-party-2" -> "Cloudflare 2 (9)"
                                    "cf-party-sentinel" -> "Sentinel (10####)"
                                    "firebase-party-s4" -> "Firebase S4 (11####)"
                                    else -> "Automatic routing"
                                }
                                Text(selectedLabel)
                            }
                            DropdownMenu(expanded = serverMenuExpanded, onDismissRequest = { serverMenuExpanded = false }) {
                                listOf(
                                    "auto" to "Automatic routing",
                                    "render-chat-api" to "Render 1",
                                    "render-signal-a" to "Render 2",
                                    "render-signal-b" to "Render 3",
                                    "render-signal-c" to "Render 4",
                                    "render-signal-d" to "Render 5",
                                    "render-signal-e" to "Render 6",
                                    "render-signal-f" to "Render 7",
                                    "cf-party-1" to "Cloudflare 1 (8)",
                                    "cf-party-2" to "Cloudflare 2 (9)",
                                    "cf-party-sentinel" to "Sentinel (10####)",
                                    "firebase-party-s4" to "Firebase S4 (11####)"
                                ).forEach { option ->
                                    DropdownMenuItem(text = { Text(option.second) }, onClick = {
                                        selectedCreateServerId = option.first
                                        serverMenuExpanded = false
                                    })
                                }
                            }
                        }
                    }
                    Text("Room codes are assigned by the selected server. Private rooms won't appear in the public lobby.", color = VoiceMuted, fontSize = 10.sp)
                }
            },
            confirmButton = {
                Button(onClick = {
                    showCreate = false
                    scope.launch {
                        loading = true
                        var diagnosticStage = "create.begin"
                        CrashDiagnostics.event(context, "PARTY_CREATE_START", "visibility=$visibility selectedServer=$selectedCreateServerId")
                        runCatching {
                            diagnosticStage = "create.fetch_routing_policy"
                            CrashDiagnostics.event(context, "PARTY_CREATE_STAGE", diagnosticStage)
                            val (ownerEndpoint, roomCode) = nextVoiceServerAndRoomCode(selectedCreateServerId.takeIf { isPlayHubOwner && it != "auto" })
                            diagnosticStage = "create.build_request"
                            CrashDiagnostics.event(context, "PARTY_CREATE_STAGE", "$diagnosticStage endpointHost=" + runCatching { java.net.URL(ownerEndpoint).host }.getOrDefault("unknown"))
                            val payload = JSONObject().put("roomId", roomCode).put("name", roomName).put("visibility", visibility).put("memberId", memberId).put("displayName", displayName.ifBlank { "Host" }).put("profileId", socialProfileId)
                            diagnosticStage = "create.fetch_s4_auth"
                            val s4Token = if (roomCode.startsWith("11")) CastDooChatNetwork.currentAccessToken(context) else null
                            diagnosticStage = "create.post_room"
                            CrashDiagnostics.event(context, "PARTY_CREATE_STAGE", diagnosticStage)
                            val createJson = voiceRequest(ownerEndpoint, "/api/voice/rooms", "POST", payload, s4Token)
                            diagnosticStage = "create.parse_room_response"
                            val room = parseVoiceRoom(createJson).copy(serverUrl = ownerEndpoint)
                            if (room.voiceToken.isBlank()) throw IllegalStateException("Voice security token missing. Update the voice server.")
                            CrashDiagnostics.event(context, "PARTY_CREATE_ROOM_CREATED", "roomCodePrefix=" + room.id.take(2))
                            // Register public Render rooms in Cloudflare's lightweight directory.
                            // The Discord monitor reads only Cloudflare, so it never wakes all Render nodes.
                            if (ownerEndpoint in RENDER_VOICE_POOL && room.visibility == "public") {
                                val renderIndex = RENDER_VOICE_POOL.indexOf(ownerEndpoint)
                                val renderName = when (renderIndex) {
                                    0 -> "Legacy"
                                    in 1..6 -> "Signal " + ('A' + renderIndex - 1)
                                    else -> "Render node"
                                }
                                scope.launch {
                                    runCatching {
                                        voiceRequest(
                                            CLOUDFLARE_VOICE_API,
                                            "/api/voice/rooms/register-external",
                                            "POST",
                                            JSONObject()
                                                .put("roomId", room.id)
                                                .put("name", room.name)
                                                .put("visibility", room.visibility)
                                                .put("memberCount", room.count)
                                                .put("server", renderName)
                                                .put("endpoint", ownerEndpoint)
                                                .put("createdAt", System.currentTimeMillis())
                                        )
                                    }
                                }
                            }
                            diagnosticStage = "create.save_local_session"
                            serverUrl = ownerEndpoint
                            joined = room
                            prefs.edit().putString("display_name", displayName).putString("room_id", room.id).putString("room_name", room.name).putString("room_visibility", room.visibility).putString("server_url", ownerEndpoint).putString("voice_token", room.voiceToken).apply()
                            diagnosticStage = "create.start_voice_foreground_service"
                            CrashDiagnostics.event(context, "PARTY_CREATE_STAGE", diagnosticStage)
                            requestVoice(room)
                            diagnosticStage = "create.track_analytics"
                            CastDooTestingAnalytics.track(context, "party_host")
                            CrashDiagnostics.event(context, "PARTY_CREATE_SUCCESS", "voice service join requested")
                        }.onFailure { failure ->
                            CrashDiagnostics.failure(context, "PARTY_CREATE_FAILED stage=$diagnosticStage", failure)
                            error = failure.message ?: "Room creation failed"
                        }
                        loading = false
                    }
                }, enabled = !loading) { Text("CREATE") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("CANCEL") } }
        )
    }
    if (showInviteDialog) {
        joined?.let { activeRoom ->
            PartyInviteDialog(roomId = activeRoom.id, roomName = activeRoom.name, profileId = socialProfileId.ifBlank { CastDooChatBridge.myProfileId }, senderName = displayName, onDismiss = { showInviteDialog = false })
        }
    }
}


@Composable
private fun PartyInviteDialog(roomId: String, roomName: String, profileId: String, senderName: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val inviteUrl = remember(roomId) { "castdoo://studio/party/" + Uri.encode(roomId) }
    var qrBitmap by remember(inviteUrl) { mutableStateOf<Bitmap?>(null) }
    var contacts by remember { mutableStateOf(CastDooChatBridge.contacts) }
    var senderProfileId by remember { mutableStateOf(profileId) }
    var sentTo by remember { mutableStateOf<Set<String>>(emptySet()) }
    var inviteStatus by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        if (!CastDooChatBridge.messageContactsLoaded || contacts.isEmpty()) {
            runCatching { loadCastDooChatContacts(context) }
                .onSuccess { contacts = it; senderProfileId = CastDooChatBridge.myProfileId.ifBlank { profileId } }
                .onFailure { inviteStatus = "Friend list unavailable. You can still share the link." }
        }
    }
    LaunchedEffect(inviteUrl) {
        qrBitmap = withContext(Dispatchers.Default) {
            runCatching {
                val matrix = QRCodeWriter().encode(inviteUrl, BarcodeFormat.QR_CODE, 480, 480)
                Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888).apply {
                    for (y in 0 until 480) for (x in 0 until 480) {
                        setPixel(x, y, if (matrix.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                    }
                }
            }.getOrNull()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Invite to $roomName") },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
                qrBitmap?.let { Image(bitmap = it.asImageBitmap(), contentDescription = "Party invite QR code", modifier = Modifier.size(210.dp)) }
                    ?: Text("Preparing QR code…", color = VoiceMuted)
                Text("Scan to open this Party directly in CastDoo.", color = VoiceMuted, fontSize = 12.sp)
                Text("Room code: $roomId", color = VoiceText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(inviteUrl, color = VoiceMuted, fontSize = 10.sp, maxLines = 2)
                if (senderProfileId.isNotBlank()) {
                    Text("Invite friends directly", color = VoiceText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    if (contacts.isEmpty()) {
                        Text("No eligible DM contacts yet.", color = VoiceMuted, fontSize = 11.sp)
                    } else {
                        Column(Modifier.fillMaxWidth().heightIn(max = 150.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            contacts.forEach { friend ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(friend.name, color = VoiceText, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1)
                                    TextButton(
                                        enabled = friend.id !in sentTo,
                                        onClick = {
                                            val message = "Hey! Join my CastDoo Party: $roomName\nRoom code: $roomId\n$inviteUrl"
                                            CastDooChatNetwork.sendMessageInBackground(
                                                context, friend.id, false, listOf(senderProfileId, friend.id), senderProfileId,
                                                UUID.randomUUID().toString(), message, senderName,
                                                onSuccess = { sentTo = sentTo + friend.id; inviteStatus = "Invite sent to ${friend.name}." },
                                                onFailure = { inviteStatus = it }
                                            )
                                        }
                                    ) { Text(if (friend.id in sentTo) "Sent" else "Invite", color = VoiceAccent, fontSize = 11.sp) }
                                }
                            }
                        }
                    }
                }
                if (inviteStatus.isNotBlank()) Text(inviteStatus, color = VoiceMuted, fontSize = 10.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Join my CastDoo Party")
                    putExtra(Intent.EXTRA_TEXT, "Join my CastDoo Party: $roomName\nRoom code: $roomId\n$inviteUrl")
                }, "Invite to CastDoo"))
            }) { Text("Share invite") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("CastDoo Party invite", inviteUrl))
                }) { Text("Copy link") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}


@Composable
private fun PartyMark(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        drawCircle(Color(0xFFDCE3EF), radius = size.minDimension * 0.48f)
        drawCircle(Color(0xFFF08A52), radius = size.minDimension * 0.39f, style = Stroke(width = size.minDimension * 0.055f))
        val star = Path().apply {
            moveTo(cx, cy - size.height * 0.25f)
            lineTo(cx + size.width * 0.055f, cy - size.height * 0.055f)
            lineTo(cx + size.width * 0.25f, cy)
            lineTo(cx + size.width * 0.055f, cy + size.height * 0.055f)
            lineTo(cx, cy + size.height * 0.25f)
            lineTo(cx - size.width * 0.055f, cy + size.height * 0.055f)
            lineTo(cx - size.width * 0.25f, cy)
            lineTo(cx - size.width * 0.055f, cy - size.height * 0.055f)
            close()
        }
        drawPath(star, VoiceAccent)
        drawCircle(Color(0xFFF6E4ED), radius = size.minDimension * 0.055f)
    }
}

@Composable
private fun PartyGlyph(kind: String, modifier: Modifier = Modifier, color: Color = VoiceText) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = (size.minDimension * 0.085f).coerceAtLeast(1.5f))
        when (kind) {
            "mic", "mute" -> {
                drawRoundRect(color, Offset(w * .38f, h * .10f), Size(w * .24f, h * .48f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * .12f))
                drawArc(color, 0f, 180f, false, Offset(w * .22f, h * .26f), Size(w * .56f, h * .48f), style = stroke)
                drawLine(color, Offset(w * .50f, h * .73f), Offset(w * .50f, h * .88f), stroke.width)
                drawLine(color, Offset(w * .34f, h * .90f), Offset(w * .66f, h * .90f), stroke.width)
                if (kind == "mute") drawLine(Color(0xFFFF8D83), Offset(w * .18f, h * .18f), Offset(w * .82f, h * .82f), stroke.width * 1.25f)
            }
            "screen", "expand" -> {
                drawRoundRect(color, Offset(w * .12f, h * .15f), Size(w * .76f, h * .58f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * .08f), style = stroke)
                drawLine(color, Offset(w * .50f, h * .74f), Offset(w * .50f, h * .87f), stroke.width)
                drawLine(color, Offset(w * .32f, h * .88f), Offset(w * .68f, h * .88f), stroke.width)
                if (kind == "expand") {
                    drawLine(color, Offset(w * .25f, h * .33f), Offset(w * .25f, h * .22f), stroke.width)
                    drawLine(color, Offset(w * .25f, h * .22f), Offset(w * .38f, h * .22f), stroke.width)
                    drawLine(color, Offset(w * .75f, h * .55f), Offset(w * .75f, h * .66f), stroke.width)
                    drawLine(color, Offset(w * .75f, h * .66f), Offset(w * .62f, h * .66f), stroke.width)
                }
            }
            "speaker" -> {
                val p = Path().apply {
                    moveTo(w * .12f, h * .40f); lineTo(w * .32f, h * .40f); lineTo(w * .60f, h * .18f)
                    lineTo(w * .60f, h * .82f); lineTo(w * .32f, h * .60f); lineTo(w * .12f, h * .60f); close()
                }
                drawPath(p, color)
                drawArc(color, -48f, 96f, false, Offset(w * .42f, h * .26f), Size(w * .48f, h * .48f), style = stroke)
                drawArc(color, -48f, 96f, false, Offset(w * .52f, h * .12f), Size(w * .48f, h * .76f), style = stroke)
            }
            "infinity" -> {
                val p = Path().apply {
                    moveTo(w * .50f, h * .50f)
                    cubicTo(w * .28f, h * .18f, w * .10f, h * .28f, w * .10f, h * .50f)
                    cubicTo(w * .10f, h * .74f, w * .30f, h * .82f, w * .50f, h * .50f)
                    cubicTo(w * .70f, h * .18f, w * .90f, h * .28f, w * .90f, h * .50f)
                    cubicTo(w * .90f, h * .74f, w * .70f, h * .82f, w * .50f, h * .50f)
                }
                drawPath(p, color, style = Stroke(width = size.minDimension * .12f))
            }
            "leave" -> {
                drawRoundRect(color, Offset(w * .12f, h * .12f), Size(w * .55f, h * .76f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * .07f), style = stroke)
                drawLine(color, Offset(w * .53f, h * .50f), Offset(w * .92f, h * .50f), stroke.width)
                drawLine(color, Offset(w * .75f, h * .32f), Offset(w * .92f, h * .50f), stroke.width)
                drawLine(color, Offset(w * .75f, h * .68f), Offset(w * .92f, h * .50f), stroke.width)
            }
            "spark" -> {
                val p = Path().apply {
                    moveTo(w * .50f, h * .06f); lineTo(w * .61f, h * .39f); lineTo(w * .94f, h * .50f)
                    lineTo(w * .61f, h * .61f); lineTo(w * .50f, h * .94f); lineTo(w * .39f, h * .61f)
                    lineTo(w * .06f, h * .50f); lineTo(w * .39f, h * .39f); close()
                }
                drawPath(p, color)
            }
            "share" -> {
                val nodes = listOf(Offset(w * .25f, h * .50f), Offset(w * .72f, h * .24f), Offset(w * .72f, h * .76f))
                drawLine(color, nodes[0], nodes[1], stroke.width)
                drawLine(color, nodes[0], nodes[2], stroke.width)
                nodes.forEach { drawCircle(color, radius = w * .13f, center = it) }
            }
        }
    }
}

@Composable
private fun PartyDockButton(
    caption: String,
    active: Boolean,
    glyph: String,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(
            color = if (active) Color(0xFFF1E5EA) else VoiceCard,
            shape = CircleShape,
            modifier = Modifier.size(48.dp).clickable(onClick = onClick)
        ) {
            Box(contentAlignment = Alignment.Center) {
                PartyGlyph(glyph, Modifier.size(23.dp), when {
                    caption == "Leave" -> Color(0xFFFF9189)
                    active -> VoiceAccent
                    else -> VoiceText
                })
            }
        }
        Text(caption, color = when {
            caption == "Leave" -> Color(0xFFFF9189)
            active -> VoiceAccent
            else -> VoiceMuted
        }, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PartyScreenVideo(
    track: VideoTrack,
    modifier: Modifier = Modifier,
    useSourceAspectRatio: Boolean = false
) {
    var renderer by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    // Both the lobby preview and viewer use FIT. The preview is always a compact
    // 16:9 viewport; portrait captures are letterboxed, never cropped or stretched.
    val eglContext = PartyVoiceService.rendererEglContext()

    if (eglContext == null) {
        Surface(
            color = VoiceBg,
            shape = RoundedCornerShape(11.dp),
            modifier = modifier
        ) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("Preparing video renderer…", color = VoiceText, fontSize = 11.sp)
            }
        }
        return
    }

    AndroidView(
        factory = { viewContext ->
            SurfaceViewRenderer(viewContext).apply {
                init(eglContext, null)
                // Let WebRTC's FIT transform own scaling; hardware scaler can crop on some devices.
                setEnableHardwareScaler(false)
                setMirror(false)
                setScalingType(org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                renderer = this
                Log.i("StreamForgeScreen", "Renderer initialized; trackState=${track.state()}")
            }
        },
        modifier = modifier,
        update = { view ->
            view.setScalingType(org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FIT)
            if (renderer !== view) renderer = view
        }
    )
    DisposableEffect(renderer, track) {
        val target = renderer
        if (target != null) {
            Log.i("StreamForgeScreen", "Attaching video sink; trackState=${track.state()}")
            track.addSink(target)
        }
        onDispose { if (target != null) track.removeSink(target) }
    }
    // Capture the renderer instance belonging to this effect. Reading the mutable
    // Compose state inside onDispose can release the *new* renderer during a state
    // transition (null -> SurfaceViewRenderer), which produces a brief frame then black.
    DisposableEffect(renderer) {
        val target = renderer
        onDispose { target?.release() }
    }
}


/** Member id, display name and profile id of the signed-in account, shared by the overlay join and create. */
private fun overlayPartyIdentity(context: Context): Triple<String, String, String> {
    val prefs = context.getSharedPreferences("streamforge_party", 0)
        val firebaseUser = FirebaseAuth.getInstance().currentUser
        val activeProvider = context.getSharedPreferences("castdoo_auth_state", 0).getString("active_provider", "").orEmpty()
        val stored = readCastDooSupabaseProfile(context)
        val useSupabase = activeProvider == "supabase" || (activeProvider.isBlank() && firebaseUser == null && stored != null)
        val profile = if (useSupabase) stored else null
        val accountKey = when {
            useSupabase -> "supabase_" + (profile?.optString("public_id")?.takeIf { it.isNotBlank() }
                ?: profile?.optString("publicId")?.takeIf { it.isNotBlank() }
                ?: profile?.optString("username")?.takeIf { it.isNotBlank() } ?: "account")
            firebaseUser != null -> "google_" + firebaseUser.uid
            else -> "guest"
        }
        val memberId = prefs.getString("member_id_$accountKey", null)
            ?: UUID.randomUUID().toString().also { prefs.edit().putString("member_id_$accountKey", it).apply() }
        val displayName = when {
            useSupabase -> profile?.optString("username")?.takeIf { it.isNotBlank() }
                ?: profile?.optString("display_name")?.takeIf { it.isNotBlank() } ?: "CastDoo User"
            firebaseUser != null -> firebaseUser.displayName?.trim()?.takeIf { it.isNotBlank() } ?: "Google User"
            else -> prefs.getString("display_name_$accountKey", null)?.takeIf { it.isNotBlank() } ?: "Guest"
        }
        val profileId = CastDooChatBridge.myProfileId.ifBlank {
            context.getSharedPreferences("castdoo_chat_identity", Context.MODE_PRIVATE).getString("profile_id", "").orEmpty()
        }
    return Triple(memberId, displayName, profileId)
}

/** Creates a party from the floating console and joins it as the host. Returns an error message or null. */
internal suspend fun quickCreatePartyFromOverlay(context: Context, roomName: String, visibility: String): String? {
    if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
        return "Allow the microphone for CastDoo once in the app, then create from here"
    }
    return runCatching {
        val prefs = context.getSharedPreferences("streamforge_party", 0)
        val (memberId, displayName, profileId) = overlayPartyIdentity(context)
        val (ownerEndpoint, roomCode) = overlayVoiceServerAndRoomCode(null)
        val payload = JSONObject().put("roomId", roomCode).put("name", roomName.ifBlank { "Party" }).put("visibility", visibility)
            .put("memberId", memberId).put("displayName", displayName.ifBlank { "Host" }).put("profileId", profileId)
        val room = parseVoiceRoom(voiceRequest(ownerEndpoint, "/api/voice/rooms", "POST", payload)).copy(serverUrl = ownerEndpoint)
        if (room.voiceToken.isBlank()) throw IllegalStateException("Voice security token missing. Update the voice server.")
        if (ownerEndpoint in RENDER_VOICE_POOL && room.visibility == "public") {
            val renderIndex = RENDER_VOICE_POOL.indexOf(ownerEndpoint)
            val renderName = when (renderIndex) { 0 -> "Legacy"; in 1..6 -> "Signal " + ('A' + renderIndex - 1); else -> "Render node" }
            runCatching {
                voiceRequest(CLOUDFLARE_VOICE_API, "/api/voice/rooms/register-external", "POST", JSONObject()
                    .put("roomId", room.id).put("name", room.name).put("visibility", room.visibility).put("memberCount", room.count)
                    .put("server", renderName).put("endpoint", ownerEndpoint).put("createdAt", System.currentTimeMillis()))
            }
        }
        prefs.edit().putString("display_name", displayName).putString("room_id", room.id).putString("room_name", room.name)
            .putString("room_visibility", room.visibility).putString("server_url", ownerEndpoint).putString("voice_token", room.voiceToken).apply()
        PartyVoiceService.join(context, ownerEndpoint, room.id, memberId, room.voiceToken, displayName, room.name)
        CastDooTestingAnalytics.track(context, "party_host_overlay")
    }.fold(onSuccess = { null }, onFailure = { it.message ?: "Room creation failed" })
}

private suspend fun overlayVoiceServerAndRoomCode(preferredServerId: String? = null): Pair<String, String> {
    // Always read the live control-plane policy. Never fall back to a hardcoded
    // distribution: a failed control read must not bypass an administrator pause.
    val control = voiceRequest(PARTY_CONTROL_API, "/api/public/party/control")
    if (!control.optBoolean("ok")) {
        throw IllegalStateException("Party server policy is temporarily unavailable. Please retry.")
    }
    val config = control.optJSONObject("config") ?: JSONObject()
    if (config.optBoolean("creation_paused")) {
        throw IllegalStateException("Party room creation is paused by the administrator.")
    }
    val prefixByServerId = mapOf(
        "render-chat-api" to "1",
        "render-signal-a" to "2",
        "render-signal-b" to "3",
        "render-signal-c" to "4",
        "render-signal-d" to "5",
        "render-signal-e" to "6",
        "render-signal-f" to "7",
        "cf-party-1" to "8",
        "cf-party-2" to "9",
        "cf-party-sentinel" to "10",
            "firebase-party-s4" to "11"
    )
    val servers = control.optJSONArray("servers") ?: JSONArray()
    val eligible = mutableListOf<Triple<String, String, Double>>()
    val cloudflarePartyIds = setOf("cf-party-1", "cf-party-2", "cf-party-sentinel", "firebase-party-s4")
    for (index in 0 until servers.length()) {
        val server = servers.optJSONObject(index) ?: continue
        val id = server.optString("id")
        if (id !in cloudflarePartyIds) continue
        val prefix = prefixByServerId[id] ?: continue
        if (server.optString("role") != "party-rooms") continue
        if (!server.optBoolean("enabled", true) || server.optBoolean("paused") || server.optBoolean("drain")) continue
        val weight = server.optDouble("weight", 0.0).coerceAtLeast(0.0)
        val endpoint = server.optString("endpoint").trim().trimEnd('/')
        if ((weight <= 0.0 && id != preferredServerId) || !endpoint.startsWith("https://")) continue
        eligible.add(Triple(endpoint, prefix, weight))
    }
    if (preferredServerId == null && (eligible.size != 3 || kotlin.math.abs(eligible.sumOf { it.third } - 100.0) > 0.05)) {
        throw IllegalStateException("Cloudflare Party routing must be configured as 30% / 35% / 35% before creating rooms.")
    }
    if (preferredServerId != null) {
        val manual = eligible.firstOrNull { candidate ->
            (0 until servers.length()).mapNotNull { servers.optJSONObject(it) }
                .any { it.optString("id") == preferredServerId && it.optString("endpoint").trim().trimEnd('/') == candidate.first }
        } ?: throw IllegalStateException("The selected Party server is unavailable.")
        val digits = if (manual.second == "10" || manual.second == "11") (0..9999).random().toString().padStart(4, '0') else (10000..99999).random().toString()
        return manual.first to (manual.second + digits)
    }
    val totalWeight = eligible.sumOf { it.third }
    if (totalWeight <= 0.0) {
        throw IllegalStateException("No Party servers are currently accepting new rooms.")
    }
    val ticket = kotlin.random.Random.nextDouble(0.0, totalWeight)
    var cumulative = 0.0
    val selected = eligible.firstOrNull { candidate ->
        cumulative += candidate.third
        ticket < cumulative
    } ?: eligible.last()
    val randomDigits = if (selected.second == "10" || selected.second == "11") (0..9999).random().toString().padStart(4, '0') else (10000..99999).random().toString()
    return selected.first to (selected.second + randomDigits)
}

/**
 * Joins a party from the floating console, so the app does not have to be opened.
 * Returns an error message for the console to show, or null when the join started.
 */
internal suspend fun quickJoinPartyFromOverlay(context: Context, rawCode: String): String? {
    val code = rawCode.trim()
    if (code.length < 6) return "Enter the full party code"
    if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
        return "Allow the microphone for CastDoo once in the app, then join from here"
    }
    return runCatching {
        val prefs = context.getSharedPreferences("streamforge_party", 0)
        val identity = overlayPartyIdentity(context)
        val memberId = identity.first
        val displayName = identity.second
        val profileId = identity.third
        val firstDigit = code.firstOrNull()?.digitToIntOrNull()
        val ownerEndpoint = when {
            code.startsWith("10-") -> CLOUDFLARE_SENTINEL_API
            firstDigit != null && firstDigit in 1..7 -> RENDER_VOICE_POOL[firstDigit - 1]
            firstDigit == 8 -> CLOUDFLARE_CF1_API
            firstDigit == 9 -> CLOUDFLARE_CF2_API
            else -> throw IllegalStateException("Party code is invalid")
        }
        val body = JSONObject().put("roomId", code).put("memberId", memberId)
            .put("displayName", displayName.ifBlank { "Guest" }).put("profileId", profileId)
        val room = parseVoiceRoom(voiceRequest(ownerEndpoint, "/api/voice/rooms/join", "POST", body))
        if (room.voiceToken.isBlank()) throw IllegalStateException("Voice security token missing")
        prefs.edit().putString("display_name", displayName).putString("room_id", code).putString("room_name", room.name)
            .putString("room_visibility", room.visibility).putString("server_url", ownerEndpoint).putString("voice_token", room.voiceToken).apply()
        PartyVoiceService.join(context, ownerEndpoint, room.id.ifBlank { code }, memberId, room.voiceToken, displayName, room.name)
        CastDooTestingAnalytics.track(context, "party_join_overlay")
    }.fold(onSuccess = { null }, onFailure = { it.message ?: "Could not join the party" })
}
