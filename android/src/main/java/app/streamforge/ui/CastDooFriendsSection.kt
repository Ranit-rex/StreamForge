package app.streamforge.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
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

private data class SocialProfile(
    val id: String,
    val provider: String,
    val publicId: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String
) {
    val providerLabel: String get() = if (provider == "firebase") "FIREBASE" else "SUPABASE"
    val secondary: String get() = buildString {
        append("ID ")
        append(publicId)
        if (username.isNotBlank()) append("  ·  @").append(username)
    }
}

private data class SocialRequest(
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
    displayName = optString("display_name").ifBlank { "CastDoo User" },
    avatarUrl = optString("avatar_url")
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

@Composable
fun CastDooFriendsSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activeProvider = remember {
        context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
            .getString("active_provider", "").orEmpty()
    }
    var myProfile by remember { mutableStateOf<SocialProfile?>(null) }
    var friends by remember { mutableStateOf(emptyList<SocialProfile>()) }
    var requests by remember { mutableStateOf(emptyList<SocialRequest>()) }
    var results by remember { mutableStateOf(emptyList<SocialProfile>()) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }

    suspend fun refreshData() {
        val profileResponse = castDooSocialCall(context, JSONObject().put("action", "sync_profile"))
        myProfile = profileResponse.optJSONObject("profile")?.toSocialProfile()
        val friendResponse = castDooSocialCall(context, JSONObject().put("action", "friends"))
        friends = parseSocialProfiles(friendResponse.optJSONArray("friends"))
        val requestResponse = castDooSocialCall(context, JSONObject().put("action", "requests"))
        requests = parseSocialRequests(requestResponse.optJSONArray("requests"))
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

    LaunchedEffect(activeProvider) { refresh() }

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
    val atLimit = friends.size >= 6
    var tab by remember { mutableIntStateOf(0) }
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
            title = { Text("Remove ${target.displayName}?") },
            text = { Text("They will be removed from your friends. You can add them again later.") },
            confirmButton = {
                TextButton(onClick = { removeTarget = null; removeFriend(target) }) { Text("Remove", color = CastDooPalette.Danger) }
            },
            dismissButton = { TextButton(onClick = { removeTarget = null }) { Text("Keep friend") } }
        )
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Summary: how many friends and your own ID.
        Surface(
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(24.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
            modifier = Modifier.fillMaxWidth().castDooEntrance(0)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Friends", color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(if (atLimit) "Friend list is full (6 of 6)" else "${friends.size} of 6 added", color = CastDooPalette.Muted, fontSize = 13.sp)
                    }
                    IconButton(onClick = { refresh() }, enabled = !busy) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh friends", tint = CastDooPalette.Muted)
                    }
                }
                LinearProgressIndicator(
                    progress = { (friends.size / 6f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = CastDooPalette.Accent,
                    trackColor = CastDooPalette.SurfaceRaised
                )
                myProfile?.let { me ->
                    Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Your CastDoo ID", color = CastDooPalette.Muted, fontSize = 12.sp)
                                Text(me.publicId, color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp, maxLines = 1)
                            }
                            FriendPill("Copy", filled = true, cue = CastDooCue.Success) {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("CastDoo ID", me.publicId))
                                feedback = "Your CastDoo ID is copied."
                            }
                        }
                    }
                }
            }
        }

        // Search is always visible: it is the main way to add someone.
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
                    FriendPill(if (searching) "Searching" else "Search", filled = true, enabled = !searching && query.trim().length >= 2) { searchPeople() }
                }
            }
            if (results.isNotEmpty()) {
                Text("Search results", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
                FriendList {
                    results.forEachIndexed { index, person ->
                        if (index > 0) HorizontalDivider(Modifier.padding(start = 74.dp), color = CastDooPalette.Rule)
                        FriendRow(person, trailing = {
                            when {
                                friends.any { it.id == person.id } -> FriendPill("Friends", filled = false, enabled = false) {}
                                outgoing.any { it.recipient?.id == person.id } -> FriendPill("Requested", filled = false, enabled = false) {}
                                incoming.any { it.sender?.id == person.id } -> FriendPill("Review request", filled = false) { tab = 1; results = emptyList(); query = "" }
                                else -> FriendPill("Add", filled = true, enabled = !busy && !atLimit, cue = CastDooCue.Select) { sendRequest(person) }
                            }
                        })
                    }
                }
            } else if (query.isBlank()) {
                Text(
                    "A CastDoo ID has 5, 6 or 7 characters. Ask your friend to copy it from their profile.",
                    color = CastDooPalette.Muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 6.dp)
                )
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
                FriendEmpty("Your circle starts here", "Search above to add someone with their CastDoo ID or @username.")
            } else {
                FriendList {
                    friends.forEachIndexed { index, friend ->
                        if (index > 0) HorizontalDivider(Modifier.padding(start = 74.dp), color = CastDooPalette.Rule)
                        FriendRow(friend, trailing = {
                            FriendPill("Remove", filled = false, enabled = !busy, danger = true) { removeTarget = friend }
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
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FriendPill("Decline", filled = false, enabled = !busy) { respond(request, false) }
                                FriendPill("Accept", filled = true, enabled = !busy && !atLimit, cue = CastDooCue.Success) { respond(request, true) }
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
                            FriendPill("Cancel", filled = false, enabled = !busy) { cancelRequest(request) }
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
