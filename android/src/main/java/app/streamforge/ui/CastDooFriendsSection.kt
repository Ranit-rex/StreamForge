package app.streamforge.ui

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException


private const val CASTDOO_MEDIA_API_URL = "https://castdoo-media-api.castdoo-dc.workers.dev"
private const val CASTDOO_SERVICE_DIRECTORY_URL = "https://castdoo-community-api.gameyt444.workers.dev/v1/services"

private suspend fun resolveCastDooMediaApiUrl(context: Context): String = withContext(Dispatchers.IO) {
    val prefs = context.getSharedPreferences("castdoo_service_directory_v1", Context.MODE_PRIVATE)
    val cached = prefs.getString("media_base_url", null)?.trimEnd('/')
    val updatedAt = prefs.getLong("updated_at", 0L)
    if (cached != null && cached.isNotBlank() && System.currentTimeMillis() - updatedAt < 15 * 60 * 1000L) return@withContext cached
    val request = Request.Builder().url(CASTDOO_SERVICE_DIRECTORY_URL).get().build()
    runCatching {
        castDooMediaHttp.newBuilder().callTimeout(12, TimeUnit.SECONDS).build().newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("Service directory unavailable.")
            val directory = JSONObject(response.body?.string().orEmpty())
            val base = directory.optJSONObject("services")?.optJSONObject("media")?.optString("base_url").orEmpty().trimEnd('/')
            val parsed = Uri.parse(base)
            if (parsed.scheme != "https" || parsed.host.isNullOrBlank()) throw IllegalStateException("Invalid media service URL.")
            prefs.edit().putString("media_base_url", base).putLong("updated_at", System.currentTimeMillis()).apply()
            base
        }
    }.getOrElse { cached?.takeIf { it.startsWith("https://") } ?: CASTDOO_MEDIA_API_URL }
}
private val castDooMediaHttp = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS)
    .writeTimeout(120, TimeUnit.SECONDS)
    .readTimeout(120, TimeUnit.SECONDS)
    .build()

/** Streams one selected image/video to central R2 without loading the full file into RAM. */
internal suspend fun castDooUploadDiscoveryMedia(context: Context, uri: Uri): JSONObject = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val mime = resolver.getType(uri)?.substringBefore(";")?.lowercase()
        ?: throw IllegalArgumentException("Could not identify this file type.")
    val isImage = mime in setOf("image/jpeg", "image/png", "image/webp", "image/gif")
    val isVideo = mime in setOf("video/mp4", "video/webm")
    if (!isImage && !isVideo) throw IllegalArgumentException("Choose a JPG, PNG, WebP, GIF, MP4 or WebM file.")
    val maxBytes = if (isVideo) 100L * 1024L * 1024L else 15L * 1024L * 1024L
    val temp = File.createTempFile("castdoo_discovery_", ".upload", context.cacheDir)
    try {
        var copied = 0L
        val input = resolver.openInputStream(uri) ?: throw IllegalStateException("Could not open the selected file.")
        input.use { stream ->
            FileOutputStream(temp).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    copied += count
                    if (copied > maxBytes) throw IllegalArgumentException(
                        if (isVideo) "Video must be 100 MB or smaller." else "Image must be 15 MB or smaller."
                    )
                    output.write(buffer, 0, count)
                }
            }
        }
        if (copied <= 0L) throw IllegalArgumentException("The selected file is empty.")
        val token = castDooSocialToken(context)
        val mediaApiUrl = resolveCastDooMediaApiUrl(context)
        val request = Request.Builder()
            .url("$mediaApiUrl/v1/discovery")
            .addHeader("apikey", CASTDOO_SOCIAL_KEY)
            .addHeader("Authorization", "Bearer $token")
            .post(temp.asRequestBody(mime.toMediaType()))
            .build()
        castDooMediaHttp.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
            if (!response.isSuccessful) {
                val message = json.optString("message").ifBlank { json.optString("error") }
                    .ifBlank { "Media upload failed (" + response.code + ")." }
                throw IllegalStateException(message)
            }
            if (json.optString("media_url").isBlank()) throw IllegalStateException("Media API did not return a media URL.")
            json
        }
    } finally {
        temp.delete()
    }
}

