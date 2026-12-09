package app.streamforge.ui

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.google.firebase.firestore.FirebaseFirestore

@Composable
fun CastDooPublicCreatorProfile(profileId: String, onBack: () -> Unit) {
    var loading by remember(profileId) { mutableStateOf(true) }
    var name by remember(profileId) { mutableStateOf("Creator") }
    var avatar by remember(profileId) { mutableStateOf("") }
    var resolvedId by remember(profileId) { mutableStateOf(profileId) }
    var error by remember(profileId) { mutableStateOf("") }

    LaunchedEffect(profileId) {
        loading = true
        error = ""
        FirebaseFirestore.getInstance().collection("users")
            .whereEqualTo("publicId", profileId)
            .limit(1)
            .get()
            .addOnSuccessListener { result ->
                val doc = result.documents.firstOrNull()
                if (doc == null) {
                    error = "This creator profile could not be found."
                } else {
                    name = doc.getString("displayName")?.takeIf { it.isNotBlank() } ?: "CastDoo creator"
                    avatar = doc.getString("photoUrl") ?: doc.getString("avatarUrl").orEmpty()
                    resolvedId = doc.getString("publicId") ?: profileId
                }
                loading = false
            }
            .addOnFailureListener { e ->
                error = e.localizedMessage ?: "Could not load this creator profile."
                loading = false
            }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Creator profile", color = CastDooPalette.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Back") }
        }
        Surface(
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(24.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(92.dp).clip(CircleShape).background(CastDooPalette.LavenderTint), contentAlignment = Alignment.Center) {
                    if (avatar.isNotBlank()) AsyncImage(avatar, contentDescription = "Creator avatar", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                    else Icon(Icons.Outlined.Person, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.size(42.dp))
                }
                Text(name, color = CastDooPalette.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text("CastDoo creator", color = CastDooPalette.Muted, fontSize = 12.sp)
                Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(50.dp)) {
                    Text("CastDoo ID  $resolvedId", Modifier.padding(horizontal = 13.dp, vertical = 7.dp), color = CastDooPalette.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                if (loading) CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                if (error.isNotBlank()) Text(error, color = CastDooPalette.Danger, fontSize = 12.sp)
            }
        }
        Text("Public creator profile", color = CastDooPalette.Muted, fontSize = 12.sp)
    }
}
