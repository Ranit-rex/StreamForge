package app.streamforge.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Share
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.horizontalScroll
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
                java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault()).format(it)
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

    var tab by remember { mutableStateOf(ProfileTab.Activity) }
    var showConnections by remember { mutableStateOf(false) }
    var showStyle by remember { mutableStateOf(false) }
    remember { CastDooProfileStyle.load(context); 0 }
    val styleBanner = CastDooProfileStyle.banner
    val styleIcon = CastDooProfileStyle.icon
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

    val avatarUrl = user?.photoUrl?.toString() ?: supabaseProfile?.optString("avatar_url")?.takeIf { it.isNotBlank() }
    val streakDays = remember { CastDooDailyStreak.streak(context) }
    val memberSince = createdAt.takeIf { it != "—" }?.takeLast(4) ?: "New"
    val ringBrush = Brush.sweepGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink, CastDooPalette.GlowLilac, CastDooPalette.Accent))
    fun shareProfile() {
        val creatorLink = "https://playovia.xyz/castdoo/creator/?id=${Uri.encode(publicId)}"
        runCatching {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "$displayName on CastDoo")
                putExtra(Intent.EXTRA_TEXT, "View $displayName's creator profile on CastDoo: $creatorLink")
            }, "Share creator profile"))
        }.onFailure { message = "Could not open sharing options." }
    }

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Channel-style banner (YouTube, Discord) with the avatar hanging over its edge
        val planKey = membershipPlan.lowercase()
        val bannerColors = when (planKey) {
            "plus" -> listOf(Color(0xFF1763C6), Color(0xFF8E7CE8))
            "studio" -> listOf(CastDooPalette.AccentPink, Color(0xFF7C6BE0))
            else -> listOf(Color(0xFF3D7BE8), CastDooPalette.AccentPink)
        }
        Box(Modifier.fillMaxWidth()) {
            Box(
                Modifier.fillMaxWidth().height(86.dp).clip(RoundedCornerShape(20.dp))
            ) {
                ProfileBannerArt(styleBanner, Modifier.fillMaxSize())
                Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = .22f)).clickable { onOpenSubscription() }.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Outlined.WorkspacePremium, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                        Text(membershipPlan.replaceFirstChar { it.uppercase() }, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(Modifier.size(30.dp).clip(CircleShape).background(Color.White.copy(alpha = .22f)).clickable { shareProfile() }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Share, contentDescription = "Share profile", tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                }
            }
            Box(Modifier.align(Alignment.BottomStart).offset(x = 14.dp, y = 34.dp).size(84.dp).clip(CircleShape).background(CastDooPalette.LightBackground).padding(3.dp)) {
                Box(Modifier.fillMaxSize().clip(CircleShape).background(ringBrush).padding(2.5.dp)) {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(ProfileCardAlt), contentAlignment = Alignment.Center) {
                        if (!avatarUrl.isNullOrBlank()) AsyncImage(model = avatarUrl, contentDescription = "Your creator photo", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                        else Icon(styleIcon.icon, contentDescription = styleIcon.name, tint = styleIcon.color, modifier = Modifier.size(38.dp))
                    }
                }
                // Online dot, Discord style
                Box(Modifier.align(Alignment.BottomEnd).size(20.dp).clip(CircleShape).background(CastDooPalette.LightBackground).padding(3.dp)) {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0xFF2FA878)))
                }
            }
        }
        Spacer(Modifier.height(30.dp))
        // Name, handle and badges
        Column(Modifier.padding(horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(displayName.ifBlank { "CastDoo User" }, color = CastDooPalette.Text, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            Text("@$publicId  ·  joined $memberSince", color = ProfileMuted, fontSize = 12.sp, maxLines = 1)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ProfileBadge(if (planKey == "free") "Creator" else "${membershipPlan.replaceFirstChar { it.uppercase() }} member", styleBanner.colors.first())
                if (streakDays > 0) ProfileBadge("$streakDays day streak", Color(0xFFE8754A))
                ProfileBadge("Level ${CastDooActivity.level(CastDooActivity.xp(context))}", CastDooPalette.AccentPink)
            }
        }
        // Instagram-style counts. All real data; each opens the connections screen.
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ProfileCardAlt).padding(vertical = 10.dp)) {
            CreatorStat("${CastDooChatBridge.friends.size}", "Friends", Modifier.weight(1f).clickable { showConnections = true })
            CreatorStat("${CastDooSocialCache.incomingCount}", "Requests", Modifier.weight(1f).clickable { showConnections = true })
            CreatorStat("${CastDooSocialCache.outgoingCount}", "Sent", Modifier.weight(1f).clickable { showConnections = true })
            CreatorStat("$streakDays", "Day streak", Modifier.weight(1f))
        }
        // Actions
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(
                Modifier.weight(1.4f).height(38.dp).clip(RoundedCornerShape(50)).background(Brush.linearGradient(styleBanner.colors))
                    .clickable { editName = displayName; showEdit = true },
                contentAlignment = Alignment.Center
            ) { Text("Edit profile", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            ProfileActionButton("Share", Modifier.weight(1f)) { shareProfile() }
            ProfileActionButton("Style", Modifier.weight(1f)) { showStyle = true }
        }
        // Friends as story circles
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.clickable { showConnections = true }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.size(50.dp).clip(CircleShape).background(ProfileCardAlt), contentAlignment = Alignment.Center) {
                    Text("+", color = ProfileBlue, fontSize = 24.sp, fontWeight = FontWeight.Light)
                }
                Text("Add", color = CastDooPalette.Text, fontSize = 10.sp)
            }
            CastDooChatBridge.friends.take(15).forEach { friend ->
                Column(Modifier.width(54.dp).clickable { showConnections = true }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.size(50.dp).clip(CircleShape).background(ringBrush).padding(2.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.fillMaxSize().clip(CircleShape).background(CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
                            Text(friend.name.trim().firstOrNull()?.uppercase() ?: "?", color = CastDooPalette.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text(friend.name, color = CastDooPalette.Text, fontSize = 10.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = ProfileBlue)
        ProfileTabs(selected = tab, onSelect = { tab = it })
        when (tab) {
            ProfileTab.Activity -> CastDooActivityTab()
            ProfileTab.About -> {
                ProfileGroup("About") {
                    ProfileRow(Icons.Outlined.Person, CastDooPalette.BlueTint, "Creator ID", "@$publicId. Tap to copy") {
                        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        manager?.setPrimaryClip(android.content.ClipData.newPlainText("CastDoo ID", publicId))
                        message = "Creator ID copied."
                    }
                    ProfileDivider()
                    ProfileRow(Icons.Outlined.WorkspacePremium, CastDooPalette.LavenderTint, "Membership", "${membershipPlan.replaceFirstChar { it.uppercase() }} plan") { onOpenSubscription() }
                    ProfileDivider()
                    ProfileRow(Icons.Outlined.HelpOutline, CastDooPalette.MintTint, "Creator help", "Guides and support") { onOpenHelp() }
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

    if (showStyle) CastDooProfileStyleDialog(membershipPlan) { showStyle = false }
    if (showConnections) androidx.compose.ui.window.Dialog(
        onDismissRequest = { showConnections = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(color = CastDooPalette.LightBackground, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Friends and requests", Modifier.weight(1f), color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    TextButton(onClick = { showConnections = false }) { Text("Close") }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { CastDooFriendsSection() }
            }
        }
    }
}

@Composable
private fun ProfileBadge(label: String, color: Color) {
    Text(
        label, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = .13f)).padding(horizontal = 9.dp, vertical = 4.dp)
    )
}

@Composable
private fun ProfileActionButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(38.dp).clip(RoundedCornerShape(50)).background(ProfileCardAlt).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

private enum class ProfileTab(val label: String, val icon: ImageVector) {
    Activity("Activity", Icons.Outlined.Groups),
    About("About", Icons.Outlined.Person)
}

@Composable
private fun CreatorStat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(value, color = CastDooPalette.Text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        Text(label, color = ProfileMuted, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun ProfileTabs(selected: ProfileTab, onSelect: (ProfileTab) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            ProfileTab.values().forEach { item ->
                val active = item == selected
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                        .clickable { onSelect(item) }
                        .padding(vertical = 9.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(item.icon, contentDescription = item.label, tint = if (active) ProfileBlue else ProfileMuted, modifier = Modifier.size(20.dp))
                    Text(item.label, color = if (active) CastDooPalette.Text else ProfileMuted, fontSize = 11.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
                    Box(Modifier.fillMaxWidth().height(2.dp).background(if (active) ProfileBlue else Color.Transparent))
                }
            }
        }
        HorizontalDivider(color = CastDooPalette.Rule, thickness = 1.dp)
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
            .clickable(onClick = onClick)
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
