package app.streamforge.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.ModeComment
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import coil.compose.rememberAsyncImagePainter
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/*
 * Discover is a thread timeline: one flat column of posts, the author's avatar on the left with a
 * thread spine running down it when the post has replies, text on the right, then a quiet action
 * bar. The spine (blue fading to pink) is the one distinctive thing here; everything else stays
 * calm so the words carry the screen.
 *
 * Only the presentation lives in this file. Every castDooSocialCall below (feed, like, unlike,
 * create post, reply, report) sends exactly what it sent before.
 */

private val DiscoveryInk = CastDooPalette.LightText
private val DiscoveryMuted = Color(0xFF454859)
private val DiscoveryCanvas = CastDooPalette.LightSurface
private val DiscoveryAccent = CastDooPalette.Accent
private val DiscoveryPink = CastDooPalette.AccentPink
private val DiscoveryLine = CastDooPalette.LightRule.copy(alpha = .6f)
private const val DiscoveryAvatarSize = 44

// ───────────────────────── Small pure helpers ─────────────────────────

/** "now", "5m", "3h", "2d", then a short date. Blank when the timestamp can't be read. */
internal fun discoveryTimeLabel(createdAt: String, nowMs: Long): String {
    if (createdAt.length < 19) return ""
    val created = runCatching {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(createdAt.take(19))?.time
    }.getOrNull() ?: return ""
    val minutes = ((nowMs - created) / 60_000L).coerceAtLeast(0)
    return when {
        minutes < 1 -> "now"
        minutes < 60 -> "${minutes}m"
        minutes < 60 * 24 -> "${minutes / 60}h"
        minutes < 60 * 24 * 7 -> "${minutes / (60 * 24)}d"
        else -> SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(created))
    }
}

/** 0 shows nothing, 1,200 becomes 1.2k, 1,000,000 becomes 1M. */
internal fun discoveryCompactCount(count: Int): String = when {
    count <= 0 -> ""
    count < 1000 -> count.toString()
    count < 10_000 -> { val tenths = count / 100; if (tenths % 10 == 0) "${tenths / 10}k" else "${tenths / 10}.${tenths % 10}k" }
    count < 1_000_000 -> "${count / 1000}k"
    else -> { val tenths = count / 100_000; if (tenths % 10 == 0) "${tenths / 10}M" else "${tenths / 10}.${tenths % 10}M" }
}

/** Like optString, but a JSON null reads as blank instead of the text "null". */
private fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key)

private val discoveryRichToken = Regex("""(https?://\S+|[#@][\p{L}\p{N}_]+)""")

/** Links, #tags and @mentions in the accent colour. */
private fun discoveryRichText(text: String, tint: Color): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    discoveryRichToken.findAll(text).forEach { match ->
        append(text.substring(cursor, match.range.first))
        pushStyle(SpanStyle(color = tint))
        append(match.value)
        pop()
        cursor = match.range.last + 1
    }
    append(text.substring(cursor))
}

// One process ID lets the feed distinguish returning to the screen from a real app restart.
private object DiscoveryRuntimeSession { val id: String = UUID.randomUUID().toString() }

