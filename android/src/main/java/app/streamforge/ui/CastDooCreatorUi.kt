package app.streamforge.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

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
internal fun CreatorAvatar(avatarId: String, photoUrl: String?, name: String, modifier: Modifier = Modifier, shape: androidx.compose.ui.graphics.Shape = CircleShape) {
    val art = profileAvatars.firstOrNull { it.id == avatarId }
    val safeUrl = remember(photoUrl) {
        runCatching { Uri.parse(photoUrl.orEmpty()).takeIf { it.scheme.equals("https", true) && !it.host.isNullOrBlank() }?.toString() }.getOrNull()
    }
    Box(modifier.clip(shape).background(CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
        when {
            art != null -> ProfileAvatarArt(art, Modifier.fillMaxSize(), shape)
            safeUrl != null -> AsyncImage(model = safeUrl, contentDescription = "Creator photo", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else -> Text(name.trim().firstOrNull()?.uppercase() ?: "C", color = CastDooPalette.Accent, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * The one header every creator profile uses, yours and anyone else's. A tall banner, a large
 * avatar hanging over its edge with the name and handle sitting fully below the banner, then the
 * description and a quiet row of small facts.
 */
@Composable
internal fun CreatorHeader(
    banner: ProfileBanner,
    avatarId: String,
    photoUrl: String?,
    name: String,
    handle: String,
    description: String,
    chips: List<String>,
    modifier: Modifier = Modifier,
    bannerActions: @Composable RowScope.() -> Unit = {}
) {
    // The avatar is a rounded square, not a circle: it reads as a channel badge and stands apart from the usual round profile photo
    val ring = Brush.linearGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink))
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().padding(bottom = 48.dp)) {
            Box(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(20.dp))) {
                ProfileBannerArt(banner, Modifier.fillMaxSize())
                Row(
                    Modifier.align(Alignment.TopEnd).padding(7.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
                    content = bannerActions
                )
            }
            Row(
                Modifier.align(Alignment.BottomStart).offset(y = 48.dp).fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(Modifier.size(78.dp).clip(RoundedCornerShape(26.dp)).background(ring).padding(2.5.dp)) {
                    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(23.dp)).background(CastDooPalette.LightBackground).padding(2.5.dp)) {
                        CreatorAvatar(avatarId, photoUrl, name, Modifier.fillMaxSize(), RoundedCornerShape(20.dp))
                    }
                }
                Column(Modifier.weight(1f).padding(bottom = 3.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(name.ifBlank { "CastDoo creator" }, color = CastDooPalette.Text, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("@" + handle, color = CastDooPalette.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (description.isNotBlank()) Text(description, color = CastDooPalette.Text, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 3.dp))
        if (chips.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 2.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            chips.forEach { chip ->
                Text(
                    chip, color = CastDooPalette.Muted, fontSize = 10.5.sp, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(CastDooPalette.LightSurface).padding(horizontal = 9.dp, vertical = 3.dp)
                )
            }
        }
    }
}

/** One tight outlined box, numbers over labels, thin dividers between. */
@Composable
internal fun CreatorStatsRow(stats: List<StatItem>) {
    Row(
        Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(16.dp)).background(CastDooPalette.Surface)
            .border(1.dp, CastDooPalette.Rule, RoundedCornerShape(16.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        stats.forEachIndexed { index, stat ->
            if (index > 0) Box(Modifier.width(1.dp).height(22.dp).background(CastDooPalette.Rule))
            Column(
                Modifier.weight(1f).fillMaxHeight().then(if (stat.onClick != null) Modifier.clickable { stat.onClick.invoke() } else Modifier),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
            ) {
                Text(stat.value, color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Text(stat.label, color = CastDooPalette.Muted, fontSize = 10.5.sp, maxLines = 1)
            }
        }
    }
}

/** The dark pill is the one bold element on a profile; everything else stays light. */
@Composable
internal fun CreatorButton(label: String, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.height(38.dp).clip(RoundedCornerShape(50))
            .background(if (primary) CastDooPalette.Ink.copy(alpha = if (enabled) 1f else .45f) else CastDooPalette.Surface)
            .then(if (primary) Modifier else Modifier.border(1.dp, CastDooPalette.Rule, RoundedCornerShape(50)))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (primary) Color.White else CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

internal data class CreatorTab(val label: String, val icon: ImageVector)

@Composable
internal fun CreatorTabs(tabs: List<CreatorTab>, selected: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            tabs.forEachIndexed { index, item ->
                val active = index == selected
                Column(
                    Modifier.weight(1f).clickable { onSelect(index) }.padding(top = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(item.icon, contentDescription = item.label, tint = if (active) CastDooPalette.Text else CastDooPalette.Muted, modifier = Modifier.size(18.dp))
                    Text(item.label, color = if (active) CastDooPalette.Text else CastDooPalette.Muted, fontSize = 11.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium)
                    Box(Modifier.fillMaxWidth().height(2.dp).background(if (active) CastDooPalette.Text else Color.Transparent))
                }
            }
        }
        HorizontalDivider(color = CastDooPalette.Rule, thickness = 1.dp)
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
    val cached = CastDooSocialCache.myProfile
    var name by remember { mutableStateOf(cached?.displayName?.ifBlank { CastDooMyProfile.name } ?: CastDooMyProfile.name.ifBlank { user?.displayName.orEmpty() }) }
    var username by remember { mutableStateOf(cached?.username.orEmpty()) }
    var bio by remember { mutableStateOf(cached?.bio?.ifBlank { CastDooMyProfile.bio } ?: CastDooMyProfile.bio) }
    var dmEnabled by remember { mutableStateOf(cached?.dmEnabled ?: false) }
    var nameRemaining by remember { mutableIntStateOf(cached?.nameChangesRemaining ?: 2) }
    var bioRemaining by remember { mutableIntStateOf(cached?.bioChangesRemaining ?: 5) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val handle = username.ifBlank { cached?.publicId ?: CastDooMyProfile.publicId }

    fun save() {
        val cleanName = name.trim().take(60)
        val cleanUsername = username.trim().lowercase().take(24)
        val cleanBio = bio.trim().take(120)
        val old = CastDooSocialCache.myProfile
        if (cleanName.isBlank()) { message = "Display name cannot be empty."; return }
        if (cleanUsername.isNotBlank() && !Regex("^[a-zA-Z0-9_.]{3,24}$").matches(cleanUsername)) {
            message = "Username must be 3–24 letters, numbers, dots or underscores."
            return
        }
        val nameChanged = cleanName != old?.displayName
        val usernameChanged = cleanUsername != old?.username.orEmpty()
        val bioChanged = cleanBio != old?.bio.orEmpty()
        val dmChanged = dmEnabled != (old?.dmEnabled ?: false)
        if ((nameChanged || usernameChanged) && nameRemaining <= 0) {
            message = "You have used both name/username changes for this month."; return
        }
        if (bioChanged && bioRemaining <= 0) { message = "You have used all five bio changes for this month."; return }
        saving = true
        message = ""
        scope.launch {
            try {
                if (nameChanged || usernameChanged || bioChanged) {
                    val updated = castDooUpdateProfile(
                        context,
                        if (nameChanged) cleanName else null,
                        if (usernameChanged) cleanUsername else null,
                        if (bioChanged) cleanBio else null
                    )
                    nameRemaining = updated.optInt("name_changes_remaining", nameRemaining)
                    bioRemaining = updated.optInt("bio_changes_remaining", bioRemaining)
                }
                if (dmChanged) {
                    castDooSetDmEnabled(context, dmEnabled)
                    CastDooChatBridge.messageContactsLoaded = false
                    CastDooChatBridge.contacts = emptyList()
                }
                if (nameChanged && user != null &&
                    context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE).getString("active_provider", "") == "google") {
                    runCatching {
                        FirebaseFirestore.getInstance().collection("users").document(user.uid)
                            .update(mapOf("displayName" to cleanName, "updatedAt" to FieldValue.serverTimestamp()))
                    }
                    runCatching {
                        user.updateProfile(com.google.firebase.auth.UserProfileChangeRequest.Builder().setDisplayName(cleanName).build())
                    }
                }
                CastDooMyProfile.name = cleanName
                CastDooMyProfile.savedName = cleanName
                CastDooMyProfile.saveBio(context, cleanBio)
                runCatching { castDooSyncProfileStyle(context, CastDooProfileStyle.bannerId, CastDooProfileStyle.avatarId) }
                castDooLoadSocial(context)
                nameRemaining = CastDooSocialCache.myProfile?.nameChangesRemaining ?: nameRemaining
                bioRemaining = CastDooSocialCache.myProfile?.bioChangesRemaining ?: bioRemaining
                message = "Profile saved and synced for everyone."
            } catch (error: Exception) {
                message = error.localizedMessage ?: "Could not save your profile."
            } finally { saving = false }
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
        CreatorHeader(
            banner = CastDooProfileStyle.banner, avatarId = CastDooProfileStyle.avatarId, photoUrl = user?.photoUrl?.toString(),
            name = name, handle = handle.ifBlank { "you" }, description = bio, chips = listOf("Public creator profile")
        )
        OutlinedTextField(
            value = name, onValueChange = { name = it.take(60) }, singleLine = true,
            label = { Text("Display name") }, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            supportingText = { Text("$nameRemaining of 2 name/username changes left this month") }
        )
        OutlinedTextField(
            value = username, onValueChange = { username = it.filter { c -> c.isLetterOrDigit() || c == '_' || c == '.' }.take(24) },
            singleLine = true, label = { Text("Username") }, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
            supportingText = { Text("@username · Name and username share the same 2-change monthly limit") }
        )
        OutlinedTextField(
            value = bio, onValueChange = { bio = it.take(120) }, label = { Text("Bio") }, modifier = Modifier.fillMaxWidth(),
            maxLines = 3, supportingText = { Text("$bioRemaining of 5 bio changes left this month · ${bio.length}/120") }
        )
        Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Allow direct messages", color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Off by default. People can message you only when you enable this and either account follows the other.", color = CastDooPalette.Muted, fontSize = 11.sp)
                }
                Switch(checked = dmEnabled, onCheckedChange = { dmEnabled = it }, enabled = !saving)
            }
        }
        Text("Banner and avatar", color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
        CastDooStylePicker()
        if (message.isNotBlank()) Text(message, color = if (message.contains("saved", true)) CastDooPalette.Success else CastDooPalette.Accent, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
    }
}
@Composable
internal fun CastDooProfileShareDialog(profileName: String, publicId: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val safeId = publicId.trim().uppercase()
    val webUrl = "https://playovia.xyz/castdoo/creator/?id=" + Uri.encode(safeId)
    val fallbackUrl = Uri.encode("https://play.google.com/store/apps/details?id=com.castdoo.app")
    val launchUrl = "intent://playovia.xyz/castdoo/creator/?id=" + Uri.encode(safeId) +
        "#Intent;scheme=https;package=com.castdoo.app;S.browser_fallback_url=" + fallbackUrl + ";end"
    var qrBitmap by remember(launchUrl) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(launchUrl) {
        qrBitmap = withContext(Dispatchers.Default) {
            runCatching {
                val matrix = QRCodeWriter().encode(launchUrl, BarcodeFormat.QR_CODE, 512, 512)
                Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).apply {
                    for (y in 0 until 512) for (x in 0 until 512) {
                        setPixel(x, y, if (matrix.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                    }
                }
            }.getOrNull()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Share $profileName") },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (qrBitmap != null) {
                    Image(bitmap = qrBitmap!!.asImageBitmap(), contentDescription = "Scan to open CastDoo profile", modifier = Modifier.size(210.dp))
                } else {
                    CircularProgressIndicator(color = CastDooPalette.Accent)
                }
                Text("Scan this QR code to open the profile in CastDoo. If the app is not installed, it opens the Play Store.", color = CastDooPalette.Muted, fontSize = 12.sp)
                Text(webUrl, color = CastDooPalette.Text, fontSize = 10.sp, maxLines = 2)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                runCatching {
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "$profileName on CastDoo")
                        putExtra(Intent.EXTRA_TEXT, "$profileName on CastDoo\\n$launchUrl\\n$webUrl")
                    }, "Share CastDoo profile"))
                }
            }) { Text("Share") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("CastDoo profile link", launchUrl))
                }) { Text("Copy link") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

