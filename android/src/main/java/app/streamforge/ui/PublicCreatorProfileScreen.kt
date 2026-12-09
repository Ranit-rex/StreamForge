package app.streamforge.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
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

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Creator", color = CastDooPalette.Text, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Text("CastDoo creator profile", color = CastDooPalette.Muted, fontSize = 12.sp)
            }
            TextButton(onClick = onBack) { Text("Back") }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Box(
                Modifier.size(96.dp).clip(CircleShape).background(CastDooPalette.LavenderTint).padding(3.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.fillMaxSize().clip(CircleShape).background(CastDooPalette.SurfaceRaised), contentAlignment = Alignment.Center) {
                    if (avatar.isNotBlank()) AsyncImage(model = avatar, contentDescription = "$name's creator photo", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                    else Icon(Icons.Outlined.Person, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.size(42.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(name, color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                Text("@${username.ifBlank { resolvedId }}", color = CastDooPalette.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("Creator on CastDoo", color = CastDooPalette.Muted, fontSize = 12.sp)
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = CastDooPalette.Accent)
        if (error.isNotBlank()) {
            Surface(color = CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Text(error, Modifier.padding(14.dp), color = CastDooPalette.Danger, fontSize = 12.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val link = "https://playovia.xyz/castdoo/creator/?id=${Uri.encode(resolvedId)}"
                    runCatching {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "$name on CastDoo")
                            putExtra(Intent.EXTRA_TEXT, "View $name's creator profile on CastDoo: $link")
                        }, "Share creator profile"))
                    }
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
            ) { Text("Share profile") }
            OutlinedButton(
                onClick = {
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("CastDoo creator ID", resolvedId))
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
            ) { Text("Copy ID") }
        }
    }
}
