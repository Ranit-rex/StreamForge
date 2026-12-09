package app.streamforge.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONObject
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.outlined.HelpOutline

private val ProfileBg = CastDooPalette.LightBackground
private val ProfileCard = CastDooPalette.Surface
private val ProfileCardAlt = CastDooPalette.SurfaceRaised
private val ProfileBlue = CastDooPalette.Accent
private val ProfileGreen = CastDooPalette.Success
private val ProfileMuted = CastDooPalette.Muted

private const val CASTDOO_PRIVACY_URL = "https://playovia.xyz/castdoo-privacy.html"
private const val CASTDOO_TERMS_URL = "https://playovia.xyz/castdoo-terms.html"
private const val CASTDOO_CHILD_SAFETY_URL = "https://playovia.xyz/castdoo-child-safety.html"
private const val CASTDOO_ACCOUNT_DELETION_URL = "https://playovia.xyz/castdoo-account-deletion.html"

@Composable
fun CastDooCreatorProfileScreen(onOpenSettings: () -> Unit = {}, onOpenSubscription: () -> Unit = {}, onOpenHelp: () -> Unit = {}) {
    val context = LocalContext.current
    val auth = remember { FirebaseAuth.getInstance() }
    val user = auth.currentUser
    val activeProvider = context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
        .getString("active_provider", "").orEmpty()
    val storedSupabaseProfile = remember { readCastDooSupabaseProfile(context) }
    val supabaseProfile = if (activeProvider == "supabase" || (activeProvider.isBlank() && user == null)) storedSupabaseProfile else null
    val isSupabaseAccount = user == null && supabaseProfile != null
    val supabaseName = supabaseProfile?.optString("display_name")?.takeIf { !it.isNullOrBlank() }
        ?: supabaseProfile?.optString("displayName")?.takeIf { !it.isNullOrBlank() }
        ?: supabaseProfile?.optString("username")?.takeIf { !it.isNullOrBlank() }
    val supabasePublicId = supabaseProfile?.optString("public_id")?.takeIf { !it.isNullOrBlank() }
        ?: supabaseProfile?.optString("publicId")?.takeIf { !it.isNullOrBlank() }
    var displayName by remember(user?.uid, supabaseProfile?.toString()) {
        mutableStateOf(user?.displayName ?: supabaseName ?: "CastDoo User")
    }
    var publicId by remember(user?.uid, supabaseProfile?.toString()) {
        mutableStateOf(supabasePublicId ?: user?.uid?.take(6)?.uppercase() ?: "Unavailable")
    }
    var accountStatus by remember(user?.uid) { mutableStateOf("Active") }
    var createdAt by remember(user?.uid, supabaseProfile?.toString()) {
        mutableStateOf(
            user?.metadata?.creationTimestamp?.let {
                java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(it))
            } ?: supabaseProfile?.optString("created_at")?.takeIf { it.isNotBlank() }?.let {
                runCatching {
                    val instant = java.time.Instant.parse(it)
                    java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date.from(instant))
                }.getOrNull()
            } ?: "—"
        )
    }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var showEdit by remember { mutableStateOf(false) }
    var editName by remember { mutableStateOf("") }
    var showSignOut by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val membershipPrefs = remember(context) { context.getSharedPreferences("castdoo_demo_subscription", Context.MODE_PRIVATE) }
    var membershipPlan by remember { mutableStateOf(membershipPrefs.getString("active_plan", "free") ?: "free") }
    var recordingCount by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        membershipPlan = membershipPrefs.getString("active_plan", "free") ?: "free"
        recordingCount = withContext(Dispatchers.IO) {
            val directory = context.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES)
            directory?.listFiles()?.count { it.isFile && it.extension.equals("mp4", true) } ?: 0
        }
    }

    fun openWebsite(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { message = "Could not open the website. Please try again." }
    }

    LaunchedEffect(user?.uid, supabaseProfile?.toString()) {
        if (user == null) {
            loading = false
            displayName = supabaseName ?: "CastDoo User"
            publicId = supabasePublicId ?: "Unavailable"
            return@LaunchedEffect
        }
        val uid = user.uid
        loading = true
        runCatching { FirebaseFirestore.getInstance().collection("users").document(uid).get() }
            .onSuccess { task ->
                task.addOnSuccessListener { doc ->
                    displayName = doc.getString("displayName")?.takeIf { it.isNotBlank() } ?: auth.currentUser?.displayName ?: "CastDoo User"
                    publicId = doc.getString("publicId")?.takeIf { it.isNotBlank() } ?: uid.take(6).uppercase()
                    accountStatus = doc.getString("accountStatus")?.replaceFirstChar { it.uppercase() } ?: "Active"
                    createdAt = doc.getTimestamp("createdAt")?.toDate()?.let {
                        java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault()).format(it)
                    } ?: createdAt
                    loading = false
                }.addOnFailureListener { error ->
                    loading = false
                    message = error.localizedMessage ?: "Showing basic account details."
                }
            }
            .onFailure { error ->
                loading = false
                message = error.localizedMessage ?: "Showing basic account details."
            }
    }

    if (showEdit) AlertDialog(
        onDismissRequest = { if (!saving) showEdit = false },
        title = { Text("Edit profile name") },
        text = {
            OutlinedTextField(
                value = editName, onValueChange = { editName = it.take(60) },
                singleLine = true, label = { Text("Display name") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
            )
        },
        confirmButton = {
            TextButton(enabled = !saving && editName.trim().isNotEmpty(), onClick = {
                val current = auth.currentUser
                if (current == null) {
                    message = "Please sign in again."
                    showEdit = false
                } else {
                    saving = true
                    val clean = editName.trim().take(60)
                    runCatching {
                        FirebaseFirestore.getInstance().collection("users").document(current.uid)
                            .update(mapOf("displayName" to clean, "updatedAt" to FieldValue.serverTimestamp()))
                    }.onSuccess { task ->
                        task.addOnSuccessListener {
                            runCatching {
                                current.updateProfile(com.google.firebase.auth.UserProfileChangeRequest.Builder().setDisplayName(clean).build())
                            }
                            displayName = clean
                            saving = false
                            showEdit = false
                            message = "Profile updated successfully."
                        }.addOnFailureListener { error ->
                            saving = false
                            message = error.localizedMessage ?: "Profile update failed."
                        }
                    }.onFailure { error ->
                        saving = false
                        message = error.localizedMessage ?: "Profile update failed."
                    }
                }
            }) { Text(if (saving) "Saving…" else "Save") }
        },
        dismissButton = { TextButton(onClick = { showEdit = false }) { Text("Cancel") } }
    )

    if (showSignOut) AlertDialog(
        onDismissRequest = { showSignOut = false },
        title = { Text("Sign out of CastDoo?") },
        text = { Text("Your profile and settings stay saved. You can sign in again whenever you are ready.") },
        confirmButton = {
            TextButton(onClick = {
                showSignOut = false
                clearCastDooSupabaseSession(context)
                auth.signOut()
            }) { Text("Sign out", color = CastDooPalette.Danger) }
        },
        dismissButton = { TextButton(onClick = { showSignOut = false }) { Text("Cancel") } }
    )

    var tab by remember { mutableStateOf(ProfileTab.Profile) }
    val refresh: () -> Unit = {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            val latest = readCastDooSupabaseProfile(context)
            displayName = latest?.optString("display_name")?.takeIf { it.isNotBlank() }
                ?: latest?.optString("displayName")?.takeIf { it.isNotBlank() }
                ?: latest?.optString("username")?.takeIf { it.isNotBlank() } ?: "CastDoo User"
            publicId = latest?.optString("public_id")?.takeIf { it.isNotBlank() }
                ?: latest?.optString("publicId")?.takeIf { it.isNotBlank() } ?: "Unavailable"
        } else {
            loading = true
            FirebaseFirestore.getInstance().collection("users").document(uid).get()
                .addOnSuccessListener { doc ->
                    displayName = doc.getString("displayName")?.takeIf { it.isNotBlank() } ?: auth.currentUser?.displayName ?: "CastDoo User"
                    publicId = doc.getString("publicId")?.takeIf { it.isNotBlank() } ?: uid.take(6).uppercase()
                    accountStatus = doc.getString("accountStatus")?.replaceFirstChar { it.uppercase() } ?: "Active"
                    loading = false
                }
                .addOnFailureListener { error -> loading = false; message = error.localizedMessage ?: "Refresh failed." }
        }
    }

    // The parent app owns scrolling, so this column does not scroll on its own.
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("Creator profile", color = CastDooPalette.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text("Share your creator identity", color = ProfileMuted, fontSize = 11.sp)
            }
            Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(50.dp), modifier = Modifier.castDooPress(cue = CastDooCue.Select) { onOpenSubscription() }) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Outlined.WorkspacePremium, contentDescription = null, tint = ProfileBlue, modifier = Modifier.size(14.dp))
                    Text(membershipPlan.replaceFirstChar { it.uppercase() }, color = ProfileBlue, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Surface(color = ProfileCard, shape = RoundedCornerShape(22.dp), border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth().castDooEntrance(0)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(66.dp).background(ProfileCardAlt, RoundedCornerShape(22.dp)).padding(2.dp)) {
                        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).background(ProfileCardAlt), contentAlignment = Alignment.Center) {
                            val avatarUrl = user?.photoUrl?.toString() ?: supabaseProfile?.optString("avatar_url")?.takeIf { it.isNotBlank() }
                            if (!avatarUrl.isNullOrBlank()) AsyncImage(model = avatarUrl, contentDescription = "Your profile photo", modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)), contentScale = ContentScale.Crop)
                            else Text(displayName.trim().firstOrNull()?.uppercase() ?: "C", color = ProfileBlue, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(displayName.ifBlank { "CastDoo User" }, color = CastDooPalette.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text("CastDoo creator", color = ProfileMuted, fontSize = 12.sp)
                        Text("ID  $publicId", color = ProfileBlue, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    TextButton(onClick = { editName = displayName; showEdit = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text("Edit", fontSize = 12.sp) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CreatorStat(value = "${CastDooChatBridge.friends.size}", label = "Friends", modifier = Modifier.weight(1f))
                    CreatorStat(value = "$recordingCount", label = "Recordings", modifier = Modifier.weight(1f))
                    CreatorStat(value = createdAt.takeIf { it != "—" } ?: "New", label = "Member", modifier = Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text("CastDoo ID", color = ProfileMuted, fontSize = 10.sp)
                            Text(publicId, color = CastDooPalette.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                        }
                    }
                    Surface(color = CastDooPalette.Ink, shape = RoundedCornerShape(12.dp), modifier = Modifier.castDooPress(cue = CastDooCue.Success) {
                        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        manager?.setPrimaryClip(android.content.ClipData.newPlainText("CastDoo ID", publicId))
                        message = "ID copied."
                    }) { Text("Copy ID", Modifier.padding(horizontal = 12.dp, vertical = 9.dp), color = CastDooPalette.LightSurface, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val creatorLink = "castdoo://studio/creator/${Uri.encode(publicId)}"
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "$displayName on CastDoo")
                                    putExtra(Intent.EXTRA_TEXT, "View $displayName's creator profile on CastDoo: $creatorLink")
                                }, "Share creator profile"))
                            }.onFailure { message = "Could not open sharing options." }
                        },
                        modifier = Modifier.weight(1f).height(42.dp),
                        shape = RoundedCornerShape(13.dp)
                    ) { Text("Share profile", fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = {
                            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                            manager?.setPrimaryClip(android.content.ClipData.newPlainText("Creator profile link", creatorLink))
                            message = "Creator link copied."
                        },
                        modifier = Modifier.weight(1f).height(42.dp),
                        shape = RoundedCornerShape(13.dp)
                    ) { Text("Copy link", fontSize = 12.sp) }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = ProfileBlue)
            }
        }
        ProfileTabs(selected = tab, onSelect = { tab = it })
        when (tab) {
            ProfileTab.Profile -> {
                ProfileGroup("Account") {
                    ProfileRow(Icons.Outlined.Person, CastDooPalette.BlueTint, "Display name", displayName.ifBlank { "Add your name" }) { editName = displayName; showEdit = true }
                }
                ProfileGroup("Creator") {
                    ProfileRow(Icons.Outlined.HelpOutline, CastDooPalette.LavenderTint, "Creator help", "Guides and support") { onOpenHelp() }
                }
                ProfileGroup("Legal") {
                    ProfileRow(Icons.Outlined.PrivacyTip, CastDooPalette.MintTint, "Privacy policy", "How CastDoo uses your data") { openWebsite(CASTDOO_PRIVACY_URL) }
                    ProfileDivider()
                    ProfileRow(Icons.Outlined.Description, CastDooPalette.LavenderTint, "Terms and conditions", "The rules for using CastDoo") { openWebsite(CASTDOO_TERMS_URL) }
                    ProfileDivider()
                    ProfileRow(Icons.Outlined.PrivacyTip, CastDooPalette.MintTint, "Child Safety Standards", "Our commitment to preventing child sexual abuse and exploitation") { openWebsite(CASTDOO_CHILD_SAFETY_URL) }
                }
                OutlinedButton(
                    onClick = { showSignOut = true },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(25.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CastDooPalette.Danger)
                ) { Text("Sign out", fontWeight = FontWeight.SemiBold) }
            }
            ProfileTab.Friends -> CastDooFriendsSection()
            ProfileTab.Recordings -> RecordingLibrary()
            ProfileTab.Settings -> {
                var haptics by remember { mutableStateOf(CastDooFeedback.hapticsEnabled) }
                var sounds by remember { mutableStateOf(CastDooFeedback.soundsEnabled) }
                LaunchedEffect(Unit) {
                    CastDooFeedback.init(context)
                    haptics = CastDooFeedback.hapticsEnabled
                    sounds = CastDooFeedback.soundsEnabled
                }
                ProfileGroup("Creator and streaming") {
                    ProfileRow(Icons.Outlined.Tune, CastDooPalette.MintTint, "Advanced stream settings", "Video quality, audio and appearance") { onOpenSettings() }
                }
                ProfileGroup("Your phone") {
                    ProfileRow(Icons.Outlined.Lock, CastDooPalette.LavenderTint, "App permissions", "Camera, microphone, screen and more") {
                        runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))) }
                    }
                    ProfileDivider()
                    ProfileRow(Icons.Outlined.Notifications, CastDooPalette.PinkTint, "Notifications", "Choose what CastDoo can send you") {
                        runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                    }
                }
                ProfileGroup("Touch and sound") {
                    ProfileSwitchRow("Haptic feedback", "Short vibrations when you tap, switch scenes or go live", haptics) {
                        haptics = it
                        CastDooFeedback.setPreferences(context, haptics, sounds)
                        if (it) CastDooFeedback.perform(context, CastDooCue.Toggle)
                    }
                    ProfileDivider()
                    ProfileSwitchRow("Interface sounds", "Soft tones for taps. Always off while you stream or record", sounds) {
                        sounds = it
                        CastDooFeedback.setPreferences(context, haptics, sounds)
                        if (it) CastDooFeedback.perform(context, CastDooCue.Success)
                    }
                }
                ProfileGroup("Account") {
                    ProfileRow(Icons.Outlined.Delete, CastDooPalette.PinkTint, "Request account deletion", "Open the CastDoo deletion request page") {
                        openWebsite(CASTDOO_ACCOUNT_DELETION_URL)
                    }
                }
            }
        }

        if (message.isNotBlank()) {
            val good = message.contains("success", true) || message.contains("copied", true)
            Surface(color = if (good) CastDooPalette.SuccessSurface else CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Text(message, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = if (good) ProfileGreen else CastDooPalette.Text, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

private enum class ProfileTab(val label: String, val icon: ImageVector) {
    Profile("Profile", Icons.Outlined.Person),
    Friends("Friends", Icons.Outlined.Groups),
    Recordings("Recordings", Icons.Outlined.VideoLibrary),
    Settings("Settings", Icons.Outlined.Tune)
}

@Composable
private fun CreatorStat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(13.dp)).background(ProfileCardAlt).padding(horizontal = 8.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(value, color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, color = ProfileMuted, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun ProfileTabs(selected: ProfileTab, onSelect: (ProfileTab) -> Unit) {
    Surface(color = CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ProfileTab.values().forEach { item ->
                val on = item == selected
                val bg by animateColorAsState(if (on) CastDooPalette.LightSurface else Color.Transparent, tween(220), label = "profile-tab")
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(bg)
                        .castDooPress(cue = CastDooCue.Select) { onSelect(item) }
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(item.icon, contentDescription = null, tint = if (on) ProfileBlue else ProfileMuted, modifier = Modifier.size(22.dp))
                    Text(item.label, color = if (on) CastDooPalette.Text else ProfileMuted, fontSize = 12.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun ProfileGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
        Surface(
            color = ProfileCard,
            shape = RoundedCornerShape(22.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
            modifier = Modifier.fillMaxWidth()
        ) { Column(content = content) }
    }
}

@Composable
private fun ProfileDivider() {
    HorizontalDivider(Modifier.padding(start = 72.dp), color = CastDooPalette.Rule)
}

@Composable
private fun ProfileRow(icon: ImageVector, tint: Color, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp)
            .castDooPress(cue = CastDooCue.Select, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Surface(color = tint, shape = RoundedCornerShape(14.dp), modifier = Modifier.size(42.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null, tint = CastDooPalette.Text, modifier = Modifier.size(22.dp)) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = ProfileMuted, fontSize = 13.sp, maxLines = 2)
        }
        Text("›", color = ProfileBlue, fontSize = 24.sp)
    }
}

@Composable
private fun ProfileSwitchRow(title: String, subtitle: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = ProfileMuted, fontSize = 13.sp)
        }
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}
