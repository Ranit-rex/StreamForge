package app.streamforge.ui

import android.content.Context
import androidx.compose.foundation.background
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
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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
    val avatarId: String = "photo"
) {
    val providerLabel: String get() = if (provider == "firebase") "FIREBASE" else "SUPABASE"
    val secondary: String get() = buildString {
        append("ID ")
        append(publicId)
        if (username.isNotBlank()) append("  ·  @").append(username)
    }
}

internal data class SocialRequest(
    val id: String,
    val fromId: String,
    val toId: String,
    val status: String,
    val sender: SocialProfile?,
    val recipient: SocialProfile?
)

private fun JSONObject.toSocialProfile(): SocialProfile = SocialProfile(
    id = optString("id"),
    provider = optString("auth_provider"),
    publicId = optString("public_id"),
    username = optString("username"),
    displayName = optString("display_name").ifBlank { optString("username") }.ifBlank { "CastDoo User" },
    avatarUrl = optString("avatar_url"),
    bannerId = optString("banner_id").ifBlank { "castdoo" },
    avatarId = optString("avatar_id").ifBlank { "photo" }
)

private fun parseSocialProfiles(array: JSONArray?): List<SocialProfile> {
    if (array == null) return emptyList()
    return (0 until array.length()).mapNotNull { i ->
        array.optJSONObject(i)?.let { it.toSocialProfile() }
    }
}

private fun parseSocialRequests(array: JSONArray?): List<SocialRequest> {
    if (array == null) return emptyList()
    return (0 until array.length()).mapNotNull { i ->
        val item = array.optJSONObject(i) ?: return@mapNotNull null
        SocialRequest(
            id = item.optString("id"),
            fromId = item.optString("from_profile_id"),
            toId = item.optString("to_profile_id"),
            status = item.optString("status"),
            sender = item.optJSONObject("profiles_from")?.toSocialProfile(),
            recipient = item.optJSONObject("profiles_to")?.toSocialProfile()
        )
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
        throw IllegalStateException("Please sign in to use friends.")
    }
}

/**
 * Friends, requests and profile are loaded once when the app opens and kept here. After that they
 * only change when the person taps refresh or acts on a request, so nothing polls in the background.
 */
internal object CastDooSocialCache {
    var loaded by mutableStateOf(false)
    var myProfile by mutableStateOf<SocialProfile?>(null)
    var friends by mutableStateOf(emptyList<SocialProfile>())
    var requests by mutableStateOf(emptyList<SocialRequest>())
    val incomingCount: Int get() = requests.count { it.status == "pending" && it.toId == myProfile?.id }
    val outgoingCount: Int get() = requests.count { it.status == "pending" && it.fromId == myProfile?.id }
}

internal suspend fun castDooSyncProfileStyle(context: Context, bannerId: String, avatarId: String) {
    castDooSocialCall(context, JSONObject().put("action", "sync_profile").put("banner_id", bannerId).put("avatar_id", avatarId))
}

internal suspend fun castDooLoadSocial(context: Context) {
    val profileResponse = castDooSocialCall(context, JSONObject().put("action", "sync_profile"))
    val me = profileResponse.optJSONObject("profile")?.toSocialProfile()
    val friendList = parseSocialProfiles(castDooSocialCall(context, JSONObject().put("action", "friends")).optJSONArray("friends"))
    val requestList = parseSocialRequests(castDooSocialCall(context, JSONObject().put("action", "requests")).optJSONArray("requests"))
    CastDooSocialCache.myProfile = me
    CastDooSocialCache.friends = friendList
    CastDooSocialCache.requests = requestList
    CastDooSocialCache.loaded = true
    CastDooChatBridge.friends = friendList.map { ChatContact(it.id, it.displayName) }
    CastDooChatBridge.myProfileId = me?.id.orEmpty()
    CastDooChatBridge.myDisplayName = me?.displayName.orEmpty()
}