private const val CASTDOO_SOCIAL_URL = "https://gpqvxqtqqsqfheecermk.supabase.co/functions/v1/castdoo-social"
private const val CASTDOO_SOCIAL_KEY = "sb_publishable_E0oh5JkKpt69FrB4_1V_AQ_9uXgOgVr"
private val castDooSocialHttp = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(25, TimeUnit.SECONDS)
    .build()
private val castDooSocialJson = "application/json; charset=utf-8".toMediaType()

internal data class SocialProfile(
    val id: String,
    val provider: String,
    val publicId: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String,
    val bannerId: String = "castdoo",
    val avatarId: String = "photo",
    val bio: String = "",
    val followersCount: Int = 0,
    val followingCount: Int = 0,
    val dmEnabled: Boolean = false,
    val nameChangesRemaining: Int = 2,
    val bioChangesRemaining: Int = 5,
    val isFollowing: Boolean = false,
    val followsYou: Boolean = false
) {
    val providerLabel: String get() = if (provider == "firebase") "FIREBASE" else "SUPABASE"
    val secondary: String get() = buildString {
        append("ID ")
        append(publicId)
        if (username.isNotBlank()) append("  ·  @").append(username)
    }
}



private fun JSONObject.toSocialProfile(): SocialProfile = SocialProfile(
    id = optString("id"),
    provider = optString("auth_provider"),
    publicId = optString("public_id"),
    username = optString("username"),
    displayName = optString("display_name").ifBlank { optString("username") }.ifBlank { "CastDoo User" },
    avatarUrl = optString("avatar_url"),
    bannerId = optString("banner_id").ifBlank { "castdoo" },
    avatarId = optString("avatar_id").ifBlank { "photo" },
    bio = optString("bio"),
    followersCount = optInt("followers_count", 0),
    followingCount = optInt("following_count", 0),
    dmEnabled = optBoolean("dm_enabled", false),
    nameChangesRemaining = optInt("name_changes_remaining", 2),
    bioChangesRemaining = optInt("bio_changes_remaining", 5),
    isFollowing = optBoolean("is_following", false),
    followsYou = optBoolean("follows_you", false)
)

private fun parseSocialProfiles(array: JSONArray?): List<SocialProfile> {
    if (array == null) return emptyList()
    return (0 until array.length()).mapNotNull { i ->
        array.optJSONObject(i)?.let { it.toSocialProfile() }
    }
}



private suspend fun castDooSocialToken(context: Context): String = withContext(Dispatchers.IO) {
    val provider = context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
        .getString("active_provider", "").orEmpty()
    if (provider == "google") {
        val user = FirebaseAuth.getInstance().currentUser ?: throw IllegalStateException("Please sign in again.")
        suspendCancellableCoroutine { continuation ->
            user.getIdToken(true)
                .addOnSuccessListener { result ->
                    val token = result.token
                    if (token.isNullOrBlank()) continuation.resumeWithException(IllegalStateException("Could not refresh your Google session."))
                    else continuation.resume(token)
                }
                .addOnFailureListener { error -> continuation.resumeWithException(error) }
        }
    } else if (provider == "supabase") {
        getCastDooSupabaseAccessToken(context)
            ?: throw IllegalStateException("Your session expired. Please sign in again.")
    } else {
        throw IllegalStateException("Please sign in to use social features.")
    }
}

/**
 * Friends, requests and profile are loaded once when the app opens and kept here. After that they
 * only change when the person taps refresh or acts on a request, so nothing polls in the background.
 */
internal object CastDooSocialCache {
    var loaded by mutableStateOf(false)
    var myProfile by mutableStateOf<SocialProfile?>(null)
    var initialConnectionsTab by mutableStateOf("Suggested")
}

internal suspend fun castDooSyncProfileStyle(context: Context, bannerId: String, avatarId: String) {
    castDooSocialCall(context, JSONObject().put("action", "sync_profile").put("banner_id", bannerId).put("avatar_id", avatarId))
}

internal suspend fun castDooLoadSocial(context: Context) {
    val response = castDooSocialCall(context, JSONObject().put("action", "social_summary"))
    val me = response.optJSONObject("profile")?.toSocialProfile()
    CastDooSocialCache.myProfile = me
    if (me != null) {
        CastDooMyProfile.name = me.displayName
        CastDooMyProfile.saveBio(context, me.bio)
        CastDooProfileStyle.selectBanner(context, me.bannerId)
        CastDooProfileStyle.selectAvatar(context, me.avatarId)
    }
    CastDooSocialCache.loaded = true
    CastDooChatBridge.myProfileId = me?.id.orEmpty()
    CastDooChatBridge.myDisplayName = me?.displayName.orEmpty()
}

