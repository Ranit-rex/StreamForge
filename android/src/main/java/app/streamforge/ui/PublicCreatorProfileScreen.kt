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

@Composable
fun CastDooCreatorSearchScreen(onBack: () -> Unit, onOpenCreatorProfile: (String) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<SocialProfile>()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    LaunchedEffect(query) {
        val term = query.trim()
        if (term.length < 2) {
            results = emptyList()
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
            Text("Find people on CastDoo", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text("Search by CastDoo ID, display name or username.", color = CastDooPalette.Muted, fontSize = 13.sp)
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
                                Text(person.displayName, color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("@" + person.username.ifBlank { person.publicId }, color = CastDooPalette.Muted, fontSize = 12.sp, maxLines = 1)
                                Text("CastDoo ID · " + person.publicId, color = CastDooPalette.Muted, fontSize = 11.sp)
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
    var friends by remember(profileId) { mutableIntStateOf(-1) }
    var bio by remember(profileId) { mutableStateOf("") }
    var error by remember(profileId) { mutableStateOf("") }
    var feedback by remember(profileId) { mutableStateOf("") }
    var sending by remember(profileId) { mutableStateOf(false) }
    var tab by remember(profileId) { mutableStateOf("Posts") }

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
                friends = result.optInt("friendsCount", -1)
                bio = result.optString("bio")
            }
        } catch (e: Exception) {
            error = e.localizedMessage ?: "Could not load this creator profile."
        } finally {
            loading = false
        }
    }

    val scope = rememberCoroutineScope()
    val alreadyFriend = CastDooChatBridge.friends.any { it.id == socialProfileId && socialProfileId.isNotBlank() }
    val ringBrush = Brush.sweepGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink, CastDooPalette.GlowLilac, CastDooPalette.Accent))
    val banner = profileBanners.firstOrNull { it.id == bannerId } ?: profileBanners.firstOrNull() ?: return
    val customAvatar = profileAvatars.firstOrNull { it.id == avatarId }
    val safeAvatarUrl = remember(avatar) {
        runCatching {
            Uri.parse(avatar).takeIf { it.scheme.equals("https", true) && !it.host.isNullOrBlank() }?.toString()
        }.getOrNull()
    }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "Back to search", tint = CastDooPalette.Text)
            }
            Text("Creator profile", Modifier.weight(1f), color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            IconButton(onClick = {
                val link = "https://playovia.xyz/castdoo/creator/?id=" + Uri.encode(resolvedId)
                runCatching {
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, name + " on CastDoo")
                        putExtra(Intent.EXTRA_TEXT, "View " + name + "'s creator profile on CastDoo: " + link)
                    }, "Share creator profile"))
                }
            }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Outlined.Share, contentDescription = "Share creator profile", tint = CastDooPalette.Accent)
            }
        }
        Box(Modifier.fillMaxWidth().padding(bottom = 48.dp)) {
            Box(Modifier.fillMaxWidth().height(80.dp).clip(RoundedCornerShape(18.dp))) {
                ProfileBannerArt(banner, Modifier.fillMaxSize())
                Text("@" + username.ifBlank { resolvedId }, Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = 12.dp), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(
                Modifier.align(Alignment.BottomStart).offset(y = 46.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(Modifier.size(96.dp).clip(CircleShape).background(ringBrush).padding(3.dp)) {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(CastDooPalette.LightBackground).padding(3.dp), contentAlignment = Alignment.Center) {
                        when {
                            customAvatar != null -> ProfileAvatarArt(customAvatar, Modifier.fillMaxSize())
                            safeAvatarUrl != null -> AsyncImage(model = safeAvatarUrl, contentDescription = "Creator avatar", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                            else -> Text(name.trim().firstOrNull()?.uppercase() ?: "C", color = CastDooPalette.Accent, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(name.ifBlank { "CastDoo creator" }, color = CastDooPalette.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("@" + username.ifBlank { resolvedId }, color = CastDooPalette.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("CastDoo ID · " + resolvedId, color = CastDooPalette.Muted, fontSize = 11.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            CreatorPublicStat(if (friends >= 0) friends.toString() else "—", "Friends")
            CreatorPublicStat("—", "Posts")
            CreatorPublicStat("—", "Live")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                modifier = Modifier.weight(1f).height(40.dp),
                enabled = !loading && !sending && socialProfileId.isNotBlank() && !alreadyFriend,
                onClick = {
                    sending = true
                    scope.launch {
                        feedback = try {
                            castDooSendFriendRequest(context, socialProfileId)
                            "Friend request sent."
                        } catch (e: Exception) {
                            e.localizedMessage ?: "Could not send the request."
                        }
                        sending = false
                    }
                },
                shape = RoundedCornerShape(50.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
            ) {
                Text(if (alreadyFriend) "Friends" else if (sending) "Sending…" else "Add friend", fontSize = 13.sp)
            }
            OutlinedButton(
                modifier = Modifier.weight(1f).height(40.dp),
                onClick = {
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("CastDoo creator ID", resolvedId))
                    feedback = "Creator ID copied."
                },
                shape = RoundedCornerShape(50.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text("Copy ID", fontSize = 13.sp)
            }
        }
        if (socialProfileId.isNotBlank()) CastDooUserSafetyActions(socialProfileId, name, "creator_profile")
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = CastDooPalette.Accent)
        if (error.isNotBlank()) Text(error, color = CastDooPalette.Danger, fontSize = 12.sp)
        if (feedback.isNotBlank()) Text(feedback, color = CastDooPalette.Accent, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("Posts", "Live", "About").forEach { item ->
                val selected = tab == item
                Column(Modifier.weight(1f).clickable { tab = item }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(item, color = if (selected) CastDooPalette.Accent else CastDooPalette.Muted, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                    Spacer(Modifier.height(5.dp))
                    HorizontalDivider(thickness = 2.dp, color = if (selected) CastDooPalette.Accent else Color.Transparent)
                }
            }
        }
        when (tab) {
            "Posts" -> CreatorPublicEmpty("Posts", "Videos and clips shared by this creator will appear here.")
            "Live" -> CreatorPublicEmpty("Live", "Live streams and replays will appear here.")
            else -> Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("About", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(bio.ifBlank { "Creator on CastDoo" }, color = CastDooPalette.Muted, fontSize = 13.sp)
                Text("Creator ID · " + resolvedId, color = CastDooPalette.Muted, fontSize = 12.sp)
            }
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
