package app.streamforge.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun CastDooCreatorSearchScreen(onBack: () -> Unit, onOpenCreatorProfile: (String) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<SocialProfile>()) }
    var suggestions by remember { mutableStateOf(emptyList<SocialProfile>()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        runCatching { castDooSuggestedCreatorProfiles(context) }
            .onSuccess { suggestions = it.take(3); if (query.isBlank()) results = suggestions }
    }

    LaunchedEffect(query) {
        val term = query.trim()
        if (term.length < 2) {
            results = if (term.isBlank()) suggestions else emptyList()
            busy = false
            message = ""
        } else {
            delay(300)
            busy = true
            message = ""
            try {
                results = castDooSearchCreatorProfiles(context, term)
                if (results.isEmpty()) message = "No creators found. Try a CastDoo ID, name or @username."
            } catch (error: Exception) {
                results = emptyList()
                message = error.localizedMessage ?: "Creator search is temporarily unavailable."
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "Back to creator profile", tint = CastDooPalette.Text)
            }
            Text("Search creators", Modifier.weight(1f), color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Surface(
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(50.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(Modifier.height(50.dp).padding(start = 14.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = CastDooPalette.Muted, modifier = Modifier.size(19.dp))
                TextField(
                    value = query,
                    onValueChange = { query = it.take(64) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("Search by name, ID or @username", fontSize = 13.sp, color = CastDooPalette.Muted) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrect = false),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = CastDooPalette.Accent
                    )
                )
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Clear search", tint = CastDooPalette.Muted, modifier = Modifier.size(17.dp))
                    }
                }
            }
        }
        if (query.isBlank()) {
            Text("Suggested creators", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text("Discover people on CastDoo, or search by ID, name or username.", color = CastDooPalette.Muted, fontSize = 13.sp)
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = CastDooPalette.Accent)
        if (message.isNotBlank()) Text(message, color = CastDooPalette.Muted, fontSize = 13.sp)
        if (results.isNotEmpty()) {
            Surface(
                color = CastDooPalette.Surface,
                shape = RoundedCornerShape(18.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    results.take(30).forEachIndexed { index, person ->
                        if (index > 0) HorizontalDivider(color = CastDooPalette.Rule)
                        Row(
                            Modifier.fillMaxWidth().clickable { onOpenCreatorProfile(person.publicId) }.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(Modifier.size(48.dp).clip(CircleShape).background(CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
                                val searchAvatar = profileAvatars.firstOrNull { it.id == person.avatarId }
                                when {
                                    searchAvatar != null -> ProfileAvatarArt(searchAvatar, Modifier.fillMaxSize())
                                    person.avatarUrl.startsWith("https://") -> AsyncImage(person.avatarUrl, contentDescription = "Creator avatar", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    else -> Text(person.displayName.firstOrNull()?.uppercase() ?: "C", color = CastDooPalette.Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(person.displayName, color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text("@" + person.username.ifBlank { person.publicId }, color = CastDooPalette.Muted, fontSize = 12.sp, maxLines = 1)
                                Text("${person.followersCount} followers · ${person.followingCount} following", color = CastDooPalette.Muted, fontSize = 10.sp)
                                if (person.bio.isNotBlank()) Text(person.bio, color = CastDooPalette.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("CastDoo ID · " + person.publicId, color = CastDooPalette.Muted, fontSize = 10.sp)
                            }
                            Icon(Icons.Outlined.PersonAdd, contentDescription = "Open creator profile", tint = CastDooPalette.Accent, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CastDooPublicCreatorProfile(profileId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    var loading by remember(profileId) { mutableStateOf(true) }
    var name by remember(profileId) { mutableStateOf("CastDoo creator") }
    var avatar by remember(profileId) { mutableStateOf("") }
    var avatarId by remember(profileId) { mutableStateOf("photo") }
    var bannerId by remember(profileId) { mutableStateOf("castdoo") }
    var resolvedId by remember(profileId) { mutableStateOf(profileId) }
    var username by remember(profileId) { mutableStateOf("") }
    var socialProfileId by remember(profileId) { mutableStateOf("") }
    var followers by remember(profileId) { mutableIntStateOf(0) }
    var following by remember(profileId) { mutableIntStateOf(0) }
    var bio by remember(profileId) { mutableStateOf("") }
    var isFollowing by remember(profileId) { mutableStateOf(false) }
    var followsYou by remember(profileId) { mutableStateOf(false) }
    var dmEnabled by remember(profileId) { mutableStateOf(false) }
    var canMessage by remember(profileId) { mutableStateOf(false) }
    var shareQrOpen by remember(profileId) { mutableStateOf(false) }
    var error by remember(profileId) { mutableStateOf("") }
    var feedback by remember(profileId) { mutableStateOf("") }
    var sending by remember(profileId) { mutableStateOf(false) }
    var tab by remember(profileId) { mutableStateOf("Posts") }
    val discoveryPosts = remember(profileId) { mutableStateListOf<JSONObject>() }
    var discoveryPostsLoading by remember(profileId) { mutableStateOf(false) }
    var discoveryPostsError by remember(profileId) { mutableStateOf("") }
    var discoveryPostsPage by remember(profileId) { mutableIntStateOf(0) }
    var discoveryPostsHasMore by remember(profileId) { mutableStateOf(false) }
    var selectedCreatorPost by remember(profileId) { mutableStateOf<JSONObject?>(null) }
    val profileScrollState = rememberScrollState()

    LaunchedEffect(profileId) {
        loading = true
        error = ""
        try {
            val result = castDooLookupCreatorProfile(context, profileId)
            if (result == null) {
                error = "This creator profile could not be found."
            } else {
                name = result.optString("displayName").ifBlank { result.optString("username") }.ifBlank { "CastDoo creator" }
                avatar = result.optString("photoUrl")
                avatarId = result.optString("avatarId").ifBlank { "photo" }
                bannerId = result.optString("bannerId").ifBlank { "castdoo" }
                resolvedId = result.optString("publicId").ifBlank { profileId }
                username = result.optString("username")
                socialProfileId = result.optString("profileId")
                val cache = context.getSharedPreferences("castdoo_discovery_feed_v1", android.content.Context.MODE_PRIVATE)
                runCatching {
                    val saved = JSONArray(cache.getString("creator_posts_$socialProfileId", "[]") ?: "[]")
                    for (i in 0 until saved.length()) saved.optJSONObject(i)?.let { discoveryPosts.add(JSONObject(it.toString())) }
                }
                if (socialProfileId.isNotBlank()) {
                    discoveryPostsLoading = true
                    runCatching {
                        val page = castDooSocialCall(context, JSONObject().put("action", "discovery_profile_posts")
                            .put("profile_id", socialProfileId).put("page", 0))
                        val rows = page.optJSONArray("posts") ?: JSONArray()
                        discoveryPosts.clear()
                        for (i in 0 until rows.length()) rows.optJSONObject(i)?.let { discoveryPosts.add(JSONObject(it.toString())) }
                        discoveryPostsPage = 0
                        discoveryPostsHasMore = page.optBoolean("has_more")
                        val saved = JSONArray()
                        discoveryPosts.forEach { saved.put(JSONObject(it.toString())) }
                        cache.edit().putString("creator_posts_$socialProfileId", saved.toString()).apply()
                    }.onFailure { discoveryPostsError = it.localizedMessage ?: "Could not refresh creator posts." }
                    discoveryPostsLoading = false
                }
                followers = result.optInt("followersCount", 0)
                following = result.optInt("followingCount", 0)
                bio = result.optString("bio")
                isFollowing = result.optBoolean("isFollowing", false)
                followsYou = result.optBoolean("followsYou", false)
                dmEnabled = result.optBoolean("dmEnabled", false)
                canMessage = result.optBoolean("canMessage", false)
            }
        } catch (e: Exception) {
            error = e.localizedMessage ?: "Could not load this creator profile."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(profileScrollState.value, profileScrollState.maxValue, discoveryPostsLoading, discoveryPostsHasMore, socialProfileId) {
        if (profileScrollState.maxValue > 0 && profileScrollState.value >= profileScrollState.maxValue - 420 &&
            !discoveryPostsLoading && discoveryPostsHasMore && socialProfileId.isNotBlank()) {
            discoveryPostsLoading = true
            val nextPage = discoveryPostsPage + 1
            runCatching {
                val result = castDooSocialCall(context, JSONObject().put("action", "discovery_profile_posts")
                    .put("profile_id", socialProfileId).put("page", nextPage))
                val rows = result.optJSONArray("posts") ?: JSONArray()
                val known = discoveryPosts.mapTo(mutableSetOf()) { it.optString("id") }
                for (i in 0 until rows.length()) rows.optJSONObject(i)?.let { row ->
                    if (known.add(row.optString("id"))) discoveryPosts.add(JSONObject(row.toString()))
                }
                discoveryPostsPage = nextPage
                discoveryPostsHasMore = result.optBoolean("has_more")
                val saved = JSONArray()
                discoveryPosts.forEach { saved.put(JSONObject(it.toString())) }
                context.getSharedPreferences("castdoo_discovery_feed_v1", android.content.Context.MODE_PRIVATE)
                    .edit().putString("creator_posts_$socialProfileId", saved.toString()).apply()
            }.onFailure { discoveryPostsError = it.localizedMessage ?: "Could not load more posts." }
            discoveryPostsLoading = false
        }
    }

    val scope = rememberCoroutineScope()
    val ringBrush = Brush.sweepGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink, CastDooPalette.GlowLilac, CastDooPalette.Accent))
    val banner = profileBanners.firstOrNull { it.id == bannerId } ?: profileBanners.firstOrNull() ?: return
    val customAvatar = profileAvatars.firstOrNull { it.id == avatarId }
    val safeAvatarUrl = remember(avatar) {
        runCatching {
            Uri.parse(avatar).takeIf { it.scheme.equals("https", true) && !it.host.isNullOrBlank() }?.toString()
        }.getOrNull()
    }

    Column(Modifier.fillMaxWidth().verticalScroll(profileScrollState).padding(vertical = 0.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "Back to search", tint = CastDooPalette.Text)
            }
            Text("Creator profile", Modifier.weight(1f), color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            IconButton(onClick = { shareQrOpen = true }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Outlined.Share, contentDescription = "Share creator profile", tint = CastDooPalette.Accent)
            }
        }
        CreatorHeader(
            banner = banner, avatarId = avatarId, photoUrl = avatar,
            name = name, handle = username.ifBlank { resolvedId },
            description = bio.ifBlank { "Creator on CastDoo" },
            chips = listOf("ID " + resolvedId, "CastDoo creator")
        )
        CreatorStatsRow(listOf(
            StatItem(followers.toString(), "Followers"),
            StatItem(following.toString(), "Following"),
            StatItem("—", "Live")
        ))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CreatorButton(
                if (isFollowing) "Following" else if (sending) "Saving…" else "Follow",
                Modifier.weight(1f), primary = true,
                enabled = !loading && !sending && socialProfileId.isNotBlank()
            ) {
                sending = true
                scope.launch {
                    feedback = try {
                        castDooFollowUser(context, socialProfileId, !isFollowing)
                        CastDooChatBridge.messageContactsLoaded = false
                        CastDooChatBridge.contacts = emptyList()
                        isFollowing = !isFollowing
                        followers = (followers + if (isFollowing) 1 else -1).coerceAtLeast(0)
                        canMessage = dmEnabled && (isFollowing || followsYou)
                        if (isFollowing) "You are now following this creator." else "You unfollowed this creator."
                    } catch (e: Exception) {
                        e.localizedMessage ?: "Could not update follow status."
                    }
                    sending = false
                }
            }
            CreatorButton(
                if (canMessage) "Message" else if (!dmEnabled) "DMs off" else "Follow to DM",
                Modifier.weight(1f), enabled = canMessage && !loading
            ) {
                CastDooChatBridge.openWith = ChatContact(socialProfileId, name)
            }
            CreatorButton("Copy ID", Modifier.weight(1f)) {
                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("CastDoo creator ID", resolvedId))
                feedback = "Creator ID copied."
            }
        }
        if (socialProfileId.isNotBlank()) CastDooUserSafetyActions(socialProfileId, name, "creator_profile")
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = CastDooPalette.Accent)
        if (error.isNotBlank()) Text(error, color = CastDooPalette.Danger, fontSize = 12.sp)
        if (feedback.isNotBlank()) Text(feedback, color = CastDooPalette.Accent, fontSize = 12.sp)
        CreatorTabs(listOf(CreatorTab("Posts", Icons.Outlined.GridView), CreatorTab("Live", Icons.Outlined.Sensors), CreatorTab("About", Icons.Outlined.Person)), listOf("Posts", "Live", "About").indexOf(tab)) { tab = listOf("Posts", "Live", "About")[it] }
        when (tab) {
            "Posts" -> Column(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Posts", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    if (discoveryPostsLoading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = CastDooPalette.Accent)
                    else if (discoveryPostsError.isNotBlank()) TextButton(onClick = {
                        scope.launch {
                            discoveryPostsLoading = true
                            discoveryPostsError = ""
                            try {
                                val result = castDooSocialCall(context, JSONObject().put("action", "discovery_profile_posts")
                                    .put("profile_id", socialProfileId).put("page", 0))
                                val rows = result.optJSONArray("posts") ?: JSONArray()
                                discoveryPosts.clear()
                                for (i in 0 until rows.length()) rows.optJSONObject(i)?.let { discoveryPosts.add(JSONObject(it.toString())) }
                                discoveryPostsPage = 0
                                discoveryPostsHasMore = result.optBoolean("has_more")
                            } catch (e: Exception) {
                                discoveryPostsError = e.localizedMessage ?: "Could not load creator posts."
                            } finally {
                                discoveryPostsLoading = false
                            }
                        }
                    }) { Text("Retry", color = CastDooPalette.Accent) }
                }
                if (discoveryPostsError.isNotBlank() && discoveryPosts.isEmpty()) {
                    CreatorPublicEmpty("Posts couldn't load", discoveryPostsError)
                } else if (discoveryPosts.isEmpty() && !discoveryPostsLoading) {
                    CreatorPublicEmpty("No posts yet", "Photos, videos and updates shared by this creator will appear here.")
                } else {
                    discoveryPosts.chunked(3).forEach { rowPosts ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            rowPosts.forEach { post ->
                                CreatorPostTile(
                                    post = post,
                                    modifier = Modifier.weight(1f).aspectRatio(1f),
                                    onClick = {
                                        val url = post.optString("media_url")
                                        val uri = runCatching { Uri.parse(url) }.getOrNull()
                                        val type = uri?.getQueryParameter("type").orEmpty()
                                        val isVideo = post.optString("media_type") == "video" || type.startsWith("video/") || uri?.path?.endsWith(".mp4", ignoreCase = true) == true || uri?.path?.endsWith(".webm", ignoreCase = true) == true
                                        val valid = uri?.let {
                                            (it.scheme == "https" && it.host in setOf("castdoo-media-api.castdoo-dc.workers.dev", "castdoo-data-api.castdoo-dc.workers.dev") && it.path?.matches(Regex("^/v1/discovery/[0-9a-f-]{36}$", RegexOption.IGNORE_CASE)) == true) || (it.scheme == "https" && it.host?.endsWith(".r2.cloudflarestorage.com") == true && it.path?.startsWith("/castdoo-media/discovery/") == true)
                                        } == true
                                        if (valid && isVideo) {
                                            runCatching {
                                                val mime = post.optString("media_mime_type").takeIf { it == "video/mp4" || it == "video/webm" } ?: type.takeIf { it == "video/mp4" || it == "video/webm" } ?: if (uri?.path?.endsWith(".webm", ignoreCase = true) == true) "video/webm" else "video/mp4"
                                                context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri!!, mime))
                                            }
                                        } else {
                                            selectedCreatorPost = JSONObject(post.toString())
                                        }
                                    }
                                )
                            }
                            repeat(3 - rowPosts.size) {
                                Spacer(Modifier.weight(1f).aspectRatio(1f))
                            }
                        }
                    }
                    if (discoveryPostsHasMore) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !discoveryPostsLoading,
                            onClick = {
                                scope.launch {
                                    discoveryPostsLoading = true
                                    val nextPage = discoveryPostsPage + 1
                                    try {
                                        val result = castDooSocialCall(context, JSONObject().put("action", "discovery_profile_posts")
                                            .put("profile_id", socialProfileId).put("page", nextPage))
                                        val rows = result.optJSONArray("posts") ?: JSONArray()
                                        val known = discoveryPosts.mapTo(mutableSetOf()) { it.optString("id") }
                                        for (i in 0 until rows.length()) rows.optJSONObject(i)?.let { post ->
                                            if (known.add(post.optString("id"))) discoveryPosts.add(JSONObject(post.toString()))
                                        }
                                        discoveryPostsPage = nextPage
                                        discoveryPostsHasMore = result.optBoolean("has_more")
                                    } catch (e: Exception) {
                                        discoveryPostsError = e.localizedMessage ?: "Could not load more posts."
                                    } finally {
                                        discoveryPostsLoading = false
                                    }
                                }
                            }
                        ) { Text(if (discoveryPostsLoading) "Loading…" else "Load more posts", color = CastDooPalette.Accent) }
                    }
                }
            }
            "Live" -> CreatorPublicEmpty("Live", "Live streams and replays will appear here.")
            else -> Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("About", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(bio.ifBlank { "Creator on CastDoo" }, color = CastDooPalette.Muted, fontSize = 13.sp)
                Text("Creator ID · " + resolvedId, color = CastDooPalette.Muted, fontSize = 12.sp)
            }
        }
    }
    selectedCreatorPost?.let { selected ->
        val mediaUrl = selected.optString("media_url")
        val uri = runCatching { Uri.parse(mediaUrl) }.getOrNull()
        val mediaType = uri?.getQueryParameter("type").orEmpty()
        val validImage = uri?.let {
            ((it.scheme == "https" && it.host in setOf("castdoo-media-api.castdoo-dc.workers.dev", "castdoo-data-api.castdoo-dc.workers.dev") && it.path?.matches(Regex("^/v1/discovery/[0-9a-f-]{36}$", RegexOption.IGNORE_CASE)) == true) || (it.scheme == "https" && it.host?.endsWith(".r2.cloudflarestorage.com") == true && it.path?.startsWith("/castdoo-media/discovery/") == true)) &&
                selected.optString("media_type") != "video" && !mediaType.startsWith("video/")
        } == true
        AlertDialog(
            onDismissRequest = { selectedCreatorPost = null },
            title = { Text("Creator post", color = CastDooPalette.Text) },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (validImage) {
                        AsyncImage(
                            model = mediaUrl,
                            contentDescription = "Creator post image",
                            modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Fit
                        )
                    }
                    if (selected.optString("body").isNotBlank()) {
                        Text(selected.optString("body"), color = CastDooPalette.Text, fontSize = 14.sp, lineHeight = 20.sp)
                    }
                    Text(
                        "${selected.optInt("like_count")} likes · ${selected.optInt("reply_count")} replies",
                        color = CastDooPalette.Muted, fontSize = 11.sp
                    )
                }
            },
            confirmButton = { TextButton(onClick = { selectedCreatorPost = null }) { Text("Close") } }
        )
    }
    if (shareQrOpen) CastDooProfileShareDialog(name, resolvedId) { shareQrOpen = false }
}


@Composable
internal fun CreatorPostTile(post: JSONObject, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val mediaUrl = post.optString("media_url")
    val uri = remember(mediaUrl) { runCatching { Uri.parse(mediaUrl) }.getOrNull() }
    val mediaType = remember(mediaUrl) { uri?.getQueryParameter("type").orEmpty() }
    val isVideo = post.optString("media_type") == "video" || mediaType.startsWith("video/") || uri?.path?.endsWith(".mp4", ignoreCase = true) == true || uri?.path?.endsWith(".webm", ignoreCase = true) == true
    val validMedia = uri?.let {
        (it.scheme == "https" && it.host in setOf("castdoo-media-api.castdoo-dc.workers.dev", "castdoo-data-api.castdoo-dc.workers.dev") && it.path?.matches(Regex("^/v1/discovery/[0-9a-f-]{36}$", RegexOption.IGNORE_CASE)) == true) || (it.scheme == "https" && it.host?.endsWith(".r2.cloudflarestorage.com") == true && it.path?.startsWith("/castdoo-media/discovery/") == true)
    } == true
    Box(
        modifier.clip(RoundedCornerShape(9.dp)).background(CastDooPalette.BlueTint).clickable(onClick = onClick)
    ) {
        when {
            validMedia && !isVideo -> AsyncImage(
                model = mediaUrl,
                contentDescription = "Creator post",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            validMedia && isVideo -> Box(
                Modifier.fillMaxSize().background(Color(0xFF151923)),
                contentAlignment = Alignment.Center
            ) {
                Text("▶", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text("VIDEO", color = Color.White.copy(alpha = .9f), fontSize = 9.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp))
            }
            else -> Box(Modifier.fillMaxSize().padding(9.dp), contentAlignment = Alignment.Center) {
                Text(
                    post.optString("body").ifBlank { "Post" },
                    color = CastDooPalette.Text, fontSize = 11.sp, lineHeight = 15.sp,
                    maxLines = 6, overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Color.Black.copy(alpha = .48f)).padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("♥ ${post.optInt("like_count")}", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
            Text("· ${post.optInt("reply_count")} replies", color = Color.White.copy(alpha = .9f), fontSize = 9.sp)
        }
    }
}

@Composable
private fun CreatorPublicStat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(value, color = CastDooPalette.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(label, color = CastDooPalette.Muted, fontSize = 11.sp)
    }
}

@Composable
private fun CreatorPublicEmpty(title: String, detail: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 30.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(detail, color = CastDooPalette.Muted, fontSize = 12.sp)
    }
}
