package app.streamforge.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

@Composable
fun CastDooPublicCreatorProfile(profileId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    var loading by remember(profileId) { mutableStateOf(true) }
    var name by remember(profileId) { mutableStateOf("Creator") }
    var avatar by remember(profileId) { mutableStateOf("") }
    var resolvedId by remember(profileId) { mutableStateOf(profileId) }
    var username by remember(profileId) { mutableStateOf("") }
    var error by remember(profileId) { mutableStateOf("") }

    LaunchedEffect(profileId) {
        loading = true
        error = ""
        try {
            val result = castDooLookupCreatorProfile(context, profileId)
            if (result == null) {
                error = "This creator profile could not be found."
            } else {
                name = result.optString("displayName").ifBlank { "CastDoo creator" }
                avatar = result.optString("photoUrl")
                resolvedId = result.optString("publicId").ifBlank { profileId }
                val handle = result.optString("username")
                if (handle.isNotBlank()) username = handle
            }
        } catch (e: Exception) {
            error = e.localizedMessage ?: "Could not load this creator profile."
        } finally {
            loading = false
        }
    }

    val scope = rememberCoroutineScope()
    var friendNote by remember(profileId) { mutableStateOf("") }
    var sending by remember(profileId) { mutableStateOf(false) }
    val alreadyFriend = CastDooChatBridge.friends.any { it.id == resolvedId || it.id == profileId }
    val ringBrush = Brush.sweepGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink, CastDooPalette.GlowLilac, CastDooPalette.Accent))

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("@${username.ifBlank { resolvedId }}", color = CastDooPalette.Text, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Back") }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Box(Modifier.size(92.dp).clip(CircleShape).background(ringBrush).padding(3.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxSize().clip(CircleShape).background(CastDooPalette.LightBackground).padding(3.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(CastDooPalette.SurfaceRaised), contentAlignment = Alignment.Center) {
                        if (avatar.isNotBlank()) AsyncImage(model = avatar, contentDescription = "$name's creator photo", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                        else Icon(Icons.Outlined.Person, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.size(40.dp))
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, color = CastDooPalette.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                Text("Creator on CastDoo", color = CastDooPalette.Muted, fontSize = 13.sp)
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = CastDooPalette.Accent)
        if (error.isNotBlank()) {
            Surface(color = CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Text(error, Modifier.padding(14.dp), color = CastDooPalette.Danger, fontSize = 12.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(
                Modifier.weight(1.3f).height(36.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (alreadyFriend) CastDooPalette.SurfaceRaised else CastDooPalette.Accent)
                    .clickable(enabled = !alreadyFriend && !sending && resolvedId.isNotBlank()) {
                        sending = true
                        scope.launch {
                            friendNote = try {
                                castDooSendFriendRequest(context, resolvedId)
                                "Friend request sent."
                            } catch (e: Exception) {
                                e.localizedMessage ?: "Could not send the request."
                            }
                            sending = false
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(if (alreadyFriend) "Friends" else if (sending) "Sending" else "Add friend", color = if (alreadyFriend) CastDooPalette.Text else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Box(
                Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(10.dp)).background(CastDooPalette.SurfaceRaised)
                    .clickable {
                        val link = "https://playovia.xyz/castdoo/creator/?id=${Uri.encode(resolvedId)}"
                        runCatching {
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "$name on CastDoo")
                                putExtra(Intent.EXTRA_TEXT, "View $name's creator profile on CastDoo: $link")
                            }, "Share creator profile"))
                        }
                    },
                contentAlignment = Alignment.Center
            ) { Text("Share profile", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            Box(
                Modifier.weight(.7f).height(36.dp).clip(RoundedCornerShape(10.dp)).background(CastDooPalette.SurfaceRaised)
                    .clickable {
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("CastDoo creator ID", resolvedId))
                        friendNote = "Creator ID copied."
                    },
                contentAlignment = Alignment.Center
            ) { Text("Copy ID", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
        }
        if (friendNote.isNotBlank()) Text(friendNote, color = CastDooPalette.Accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
