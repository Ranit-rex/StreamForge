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
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Sensors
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
fun CastDooCreatorProfileScreen(onOpenSettings: () -> Unit = {}, onOpenSubscription: () -> Unit = {}, onOpenHelp: () -> Unit = {}, onOpenCreatorProfile: (String) -> Unit = {}) {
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

    var tab by remember { mutableStateOf(ProfileTab.Videos) }
    var creatorQuery by remember { mutableStateOf("") }
    var creatorResults by remember { mutableStateOf(emptyList<SocialProfile>()) }
    var creatorSearchBusy by remember { mutableStateOf(false) }
    var creatorSearchMessage by remember { mutableStateOf("") }
    var showConnections by remember { mutableStateOf(false) }
    var showStyle by remember { mutableStateOf(false) }
    remember { CastDooProfileStyle.load(context); 0 }
    val styleBanner = CastDooProfileStyle.banner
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

    // Debounced creator discovery uses the same server-backed search as Add Friend.
    LaunchedEffect(creatorQuery) {
        val term = creatorQuery.trim()
        if (term.length < 2) {
            creatorResults = emptyList()
            creatorSearchBusy = false
            creatorSearchMessage = ""
        } else {
            kotlinx.coroutines.delay(320)
            creatorSearchBusy = true
            creatorSearchMessage = ""
            try {
                creatorResults = castDooSearchCreatorProfiles(context, term)
                if (creatorResults.isEmpty()) creatorSearchMessage = "No creators found. Try an ID, name or @username."
            } catch (error: Exception) {
                creatorResults = emptyList()
                creatorSearchMessage = error.localizedMessage ?: "Creator search is temporarily unavailable."
            } finally {
                creatorSearchBusy = false
            }
        }
    }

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

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val planKey = membershipPlan.lowercase()
        val followers = CastDooChatBridge.friends.size + CastDooSocialCache.incomingCount
        val following = CastDooChatBridge.friends.size + CastDooSocialCache.outgoingCount
        // Larger cover banner with the avatar attached across its lower edge.
        Box(Modifier.fillMaxWidth().padding(bottom = 42.dp)) {
            Box(Modifier.fillMaxWidth().height(128.dp).clip(RoundedCornerShape(20.dp))) {
                ProfileBannerArt(styleBanner, Modifier.fillMaxSize())
                Row(
                    Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(start = 16.dp, end = 10.dp, top = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("@$publicId", Modifier.weight(1f), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Box(Modifier.size(36.dp).clip(CircleShape).background(Color.White.copy(alpha = .24f)).clickable { showStyle = true }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Tune, contentDescription = "Profile style", tint = Color.White, modifier = Modifier.size(19.dp))
                    }
                    Box(Modifier.size(36.dp).clip(CircleShape).background(Color.White.copy(alpha = .24f)).clickable { shareProfile() }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Share, contentDescription = "Share profile", tint = Color.White, modifier = Modifier.size(19.dp))
                    }
                }
            }
            Box(
                Modifier.align(Alignment.BottomStart).offset(y = 42.dp).size(88.dp)
                    .clip(CircleShape).background(ringBrush).padding(3.dp)
            ) {
                Box(Modifier.fillMaxSize().clip(CircleShape).background(CastDooPalette.LightBackground).padding(3.dp)) {
                    CastDooAvatar(avatarUrl, displayName, Modifier.fillMaxSize(), 30)
                }
            }
        }
        // Stats align beside the avatar, keeping the cover and avatar visually connected.
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(100.dp))
            Row(Modifier.weight(1f)) {
                CreatorStat("$followers", "Followers", Modifier.weight(1f).clickable { showConnections = true })
                CreatorStat("$following", "Following", Modifier.weight(1f).clickable { showConnections = true })
                CreatorStat("$streakDays", "Streak", Modifier.weight(1f))
            }
        }
        // Instagram-style creator discovery: live matches become tappable public profiles.
        Surface(
            color = ProfileCard,
            shape = RoundedCornerShape(17.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(Modifier.padding(start = 13.dp, end = 5.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = ProfileMuted, modifier = Modifier.size(20.dp))
                TextField(
                    value = creatorQuery,
                    onValueChange = { creatorQuery = it.take(64) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("Search creators by ID, name or @username", fontSize = 13.sp, color = ProfileMuted) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrect = false),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = ProfileBlue
                    )
                )
                if (creatorQuery.isNotEmpty()) {
                    IconButton(onClick = { creatorQuery = "" }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Clear creator search", tint = ProfileMuted)
                    }
                }
            }
        }
        if (creatorQuery.trim().length >= 2) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Creator recommendations", Modifier.weight(1f), color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                if (creatorSearchBusy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = ProfileBlue)
            }
            if (creatorResults.isNotEmpty()) {
                Surface(color = ProfileCard, shape = RoundedCornerShape(17.dp), border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth()) {
                    Column {
                        creatorResults.take(8).forEachIndexed { index, person ->
                            if (index > 0) HorizontalDivider(color = CastDooPalette.Rule)
                            Row(
                                Modifier.fillMaxWidth().clickable { onOpenCreatorProfile(person.publicId) }.padding(horizontal = 13.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(Modifier.size(44.dp).clip(CircleShape).background(CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
                                    if (person.avatarUrl.startsWith("https://")) {
                                        AsyncImage(person.avatarUrl, contentDescription = "Creator profile photo", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                                    } else Text(person.displayName.firstOrNull()?.uppercase() ?: "C", color = ProfileBlue, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(person.displayName, color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    Text("@${person.username.ifBlank { person.publicId }}  ·  ID ${person.publicId}", color = ProfileMuted, fontSize = 11.sp, maxLines = 1)
                                }
                                Icon(Icons.Outlined.Person, contentDescription = "Open creator profile", tint = ProfileBlue, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            } else if (creatorSearchMessage.isNotBlank()) {
                Text(creatorSearchMessage, color = ProfileMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
        Column(Modifier.padding(horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(displayName.ifBlank { "CastDoo User" }, color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            Text(if (planKey == "free") "CastDoo creator" else "CastDoo creator · ${membershipPlan.replaceFirstChar { it.uppercase() }} member", color = CastDooPalette.Text, fontSize = 13.sp)
            Text("Level ${CastDooActivity.level(CastDooActivity.xp(context))} · joined $memberSince", color = ProfileMuted, fontSize = 12.sp)
        }
        if (CastDooSocialCache.incomingCount > 0) Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CastDooPalette.PinkTint).clickable { showConnections = true }.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${CastDooSocialCache.incomingCount} follow request${if (CastDooSocialCache.incomingCount == 1) "" else "s"}", Modifier.weight(1f), color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text("Review", color = CastDooPalette.AccentPink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        // Instagram's three buttons
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            ProfileActionButton("Edit profile", Modifier.weight(1f)) { editName = displayName; showEdit = true }
            ProfileActionButton("Share profile", Modifier.weight(1f)) { shareProfile() }
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(50)).background(ProfileCardAlt).clickable { showConnections = true }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Groups, contentDescription = "Find people", tint = CastDooPalette.Text, modifier = Modifier.size(20.dp))
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = ProfileBlue)
        ProfileTabs(selected = tab, onSelect = { tab = it })
        when (tab) {
            ProfileTab.Videos -> ProfileComingSoon("Videos", "Clips you share will show up here.", Icons.Outlined.VideoLibrary)
            ProfileTab.Live -> ProfileComingSoon("Live", "Your streams and replays will show up here.", Icons.Outlined.Sensors)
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
                    Text("Followers and following", Modifier.weight(1f), color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    TextButton(onClick = { showConnections = false }) { Text("Close") }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { CastDooFriendsSection() }
            }
        }
    }
}

@Composable
private fun ProfileComingSoon(title: String, hint: String, icon: ImageVector) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) { index ->
                    Box(Modifier.weight(1f).height(118.dp).clip(RoundedCornerShape(12.dp)).background(ProfileCardAlt), contentAlignment = Alignment.Center) {
                        if (it == 0 && index == 1) Icon(icon, contentDescription = null, tint = CastDooPalette.Muted, modifier = Modifier.size(26.dp))
                    }
                }
            }
        }
        Text(title, Modifier.fillMaxWidth().padding(top = 6.dp), color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(hint, Modifier.fillMaxWidth(), color = ProfileMuted, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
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
    Videos("Videos", Icons.Outlined.GridView),
    Live("Live", Icons.Outlined.Sensors),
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