// ───────────────────────── Screen ─────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CastDooDiscoveryScreen(onOpenCreator: (String) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cachePrefs = remember { context.getSharedPreferences("castdoo_discovery_feed_v1", android.content.Context.MODE_PRIVATE) }
    val sameProcessSession = remember { cachePrefs.getString("process_id", null) == DiscoveryRuntimeSession.id }
    val posts = remember {
        mutableStateListOf<JSONObject>().apply {
            runCatching {
                val cached = JSONArray(cachePrefs.getString("posts", "[]") ?: "[]")
                for (i in 0 until cached.length()) cached.optJSONObject(i)?.let { add(JSONObject(it.toString())) }
            }
        }
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = if (sameProcessSession) cachePrefs.getInt("scroll_index", 0) else 0,
        initialFirstVisibleItemScrollOffset = if (sameProcessSession) cachePrefs.getInt("scroll_offset", 0) else 0
    )
    var nextCursor by remember { mutableStateOf(cachePrefs.getString("cursor", null)) }
    var hasMore by remember { mutableStateOf(cachePrefs.getBoolean("has_more", true)) }
    var searchQuery by remember { mutableStateOf(cachePrefs.getString("query", "") ?: "") }
    var feedMode by remember { mutableStateOf(cachePrefs.getString("mode", "for_you") ?: "for_you") }
    var feedReady by remember { mutableStateOf(false) }
    var myProfileId by remember { mutableStateOf(cachePrefs.getString("my_profile_id", "") ?: "") }
    var cacheRevision by remember { mutableIntStateOf(0) }
    val impressedPostIds = remember { mutableSetOf<String>() }
    var loadingInitial by remember { mutableStateOf(posts.isEmpty()) }
    var loadingMore by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var composerOpen by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var selectedMediaUri by remember { mutableStateOf<Uri?>(null) }
    var uploadedMediaUrl by remember { mutableStateOf("") }
    var uploadingMedia by remember { mutableStateOf(false) }
    var mediaUploadError by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<JSONObject?>(null) }
    var replyDraft by remember { mutableStateOf("") }
    var replying by remember { mutableStateOf(false) }
    var loadingReplies by remember { mutableStateOf(false) }
    var replyError by remember { mutableStateOf("") }
    val replyItems = remember { mutableStateListOf<JSONObject>() }
    val snackbar = remember { SnackbarHostState() }

    val discoveryMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedMediaUri = uri
            uploadedMediaUrl = ""
            mediaUploadError = ""
            scope.launch {
                uploadingMedia = true
                try {
                    val uploaded = castDooUploadDiscoveryMedia(context, uri)
                    uploadedMediaUrl = uploaded.optString("media_url")
                    notice = "Media uploaded. Add a caption and post."
                } catch (e: Exception) {
                    if (e is CancellationException) throw e;
                    mediaUploadError = e.message ?: "Could not upload media."
                } finally {
                    uploadingMedia = false
                }
            }
        }
    }



    // Who "you" are in the composer: the avatar and name from your own creator profile
    remember { CastDooProfileStyle.load(context); 0 }
    val myProfile = CastDooSocialCache.myProfile
    val myPhoto = remember { runCatching { FirebaseAuth.getInstance().currentUser?.photoUrl?.toString() }.getOrNull().orEmpty() }
    val myName = myProfile?.displayName.orEmpty().ifBlank { CastDooMyProfile.name }.ifBlank { "You" }

    suspend fun loadPage(reset: Boolean, preserveExisting: Boolean = false) {
        if (loadingMore || (loadingInitial && !reset)) return
        val previousCursor = nextCursor
        val previousHasMore = hasMore
        if (reset) {
            loadingInitial = true
            nextCursor = null
            hasMore = true
        } else {
            if (!hasMore || nextCursor.isNullOrBlank()) return
            loadingMore = true
        }
        try {
            val payload = JSONObject()
                .put("action", "discovery_feed")
                .put("mode", feedMode)
                .put("query", searchQuery.trim())
            if (!reset) payload.put("cursor", nextCursor)
            val result = castDooDiscoveryCall(context, payload)
            val array = result.optJSONArray("posts") ?: JSONArray()
            val batch = buildList {
                for (i in 0 until array.length()) array.optJSONObject(i)?.let { add(JSONObject(it.toString())) }
            }
            if (reset && !preserveExisting) posts.clear()
            val knownIds = posts.mapTo(mutableSetOf()) { it.optString("id") }
            val fresh = batch.filter { knownIds.add(it.optString("id")) }
            if (preserveExisting) posts.addAll(0, fresh) else posts.addAll(fresh)
            nextCursor = result.optString("next_cursor").takeIf { it.isNotBlank() && it != "null" }
            hasMore = result.optBoolean("has_more", nextCursor != null)
            error = ""
        } catch (e: Exception) {
                    if (e is CancellationException) throw e;
            if (preserveExisting) { nextCursor = previousCursor; hasMore = previousHasMore }
            error = e.message ?: "Could not load Discovery."
        } finally {
            loadingInitial = false
            loadingMore = false
            feedReady = true
        }
    }

    LaunchedEffect(Unit) {
        runCatching {
            val mine = castDooDiscoveryCall(context, JSONObject().put("action", "discovery_my_profile"))
            myProfileId = mine.optJSONObject("profile")?.optString("id").orEmpty()
            cachePrefs.edit().putString("my_profile_id", myProfileId).apply()
        }
        if (!sameProcessSession || posts.isEmpty()) loadPage(reset = true, preserveExisting = true)
        else {
            loadingInitial = false
            feedReady = true
        }
    }

    LaunchedEffect(posts.size, nextCursor, hasMore, feedMode, searchQuery, myProfileId, cacheRevision) {
        val serialized = JSONArray()
        posts.forEach { serialized.put(JSONObject(it.toString())) }
        cachePrefs.edit()
            .putString("posts", serialized.toString())
            .putString("cursor", nextCursor)
            .putBoolean("has_more", hasMore)
            .putString("mode", feedMode)
            .putString("query", searchQuery)
            .putString("my_profile_id", myProfileId)
            .putString("process_id", DiscoveryRuntimeSession.id)
            .apply()
    }

    LaunchedEffect(listState) {
        androidx.compose.runtime.snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.distinctUntilChanged().collect { (index, offset) ->
            cachePrefs.edit().putInt("scroll_index", index).putInt("scroll_offset", offset).apply()
        }
    }

    LaunchedEffect(searchQuery, feedMode) {
        if (!feedReady) return@LaunchedEffect
        delay(350)
        loadPage(reset = true)
    }

    LaunchedEffect(listState, posts.size, hasMore, loadingMore, loadingInitial) {
        if (loadingInitial) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow {
            val layout = listState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisible to layout.totalItemsCount
        }.distinctUntilChanged().filter { (last, total) ->
            hasMore && !loadingMore && total > 0 && last >= total - 3
        }.collect {
            loadPage(reset = false)
        }
    }

    // Scrolling through cached posts stays local and sends no impression requests.

    LaunchedEffect(notice) {
        if (notice.isNotBlank()) {
            snackbar.showSnackbar(notice)
            notice = ""
        }
    }

    fun toggleLike(post: JSONObject) {
        val liked = post.optBoolean("liked_by_me")
        scope.launch {
            try {
                val action = if (liked) "discovery_unlike" else "discovery_like"
                val result = castDooDiscoveryCall(context, JSONObject().put("action", action).put("post_id", post.optString("id")))
                val index = posts.indexOfFirst { it.optString("id") == post.optString("id") }
                if (index >= 0) posts[index] = JSONObject(posts[index].toString())
                    .put("liked_by_me", !liked).put("like_count", result.optInt("like_count"))
                cacheRevision++
            } catch (e: Exception) {
                    if (e is CancellationException) throw e; error = e.message ?: "Like failed." }
        }
    }

    fun reportPost(post: JSONObject) {
        scope.launch {
            try {
                castDooDiscoveryCall(context, JSONObject().put("action", "discovery_report_post")
                    .put("post_id", post.optString("id")).put("reason", "Inappropriate content"))
                notice = "Post reported for review."
            } catch (e: Exception) {
                    if (e is CancellationException) throw e; error = e.message ?: "Report failed." }
        }
    }

    fun sharePost(post: JSONObject) {
        val author = post.optJSONObject("author") ?: JSONObject()
        val name = author.text("display_name").ifBlank { author.text("username").ifBlank { "A CastDoo creator" } }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "$name on CastDoo: ${post.text("body")}")
        }
        runCatching { context.startActivity(Intent.createChooser(send, "Share post")) }
    }

    fun publishPost() {
        scope.launch {
            sending = true
            try {
                val payload = JSONObject().put("action", "discovery_create_post").put("body", draft.trim())
                if (uploadedMediaUrl.isNotBlank()) payload.put("media_url", uploadedMediaUrl)
                val created = castDooDiscoveryCall(context, payload)
                val newPost = created.optJSONObject("post")
                if (newPost != null) {
                    val localPost = JSONObject(newPost.toString())
                        .put("liked_by_me", false).put("like_count", 0).put("reply_count", 0).put("is_following", false)
                    posts.add(0, localPost)
                    cacheRevision++
                }
                draft = ""
                selectedMediaUri = null
                uploadedMediaUrl = ""
                mediaUploadError = ""
                composerOpen = false
                listState.scrollToItem(0)
            } catch (e: Exception) {
                    if (e is CancellationException) throw e; error = e.message ?: "Post failed." }
            finally { sending = false }
        }
    }

    suspend fun loadReplies(postId: String) {
        loadingReplies = true
        replyError = ""
        try {
            val result = castDooDiscoveryCall(context, JSONObject().put("action", "discovery_replies").put("post_id", postId))
            val array = result.optJSONArray("replies") ?: JSONArray()
            replyItems.clear()
            for (i in 0 until array.length()) array.optJSONObject(i)?.let { replyItems.add(JSONObject(it.toString())) }
        } catch (e: Exception) {
                    if (e is CancellationException) throw e;
            replyError = e.message ?: "Could not load replies."
        } finally {
            loadingReplies = false
        }
    }

    fun sendReply() {
        val target = replyTarget ?: return
        val body = replyDraft.trim()
        if (body.isBlank()) return
        scope.launch {
            replying = true
            try {
                castDooDiscoveryCall(context, JSONObject().put("action", "discovery_reply")
                    .put("post_id", target.optString("id")).put("body", body))
                val index = posts.indexOfFirst { it.optString("id") == target.optString("id") }
                if (index >= 0) posts[index] = JSONObject(posts[index].toString())
                    .put("reply_count", posts[index].optInt("reply_count") + 1)
                replyDraft = ""
                cacheRevision++
                loadReplies(target.optString("id"))
            } catch (e: Exception) {
                    if (e is CancellationException) throw e; replyError = e.message ?: "Reply failed." }
            finally { replying = false }
        }
    }

    LaunchedEffect(replyTarget?.optString("id")) {
        val postId = replyTarget?.optString("id").orEmpty()
        if (postId.isNotBlank()) {
            replyItems.clear()
            loadReplies(postId)
        }
    }

    val showCompose by remember { derivedStateOf { listState.firstVisibleItemIndex > 1 } }
    val spin by rememberInfiniteTransition(label = "refresh").animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)), label = "refreshAngle"
    )

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 14.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("Discover", color = DiscoveryInk, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                    Text("What the CastDoo community is sharing", color = DiscoveryMuted, fontSize = 13.sp)
                }
                IconButton(onClick = { scope.launch { loadPage(reset = true, preserveExisting = true) } }, enabled = !loadingInitial && !loadingMore) {
                    Icon(
                        Icons.Outlined.Refresh, contentDescription = "Refresh feed", tint = DiscoveryInk,
                        modifier = Modifier.graphicsLayer { rotationZ = if (loadingInitial || loadingMore) spin else 0f }
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = .82f))
                    .border(1.dp, DiscoveryLine, RoundedCornerShape(14.dp))
                    .padding(horizontal = 13.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = DiscoveryMuted, modifier = Modifier.size(19.dp))
                Box(Modifier.weight(1f)) {
                    if (searchQuery.isBlank()) Text("Search posts, people and topics", color = DiscoveryMuted, fontSize = 13.sp)
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it.take(100) },
                        singleLine = true,
                        textStyle = TextStyle(color = DiscoveryInk, fontSize = 14.sp),
                        cursorBrush = SolidColor(DiscoveryAccent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (searchQuery.isNotBlank()) {
                    TextButton(onClick = { searchQuery = "" }, contentPadding = PaddingValues(0.dp)) {
                        Text("Clear", color = DiscoveryAccent, fontSize = 12.sp)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 3.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("for_you" to "For You", "latest" to "Latest").forEach { (value, label) ->
                    Column(
                        Modifier.clickable { if (feedMode != value) feedMode = value },
                        horizontalAlignment = Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(label, color = if (feedMode == value) DiscoveryInk else DiscoveryMuted,
                            fontSize = 13.sp, fontWeight = if (feedMode == value) FontWeight.Bold else FontWeight.Medium)
                        Box(Modifier.width(if (feedMode == value) 34.dp else 0.dp).height(2.dp)
                            .clip(CircleShape).background(DiscoveryAccent))
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(if (feedMode == "for_you") "RECOMMENDED" else "NEWEST FIRST",
                    color = DiscoveryMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }

            if (error.isNotBlank()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).clip(RoundedCornerShape(14.dp))
                        .background(CastDooPalette.DangerSurface).padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(error, color = CastDooPalette.Danger, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
                    TextButton(onClick = { scope.launch { loadPage(reset = true, preserveExisting = true) } }) { Text("Retry", color = CastDooPalette.Danger, fontWeight = FontWeight.SemiBold) }
                    TextButton(onClick = { error = "" }) { Text("Dismiss", color = DiscoveryMuted) }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 96.dp)
            ) {
                // "Start a post": the LinkedIn-style prompt that sits above the timeline
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        DiscoveryAvatar(CastDooProfileStyle.avatarId, myPhoto, myName, DiscoveryAvatarSize.dp)
                        Box(
                            Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = .8f))
                                .border(1.dp, Color.White, RoundedCornerShape(50)).clickable { composerOpen = true }.padding(horizontal = 16.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text("Share something with the community", color = DiscoveryMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 72.dp), color = DiscoveryLine)
                }

                if (loadingInitial && posts.isEmpty()) {
                    items(4) {
                        DiscoverySkeletonRow()
                        HorizontalDivider(modifier = Modifier.padding(start = 72.dp), color = DiscoveryLine)
                    }
                }

                if (!loadingInitial && posts.isEmpty() && error.isBlank()) {
                    item {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 56.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Two avatars joined by a thread: the screen's one idea, at rest
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(34.dp).clip(RoundedCornerShape(12.dp)).background(CastDooPalette.BlueTint))
                                Box(Modifier.width(2.5.dp).height(26.dp).background(Brush.verticalGradient(listOf(DiscoveryAccent.copy(alpha = .55f), DiscoveryPink.copy(alpha = .5f)))))
                                Box(Modifier.size(24.dp).clip(RoundedCornerShape(9.dp)).background(CastDooPalette.PinkTint))
                            }
                            Spacer(Modifier.height(4.dp))
                            Text("No posts yet", color = DiscoveryInk, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(
                                "Start the first thread. Share an idea, ask a question or show what you are building.",
                                color = DiscoveryMuted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center
                            )
                            Button(onClick = { composerOpen = true }, shape = RoundedCornerShape(50), colors = ButtonDefaults.buttonColors(containerColor = DiscoveryAccent)) {
                                Text("Start a post")
                            }
                        }
                    }
                }

                items(posts, key = { post -> post.optString("id") }) { post ->
                    Column(Modifier.fillMaxWidth().background(Color.White)) {
                        DiscoveryPostRow(
                            post = post,
                            myProfileId = myProfileId,
                            onOpenCreator = onOpenCreator,
                            onLike = { toggleLike(post) },
                            onReply = { replyTarget = JSONObject(post.toString()); replyDraft = ""; replyItems.clear(); replyError = "" },
                            onShare = { sharePost(post) },
                            onReport = { reportPost(post) },
                            onFollow = {
                                val authorId = post.optString("author_profile_id")
                                val following = post.optBoolean("is_following")
                                scope.launch {
                                    try {
                                        castDooDiscoveryCall(context, JSONObject().put("action", if (following) "unfollow" else "follow")
                                            .put("target_profile_id", authorId))
                                        posts.indices.filter { posts[it].optString("author_profile_id") == authorId }.forEach { idx ->
                                            posts[idx] = JSONObject(posts[idx].toString()).put("is_following", !following)
                                        }
                                        cacheRevision++
                                    } catch (e: Exception) {
                    if (e is CancellationException) throw e; error = e.message ?: "Follow failed." }
                                }
                            },
                            onDelete = {
                                scope.launch {
                                    try {
                                        castDooDiscoveryCall(context, JSONObject().put("action", "discovery_delete_post").put("post_id", post.optString("id")))
                                        posts.removeAll { it.optString("id") == post.optString("id") }
                                        cacheRevision++
                                        notice = "Post deleted."
                                    } catch (e: Exception) {
                    if (e is CancellationException) throw e; error = e.message ?: "Could not delete post." }
                                }
                            }
                        )
                        HorizontalDivider(modifier = Modifier.padding(start = 70.dp, end = 14.dp), color = DiscoveryLine)
                    }
                }

                if (loadingMore) item {
                    Row(Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = DiscoveryAccent)
                        Spacer(Modifier.width(10.dp))
                        Text("Loading more posts", color = DiscoveryMuted, fontSize = 12.sp)
                    }
                }
                if (!hasMore && posts.isNotEmpty()) item {
                    Text("You're all caught up", color = DiscoveryMuted, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp), textAlign = TextAlign.Center)
                }
            }
        }

        // The write button only appears once the top prompt has scrolled away
        AnimatedVisibility(
            visible = showCompose,
            enter = scaleIn() + fadeIn(),
            exit = scaleOut() + fadeOut(),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 92.dp)
        ) {
            FloatingActionButton(
                onClick = { composerOpen = true },
                containerColor = DiscoveryAccent, contentColor = Color.White,
                shape = RoundedCornerShape(18.dp)
            ) { Icon(Icons.Outlined.Edit, contentDescription = "Write a post") }
        }
        SnackbarHost(hostState = snackbar, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
    }

    if (composerOpen) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(180); runCatching { focus.requestFocus() } }
        ModalBottomSheet(
            onDismissRequest = { if (!sending && !uploadingMedia) composerOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = DiscoveryCanvas
        ) {
            Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { composerOpen = false }, enabled = !sending) { Text("Cancel", color = DiscoveryMuted) }
                    Spacer(Modifier.weight(1f))
                    Button(
                        enabled = (draft.isNotBlank() || uploadedMediaUrl.isNotBlank()) && !sending && !uploadingMedia && (selectedMediaUri == null || uploadedMediaUrl.isNotBlank()),
                        onClick = { publishPost() },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = DiscoveryAccent)
                    ) { Text(if (sending) "Posting…" else if (uploadingMedia) "Uploading…" else "Post", fontWeight = FontWeight.SemiBold) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DiscoveryAvatar(CastDooProfileStyle.avatarId, myPhoto, myName, DiscoveryAvatarSize.dp)
                    BasicTextField(
                        value = draft,
                        onValueChange = { draft = it.take(2000) },
                        modifier = Modifier.weight(1f).heightIn(min = 150.dp).focusRequester(focus),
                        textStyle = TextStyle(color = DiscoveryInk, fontSize = 17.sp, lineHeight = 25.sp),
                        cursorBrush = SolidColor(DiscoveryAccent),
                        decorationBox = { inner ->
                            Box(Modifier.padding(top = 9.dp)) {
                                if (draft.isEmpty()) Text("Share something with the community", color = DiscoveryMuted, fontSize = 17.sp)
                                inner()
                            }
                        }
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        enabled = !sending && !uploadingMedia,
                        onClick = { discoveryMediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
                    ) {
                        Icon(Icons.Outlined.AttachFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (selectedMediaUri == null) "Add photo or video" else "Change media")
                    }
                    Spacer(Modifier.weight(1f))
                    Text("${draft.length} / 2000", color = if (draft.length > 1850) CastDooPalette.Danger else DiscoveryMuted, fontSize = 12.sp)
                }
                selectedMediaUri?.let { uri ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White)
                            .border(1.dp, DiscoveryLine, RoundedCornerShape(14.dp)).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val mime = remember(uri) { context.contentResolver.getType(uri).orEmpty() }
                        if (mime.startsWith("image/")) {
                            AsyncImage(model = uri, contentDescription = "Selected Discovery image",
                                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                        } else {
                            Box(Modifier.size(64.dp).clip(RoundedCornerShape(9.dp)).background(CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.AttachFile, contentDescription = null, tint = DiscoveryAccent, modifier = Modifier.size(28.dp))
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(if (mime.startsWith("video/")) "Video attachment" else "Photo attachment",
                                color = DiscoveryInk, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(if (uploadingMedia) "Uploading to CastDoo…" else if (uploadedMediaUrl.isNotBlank()) "Ready to publish" else "Preparing upload",
                                color = DiscoveryMuted, fontSize = 11.sp)
                        }
                        if (!uploadingMedia) IconButton(onClick = { selectedMediaUri = null; uploadedMediaUrl = "" }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Remove attachment", tint = DiscoveryMuted)
                        }
                    }
                }
                if (mediaUploadError.isNotBlank()) {
                    Text(mediaUploadError, color = CastDooPalette.Danger, fontSize = 12.sp)
                    TextButton(enabled = selectedMediaUri != null && !uploadingMedia, onClick = {
                        selectedMediaUri?.let { uri ->
                            scope.launch {
                                uploadingMedia = true
                                mediaUploadError = ""
                                try { uploadedMediaUrl = castDooUploadDiscoveryMedia(context, uri).optString("media_url") }
                                catch (e: Exception) {
                    if (e is CancellationException) throw e; mediaUploadError = e.message ?: "Could not upload media." }
                                finally { uploadingMedia = false }
                            }
                        }
                    }) { Text("Retry upload") }
                }
            }
        }
    }

    replyTarget?.let { target ->
        val author = target.optJSONObject("author") ?: JSONObject()
        val name = author.text("display_name").ifBlank { author.text("username").ifBlank { "CastDoo creator" } }
        val handle = author.text("username")
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(180); runCatching { focus.requestFocus() } }
        ModalBottomSheet(
            onDismissRequest = { if (!replying) replyTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = DiscoveryCanvas
        ) {
            Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { replyTarget = null }, enabled = !replying) { Text("Cancel", color = DiscoveryMuted) }
                    Spacer(Modifier.weight(1f))
                    Button(
                        enabled = replyDraft.isNotBlank() && !replying,
                        onClick = { sendReply() },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = DiscoveryAccent)
                    ) { Text(if (replying) "Sending…" else "Reply", fontWeight = FontWeight.SemiBold) }
                }
                // The post being answered, with the spine running down to your reply
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.width(DiscoveryAvatarSize.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                        DiscoveryAvatar(author.text("avatar_id").ifBlank { "photo" }, author.text("avatar_url"), name, DiscoveryAvatarSize.dp)
                        DiscoverySpine(Modifier.weight(1f).padding(top = 6.dp))
                    }
                    Column(Modifier.weight(1f).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(name, color = DiscoveryInk, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            if (handle.isNotBlank()) Text("@$handle", color = DiscoveryMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(target.text("body"), color = DiscoveryInk, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        if (handle.isNotBlank()) Text("Replying to @$handle", color = DiscoveryMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Replies", color = DiscoveryInk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { scope.launch { loadReplies(target.optString("id")) } }, enabled = !loadingReplies) {
                        Text("Refresh", color = DiscoveryAccent, fontSize = 12.sp)
                    }
                }
                if (replyError.isNotBlank()) {
                    Text(replyError, color = CastDooPalette.Danger, fontSize = 12.sp)
                } else if (loadingReplies && replyItems.isEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = DiscoveryAccent)
                    }
                } else if (replyItems.isEmpty()) {
                    Text("No replies yet. Start the conversation.", color = DiscoveryMuted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 10.dp))
                } else {
                    Column(Modifier.fillMaxWidth().heightIn(max = 210.dp).verticalScroll(rememberScrollState())) {
                        replyItems.forEach { reply ->
                            val replyAuthor = reply.optJSONObject("author") ?: JSONObject()
                            val replyName = replyAuthor.text("display_name").ifBlank { replyAuthor.text("username").ifBlank { "CastDoo creator" } }
                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                DiscoveryAvatar(replyAuthor.text("avatar_id").ifBlank { "photo" }, replyAuthor.text("avatar_url"), replyName, 32.dp)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(replyName, color = DiscoveryInk, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(discoveryTimeLabel(reply.text("created_at"), System.currentTimeMillis()), color = DiscoveryMuted, fontSize = 10.sp)
                                    }
                                    Text(reply.text("body"), color = DiscoveryInk, fontSize = 13.sp, lineHeight = 19.sp)
                                }
                            }
                            HorizontalDivider(color = DiscoveryLine)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DiscoveryAvatar(CastDooProfileStyle.avatarId, myPhoto, myName, DiscoveryAvatarSize.dp)
                    BasicTextField(
                        value = replyDraft,
                        onValueChange = { replyDraft = it.take(2000) },
                        modifier = Modifier.weight(1f).heightIn(min = 96.dp).focusRequester(focus),
                        textStyle = TextStyle(color = DiscoveryInk, fontSize = 17.sp, lineHeight = 25.sp),
                        cursorBrush = SolidColor(DiscoveryAccent),
                        decorationBox = { inner ->
                            Box(Modifier.padding(top = 9.dp)) {
                                if (replyDraft.isEmpty()) Text("Post your reply", color = DiscoveryMuted, fontSize = 17.sp)
                                inner()
                            }
                        }
                    )
                }
                Text(
                    "${replyDraft.length} / 2000", color = if (replyDraft.length > 1850) CastDooPalette.Danger else DiscoveryMuted, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.End
                )
            }
        }
    }
}

