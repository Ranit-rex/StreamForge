package app.streamforge.ui

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import coil.compose.AsyncImage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

/** Name and bio of the signed-in creator, shared between the profile page and the edit page. */
internal object CastDooMyProfile {
    private const val PREFS = "castdoo_my_profile"
    var name by mutableStateOf("")
    var publicId by mutableStateOf("")
    /** Set after a successful rename so the profile page can pick it up. */
    var savedName by mutableStateOf("")
    var bio by mutableStateOf("")
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        bio = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("bio", "").orEmpty()
        loaded = true
    }

    fun saveBio(context: Context, value: String) {
        bio = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("bio", value).apply()
    }
}

internal data class StatItem(val value: String, val label: String, val onClick: (() -> Unit)? = null)

/** One avatar renderer for every creator: their chosen character, else their photo, else their first letter. */
@Composable
internal fun CreatorAvatar(avatarId: String, photoUrl: String?, name: String, modifier: Modifier = Modifier) {
    val art = profileAvatars.firstOrNull { it.id == avatarId }
    val safeUrl = remember(photoUrl) {
        runCatching { Uri.parse(photoUrl.orEmpty()).takeIf { it.scheme.equals("https", true) && !it.host.isNullOrBlank() }?.toString() }.getOrNull()
    }
    Box(modifier.clip(CircleShape).background(CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
        when {
            art != null -> ProfileAvatarArt(art, Modifier.fillMaxSize())
            safeUrl != null -> AsyncImage(model = safeUrl, contentDescription = "Creator photo", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else -> Text(name.trim().firstOrNull()?.uppercase() ?: "C", color = CastDooPalette.Accent, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * The one header every creator profile uses, yours and anyone else's: banner on top, the avatar
 * hanging over its edge, name and handle in the free space on the avatar's right, then the
 * description and the ID line underneath.
 */
@Composable
internal fun CreatorHeader(
    banner: ProfileBanner,
    avatarId: String,
    photoUrl: String?,
    name: String,
    handle: String,
    description: String,
    meta: String,
    modifier: Modifier = Modifier,
    bannerActions: @Composable RowScope.() -> Unit = {}
) {
    val ring = Brush.sweepGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink, CastDooPalette.GlowLilac, CastDooPalette.Accent))
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().padding(bottom = 44.dp)) {
            Box(Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(18.dp))) {
                ProfileBannerArt(banner, Modifier.fillMaxSize())
                Row(
                    Modifier.align(Alignment.TopEnd).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
                    content = bannerActions
                )
            }
            Row(
                Modifier.align(Alignment.BottomStart).offset(y = 44.dp).fillMaxWidth().padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(Modifier.size(84.dp).clip(CircleShape).background(ring).padding(2.5.dp)) {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(CastDooPalette.LightBackground).padding(2.5.dp)) {
                        CreatorAvatar(avatarId, photoUrl, name, Modifier.fillMaxSize())
                    }
                }
                Column(Modifier.weight(1f).padding(bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(name.ifBlank { "CastDoo creator" }, color = CastDooPalette.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("@" + handle, color = CastDooPalette.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (description.isNotBlank()) Text(description, color = CastDooPalette.Text, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
        Text(meta, color = CastDooPalette.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
    }
}

@Composable
internal fun CreatorStatsRow(stats: List<StatItem>) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CastDooPalette.SurfaceRaised).padding(vertical = 7.dp)) {
        stats.forEach { stat ->
            Column(
                Modifier.weight(1f).then(if (stat.onClick != null) Modifier.clickable { stat.onClick.invoke() } else Modifier),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(stat.value, color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(stat.label, color = CastDooPalette.Muted, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

/** Its own page for everything you can change about your profile: name, bio, banner and avatar. */
@Composable
internal fun CastDooProfileEditScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val auth = remember { FirebaseAuth.getInstance() }
    val user = auth.currentUser
    val scope = rememberCoroutineScope()
    remember { CastDooProfileStyle.load(context); CastDooMyProfile.load(context); 0 }
    var name by remember { mutableStateOf(CastDooMyProfile.name.ifBlank { user?.displayName.orEmpty() }) }
    var bio by remember { mutableStateOf(CastDooMyProfile.bio) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val canRename = user != null
    val handle = CastDooSocialCache.myProfile?.username?.takeIf { it.isNotBlank() } ?: CastDooMyProfile.publicId

    fun finish(cleanName: String) {
        CastDooMyProfile.saveBio(context, bio.trim().take(120))
        scope.launch {
            runCatching { castDooSyncProfileStyle(context, CastDooProfileStyle.bannerId, CastDooProfileStyle.avatarId) }
        }
        saving = false
        message = "Profile saved."
        if (cleanName.isNotBlank()) { CastDooMyProfile.name = cleanName; CastDooMyProfile.savedName = cleanName }
    }

    fun save() {
        val clean = name.trim().take(60)
        val current = auth.currentUser
        if (!canRename || current == null || clean.isBlank() || clean == CastDooMyProfile.name) { finish(""); return }
        saving = true
        runCatching {
            FirebaseFirestore.getInstance().collection("users").document(current.uid)
                .update(mapOf("displayName" to clean, "updatedAt" to FieldValue.serverTimestamp()))
        }.onSuccess { task ->
            task.addOnSuccessListener {
                runCatching { current.updateProfile(com.google.firebase.auth.UserProfileChangeRequest.Builder().setDisplayName(clean).build()) }
                finish(clean)
            }.addOnFailureListener { error ->
                saving = false
                message = error.localizedMessage ?: "Could not save your name."
            }
        }.onFailure { error ->
            saving = false
            message = error.localizedMessage ?: "Could not save your name."
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(CastDooPalette.SurfaceRaised).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Text("‹", color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            Text("Edit profile", Modifier.weight(1f), color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            TextButton(enabled = !saving, onClick = { save() }) { Text(if (saving) "Saving…" else "Save", fontWeight = FontWeight.Bold) }
        }
        // Live preview of exactly what others will see
        CreatorHeader(
            banner = CastDooProfileStyle.banner, avatarId = CastDooProfileStyle.avatarId, photoUrl = user?.photoUrl?.toString(),
            name = name, handle = handle.ifBlank { "you" }, description = bio, meta = "Preview of your public profile"
        )
        OutlinedTextField(
            value = name, onValueChange = { name = it.take(60) }, enabled = canRename, singleLine = true,
            label = { Text("Display name") }, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            supportingText = { if (!canRename) Text("Name changes are not available for this sign-in type yet.") }
        )
        OutlinedTextField(
            value = bio, onValueChange = { bio = it.take(120) }, label = { Text("Bio") }, modifier = Modifier.fillMaxWidth(),
            maxLines = 3, supportingText = { Text("${bio.length}/120. Shown on your profile on this phone.") }
        )
        Text("Banner and avatar", color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
        CastDooStylePicker()
        if (message.isNotBlank()) Text(message, color = CastDooPalette.Accent, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
    }
}