internal suspend fun castDooLoadConnections(context: Context, kind: String, page: Int = 0): List<SocialProfile> {
    require(kind == "followers" || kind == "following")
    val response = castDooSocialCall(context, JSONObject().put("action", kind).put("page", page))
    return parseSocialProfiles(response.optJSONArray("profiles"))
}

internal suspend fun castDooFollowUser(context: Context, targetProfileId: String, follow: Boolean): JSONObject {
    require(targetProfileId.isNotBlank()) { "This account has no CastDoo profile linked yet." }
    return castDooSocialCall(context, JSONObject()
        .put("action", if (follow) "follow" else "unfollow")
        .put("target_profile_id", targetProfileId))
}

internal suspend fun castDooSetDmEnabled(context: Context, enabled: Boolean): Boolean =
    castDooSocialCall(context, JSONObject().put("action", "set_dm_enabled").put("enabled", enabled))
        .optBoolean("dm_enabled", enabled)

internal suspend fun castDooUpdateProfile(context: Context, displayName: String?, username: String?, bio: String?): JSONObject {
    val payload = JSONObject().put("action", "update_profile")
    if (displayName != null) payload.put("display_name", displayName)
    if (username != null) payload.put("username", username)
    if (bio != null) payload.put("bio", bio)
    return castDooSocialCall(context, payload).optJSONObject("profile") ?: JSONObject()
}

internal suspend fun castDooSuggestedCreatorProfiles(context: Context): List<SocialProfile> {
    val response = castDooSocialCall(context, JSONObject().put("action", "suggestions"))
    val me = CastDooSocialCache.myProfile
    val candidates = parseSocialProfiles(response.optJSONArray("profiles"))
        .filter { it.id.isNotBlank() && it.id != me?.id }
        .distinctBy { it.id }
    if (candidates.isEmpty()) return emptyList()

    // Prefer one or two people with a related handle/name, then mix in fresh
    // discovery picks so the same popular accounts do not dominate every visit.
    val myTerms = (me?.username.orEmpty() + " " + me?.displayName.orEmpty())
        .lowercase().split(Regex("[^a-z0-9]+"))
        .filter { it.length >= 2 }.distinct()
    val related = candidates.filter { person ->
        val identity = (person.username + " " + person.displayName).lowercase()
        myTerms.any { term -> identity.contains(term) }
    }.shuffled().take(2)
    val selectedIds = related.mapTo(mutableSetOf()) { it.id }
    val discovery = candidates.filterNot { it.id in selectedIds }.shuffled()
    return (related + discovery).distinctBy { it.id }.take(3)
}

/** Search creator profiles through the existing authenticated social-search endpoint. */
internal suspend fun castDooSearchCreatorProfiles(context: Context, query: String): List<SocialProfile> {
    val term = query.trim()
    if (term.length < 2) return emptyList()
    val response = castDooSocialCall(context, JSONObject().put("action", "search").put("query", term))
    val normalized = term.removePrefix("@").lowercase()
    return parseSocialProfiles(response.optJSONArray("profiles"))
        // The public profile endpoint accepts CastDoo public IDs only. Reject malformed
        // rows here so a bad search result can never navigate into an invalid profile route.
        .filter { Regex("^[A-Z0-9]{5,7}$").matches(it.publicId.trim().uppercase()) }
        .distinctBy { it.id }
        .sortedBy { profile ->
            when {
                profile.publicId.equals(term, ignoreCase = true) -> 0
                profile.username.equals(normalized, ignoreCase = true) -> 1
                profile.displayName.equals(term, ignoreCase = true) -> 2
                profile.username.startsWith(normalized, ignoreCase = true) -> 3
                profile.displayName.startsWith(term, ignoreCase = true) -> 4
                else -> 5
            }
        }
}


private const val CASTDOO_DISCOVERY_GATEWAY_URL = "https://castdoo-community-api.gameyt444.workers.dev/discovery"

