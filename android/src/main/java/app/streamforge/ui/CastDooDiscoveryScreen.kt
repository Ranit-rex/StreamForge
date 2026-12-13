package app.streamforge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.ModeComment
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private val DiscoveryInk = Color(0xFF171923)
private val DiscoveryMuted = Color(0xFF747987)
private val DiscoveryCanvas = Color(0xFFFFFFFF)
private val DiscoveryAccent = Color(0xFF3657D6)
private val DiscoveryLine = Color(0xFFE9EAF0)

@Composable
internal fun CastDooDiscoveryScreen(onOpenCreator: (String) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val posts = remember { mutableStateListOf<JSONObject>() }
    val listState = rememberLazyListState()
    var page by remember { mutableIntStateOf(0) }
    var hasMore by remember { mutableStateOf(true) }
    var loadingInitial by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var composerOpen by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<JSONObject?>(null) }
    var replyDraft by remember { mutableStateOf("") }
    var replying by remember { mutableStateOf(false) }

    suspend fun loadPage(reset: Boolean) {
        if (loadingMore || (loadingInitial && !reset)) return
        if (reset) {
            loadingInitial = true
            page = 0
            hasMore = true
        } else {
            if (!hasMore) return
            loadingMore = true
        }
        try {
            val requestedPage = if (reset) 0 else page + 1
            val result = castDooSocialCall(
                context,
                JSONObject().put("action", "discovery_feed").put("page", requestedPage)
            )
            val array = result.optJSONArray("posts") ?: JSONArray()
            val batch = buildList {
                for (i in 0 until array.length()) array.optJSONObject(i)?.let { add(JSONObject(it.toString())) }
            }
            if (reset) posts.clear()
            batch.forEach { next ->
                if (posts.none { it.optString("id") == next.optString("id") }) posts.add(next)
            }
            page = requestedPage
            hasMore = result.optBoolean("has_more", batch.size >= 10)
            error = ""
        } catch (e: Exception) {
            error = e.message ?: "Could not load Discovery."
        } finally {
            loadingInitial = false
            loadingMore = false
        }
    }

    LaunchedEffect(Unit) { loadPage(reset = true) }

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

    Column(Modifier.fillMaxSize().background(DiscoveryCanvas)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 20.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("DISCOVER", color = DiscoveryAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Text("Discovery", color = DiscoveryInk, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
                Text("What the community is talking about", color = DiscoveryMuted, fontSize = 13.sp)
            }
            IconButton(onClick = { scope.launch { loadPage(reset = true) } }, enabled = !loadingInitial && !loadingMore) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh feed", tint = DiscoveryInk)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("LATEST", color = DiscoveryInk, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.width(24.dp).height(2.dp).background(DiscoveryAccent))
        }
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = DiscoveryLine)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(Color(0xFFE9EDFF)), contentAlignment = Alignment.Center) {
                Text("C", color = DiscoveryAccent, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Have something to share?", color = DiscoveryInk, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("Write a post for the community", color = DiscoveryMuted, fontSize = 12.sp)
            }
            TextButton(onClick = { composerOpen = true }) {
                Text("Write", color = DiscoveryAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(3.dp))
                Icon(Icons.Outlined.ArrowUpward, contentDescription = null, tint = DiscoveryAccent, modifier = Modifier.size(15.dp))
            }
        }
        HorizontalDivider(color = DiscoveryLine)

        if (error.isNotBlank()) {
            Text(error, color = Color(0xFFB42336), fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp))
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 0.dp, end = 0.dp, top = 0.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            if (loadingInitial && posts.isEmpty()) {
                items(4) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                            Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0xFFEDEFF5)))
                            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Box(Modifier.width(122.dp).height(11.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFEDEFF5)))
                                Box(Modifier.width(82.dp).height(9.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFF1F2F6)))
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFF1F2F6)))
                        Box(Modifier.fillMaxWidth(0.68f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFF1F2F6)))
                    }
                    HorizontalDivider(color = DiscoveryLine)
                }
            }

            if (!loadingInitial && posts.isEmpty() && error.isBlank()) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 30.dp, vertical = 64.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(Modifier.size(58.dp).clip(CircleShape).background(Color(0xFFF0F2FF)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Add, contentDescription = null, tint = DiscoveryAccent, modifier = Modifier.size(27.dp))
                        }
                        Text("A fresh space to share", color = DiscoveryInk, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        Text("Post an idea, ask a question or let the community know what you are working on.", color = DiscoveryMuted, fontSize = 14.sp, textAlign = TextAlign.Center)
                        Button(onClick = { composerOpen = true }, shape = RoundedCornerShape(50), colors = ButtonDefaults.buttonColors(containerColor = DiscoveryAccent)) {
                            Text("Create a post")
                        }
                    }
                }
            }

            itemsIndexed(posts, key = { _, post -> post.optString("id") }) { _, post ->
                val author = post.optJSONObject("author") ?: JSONObject()
                val name = author.optString("display_name").ifBlank { author.optString("username").ifBlank { "CastDoo creator" } }
                val username = author.optString("username")
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val avatar = author.optString("avatar_url")
                            if (avatar.startsWith("https://")) {
                                AsyncImage(model = avatar, contentDescription = "$name profile photo", modifier = Modifier.size(44.dp).clip(CircleShape))
                            } else {
                                Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0xFFE9ECFF)), contentAlignment = Alignment.Center) {
                                    Text(name.take(1).uppercase(), color = DiscoveryAccent, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(name, color = DiscoveryInk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (username.isNotBlank()) "@$username" else "CastDoo creator", color = DiscoveryMuted, fontSize = 12.sp)
                            }
                            TextButton(onClick = { onOpenCreator(author.optString("public_id")) }, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp)) {
                                Text("View", color = DiscoveryAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(post.optString("body"), color = DiscoveryInk, fontSize = 16.sp, lineHeight = 25.sp)
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val liked = post.optBoolean("liked_by_me")
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        try {
                                            val action = if (liked) "discovery_unlike" else "discovery_like"
                                            val result = castDooSocialCall(context, JSONObject().put("action", action).put("post_id", post.optString("id")))
                                            val index = posts.indexOfFirst { it.optString("id") == post.optString("id") }
                                            if (index >= 0) posts[index] = JSONObject(posts[index].toString())
                                                .put("liked_by_me", !liked).put("like_count", result.optInt("like_count"))
                                        } catch (e: Exception) { error = e.message ?: "Like failed." }
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Icon(if (liked) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, contentDescription = "Like post",
                                    tint = if (liked) Color(0xFFE34D75) else DiscoveryMuted, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(post.optInt("like_count").toString(), color = DiscoveryMuted, fontSize = 12.sp)
                            }
                            TextButton(onClick = { replyTarget = JSONObject(post.toString()); replyDraft = "" }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)) {
                                Icon(Icons.Outlined.ModeComment, contentDescription = "Reply to post", tint = DiscoveryMuted, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(post.optInt("reply_count").toString(), color = DiscoveryMuted, fontSize = 12.sp)
                            }
                            Spacer(Modifier.weight(1f))
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        try {
                                            castDooSocialCall(context, JSONObject().put("action", "discovery_report_post")
                                                .put("post_id", post.optString("id")).put("reason", "Inappropriate content"))
                                            error = "Post reported for review."
                                        } catch (e: Exception) { error = e.message ?: "Report failed." }
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 5.dp)
                            ) { Text("Report", color = DiscoveryMuted, fontSize = 11.sp) }
                        }
                }
                HorizontalDivider(color = DiscoveryLine)
            }

            if (loadingMore) item {
                Row(Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = DiscoveryAccent)
                    Spacer(Modifier.width(10.dp))
                    Text("Loading more posts", color = DiscoveryMuted, fontSize = 12.sp)
                }
            }
            if (!hasMore && posts.isNotEmpty()) item {
                Text("You’re all caught up", color = DiscoveryMuted, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }

    if (composerOpen) {
        AlertDialog(
            onDismissRequest = { if (!sending) composerOpen = false },
            title = { Text("New post", color = DiscoveryInk, fontWeight = FontWeight.SemiBold) },
            shape = RoundedCornerShape(0.dp),
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.take(2000) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 4,
                        maxLines = 7,
                        placeholder = { Text("What would you like to share?") },
                        supportingText = { Text("${draft.length}/2000", modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.End) },
                        shape = RoundedCornerShape(0.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = draft.isNotBlank() && !sending,
                    onClick = {
                        scope.launch {
                            sending = true
                            try {
                                castDooSocialCall(context, JSONObject().put("action", "discovery_create_post").put("body", draft.trim()))
                                draft = ""
                                composerOpen = false
                                listState.scrollToItem(0)
                                loadPage(reset = true)
                            } catch (e: Exception) { error = e.message ?: "Post failed." }
                            finally { sending = false }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DiscoveryAccent)
                ) { Text(if (sending) "Publishing…" else "Publish post") }
            },
            dismissButton = {
                TextButton(onClick = { composerOpen = false }, enabled = !sending) { Text("Cancel") }
            }
        )
    }

    if (replyTarget != null) {
        AlertDialog(
            onDismissRequest = { if (!replying) replyTarget = null },
            title = { Text("Write a reply") },
            shape = RoundedCornerShape(0.dp),
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(replyTarget?.optString("body").orEmpty(), color = DiscoveryMuted, fontSize = 12.sp, maxLines = 3)
                    OutlinedTextField(value = replyDraft, onValueChange = { replyDraft = it.take(2000) },
                        placeholder = { Text("Write a reply…") }, minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(enabled = replyDraft.isNotBlank() && !replying, onClick = {
                    val target = replyTarget ?: return@Button
                    scope.launch {
                        replying = true
                        try {
                            castDooSocialCall(context, JSONObject().put("action", "discovery_reply")
                                .put("post_id", target.optString("id")).put("body", replyDraft.trim()))
                            val index = posts.indexOfFirst { it.optString("id") == target.optString("id") }
                            if (index >= 0) posts[index] = JSONObject(posts[index].toString())
                                .put("reply_count", posts[index].optInt("reply_count") + 1)
                            replyTarget = null
                        } catch (e: Exception) { error = e.message ?: "Reply failed." }
                        finally { replying = false }
                    }
                }, colors = ButtonDefaults.buttonColors(containerColor = DiscoveryAccent)) { Text(if (replying) "Sending…" else "Reply") }
            },
            dismissButton = { TextButton(onClick = { replyTarget = null }, enabled = !replying) { Text("Cancel") } }
        )
    }
}
