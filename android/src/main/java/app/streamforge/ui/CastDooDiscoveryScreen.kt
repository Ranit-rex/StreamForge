package app.streamforge.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.ModeComment
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun CastDooDiscoveryScreen(onOpenCreator: (String) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val posts = remember { mutableStateListOf<JSONObject>() }
    var draft by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<JSONObject?>(null) }
    var replyDraft by remember { mutableStateOf("") }
    var replying by remember { mutableStateOf(false) }

    suspend fun loadFeed() {
        loading = true
        try {
            val result = castDooSocialCall(context, JSONObject().put("action", "discovery_feed"))
            posts.clear()
            val array = result.optJSONArray("posts") ?: JSONArray()
            for (i in 0 until array.length()) array.optJSONObject(i)?.let { posts.add(it) }
            error = ""
        } catch (e: Exception) { error = e.message ?: "Could not load Discovery." }
        finally { loading = false }
    }
    LaunchedEffect(Unit) { loadFeed() }

    Column(Modifier.fillMaxSize().background(Color(0xFFF7F8FC))) {
        Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("Discovery", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color(0xFF151B2B))
                Text("Ideas, updates and conversations", fontSize = 12.sp, color = Color(0xFF778198))
            }
            IconButton(onClick = { scope.launch { loadFeed() } }) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh", tint = Color(0xFF5264D8))
            }
        }
        HorizontalDivider(color = Color(0xFFE8EAF1))
        Column(Modifier.fillMaxWidth().background(Color.White).padding(14.dp)) {
            OutlinedTextField(
                value = draft, onValueChange = { if (it.length <= 2000) draft = it },
                modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5,
                placeholder = { Text("What's happening?") },
                shape = RoundedCornerShape(16.dp)
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${draft.length}/2000", color = Color(0xFF8790A4), fontSize = 11.sp)
                Button(enabled = draft.isNotBlank() && !sending, onClick = {
                    scope.launch {
                        sending = true
                        try {
                            castDooSocialCall(context, JSONObject().put("action", "discovery_create_post").put("body", draft.trim()))
                            draft = ""
                            loadFeed()
                        } catch (e: Exception) { error = e.message ?: "Post failed." }
                        finally { sending = false }
                    }
                }, shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Outlined.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (sending) "Posting…" else "Post")
                }
            }
        }
        if (error.isNotBlank()) Text(error, color = Color(0xFFB42336), fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 18.dp)) {
            if (loading && posts.isEmpty()) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (!loading && posts.isEmpty() && error.isBlank()) item {
                Column(Modifier.fillMaxWidth().padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Your feed starts here", fontWeight = FontWeight.SemiBold, color = Color(0xFF20283A))
                    Text("Share the first update with the CastDoo community.", color = Color(0xFF778198), fontSize = 12.sp)
                }
            }
            items(posts, key = { it.optString("id") }) { post ->
                val author = post.optJSONObject("author") ?: JSONObject()
                val authorName = author.optString("display_name", "CastDoo creator")
                val username = author.optString("username")
                Column(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val avatar = author.optString("avatar_url")
                        if (avatar.isNotBlank()) AsyncImage(model = avatar, contentDescription = null, modifier = Modifier.size(40.dp).clip(CircleShape))
                        else Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0xFFE8EAFE)), contentAlignment = Alignment.Center) {
                            Text(authorName.take(1).uppercase(), color = Color(0xFF5264D8), fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(authorName, fontWeight = FontWeight.SemiBold, color = Color(0xFF182033), fontSize = 14.sp)
                            Text(if (username.isNotBlank()) "@$username" else "CastDoo", color = Color(0xFF8790A4), fontSize = 11.sp)
                        }
                        TextButton(onClick = { onOpenCreator(author.optString("public_id")) }) { Text("Profile", fontSize = 11.sp) }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(post.optString("body"), color = Color(0xFF252D40), fontSize = 14.sp, lineHeight = 21.sp)
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val liked = post.optBoolean("liked_by_me")
                        TextButton(onClick = {
                            scope.launch {
                                try {
                                    val action = if (liked) "discovery_unlike" else "discovery_like"
                                    val result = castDooSocialCall(context, JSONObject().put("action", action).put("post_id", post.optString("id")))
                                    post.put("liked_by_me", !liked).put("like_count", result.optInt("like_count"))
                                } catch (e: Exception) { error = e.message ?: "Like failed." }
                            }
                        }) {
                            Icon(if (liked) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, contentDescription = "Like",
                                tint = if (liked) Color(0xFFE34D75) else Color(0xFF778198), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp)); Text(post.optInt("like_count").toString(), fontSize = 12.sp)
                        }
                        TextButton(onClick = { replyTarget = post; replyDraft = "" }) {
                            Icon(Icons.Outlined.ModeComment, contentDescription = "Reply", tint = Color(0xFF778198), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp)); Text(post.optInt("reply_count").toString(), fontSize = 12.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            scope.launch {
                                try {
                                    castDooSocialCall(context, JSONObject().put("action", "discovery_report_post")
                                        .put("post_id", post.optString("id")).put("reason", "Inappropriate content"))
                                    error = "Post reported for review."
                                } catch (e: Exception) { error = e.message ?: "Report failed." }
                            }
                        }) { Text("Report", color = Color(0xFF9A5362), fontSize = 11.sp) }
                    }
                }
                HorizontalDivider(color = Color(0xFFE8EAF1), thickness = 1.dp)
            }
        }
    }

    if (replyTarget != null) {
        AlertDialog(
            onDismissRequest = { if (!replying) replyTarget = null },
            title = { Text("Reply to post") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(replyTarget?.optString("body").orEmpty(), color = Color(0xFF778198), fontSize = 12.sp, maxLines = 3)
                    OutlinedTextField(value = replyDraft, onValueChange = { if (it.length <= 2000) replyDraft = it },
                        placeholder = { Text("Write a reply…") }, minLines = 2, maxLines = 4)
                }
            },
            confirmButton = {
                TextButton(enabled = replyDraft.isNotBlank() && !replying, onClick = {
                    val target = replyTarget ?: return@TextButton
                    scope.launch {
                        replying = true
                        try {
                            castDooSocialCall(context, JSONObject().put("action", "discovery_reply")
                                .put("post_id", target.optString("id")).put("body", replyDraft.trim()))
                            target.put("reply_count", target.optInt("reply_count") + 1)
                            replyTarget = null
                        } catch (e: Exception) { error = e.message ?: "Reply failed." }
                        finally { replying = false }
                    }
                }) { Text(if (replying) "Sending…" else "Reply") }
            },
            dismissButton = { TextButton(onClick = { replyTarget = null }) { Text("Cancel") } }
        )
    }
}