/** Discovery posts use the dedicated Cloudflare Worker gateway; other social APIs stay on Supabase. */
internal suspend fun castDooDiscoveryCall(context: Context, payload: JSONObject): JSONObject = withContext(Dispatchers.IO) {
    val token = castDooSocialToken(context)
    val request = Request.Builder()
        .url(CASTDOO_DISCOVERY_GATEWAY_URL)
        .addHeader("apikey", CASTDOO_SOCIAL_KEY)
        .addHeader("Authorization", "Bearer $token")
        .addHeader("Content-Type", "application/json")
        .post(payload.toString().toRequestBody(castDooSocialJson))
        .build()
    castDooSocialHttp.newCall(request).execute().use { response ->
        val raw = response.body?.string().orEmpty()
        val json = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
        if (!response.isSuccessful) {
            val message = json.optString("message").ifBlank { json.optString("error") }.ifBlank { "Discovery service unavailable." }
            throw IllegalStateException(message)
        }
        json
    }
}

internal suspend fun castDooSocialCall(context: Context, payload: JSONObject): JSONObject = withContext(Dispatchers.IO) {
    val token = castDooSocialToken(context)
    val request = Request.Builder()
        .url(CASTDOO_SOCIAL_URL)
        .addHeader("apikey", CASTDOO_SOCIAL_KEY)
        .addHeader("Authorization", "Bearer $token")
        .addHeader("Content-Type", "application/json")
        .post(payload.toString().toRequestBody(castDooSocialJson))
        .build()
    castDooSocialHttp.newCall(request).execute().use { response ->
        val raw = response.body?.string().orEmpty()
        val json = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
        if (!response.isSuccessful) {
            val message = json.optString("message").ifBlank { json.optString("error") }.ifBlank { "Social service unavailable." }
            throw IllegalStateException(message)
        }
        json
    }
}

internal suspend fun castDooSafetyRequest(context: Context, endpoint: String, payload: JSONObject): JSONObject {
    val profileId = payload.optString("targetProfileId")
    val request = JSONObject().put("action", endpoint)
    if (endpoint == "block" || endpoint == "unblock" || endpoint == "is_blocked") {
        request.put("profile_id", profileId)
    } else if (endpoint == "report") {
        request.put("target_profile_id", profileId)
            .put("target_name", payload.optString("targetName"))
            .put("source", payload.optString("source"))
            .put("reason", payload.optString("reason"))
            .put("details", payload.optString("details"))
    } else {
        throw IllegalArgumentException("Unknown user safety action.")
    }
    return castDooSocialCall(context, request)
}

@Composable
internal fun CastDooUserSafetyActions(targetProfileId: String, targetName: String, source: String, onBlocked: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reportOpen by remember(targetProfileId) { mutableStateOf(false) }
    var blockOpen by remember(targetProfileId) { mutableStateOf(false) }
    var reason by remember(targetProfileId) { mutableStateOf("Harassment or bullying") }
    var details by remember(targetProfileId) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    val reasons = listOf("Child safety concern", "Harassment or bullying", "Hate or abusive content", "Spam or scam", "Inappropriate content", "Impersonation", "Other")
    if (targetProfileId.isBlank()) return
    Row(horizontalArrangement = Arrangement.spacedBy(0.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = !busy, onClick = { reportOpen = true }, contentPadding = PaddingValues(horizontal = 5.dp, vertical = 2.dp)) {
            Text("Report", color = CastDooPalette.Danger, fontSize = 10.sp)
        }
        TextButton(enabled = !busy, onClick = { blockOpen = true }, contentPadding = PaddingValues(horizontal = 5.dp, vertical = 2.dp)) {
            Text("Block", color = CastDooPalette.Danger, fontSize = 10.sp)
        }
    }
    if (feedback.isNotBlank()) Text(feedback, color = CastDooPalette.Muted, fontSize = 10.sp)
    if (reportOpen) AlertDialog(
        onDismissRequest = { if (!busy) reportOpen = false },
        title = { Text("Report $targetName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Why are you reporting this user?", color = CastDooPalette.Muted, fontSize = 12.sp)
                reasons.forEach { item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = reason == item, onClick = { reason = item }, enabled = !busy)
                        Text(item, color = CastDooPalette.Text, fontSize = 13.sp)
                    }
                }
                OutlinedTextField(value = details, onValueChange = { details = it.take(1000) }, label = { Text("Details (optional)") }, minLines = 2, maxLines = 4, enabled = !busy, modifier = Modifier.fillMaxWidth())
                Text("For suspected child sexual abuse material, do not download, copy, forward or attach it. Identify the account and describe the concern only.", color = CastDooPalette.Muted, fontSize = 10.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    runCatching {
                        castDooSafetyRequest(context, "report", JSONObject().put("targetProfileId", targetProfileId).put("targetName", targetName.take(80)).put("source", source.take(40)).put("reason", reason).put("details", details.trim()))
                    }.onSuccess { feedback = it.optString("message", "Report submitted."); reportOpen = false }
                        .onFailure { feedback = it.message ?: "Could not submit report." }
                    busy = false
                }
            }) { Text(if (busy) "Sending…" else "Submit report") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { reportOpen = false }) { Text("Cancel") } }
    )
    if (blockOpen) AlertDialog(
        onDismissRequest = { if (!busy) blockOpen = false },
        title = { Text("Block $targetName?") },
        text = { Text("They will be added to your blocked users. You can unblock them later from your blocked users list.") },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    runCatching {
                        castDooSafetyRequest(context, "block", JSONObject().put("targetProfileId", targetProfileId).put("targetName", targetName.take(80)).put("blocked", true))
                    }.onSuccess {
                        feedback = it.optString("message", "User blocked.")
                        blockOpen = false
                        onBlocked?.invoke()
                    }.onFailure { feedback = it.message ?: "Could not block user." }
                    busy = false
                }
            }) { Text(if (busy) "Blocking…" else "Block user", color = CastDooPalette.Danger) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { blockOpen = false }) { Text("Cancel") } }
    )
}

