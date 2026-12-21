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
import kotlinx.coroutines.launch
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
fun CastDooCreatorProfileScreen(onOpenSettings: () -> Unit = {}, onOpenSubscription: () -> Unit = {}, onOpenHelp: () -> Unit = {}, onOpenCreatorProfile: (String) -> Unit = {}, onOpenCreatorSearch: () -> Unit = {}, onOpenEdit: () -> Unit = {}) {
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
        mutableStateOf(user?.displayName?.takeIf { it.isNotBlank() } ?: supabaseName ?: user?.email?.substringBefore("@") ?: "CastDoo User")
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
    var showShareQr by remember { mutableStateOf(false) }
    var editName by remember { mutableStateOf("") }
    var showSignOut by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var membershipPlan by remember(user?.uid) { mutableStateOf("free") }
    var recordingCount by remember { mutableStateOf(0) }
    DisposableEffect(user?.uid) {
        val uid = user?.uid
        if (uid.isNullOrBlank()) {
            membershipPlan = "free"
            onDispose { }
        } else {
            val registration = FirebaseFirestore.getInstance()
                .collection("userSubscriptions")
                .document(uid)
                .addSnapshotListener { snapshot, error ->
                    val expiryMillis = snapshot?.getTimestamp("expiryTime")?.toDate()?.time ?: 0L
                    membershipPlan = if (
                        error == null &&
                        snapshot?.getBoolean("active") == true &&
                        expiryMillis > System.currentTimeMillis()
                    ) "plus" else "free"
                }
            onDispose { registration.remove() }
        }
    }
    LaunchedEffect(Unit) {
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
            displayName = supabaseName ?: supabaseProfile?.optString("full_name")?.takeIf { it.isNotBlank() } ?: supabaseProfile?.optString("email")?.substringBefore("@")?.takeIf { it.isNotBlank() } ?: "CastDoo User"
            publicId = supabasePublicId ?: "Unavailable"
            return@LaunchedEffect
        }
        val uid = user.uid
        loading = true
        runCatching { FirebaseFirestore.getInstance().collection("users").document(uid).get() }
            .onSuccess { task ->
                task.addOnSuccessListener { doc ->
                    displayName = doc.getString("displayName")?.takeIf { it.isNotBlank() } ?: doc.getString("display_name")?.takeIf { it.isNotBlank() } ?: doc.getString("name")?.takeIf { it.isNotBlank() } ?: doc.getString("username")?.takeIf { it.isNotBlank() } ?: auth.currentUser?.displayName?.takeIf { it.isNotBlank() } ?: auth.currentUser?.email?.substringBefore("@") ?: "CastDoo User"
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

    var tab by remember { mutableStateOf(ProfileTab.Posts) }
    val ownDiscoveryPosts = remember(user?.uid, supabaseProfile?.toString()) { mutableStateListOf<JSONObject>() }
    var ownPostsProfileId by remember(user?.uid, supabaseProfile?.toString()) { mutableStateOf("") }
    var ownPostsLoading by remember(user?.uid, supabaseProfile?.toString()) { mutableStateOf(false) }
    var ownPostsError by remember(user?.uid, supabaseProfile?.toString()) { mutableStateOf("") }
    var ownPostsPage by remember(user?.uid, supabaseProfile?.toString()) { mutableIntStateOf(0) }
    var ownPostsHasMore by remember(user?.uid, supabaseProfile?.toString()) { mutableStateOf(false) }
    var selectedOwnPost by remember(user?.uid, supabaseProfile?.toString()) { mutableStateOf<JSONObject?>(null) }
    var showConnections by remember { mutableStateOf(false) }
    var showStyle by remember { mutableStateOf(false) }
    remember { CastDooProfileStyle.load(context); CastDooMyProfile.load(context); 0 }
    val styleBanner = CastDooProfileStyle.banner
    LaunchedEffect(displayName, publicId) { CastDooMyProfile.name = displayName; CastDooMyProfile.publicId = publicId }
    LaunchedEffect(CastDooMyProfile.savedName) { if (CastDooMyProfile.savedName.isNotBlank()) displayName = CastDooMyProfile.savedName }
    LaunchedEffect(user?.uid, supabaseProfile?.toString()) {
        runCatching { castDooSyncProfileStyle(context, CastDooProfileStyle.bannerId, CastDooProfileStyle.avatarId) }
    }

    val refresh: () -> Unit = {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            val latest = readCastDooSupabaseProfile(context)
            displayName = latest?.optString("display_name")?.takeIf { it.isNotBlank() }
                ?: latest?.optString("displayName")?.takeIf { it.isNotBlank() }
                ?: latest?.optString("name")?.takeIf { it.isNotBlank() }
                ?: latest?.optString("username")?.takeIf { it.isNotBlank() }
                ?: auth.currentUser?.email?.substringBefore("@") ?: "CastDoo User"
            publicId = latest?.optString("public_id")?.takeIf { it.isNotBlank() }
                ?: latest?.optString("publicId")?.takeIf { it.isNotBlank() } ?: "Unavailable"
        } else {
            loading = true
            FirebaseFirestore.getInstance().collection("users").document(uid).get()
                .addOnSuccessListener { doc ->
                    displayName = doc.getString("displayName")?.takeIf { it.isNotBlank() } ?: doc.getString("display_name")?.takeIf { it.isNotBlank() } ?: doc.getString("name")?.takeIf { it.isNotBlank() } ?: doc.getString("username")?.takeIf { it.isNotBlank() } ?: auth.currentUser?.displayName?.takeIf { it.isNotBlank() } ?: auth.currentUser?.email?.substringBefore("@") ?: "CastDoo User"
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

    suspend fun loadOwnDiscoveryPosts(reset: Boolean) {
        if (ownPostsLoading) return
        ownPostsLoading = true
        ownPostsError = ""
        try {
            if (reset || ownPostsProfileId.isBlank()) {
                castDooLoadSocial(context)
                ownPostsProfileId = CastDooSocialCache.myProfile?.id.orEmpty()
            }
            if (ownPostsProfileId.isBlank()) throw IllegalStateException("Your CastDoo creator profile is still syncing. Pull to retry.")
            val page = if (reset) 0 else ownPostsPage + 1
            val result = castDooSocialCall(
                context,
                JSONObject().put("action", "discovery_profile_posts")
                    .put("profile_id", ownPostsProfileId)
                    .put("page", page)
            )
            val rows = result.optJSONArray("posts") ?: org.json.JSONArray()
            if (reset) ownDiscoveryPosts.clear()
            val known = ownDiscoveryPosts.mapTo(mutableSetOf()) { it.optString("id") }
            for (i in 0 until rows.length()) rows.optJSONObject(i)?.let { post ->
                if (known.add(post.optString("id"))) ownDiscoveryPosts.add(JSONObject(post.toString()))
            }
            ownPostsPage = page
            ownPostsHasMore = result.optBoolean("has_more")
        } catch (error: Exception) {
            ownPostsError = error.localizedMessage ?: "Could not load your posts."
        } finally {
            ownPostsLoading = false
        }
    }

    LaunchedEffect(user?.uid, supabaseProfile?.toString()) {
        ownDiscoveryPosts.clear()
        ownPostsProfileId = ""
        ownPostsPage = 0
        ownPostsHasMore = false
        loadOwnDiscoveryPosts(reset = true)
    }

    val profileScope = rememberCoroutineScope()

    fun shareProfile() { showShareQr = true }

    Column(Modifier.fillMaxWidth().padding(vertical = 0.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        val planKey = membershipPlan.lowercase()
        val followerCount = CastDooSocialCache.myProfile?.followersCount ?: 0
        val followingCount = CastDooSocialCache.myProfile?.followingCount ?: 0
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Creator profile", Modifier.weight(1f), color = CastDooPalette.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Surface(
                color = ProfileCardAlt,
                shape = CircleShape,
                modifier = Modifier.size(38.dp).clickable(onClick = onOpenCreatorSearch)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Search, contentDescription = "Search creators", tint = ProfileBlue, modifier = Modifier.size(20.dp))
                }
            }
        }
        val handle = CastDooSocialCache.myProfile?.username?.takeIf { it.isNotBlank() } ?: publicId
        CreatorHeader(
            banner = styleBanner, avatarId = CastDooProfileStyle.avatarId, photoUrl = avatarUrl,
            name = displayName, handle = handle,
            description = CastDooSocialCache.myProfile?.bio?.ifBlank { if (planKey == "free") "CastDoo creator" else "CastDoo creator · " + membershipPlan.replaceFirstChar { it.uppercase() } + " member" } ?: CastDooMyProfile.bio,
            chips = listOf("ID " + publicId, "Level " + CastDooActivity.level(CastDooActivity.xp(context)), "Joined " + memberSince)
        ) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(Color.White.copy(alpha = .26f)).clickable { onOpenEdit() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Tune, contentDescription = "Edit and customize profile", tint = Color.White, modifier = Modifier.size(15.dp))
            }
            Box(Modifier.size(28.dp).clip(CircleShape).background(Color.White.copy(alpha = .26f)).clickable { shareProfile() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Share, contentDescription = "Share profile", tint = Color.White, modifier = Modifier.size(15.dp))
            }
        }
        CreatorStatsRow(listOf(
            StatItem("$followerCount", "Followers") { CastDooSocialCache.initialConnectionsTab = "Followers"; showConnections = true },
            StatItem("$followingCount", "Following") { CastDooSocialCache.initialConnectionsTab = "Following"; showConnections = true },
            StatItem("$streakDays", "Streak")
        ))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CreatorButton("Edit profile", Modifier.weight(1.2f), primary = true) { onOpenEdit() }
            CreatorButton("Share profile", Modifier.weight(1f)) { shareProfile() }
            CreatorButton("Connections", Modifier.weight(0.9f)) { CastDooSocialCache.initialConnectionsTab = "Suggested"; showConnections = true }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = ProfileBlue)
        CreatorTabs(listOf(CreatorTab("Posts", Icons.Outlined.GridView), CreatorTab("Live", Icons.Outlined.Sensors), CreatorTab("About", Icons.Outlined.Person)), tab.ordinal) { tab = ProfileTab.values()[it] }
        when (tab) {
            ProfileTab.Posts -> Column(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Your posts", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    if (ownPostsLoading) {
                        CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp, color = ProfileBlue)
                    } else {
                        IconButton(onClick = { profileScope.launch { loadOwnDiscoveryPosts(reset = true) } }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh posts", tint = ProfileBlue)
                        }
                    }
                }
                if (ownPostsError.isNotBlank() && ownDiscoveryPosts.isEmpty()) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Posts couldn't load", color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(ownPostsError, color = ProfileMuted, fontSize = 12.sp)
                        TextButton(onClick = { profileScope.launch { loadOwnDiscoveryPosts(reset = true) } }) {
                            Text("Try again", color = ProfileBlue)
                        }
                    }
                } else if (ownDiscoveryPosts.isEmpty() && !ownPostsLoading) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.GridView, contentDescription = null, tint = ProfileBlue, modifier = Modifier.size(30.dp))
                        Text("No posts yet", color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text("Your photos, videos and updates from Discovery will appear here.", color = ProfileMuted, fontSize = 12.sp)
                    }
                } else {
                    ownDiscoveryPosts.chunked(3).forEach { rowPosts ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            rowPosts.forEach { post ->
                                CreatorPostTile(
                                    post = post,
                                    modifier = Modifier.weight(1f).aspectRatio(1f),
                                    onClick = {
                                        val url = post.optString("media_url")
                                        val uri = runCatching { Uri.parse(url) }.getOrNull()
                                        val type = uri?.getQueryParameter("type").orEmpty()
                                        val video = post.optString("media_type") == "video" || type.startsWith("video/") || uri?.path?.endsWith(".mp4", ignoreCase = true) == true || uri?.path?.endsWith(".webm", ignoreCase = true) == true
                                        val valid = uri?.let {
                                            (it.scheme == "https" && it.host in setOf("castdoo-media-api.castdoo-dc.workers.dev", "castdoo-data-api.castdoo-dc.workers.dev") && it.path?.matches(Regex("^/v1/discovery/[0-9a-f-]{36}$", RegexOption.IGNORE_CASE)) == true) || (it.scheme == "https" && it.host?.endsWith(".r2.cloudflarestorage.com") == true && it.path?.startsWith("/castdoo-media/discovery/") == true)
                                        } == true
                                        if (valid && video) {
                                            runCatching {
                                                val mime = post.optString("media_mime_type").takeIf { it == "video/mp4" || it == "video/webm" } ?: type.takeIf { it == "video/mp4" || it == "video/webm" } ?: if (uri?.path?.endsWith(".webm", ignoreCase = true) == true) "video/webm" else "video/mp4"
                                                context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri!!, mime))
                                            }
                                        } else {
                                            selectedOwnPost = JSONObject(post.toString())
                                        }
                                    }
                                )
                            }
                            repeat(3 - rowPosts.size) { Spacer(Modifier.weight(1f).aspectRatio(1f)) }
                        }
                    }
                    if (ownPostsHasMore) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !ownPostsLoading,
                            onClick = { profileScope.launch { loadOwnDiscoveryPosts(reset = false) } }
                        ) { Text(if (ownPostsLoading) "Loading…" else "Load more posts", color = ProfileBlue) }
                    }
                }
            }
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

    selectedOwnPost?.let { selected ->
        val mediaUrl = selected.optString("media_url")
        val uri = runCatching { Uri.parse(mediaUrl) }.getOrNull()
        val mediaType = uri?.getQueryParameter("type").orEmpty()
        val validImage = uri?.let {
            ((it.scheme == "https" && it.host in setOf("castdoo-media-api.castdoo-dc.workers.dev", "castdoo-data-api.castdoo-dc.workers.dev") && it.path?.matches(Regex("^/v1/discovery/[0-9a-f-]{36}$", RegexOption.IGNORE_CASE)) == true) || (it.scheme == "https" && it.host?.endsWith(".r2.cloudflarestorage.com") == true && it.path?.startsWith("/castdoo-media/discovery/") == true)) &&
                selected.optString("media_type") != "video" && !mediaType.startsWith("video/")
        } == true
        AlertDialog(
            onDismissRequest = { selectedOwnPost = null },
            title = { Text("Your post") },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (validImage) AsyncImage(
                        model = mediaUrl,
                        contentDescription = "Your post image",
                        modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Fit
                    )
                    if (selected.optString("body").isNotBlank()) Text(selected.optString("body"), color = CastDooPalette.Text, fontSize = 14.sp, lineHeight = 20.sp)
                    Text("${selected.optInt("like_count")} likes · ${selected.optInt("reply_count")} replies", color = ProfileMuted, fontSize = 11.sp)
                }
            },
            confirmButton = { TextButton(onClick = { selectedOwnPost = null }) { Text("Close") } }
        )
    }

    if (showShareQr) CastDooProfileShareDialog(displayName, publicId) { showShareQr = false }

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
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { CastDooConnectionsSection() }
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
    Posts("Posts", Icons.Outlined.GridView),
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
