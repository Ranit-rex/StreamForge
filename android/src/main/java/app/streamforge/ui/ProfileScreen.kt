package app.streamforge.ui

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
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore

private val ProfileBg = CastDooPalette.LightBackground
private val ProfileCard = CastDooPalette.Surface
private val ProfileCardAlt = CastDooPalette.SurfaceRaised
private val ProfileBlue = CastDooPalette.Accent
private val ProfileGreen = CastDooPalette.Success
private val ProfileMuted = CastDooPalette.Muted

@Composable
fun CastDooProfileScreen(onOpenSettings: () -> Unit = {}) {
    val context = LocalContext.current
    val auth = remember { FirebaseAuth.getInstance() }
    val user = auth.currentUser
    var displayName by remember(user?.uid) { mutableStateOf(user?.displayName ?: "CastDoo User") }
    var publicId by remember(user?.uid) { mutableStateOf(user?.uid?.take(10)?.uppercase() ?: "Unavailable") }
    var accountStatus by remember(user?.uid) { mutableStateOf("Active") }
    var createdAt by remember(user?.uid) {
        mutableStateOf(user?.metadata?.creationTimestamp?.let {
            java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(it))
        } ?: "—")
    }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var showEdit by remember { mutableStateOf(false) }
    var editName by remember { mutableStateOf("") }
    var showSignOut by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var showDeleteAccount by remember { mutableStateOf(false) }
    var deletingAccount by remember { mutableStateOf(false) }
    var showPlans by remember { mutableStateOf(false) }

    LaunchedEffect(user?.uid) {
        val uid = user?.uid ?: return@LaunchedEffect
        loading = true
        runCatching { FirebaseFirestore.getInstance().collection("users").document(uid).get() }
            .onSuccess { task ->
                task.addOnSuccessListener { doc ->
                    displayName = doc.getString("displayName")?.takeIf { it.isNotBlank() } ?: auth.currentUser?.displayName ?: "CastDoo User"
                    publicId = doc.getString("publicId")?.takeIf { it.isNotBlank() } ?: uid.take(10).uppercase()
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

    if (showPlans) AlertDialog(
        onDismissRequest = { showPlans = false },
        title = { Text("CastDoo plans") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Free · ₹0", fontWeight = FontWeight.Bold)
                Text("Core streaming, basic profile and friends.")
                Divider()
                Text("Plus · Demo ₹99/month", fontWeight = FontWeight.Bold)
                Text("Higher quality presets, extended analytics and custom profile themes.")
                Divider()
                Text("Studio · Demo ₹199/month", fontWeight = FontWeight.Bold)
                Text("Advanced creator tools and expanded stream controls.")
                Text("Prototype only. These are sample prices and no payment or auto renewal is active.", color = ProfileMuted, fontSize = 11.sp)
            }
        },
        confirmButton = { TextButton(onClick = { showPlans = false }) { Text("Got it") } }
    )

    if (showDeleteAccount) AlertDialog(
        onDismissRequest = { if (!deletingAccount) showDeleteAccount = false },
        title = { Text("Delete your CastDoo account?") },
        text = { Text("This permanently deletes your CastDoo sign-in, profile, friends and account-linked service records. Local recordings saved on this phone are not deleted. This action cannot be undone.") },
        confirmButton = {
            TextButton(enabled = !deletingAccount, onClick = {
                val current = auth.currentUser
                if (current == null) {
                    showDeleteAccount = false
                    message = "Please sign in again before deleting your account."
                } else {
                    deletingAccount = true
                    current.getIdToken(true).addOnSuccessListener { tokenResult ->
                        val token = tokenResult.token
                        if (token.isNullOrBlank()) {
                            deletingAccount = false
                            message = "Could not verify your account. Please try again."
                        } else {
                            Thread {
                                var connection: java.net.HttpURLConnection? = null
                                val outcome = runCatching {
                                    connection = (java.net.URL("https://streamforge-admin-api-y6ie.onrender.com/api/account").openConnection() as java.net.HttpURLConnection).apply {
                                        requestMethod = "DELETE"
                                        connectTimeout = 15000
                                        readTimeout = 20000
                                        setRequestProperty("Authorization", "Bearer $token")
                                    }
                                    val code = connection!!.responseCode
                                    val response = (if (code in 200..299) connection!!.inputStream else connection!!.errorStream)
                                        ?.bufferedReader()?.use { it.readText() }.orEmpty()
                                    if (code !in 200..299) {
                                        val serverMessage = runCatching { org.json.JSONObject(response).optString("error") }.getOrNull()
                                        throw IllegalStateException(serverMessage?.takeIf { it.isNotBlank() } ?: "Account deletion failed (HTTP $code).")
                                    }
                                    true
                                }
                                connection?.disconnect()
                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                    deletingAccount = false
                                    showDeleteAccount = false
                                    outcome.onSuccess {
                                        android.widget.Toast.makeText(context, "Your CastDoo account has been deleted.", android.widget.Toast.LENGTH_LONG).show()
                                        auth.signOut()
                                    }.onFailure { error ->
                                        message = error.localizedMessage ?: "Account deletion failed. Please try again."
                                    }
                                }
                            }.start()
                        }
                    }.addOnFailureListener { error ->
                        deletingAccount = false
                        message = error.localizedMessage ?: "Could not verify your account."
                    }
                }
            }) { Text(if (deletingAccount) "Deleting…" else "Delete account", color = CastDooPalette.Danger) }
        },
        dismissButton = { TextButton(enabled = !deletingAccount, onClick = { showDeleteAccount = false }) { Text("Cancel") } }
    )

    if (showSignOut) AlertDialog(
        onDismissRequest = { showSignOut = false },
        title = { Text("Sign out of CastDoo?") },
        text = { Text("Your profile and settings remain saved. You can sign in again with the same Google account.") },
        confirmButton = { TextButton(onClick = { showSignOut = false; auth.signOut() }) { Text("Sign out", color = CastDooPalette.Danger) } },
        dismissButton = { TextButton(onClick = { showSignOut = false }) { Text("Cancel") } }
    )

    var tab by remember { mutableStateOf(ProfileTab.Profile) }
    var showEmail by remember { mutableStateOf(false) }
    val refresh: () -> Unit = {
        val uid = auth.currentUser?.uid
        if (uid != null) {
            loading = true
            FirebaseFirestore.getInstance().collection("users").document(uid).get()
                .addOnSuccessListener { doc ->
                    displayName = doc.getString("displayName")?.takeIf { it.isNotBlank() } ?: auth.currentUser?.displayName ?: "CastDoo User"
                    publicId = doc.getString("publicId")?.takeIf { it.isNotBlank() } ?: uid.take(10).uppercase()
                    accountStatus = doc.getString("accountStatus")?.replaceFirstChar { it.uppercase() } ?: "Active"
                    loading = false
                }
                .addOnFailureListener { error -> loading = false; message = error.localizedMessage ?: "Refresh failed." }
        }
    }

    // The parent app owns scrolling, so this column does not scroll on its own.
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Surface(
            color = ProfileCard,
            shape = RoundedCornerShape(28.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
            modifier = Modifier.fillMaxWidth().castDooEntrance(0)
        ) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        Modifier.size(72.dp).background(
                            Brush.sweepGradient(listOf(CastDooPalette.AccentAlt, CastDooPalette.Accent, CastDooPalette.AccentPink, CastDooPalette.AccentAlt)),
                            CircleShape
                        ).padding(3.dp)
                    ) {
                        Box(Modifier.fillMaxSize().clip(CircleShape).background(ProfileCardAlt), contentAlignment = Alignment.Center) {
                            if (user?.photoUrl != null) {
                                AsyncImage(model = user.photoUrl, contentDescription = "Your profile photo", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                            } else {
                                Text(displayName.trim().firstOrNull()?.uppercase() ?: "C", color = ProfileBlue, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(displayName.ifBlank { "CastDoo User" }, color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                        Text(
                            if (showEmail) (user?.email ?: "No email on this account") else "Signed in with Google",
                            color = ProfileMuted, fontSize = 13.sp, maxLines = 1
                        )
                        Text(
                            if (showEmail) "Hide email" else "Show email",
                            color = ProfileBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.castDooPress(cue = CastDooCue.Tap) { showEmail = !showEmail }.padding(vertical = 4.dp)
                        )
                    }
                    IconButton(enabled = !loading, onClick = refresh) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh profile", tint = ProfileMuted)
                    }
                }
                Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(18.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Your CastDoo ID", color = ProfileMuted, fontSize = 12.sp)
                            Text(publicId, color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp, maxLines = 1)
                        }
                        Surface(
                            color = CastDooPalette.Ink,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.castDooPress(cue = CastDooCue.Success) {
                                val manager = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                manager?.setPrimaryClip(android.content.ClipData.newPlainText("CastDoo ID", publicId))
                                message = "ID copied."
                            }
                        ) { Text("Copy", Modifier.padding(horizontal = 18.dp, vertical = 11.dp), color = CastDooPalette.LightSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(color = CastDooPalette.SuccessSurface, shape = RoundedCornerShape(50)) {
                        Text("● $accountStatus", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), color = ProfileGreen, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                    Text("Member since $createdAt", color = ProfileMuted, fontSize = 12.sp, maxLines = 1)
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = ProfileBlue)
            }
        }

        ProfileTabs(selected = tab, onSelect = { tab = it })

        when (tab) {
            ProfileTab.Profile -> {
                ProfileGroup("Account") {
                    ProfileRow(Icons.Outlined.Person, CastDooPalette.BlueTint, "Display name", displayName.ifBlank { "Add your name" }) { editName = displayName; showEdit = true }
                    ProfileDivider()
                    ProfileRow(Icons.Outlined.WorkspacePremium, CastDooPalette.PeachTint, "CastDoo Free", "See what Plus and Studio add") { showPlans = true }
                }
                ProfileGroup("Legal") {
                    ProfileRow(Icons.Outlined.PrivacyTip, CastDooPalette.MintTint, "Privacy policy", "How CastDoo uses your data") { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://playovia.xyz/castdoo-privacy.html"))) }.onFailure { message = "Could not open Privacy Policy." } }
                    ProfileDivider()
                    ProfileRow(Icons.Outlined.Description, CastDooPalette.LavenderTint, "Terms and conditions", "The rules for using CastDoo") { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://playovia.xyz/castdoo-terms.html"))) }.onFailure { message = "Could not open Terms & Conditions." } }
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
                ProfileGroup("Streaming") {
                    ProfileRow(Icons.Outlined.Tune, CastDooPalette.MintTint, "Studio settings", "Video quality, audio and theme") { onOpenSettings() }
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
                ProfileGroup("Account") {
                    ProfileRow(Icons.Outlined.Lock, CastDooPalette.PinkTint, "Delete account", "Permanently remove your CastDoo account") { showDeleteAccount = true }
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

private const val CASTDOO_PRIVACY_TEXT = """CASTDOO PRIVACY POLICY

CastDoo processes your Google account ID, name, email and profile photo to create and secure your account. Depending on the features you use, it may also process your CastDoo ID, friends and invitations, settings, notification device tokens, streaming sessions and technical diagnostics.

We use this information to sign you in, provide app features, deliver notifications, prevent abuse, maintain security and improve reliability. Google and Firebase provide authentication and selected app data services. MongoDB Atlas stores service records and notification device registrations. Firebase Cloud Messaging and UnifiedPush may be used to deliver notifications.

We do not intend to sell personal information. Data may be processed by infrastructure providers or disclosed when legally required. Records are retained for as long as needed to operate the service, meet legal obligations and protect security. Account deletion and data export controls are being added; until available, contact the support channel published inside the app for account requests.

No online service can guarantee absolute security. This notice should be reviewed against the final operating entity, local laws, retention settings and actual service configuration before public release.
"""

private const val CASTDOO_TERMS_TEXT = """CASTDOO TERMS AND CONDITIONS

By creating or using a CastDoo account, you agree to use the service lawfully and respectfully.

1. Keep your Google account secure and provide accurate profile information.
2. Do not use CastDoo to break laws, infringe rights, harass people, distribute harmful content or disrupt the service.
3. You are responsible for content you stream, record, upload, share or send and must have the rights and permissions needed to use it.
4. Features may change or be interrupted. Unlimited storage, bandwidth or uninterrupted service is not guaranteed.
5. Sign in and some features rely on Google, Firebase and other providers whose terms may also apply.
6. Access may be restricted when reasonably necessary to protect users, the service or comply with law.
7. Account deletion and subscription cancellation controls will be provided in app before paid subscriptions are enabled.
8. These terms may be updated as the service changes.

This is a prototype service notice, not legal advice. Review it for the final operating entity and applicable jurisdictions.
"""