@Composable
fun CastDooConnectionsSection() {
    val context = LocalContext.current
    val networkAvailable = rememberCastDooInternetAvailable()
    val scope = rememberCoroutineScope()
    var myProfile by remember { mutableStateOf(CastDooSocialCache.myProfile) }
    var following by remember { mutableStateOf(emptyList<SocialProfile>()) }
    var followers by remember { mutableStateOf(emptyList<SocialProfile>()) }
    var suggestions by remember { mutableStateOf(emptyList<SocialProfile>()) }
    var results by remember { mutableStateOf(emptyList<SocialProfile>()) }
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(CastDooSocialCache.initialConnectionsTab) }
    var busy by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }

    suspend fun refreshSummary() {
        castDooLoadSocial(context)
        myProfile = CastDooSocialCache.myProfile
    }
    suspend fun loadSuggestions() {
        suggestions = castDooSuggestedCreatorProfiles(context)
    }
    suspend fun loadConnections(kind: String) {
        val profiles = castDooLoadConnections(context, kind)
        if (kind == "following") following = profiles else followers = profiles
    }
    fun refresh() {
        scope.launch {
            busy = true
            try {
                refreshSummary()
                if (tab == "Suggested") loadSuggestions() else loadConnections(if (tab == "Following") "following" else "followers")
                feedback = ""
            } catch (error: Exception) { feedback = error.message ?: "Could not refresh your social profile." }
            finally { busy = false }
        }
    }
    LaunchedEffect(networkAvailable) {
        if (networkAvailable && !CastDooSocialCache.loaded) {
            busy = true
            runCatching { refreshSummary(); loadSuggestions() }
                .onFailure { feedback = it.message ?: "Could not load your connections." }
            busy = false
        }
    }
    LaunchedEffect(tab, networkAvailable) {
        if (!networkAvailable) return@LaunchedEffect
        runCatching {
            when (tab) {
                "Suggested" -> if (suggestions.isEmpty()) loadSuggestions()
                "Following" -> if (following.isEmpty()) loadConnections("following")
                "Followers" -> if (followers.isEmpty()) loadConnections("followers")
            }
        }.onFailure { feedback = it.message ?: "Could not load this list." }
    }
    fun searchPeople() {
        val term = query.trim()
        if (term.length < 2) { feedback = "Enter at least 2 characters."; return }
        scope.launch {
            searching = true
            feedback = ""
            try { results = castDooSearchCreatorProfiles(context, term) }
            catch (error: Exception) { feedback = error.message ?: "Search failed."; results = emptyList() }
            finally { searching = false }
        }
    }
    fun toggleFollow(person: SocialProfile, follow: Boolean) {
        scope.launch {
            busy = true
            try {
                castDooFollowUser(context, person.id, follow)
                CastDooChatBridge.messageContactsLoaded = false
                following = if (follow) listOf(person.copy(isFollowing = true)) + following.filterNot { it.id == person.id } else following.filterNot { it.id == person.id }
                followers = followers.map { if (it.id == person.id) it.copy(isFollowing = follow) else it }
                suggestions = suggestions.map { if (it.id == person.id) it.copy(isFollowing = follow) else it }
                results = results.map { if (it.id == person.id) it.copy(isFollowing = follow) else it }
                refreshSummary()
                feedback = if (follow) "Now following this creator." else "Unfollowed this creator."
            } catch (error: Exception) { feedback = error.message ?: "Could not update follow status." }
            finally { busy = false }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!networkAvailable) CastDooOfflineBanner("Connections unavailable", "Connect to the internet to search and update your followers or following list.")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Connections", color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("${myProfile?.followersCount ?: 0} followers · ${myProfile?.followingCount ?: 0} following", color = CastDooPalette.Muted, fontSize = 13.sp)
            }
            IconButton(onClick = { refresh() }, enabled = !busy && networkAvailable) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh connections", tint = CastDooPalette.Muted)
            }
        }
        Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(30.dp), border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(start = 14.dp, end = 5.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = CastDooPalette.Muted)
                TextField(
                    value = query, onValueChange = { query = it.take(64) }, modifier = Modifier.weight(1f), singleLine = true,
                    placeholder = { Text("Search people by name, ID or @username", fontSize = 12.sp) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { searchPeople() }),
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent)
                )
                FriendPill(if (searching) "Searching" else "Search", filled = true, enabled = networkAvailable && !searching && query.trim().length >= 2) { searchPeople() }
            }
        }
        if (query.isBlank()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Suggested", "Following", "Followers").forEach { label ->
                    FriendPill(label, filled = tab == label, enabled = !busy) { tab = label }
                }
            }
        } else Text("Search results", color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        AnimatedVisibility(visible = feedback.isNotBlank()) {
            Surface(color = CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Text(feedback, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = CastDooPalette.Text, fontSize = 12.sp)
            }
        }
        if (busy || searching) LinearProgressIndicator(Modifier.fillMaxWidth(), color = CastDooPalette.Accent)
        val visibleProfiles = when {
            query.isNotBlank() -> results
            tab == "Following" -> following
            tab == "Followers" -> followers
            else -> suggestions
        }
        if (visibleProfiles.isEmpty()) {
            FriendEmpty(
                if (query.isNotBlank()) "No creators found" else if (tab == "Suggested") "Discover creators" else "Nothing here yet",
                if (query.isNotBlank()) "Try a CastDoo ID, display name or @username." else "Search for a creator or explore suggested profiles."
            )
        } else FriendList {
            visibleProfiles.forEachIndexed { index, person ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = 72.dp), color = CastDooPalette.Rule)
                FriendRow(person, onClick = { CastDooChatBridge.openCreatorProfileId = person.publicId }) {
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        CastDooUserSafetyActions(person.id, person.displayName, "social_connections")
                        FriendPill(if (person.isFollowing) "Following" else "Follow", filled = !person.isFollowing, enabled = !busy) {
                            toggleFollow(person, !person.isFollowing)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FriendList(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = CastDooPalette.Surface,
        shape = RoundedCornerShape(22.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
        modifier = Modifier.fillMaxWidth()
    ) { Column(content = content) }
}

@Composable
private fun FriendEmpty(title: String, body: String) {
    Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = CastDooPalette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(body, color = CastDooPalette.Muted, fontSize = 13.sp, lineHeight = 19.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

@Composable
private fun FriendPill(
    label: String,
    filled: Boolean,
    enabled: Boolean = true,
    danger: Boolean = false,
    cue: CastDooCue = CastDooCue.Select,
    onClick: () -> Unit
) {
    Surface(
        color = if (!enabled) CastDooPalette.SurfaceRaised else if (filled) CastDooPalette.Accent else Color.Transparent,
        shape = RoundedCornerShape(50),
        border = if (!filled && enabled) androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule) else null,
        modifier = Modifier.castDooPress(enabled = enabled, cue = cue, onClick = onClick)
    ) {
        Text(
            label, Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            color = if (!enabled) CastDooPalette.Muted else if (filled) CastDooPalette.LightSurface else if (danger) CastDooPalette.Danger else CastDooPalette.Text,
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1
        )
    }
}

@Composable
private fun FriendRow(profile: SocialProfile, onClick: () -> Unit, trailing: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            Modifier.weight(1f).clickable(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(Modifier.size(46.dp).clip(CircleShape).background(CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
                val selectedAvatar = profileAvatars.firstOrNull { it.id == profile.avatarId }
                when {
                    selectedAvatar != null -> ProfileAvatarArt(selectedAvatar, Modifier.fillMaxSize())
                    profile.avatarUrl.startsWith("https://") -> AsyncImage(profile.avatarUrl, contentDescription = "Profile photo", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                    else -> Text(profile.displayName.firstOrNull()?.uppercase() ?: "C", color = CastDooPalette.Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(profile.displayName, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(profile.secondary, color = CastDooPalette.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${profile.followersCount} followers · ${profile.followingCount} following", color = CastDooPalette.Muted, fontSize = 10.sp, maxLines = 1)
                if (profile.bio.isNotBlank()) Text(profile.bio, color = CastDooPalette.Text, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing()
    }
}

internal suspend fun loadCastDooChatContacts(context: Context): List<ChatContact> {
    val summary = castDooSocialCall(context, JSONObject().put("action", "social_summary")).optJSONObject("profile")
    if (summary != null) {
        CastDooChatBridge.myProfileId = summary.optString("id")
        CastDooChatBridge.myDisplayName = summary.optString("display_name").ifBlank { summary.optString("username") }.ifBlank { "CastDoo User" }
    }
    val response = castDooSocialCall(context, JSONObject().put("action", "message_contacts"))
    val contacts = parseSocialProfiles(response.optJSONArray("contacts")).map { ChatContact(it.id, it.displayName, it.avatarUrl, it.avatarId, it.bannerId, it.publicId) }
    CastDooChatBridge.contacts = contacts
    CastDooChatBridge.messageContactsLoaded = true
    return contacts
}

/** Public creator lookup by CastDoo ID. This endpoint intentionally works without a signed-in session. */
internal suspend fun castDooLookupCreatorProfile(context: Context, publicId: String): JSONObject? = withContext(Dispatchers.IO) {
    val normalizedId = publicId.trim().uppercase()
    if (!Regex("^[A-Z0-9]{5,7}$").matches(normalizedId)) return@withContext null
    val payload = JSONObject()
        .put("action", "creator_profile")
        .put("public_id", normalizedId)
    val token = runCatching { castDooSocialToken(context) }.getOrNull()
    val builder = Request.Builder()
        .url(CASTDOO_SOCIAL_URL)
        .addHeader("apikey", CASTDOO_SOCIAL_KEY)
        .addHeader("Content-Type", "application/json")
    if (!token.isNullOrBlank()) builder.addHeader("Authorization", "Bearer $token")
    val request = builder.post(payload.toString().toRequestBody(castDooSocialJson)).build()
    castDooSocialHttp.newCall(request).execute().use { response ->
        val raw = response.body?.string().orEmpty()
        val json = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
        if (response.code == 404 || json.optString("error") == "CREATOR_NOT_FOUND") {
            null
        } else if (!response.isSuccessful) {
            val message = json.optString("message").ifBlank { json.optString("error") }.ifBlank { "Creator profile service unavailable." }
            throw IllegalStateException(message)
        } else {
            val profile = json.optJSONObject("profile") ?: return@use null
            JSONObject()
                .put("profileId", profile.optString("id"))
                .put("publicId", profile.optString("public_id"))
                .put("displayName", profile.optString("display_name"))
                .put("username", profile.optString("username"))
                .put("photoUrl", profile.optString("avatar_url"))
                .put("bannerId", profile.optString("banner_id"))
                .put("avatarId", profile.optString("avatar_id"))
                .put("followersCount", profile.optInt("followers_count", 0))
                .put("followingCount", profile.optInt("following_count", 0))
                .put("bio", profile.optString("bio"))
                .put("dmEnabled", profile.optBoolean("dm_enabled", false))
                .put("isFollowing", profile.optBoolean("is_following", false))
                .put("followsYou", profile.optBoolean("follows_you", false))
                .put("canMessage", profile.optBoolean("can_message", false))
        }
    }
}