internal suspend fun castDooSendFriendRequest(context: Context, targetProfileId: String): JSONObject {
    require(targetProfileId.isNotBlank()) { "This member has no CastDoo profile linked yet." }
    return castDooSocialCall(context, JSONObject().put("action", "send_request").put("to_profile_id", targetProfileId))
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

private suspend fun castDooSocialCall(context: Context, payload: JSONObject): JSONObject = withContext(Dispatchers.IO) {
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
            val message = json.optString("message").ifBlank { json.optString("error") }.ifBlank { "Friends service unavailable." }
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
fun CastDooFriendsSection() {
    val context = LocalContext.current
    val networkAvailable = rememberCastDooInternetAvailable()
    val scope = rememberCoroutineScope()
    val activeProvider = remember {
        context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
            .getString("active_provider", "").orEmpty()
    }
    var myProfile by remember { mutableStateOf(CastDooSocialCache.myProfile) }
    var friends by remember { mutableStateOf(CastDooSocialCache.friends) }
    var requests by remember { mutableStateOf(CastDooSocialCache.requests) }
    var results by remember { mutableStateOf(emptyList<SocialProfile>()) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }

    suspend fun refreshData() {
        castDooLoadSocial(context)
        myProfile = CastDooSocialCache.myProfile
        friends = CastDooSocialCache.friends
        requests = CastDooSocialCache.requests
    }

    fun refresh() {
        scope.launch {
            busy = true
            try {
                refreshData()
                feedback = ""
            } catch (error: Exception) {
                feedback = error.message ?: "Could not load your friends."
            } finally {
                busy = false
            }
        }
    }

    // Loaded once at app start; opening this screen again never reloads. Use the refresh button.
    LaunchedEffect(activeProvider, networkAvailable) { if (networkAvailable && !CastDooSocialCache.loaded) refresh() }

    fun searchPeople() {
        val term = query.trim()
        if (term.length < 2) {
            feedback = "Enter at least 2 characters, a CastDoo ID or @username."
            return
        }
        scope.launch {
            searching = true
            feedback = ""
            try {
                val response = castDooSocialCall(context, JSONObject().put("action", "search").put("query", term))
                results = parseSocialProfiles(response.optJSONArray("profiles"))
                if (results.isEmpty()) feedback = "No CastDoo account found."
            } catch (error: Exception) {
                feedback = error.message ?: "Search failed."
            } finally {
                searching = false
            }
        }
    }

    fun sendRequest(target: SocialProfile) {
        scope.launch {
            busy = true
            feedback = ""
            try {
                castDooSocialCall(context, JSONObject().put("action", "send_request").put("to_profile_id", target.id))
                feedback = "Friend request sent."
                CastDooActivity.record(context, "friend")
                results = results.filterNot { it.id == target.id }
                refreshData()
            } catch (error: Exception) {
                feedback = error.message ?: "Could not send friend request."
            } finally {
                busy = false
            }
        }
    }

    fun respond(request: SocialRequest, accept: Boolean) {
        scope.launch {
            busy = true
            try {
                castDooSocialCall(context, JSONObject()
                    .put("action", "respond_request")
                    .put("request_id", request.id)
                    .put("status", if (accept) "accepted" else "rejected"))
                feedback = if (accept) "Friend added." else "Request declined."
                if (accept) CastDooActivity.record(context, "friend")
                refreshData()
            } catch (error: Exception) {
                feedback = error.message ?: "Could not update request."
            } finally {
                busy = false
            }
        }
    }

    fun cancelRequest(request: SocialRequest) {
        scope.launch {
            busy = true
            try {
                castDooSocialCall(context, JSONObject().put("action", "cancel_request").put("request_id", request.id))
                feedback = "Friend request cancelled."
                refreshData()
            } catch (error: Exception) {
                feedback = error.message ?: "Could not cancel request."
            } finally {
                busy = false
            }
        }
    }

    fun removeFriend(friend: SocialProfile) {
        scope.launch {
            busy = true
            try {
                castDooSocialCall(context, JSONObject().put("action", "remove_friend").put("profile_id", friend.id))
                feedback = "Friend removed."
                refreshData()
            } catch (error: Exception) {
                feedback = error.message ?: "Could not remove friend."
            } finally {
                busy = false
            }
        }
    }

    val incoming = requests.filter { it.status == "pending" && it.toId == myProfile?.id }
    val outgoing = requests.filter { it.status == "pending" && it.fromId == myProfile?.id }
    val atLimit = friends.size >= 15
    var tab by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    var removeTarget by remember { mutableStateOf<SocialProfile?>(null) }
    LaunchedEffect(feedback) {
        if (feedback.isNotBlank()) {
            delay(4000)
            feedback = ""
        }
    }

    removeTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { Text("Unfriend ${target.displayName}?") },
            text = { Text("They will be removed from your friends. You can add them again later.") },
            confirmButton = {
                TextButton(onClick = { removeTarget = null; removeFriend(target) }) { Text("Unfriend", color = CastDooPalette.Danger) }
            },
            dismissButton = { TextButton(onClick = { removeTarget = null }) { Text("Keep friend") } }
        )
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (!networkAvailable) CastDooOfflineBanner("Friends unavailable", "Connect to the internet to search, add or update friends. Your saved list stays on this device.")
        LaunchedEffect(friends, myProfile) {
            CastDooChatBridge.friends = friends.map { ChatContact(it.id, it.displayName) }
            CastDooChatBridge.myProfileId = myProfile?.id.orEmpty()
            CastDooChatBridge.myDisplayName = myProfile?.displayName.orEmpty()
        }
        Row(Modifier.fillMaxWidth().castDooEntrance(0), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Friends", color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(if (atLimit) "Friend list is full (15 of 15)" else "${friends.size} of 15 friends", color = CastDooPalette.Muted, fontSize = 13.sp)
            }
            IconButton(onClick = { refresh() }, enabled = !busy && networkAvailable) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh friends", tint = CastDooPalette.Muted)
            }
            FriendPill(if (adding) "Close" else "Add friend", filled = !adding, enabled = adding || (networkAvailable && !atLimit), cue = CastDooCue.Select) {
                adding = !adding
                if (!adding) { query = ""; results = emptyList() }
            }
        }

        // Search only appears after tapping Add friend.
        AnimatedVisibility(visible = adding) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                color = CastDooPalette.Surface,
                shape = RoundedCornerShape(30.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
                modifier = Modifier.fillMaxWidth().castDooEntrance(1)
            ) {
                Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Search, contentDescription = null, tint = CastDooPalette.Muted)
                    TextField(
                        value = query,
                        onValueChange = { query = it.take(64) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("Find people by ID or @username") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { searchPeople() }),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        )
                    )
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = ""; results = emptyList() }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Clear search", tint = CastDooPalette.Muted)
                        }
                    }
                    FriendPill(if (searching) "Searching" else "Search", filled = true, enabled = networkAvailable && !searching && query.trim().length >= 2) { searchPeople() }
                }
            }
            if (results.isNotEmpty()) {
                Text("Search results", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
                FriendList {
                    results.forEachIndexed { index, person ->
                        if (index > 0) HorizontalDivider(Modifier.padding(start = 74.dp), color = CastDooPalette.Rule)
                        FriendRow(person, trailing = {
                            Column(horizontalAlignment = Alignment.End) {
                                CastDooUserSafetyActions(person.id, person.displayName, "friend_search")
                                when {
                                friends.any { it.id == person.id } -> FriendPill("Friends", filled = false, enabled = false) {}
                                outgoing.any { it.recipient?.id == person.id } -> FriendPill("Requested", filled = false, enabled = false) {}
                                incoming.any { it.sender?.id == person.id } -> FriendPill("Review request", filled = false) { tab = 1; results = emptyList(); query = "" }
                                else -> FriendPill("Add", filled = true, enabled = !busy && !atLimit, cue = CastDooCue.Select) { sendRequest(person) }
                                }
                            }
                        })
                    }
                }
            } else if (query.isBlank()) {
                Text(
                    "Search by a friend's CastDoo ID or @username.",
                    color = CastDooPalette.Muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 6.dp)
                )
            }
        }

        }

        AnimatedVisibility(visible = feedback.isNotBlank()) {
            Surface(color = CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Text(feedback, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = CastDooPalette.Text, fontSize = 13.sp)
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = CastDooPalette.Accent)

        // Friends / Requests / Sent
        Surface(color = CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Friends" to friends.size, "Requests" to incoming.size, "Sent" to outgoing.size).forEachIndexed { i, (label, count) ->
                    val on = tab == i
                    val bg by animateColorAsState(if (on) CastDooPalette.LightSurface else Color.Transparent, tween(200), label = "friend-tab")
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(bg)
                            .castDooPress(cue = CastDooCue.Select) { tab = i }
                            .padding(vertical = 11.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, color = if (on) CastDooPalette.Text else CastDooPalette.Muted, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
                        if (count > 0) {
                            Surface(color = if (i == 1) CastDooPalette.AccentPink else CastDooPalette.Ink, shape = RoundedCornerShape(50), modifier = Modifier.padding(start = 6.dp)) {
                                Text("$count", Modifier.padding(horizontal = 7.dp, vertical = 1.dp), color = if (i == 1) CastDooPalette.Ink else CastDooPalette.LightSurface, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        when (tab) {
            0 -> if (friends.isEmpty()) {
                FriendEmpty("Your circle starts here", "Tap Add friend to find someone with their CastDoo ID or @username.")
            } else {
                FriendList {
                    friends.forEachIndexed { index, friend ->
                        if (index > 0) HorizontalDivider(Modifier.padding(start = 74.dp), color = CastDooPalette.Rule)
                        FriendRow(friend, trailing = {
                            Column(horizontalAlignment = Alignment.End) {
                            CastDooUserSafetyActions(friend.id, friend.displayName, "friends")
                            var menu by remember { mutableStateOf(false) }
                            Box {
                                IconButton(onClick = { menu = true }, enabled = !busy) {
                                    Icon(Icons.Outlined.MoreVert, contentDescription = "More options for ${friend.displayName}", tint = CastDooPalette.Muted)
                                }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text("Message") }, onClick = { menu = false; CastDooChatBridge.openWith = ChatContact(friend.id, friend.displayName) })
                                    DropdownMenuItem(text = { Text("Unfriend", color = CastDooPalette.Danger) }, onClick = { menu = false; removeTarget = friend })
                                }
                            }
                            }
                        })
                    }
                }
            }
            1 -> if (incoming.isEmpty()) {
                FriendEmpty("No requests right now", "When someone sends you a friend request, it will show up here.")
            } else {
                if (atLimit) Text("Your friend list is full. Remove a friend to accept new requests.", color = CastDooPalette.Warning, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp))
                FriendList {
                    incoming.forEachIndexed { index, request ->
                        val sender = request.sender ?: return@forEachIndexed
                        if (index > 0) HorizontalDivider(Modifier.padding(start = 74.dp), color = CastDooPalette.Rule)
                        FriendRow(sender, trailing = {
                            Column(horizontalAlignment = Alignment.End) {
                            CastDooUserSafetyActions(sender.id, sender.displayName, "friend_request")
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FriendPill("Decline", filled = false, enabled = !busy) { respond(request, false) }
                                FriendPill("Accept", filled = true, enabled = !busy && !atLimit, cue = CastDooCue.Success) { respond(request, true) }
                            }
                            }
                        })
                    }
                }
            }
            else -> if (outgoing.isEmpty()) {
                FriendEmpty("Nothing waiting", "Requests you send will wait here until the other person answers.")
            } else {
                FriendList {
                    outgoing.forEachIndexed { index, request ->
                        val target = request.recipient ?: return@forEachIndexed
                        if (index > 0) HorizontalDivider(Modifier.padding(start = 74.dp), color = CastDooPalette.Rule)
                        FriendRow(target, trailing = {
                            Column(horizontalAlignment = Alignment.End) {
                                CastDooUserSafetyActions(target.id, target.displayName, "sent_request")
                                FriendPill("Cancel", filled = false, enabled = !busy) { cancelRequest(request) }
                            }
                        })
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
private fun FriendRow(profile: SocialProfile, trailing: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
            if (profile.avatarUrl.startsWith("https://")) {
                AsyncImage(profile.avatarUrl, contentDescription = "Profile photo", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
            } else {
                Text(profile.displayName.firstOrNull()?.uppercase() ?: "C", color = CastDooPalette.Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(profile.displayName, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(profile.secondary, color = CastDooPalette.Muted, fontSize = 12.sp, maxLines = 1)
        }
        trailing()
    }
}

internal suspend fun loadCastDooChatContacts(context: Context): List<ChatContact> {
    val profile = castDooSocialCall(context, JSONObject().put("action", "sync_profile")).optJSONObject("profile")
    if (profile != null) {
        CastDooChatBridge.myProfileId = profile.optString("id")
        CastDooChatBridge.myDisplayName = profile.optString("display_name").ifBlank { profile.optString("username") }.ifBlank { "CastDoo User" }
    }
    val response = castDooSocialCall(context, JSONObject().put("action", "friends"))
    val contacts = parseSocialProfiles(response.optJSONArray("friends")).map { ChatContact(it.id, it.displayName) }
    CastDooChatBridge.friends = contacts
    return contacts
}


/** Public creator lookup by CastDoo ID. This endpoint intentionally works without a signed-in session. */
internal suspend fun castDooLookupCreatorProfile(context: Context, publicId: String): JSONObject? = withContext(Dispatchers.IO) {
    val normalizedId = publicId.trim().uppercase()
    if (!Regex("^[A-Z0-9]{5,7}$").matches(normalizedId)) return@withContext null
    val payload = JSONObject()
        .put("action", "creator_profile")
        .put("public_id", normalizedId)
    val request = Request.Builder()
        .url(CASTDOO_SOCIAL_URL)
        .addHeader("apikey", CASTDOO_SOCIAL_KEY)
        .addHeader("Content-Type", "application/json")
        .post(payload.toString().toRequestBody(castDooSocialJson))
        .build()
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
                .put("followersCount", profile.optInt("followers_count", -1))
                .put("bio", profile.optString("bio"))
                .put("friendsCount", profile.optInt("friends_count", 0))
        }
    }
}