// ───────────────────────── Pieces ─────────────────────────

/** The thread spine: a slim line that runs from blue to pink. */
@Composable
private fun DiscoverySpine(modifier: Modifier = Modifier) {
    Box(
        modifier.width(2.5.dp).clip(RoundedCornerShape(2.dp))
            .background(Brush.verticalGradient(listOf(DiscoveryAccent.copy(alpha = .55f), DiscoveryPink.copy(alpha = .4f))))
    )
}

/** Rounded-square avatar, the same one the creator profile uses: their character, else their photo, else a tinted first letter. */
@Composable
private fun DiscoveryAvatar(avatarId: String, photoUrl: String, name: String, size: Dp) {
    val shape = RoundedCornerShape(size * 0.34f)
    val hasArt = profileAvatars.any { it.id == avatarId }
    val hasPhoto = photoUrl.startsWith("https://")
    if (hasArt || hasPhoto) {
        CreatorAvatar(avatarId, photoUrl, name, Modifier.size(size), shape)
    } else {
        Box(Modifier.size(size).clip(shape).background(CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
            Text(name.trim().firstOrNull()?.uppercase() ?: "C", color = DiscoveryAccent, fontSize = (size.value * 0.4f).sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun DiscoverySkeletonRow() {
    val pulse by rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 0.45f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "skeletonAlpha"
    )
    val tone = Color.White.copy(alpha = .55f)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp).graphicsLayer { alpha = pulse },
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(DiscoveryAvatarSize.dp).clip(RoundedCornerShape(15.dp)).background(tone))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.width(140.dp).height(12.dp).clip(RoundedCornerShape(6.dp)).background(tone))
            Box(Modifier.fillMaxWidth().height(11.dp).clip(RoundedCornerShape(6.dp)).background(tone))
            Box(Modifier.fillMaxWidth(0.75f).height(11.dp).clip(RoundedCornerShape(6.dp)).background(tone))
        }
    }
}

