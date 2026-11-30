package app.streamforge.ui

import android.content.Context
import androidx.compose.foundation.background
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

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(24.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Your friends", color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("${friends.size} of 6 friends", color = CastDooPalette.Muted, fontSize = 12.sp)
                    }
                    TextButton(onClick = { refresh() }, enabled = !busy) { Text("Refresh") }
                }
                LinearProgressIndicator(
                    progress = { (friends.size / 6f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)),
                    color = CastDooPalette.Accent,
                    trackColor = CastDooPalette.SurfaceRaised
                )
                myProfile?.let { me ->
                    Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("YOUR CASTDOO ID", color = CastDooPalette.Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                Text(me.publicId, color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                                Text(if (me.provider == "firebase") "Firebase account · 5–6 characters" else "Supabase account · 7 characters",
                                    color = CastDooPalette.Muted, fontSize = 10.sp)
                            }
                            TextButton(onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("CastDoo ID", me.publicId))
                                feedback = "Your CastDoo ID copied."
                            }) { Text("Copy") }
                        }
                    }
                }
                Button(
                    onClick = { showSearch = !showSearch; if (!showSearch) { query = ""; results = emptyList() } },
                    enabled = !busy && friends.size < 6,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) { Text(if (showSearch) "CLOSE SEARCH" else "ADD FRIEND") }
            }
        }

        if (showSearch) {
            Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("Find people", color = CastDooPalette.Text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("Search using their 5, 6 or 7 character CastDoo ID, @username or display name.",
                        color = CastDooPalette.Muted, fontSize = 11.sp, lineHeight = 16.sp)
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it.take(64) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("CastDoo ID or username") },
                        placeholder = { Text("ABCDE / ABC123 / @username") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                        shape = RoundedCornerShape(13.dp)
                    )
                    Button(onClick = { searchPeople() }, enabled = !searching && query.trim().length >= 2, modifier = Modifier.fillMaxWidth()) {
                        Text(if (searching) "SEARCHING…" else "SEARCH CASTDOO")
                    }
                    results.forEach { profile ->
                        SocialProfileRow(profile, actionLabel = "ADD", enabled = !busy && friends.size < 6) { sendRequest(profile) }
                    }
                }
            }
        }

        if (incoming.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Incoming requests · ${incoming.size}", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                incoming.forEach { request ->
                    val sender = request.sender ?: return@forEach
                    Surface(color = CastDooPalette.PinkTint, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SocialProfileRow(sender, actionLabel = null, enabled = false) { }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { respond(request, true) }, enabled = !busy && friends.size < 6, modifier = Modifier.weight(1f)) { Text("ACCEPT") }
                                OutlinedButton(onClick = { respond(request, false) }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("DECLINE") }
                            }
                        }
                    }
                }
            }
        }

        if (outgoing.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Sent requests · ${outgoing.size}", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                outgoing.forEach { request ->
                    val target = request.recipient ?: return@forEach
                    SocialProfileRow(target, actionLabel = "CANCEL", enabled = !busy) { cancelRequest(request) }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Friends · ${friends.size}", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (friends.isEmpty()) {
                Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Your circle starts here", color = CastDooPalette.Text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("Add someone using their CastDoo ID or username. Firebase and Supabase accounts can connect here.",
                            color = CastDooPalette.Muted, fontSize = 12.sp, lineHeight = 17.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            } else {
                friends.forEach { friend ->
                    SocialProfileRow(friend, actionLabel = "REMOVE", enabled = !busy) { removeFriend(friend) }
                }
            }
        }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = CastDooPalette.Accent)
        if (feedback.isNotBlank()) {
            Surface(color = CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Text(feedback, Modifier.padding(12.dp), color = CastDooPalette.Text, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun SocialProfileRow(
    profile: SocialProfile,
    actionLabel: String?,
    enabled: Boolean,
    onAction: () -> Unit
) {
    Surface(
        color = CastDooPalette.Surface,
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
                if (profile.avatarUrl.startsWith("https://")) {
                    AsyncImage(profile.avatarUrl, contentDescription = "Profile photo", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                } else {
                    Text(profile.displayName.firstOrNull()?.uppercase() ?: "C", color = CastDooPalette.Accent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(profile.displayName, color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(profile.secondary, color = CastDooPalette.Muted, fontSize = 10.sp, maxLines = 1)
                Text(profile.providerLabel, color = if (profile.provider == "firebase") CastDooPalette.Accent else CastDooPalette.AccentPink,
                    fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 0.7.sp)
            }
            if (actionLabel != null) {
                TextButton(onClick = onAction, enabled = enabled) { Text(actionLabel, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}