@Composable
private fun PostAction(icon: ImageVector, description: String, count: Int, tint: Color, iconModifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(19.dp).then(iconModifier))
        val label = discoveryCompactCount(count)
        if (label.isNotEmpty()) Text(label, color = tint, fontSize = 13.sp)
    }
}

@Composable
private fun DiscoveryPostRow(
    post: JSONObject,
    myProfileId: String,
    onOpenCreator: (String) -> Unit,
    onLike: () -> Unit,
    onReply: () -> Unit,
    onShare: () -> Unit,
    onReport: () -> Unit,
    onFollow: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val author = post.optJSONObject("author") ?: JSONObject()
    val name = author.text("display_name").ifBlank { author.text("username").ifBlank { "CastDoo creator" } }
    val username = author.text("username")
    val publicId = author.text("public_id")
    val ownPost = myProfileId.isNotBlank() && post.text("author_profile_id") == myProfileId
    val following = post.optBoolean("is_following")
    val body = post.text("body")
    val mediaUrl = post.text("media_url")
    val mediaUri = remember(mediaUrl) { runCatching { Uri.parse(mediaUrl) }.getOrNull() }
    val mediaType = remember(mediaUrl) { mediaUri?.getQueryParameter("type").orEmpty() }
    val mediaIsVideo = post.optString("media_type") == "video" || mediaType.startsWith("video/") || mediaUri?.path?.endsWith(".mp4", ignoreCase = true) == true || mediaUri?.path?.endsWith(".webm", ignoreCase = true) == true
    val validMedia = mediaUri?.let {
        (it.scheme == "https" && it.host in setOf("castdoo-media-api.castdoo-dc.workers.dev", "castdoo-data-api.castdoo-dc.workers.dev") && it.path?.matches(Regex("^/v1/discovery/[0-9a-f-]{36}$", RegexOption.IGNORE_CASE)) == true) || (it.scheme == "https" && it.host?.endsWith(".r2.cloudflarestorage.com") == true && it.path?.startsWith("/castdoo-media/discovery/") == true)
    } == true
    val liked = post.optBoolean("liked_by_me")
    val replyCount = post.optInt("reply_count")
    val postId = post.optString("id")
    val time = remember(postId, post.text("created_at")) {
        discoveryTimeLabel(post.text("created_at"), System.currentTimeMillis())
    }
    val openAuthor = { if (publicId.isNotBlank()) onOpenCreator(publicId) }

    var expanded by remember(postId) { mutableStateOf(false) }
    var overflows by remember(postId) { mutableStateOf(false) }
    var menuOpen by remember(postId) { mutableStateOf(false) }

    val pop = remember { Animatable(1f) }
    var seenLiked by remember(postId) { mutableStateOf(liked) }
    LaunchedEffect(liked) {
        if (liked && !seenLiked) {
            pop.snapTo(0.72f)
            pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
        }
        seenLiked = liked
    }
    val likeTint by animateColorAsState(if (liked) DiscoveryPink else DiscoveryMuted, label = "likeTint")

    Column(
        Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Box(Modifier.clip(RoundedCornerShape(14.dp)).clickable(enabled = publicId.isNotBlank()) { openAuthor() }) {
                DiscoveryAvatar(author.text("avatar_id").ifBlank { "photo" }, author.text("avatar_url"), name, DiscoveryAvatarSize.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, color = DiscoveryInk, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    buildString {
                        append(if (username.isNotBlank()) "@$username" else "creator")
                        if (time.isNotEmpty()) append(" · $time")
                    },
                    color = DiscoveryMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            if (!ownPost && publicId.isNotBlank()) {
                TextButton(onClick = onFollow, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) {
                    Text(if (following) "Following" else "Follow", color = DiscoveryAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "Post options", tint = DiscoveryMuted, modifier = Modifier.size(19.dp))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (ownPost) {
                        DropdownMenuItem(text = { Text("Delete post", color = CastDooPalette.Danger) }, onClick = { menuOpen = false; onDelete() })
                    } else {
                        if (publicId.isNotBlank()) DropdownMenuItem(text = { Text("View profile") }, onClick = { menuOpen = false; openAuthor() })
                        DropdownMenuItem(text = { Text(if (following) "Unfollow creator" else "Follow creator") }, onClick = { menuOpen = false; onFollow() })
                        DropdownMenuItem(text = { Text("Report post") }, onClick = { menuOpen = false; onReport() })
                    }
                }
            }
        }

        if (body.isNotBlank()) {
            Text(
                discoveryRichText(body, DiscoveryAccent),
                color = DiscoveryInk, fontSize = 16.sp, lineHeight = 23.sp,
                maxLines = if (expanded) Int.MAX_VALUE else 8,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
                modifier = Modifier.fillMaxWidth()
            )
            if (overflows && !expanded) {
                Text(
                    "Show more", color = DiscoveryAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { expanded = true }.padding(vertical = 2.dp)
                )
            }
        }

        if (validMedia && mediaIsVideo) {
            // Do not allocate a decoder or prepare a player while merely scrolling the feed.
            // A player is created only after an explicit tap, then released with this row.
            var videoStarted by remember(postId) { mutableStateOf(false) }
            if (!videoStarted) {
                Box(
                    Modifier.fillMaxWidth().padding(top = 3.dp).aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(16.dp)).background(Color.Black)
                        .clickable { videoStarted = true },
                    contentAlignment = Alignment.Center
                ) {
                    Text("▶  Play video", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            } else {
                val videoPlayer = remember(mediaUrl, context) {
                    ExoPlayer.Builder(context).build().apply {
                        setMediaItem(MediaItem.fromUri(mediaUrl))
                        playWhenReady = true
                        prepare()
                    }
                }
                DisposableEffect(videoPlayer) {
                    onDispose { videoPlayer.release() }
                }
                Box(
                    Modifier.fillMaxWidth().padding(top = 3.dp).aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(16.dp)).background(Color.Black)
                ) {
                    AndroidView(
                        factory = { viewContext ->
                            PlayerView(viewContext).apply {
                                player = videoPlayer
                                useController = true
                                controllerAutoShow = true
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                            }
                        },
                        update = { playerView ->
                            if (playerView.player !== videoPlayer) playerView.player = videoPlayer
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        } else if (validMedia) {
            // Keep the original image shape (including wide 20:9 images) while
            // limiting decoded bitmap dimensions to protect Android memory.
            val imageRequest = remember(mediaUrl, context) {
                coil.request.ImageRequest.Builder(context)
                    .data(mediaUrl)
                    .size(1600, 1600)
                    .crossfade(false)
                    .build()
            }
            val imagePainter = rememberAsyncImagePainter(model = imageRequest)
            val intrinsic = imagePainter.intrinsicSize
            val naturalRatio = if (
                intrinsic.width > 0f && intrinsic.height > 0f &&
                intrinsic.width.isFinite() && intrinsic.height.isFinite()
            ) intrinsic.width / intrinsic.height else 1f
            val displayRatio = naturalRatio.coerceIn(0.5f, 2.5f)
            Box(
                Modifier.fillMaxWidth().padding(top = 3.dp).aspectRatio(displayRatio)
                    .clip(RoundedCornerShape(16.dp)).background(Color(0xFFF1F4F8))
            ) {
                Image(
                    painter = imagePainter,
                    contentDescription = "Discovery post image",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 1.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PostAction(Icons.Outlined.ModeComment, "Reply to post", replyCount, DiscoveryMuted, onClick = onReply)
            PostAction(
                if (liked) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                "Like post", post.optInt("like_count"), likeTint,
                iconModifier = Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value },
                onClick = onLike
            )
            PostAction(Icons.Outlined.Share, "Share post", 0, DiscoveryMuted, onClick = onShare)
        }
    }
}
