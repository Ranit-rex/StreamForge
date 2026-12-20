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
import kotlinx.coroutines.launch

private val AccountProfileBg = CastDooPalette.LightBackground
private val AccountProfileCard = CastDooPalette.Surface
private val AccountProfileCardAlt = CastDooPalette.SurfaceRaised
private val AccountProfileBlue = CastDooPalette.Accent
private val AccountProfileGreen = CastDooPalette.Success
private val AccountProfileMuted = CastDooPalette.Muted

private const val ACCOUNT_CASTDOO_PRIVACY_URL = "https://playovia.xyz/castdoo-privacy.html"
private const val ACCOUNT_CASTDOO_TERMS_URL = "https://playovia.xyz/castdoo-terms.html"
private const val ACCOUNT_CASTDOO_CHILD_SAFETY_URL = "https://playovia.xyz/castdoo-child-safety.html"
private const val ACCOUNT_CASTDOO_ACCOUNT_DELETION_URL = "https://playovia.xyz/castdoo-account-deletion.html"

@Composable
fun CastDooAccountProfileScreen(onOpenSettings: () -> Unit = {}, onOpenSubscription: () -> Unit = {}) {
    val context = LocalContext.current
    val auth = remember { FirebaseAuth.getInstance() }
    val user = auth.currentUser
    val scope = rememberCoroutineScope()
    val activeProvider = context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
        .getString("active_provider", "").orEmpty()
    val storedSupabaseProfile = remember { readCastDooSupabaseProfile(context) }
    val supabaseProfile = if (activeProvider == "supabase" || (activeProvider.isBlank() && user == null)) storedSupabaseProfile else null
    val isSupabaseAccount = user == null && supabaseProfile != null
    val accountEmail = user?.email ?: supabaseProfile?.optString("email")?.takeIf { !it.isNullOrBlank() }.orEmpty()
    val providerLabel = when {
        isSupabaseAccount -> "email and password"
        user?.providerData?.any { it.providerId == "password" } == true -> "email and password"
        else -> "Google"
    }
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
    var message by remember { mutableStateOf("") }\n    var showResetEmailPage by remember { mutableStateOf(false) }\n    var resetEmailBusy by remember { mutableStateOf(false) }

    fun openWebsite(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { message = "Could not open the website. Please try again." }
    }

    if (showResetEmailPage) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showResetEmailPage = false }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            CastDooMailActionScreen(
                kind = "reset", email = accountEmail, isSending = resetEmailBusy, status = message,
                onResend = {
                    resetEmailBusy = true
                    auth.sendPasswordResetEmail(accountEmail).addOnCompleteListener { task ->
                        resetEmailBusy = false
                        message = if (task.isSuccessful) "A fresh password reset email has been sent." else (task.exception?.localizedMessage ?: "Could not resend the email.")
                    }
                },
                onBack = { showResetEmailPage = false }
            )
        }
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
                val clean = editName.trim().take(60)
                saving = true
                scope.launch {
                    try {
                        castDooUpdateProfile(context, clean, null, null)
                        if (current != null && activeProvider == "google") {
                            runCatching {
                                FirebaseFirestore.getInstance().collection("users").document(current.uid)
                                    .update(mapOf("displayName" to clean, "updatedAt" to FieldValue.serverTimestamp()))
                            }
                            runCatching {
                                current.updateProfile(com.google.firebase.auth.UserProfileChangeRequest.Builder().setDisplayName(clean).build())
                            }
                        }
                        castDooLoadSocial(context)
                        displayName = clean
                        saving = false
                        showEdit = false
                        message = "Profile updated successfully."
                    } catch (error: Exception) {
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

    var tab by remember { mutableStateOf(AccountProfileTab.Profile) }
    var showEmail by remember { mutableStateOf(false) }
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
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Surface(
            color = AccountProfileCard,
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
                        Box(Modifier.fillMaxSize().clip(CircleShape).background(AccountProfileCardAlt), contentAlignment = Alignment.Center) {
                            if (user?.photoUrl != null) {
                                AsyncImage(model = user.photoUrl, contentDescription = "Your profile photo", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                            } else {
                                Text(displayName.trim().firstOrNull()?.uppercase() ?: "C", color = AccountProfileBlue, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(displayName.ifBlank { "CastDoo User" }, color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                        Text(
                            if (showEmail) accountEmail.ifBlank { "No email on this account" } else "Signed in with $providerLabel",
                            color = AccountProfileMuted, fontSize = 13.sp, maxLines = 1
                        )
                        Text(
                            if (showEmail) "Hide email" else "Show email",
                            color = AccountProfileBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.castDooPress(cue = CastDooCue.Tap) { showEmail = !showEmail }.padding(vertical = 4.dp)
                        )
                    }
                    IconButton(enabled = !loading, onClick = refresh) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh profile", tint = AccountProfileMuted)
                    }
                }
                Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(18.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Your CastDoo ID", color = AccountProfileMuted, fontSize = 12.sp)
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
                        Text("● $accountStatus", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), color = AccountProfileGreen, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                    Text("Member since $createdAt", color = AccountProfileMuted, fontSize = 12.sp, maxLines = 1)
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = AccountProfileBlue)
            }
        }

        AccountProfileTabs(selected = tab, onSelect = { tab = it })

        when (tab) {
            AccountProfileTab.Profile -> {
                AccountProfileGroup("Account") {
                    AccountProfileRow(Icons.Outlined.Person, CastDooPalette.BlueTint, "Display name", displayName.ifBlank { "Add your name" }) { editName = displayName; showEdit = true }
                    AccountProfileDivider()
                    AccountProfileRow(Icons.Outlined.WorkspacePremium, CastDooPalette.PeachTint, "Subscriptions", "Compare Free, Plus and Studio") { onOpenSubscription() }
                }
                AccountProfileGroup("Legal") {
                    AccountProfileRow(Icons.Outlined.PrivacyTip, CastDooPalette.MintTint, "Privacy policy", "How CastDoo uses your data") { openWebsite(ACCOUNT_CASTDOO_PRIVACY_URL) }
                    AccountProfileDivider()
                    AccountProfileRow(Icons.Outlined.Description, CastDooPalette.LavenderTint, "Terms and conditions", "The rules for using CastDoo") { openWebsite(ACCOUNT_CASTDOO_TERMS_URL) }
                    AccountProfileDivider()
                    AccountProfileRow(Icons.Outlined.PrivacyTip, CastDooPalette.MintTint, "Child Safety Standards", "Our commitment to preventing child sexual abuse and exploitation") { openWebsite(ACCOUNT_CASTDOO_CHILD_SAFETY_URL) }
                }
                OutlinedButton(
                    onClick = { showSignOut = true },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(25.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CastDooPalette.Danger)
                ) { Text("Sign out", fontWeight = FontWeight.SemiBold) }
            }
            AccountProfileTab.Recordings -> RecordingLibrary()
            AccountProfileTab.Settings -> {
                var haptics by remember { mutableStateOf(CastDooFeedback.hapticsEnabled) }
                var sounds by remember { mutableStateOf(CastDooFeedback.soundsEnabled) }
                LaunchedEffect(Unit) {
                    CastDooFeedback.init(context)
                    haptics = CastDooFeedback.hapticsEnabled
                    sounds = CastDooFeedback.soundsEnabled
                }
                AccountProfileGroup("Streaming") {
                    AccountProfileRow(Icons.Outlined.Tune, CastDooPalette.MintTint, "Studio settings", "Video quality, audio and appearance") { onOpenSettings() }
                }
                AccountProfileGroup("Your phone") {
                    AccountProfileRow(Icons.Outlined.Lock, CastDooPalette.LavenderTint, "App permissions", "Camera, microphone, screen and more") {
                        runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))) }
                    }
                    AccountProfileDivider()
                    AccountProfileRow(Icons.Outlined.Notifications, CastDooPalette.PinkTint, "Notifications", "Choose what CastDoo can send you") {
                        runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                    }
                }
                if (user?.providerData?.any { it.providerId == "password" } == true && accountEmail.isNotBlank()) {
                    AccountProfileGroup("Account security") {
                        AccountProfileRow(Icons.Outlined.Lock, CastDooPalette.LavenderTint, "Reset password", "Send a secure reset link to your email") {
                            resetEmailBusy = true
                            auth.sendPasswordResetEmail(accountEmail).addOnCompleteListener { task ->
                                resetEmailBusy = false
                                if (task.isSuccessful) showResetEmailPage = true
                                else message = task.exception?.localizedMessage ?: "Could not send the reset email. Please try again."
                            }
                        }
                    }
                }
                AccountProfileGroup("Touch and sound") {
                    AccountProfileSwitchRow("Haptic feedback", "Short vibrations when you tap, switch scenes or go live", haptics) {
                        haptics = it
                        CastDooFeedback.setPreferences(context, haptics, sounds)
                        if (it) CastDooFeedback.perform(context, CastDooCue.Toggle)
                    }
                    AccountProfileDivider()
                    AccountProfileSwitchRow("Interface sounds", "Soft tones for taps. Always off while you stream or record", sounds) {
                        sounds = it
                        CastDooFeedback.setPreferences(context, haptics, sounds)
                        if (it) CastDooFeedback.perform(context, CastDooCue.Success)
                    }
                }
                AccountProfileGroup("Account") {
                    AccountProfileRow(Icons.Outlined.Delete, CastDooPalette.PinkTint, "Request account deletion", "Open the CastDoo deletion request page") {
                        openWebsite(ACCOUNT_CASTDOO_ACCOUNT_DELETION_URL)
                    }
                }
            }
        }

        if (message.isNotBlank()) {
            val good = message.contains("success", true) || message.contains("copied", true)
            Surface(color = if (good) CastDooPalette.SuccessSurface else CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Text(message, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = if (good) AccountProfileGreen else CastDooPalette.Text, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

private enum class AccountProfileTab(val label: String, val icon: ImageVector) {
    Profile("Profile", Icons.Outlined.Person),
    Recordings("Recordings", Icons.Outlined.VideoLibrary),
    Settings("Settings", Icons.Outlined.Tune)
}

@Composable
private fun AccountProfileTabs(selected: AccountProfileTab, onSelect: (AccountProfileTab) -> Unit) {
    Surface(color = CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            AccountProfileTab.values().forEach { item ->
                val on = item == selected
                val bg by animateColorAsState(if (on) CastDooPalette.LightSurface else Color.Transparent, tween(220), label = "profile-tab")
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(bg)
                        .clickable { onSelect(item) }
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(item.icon, contentDescription = null, tint = if (on) AccountProfileBlue else AccountProfileMuted, modifier = Modifier.size(22.dp))
                    Text(item.label, color = if (on) CastDooPalette.Text else AccountProfileMuted, fontSize = 12.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun AccountProfileGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
        Surface(
            color = AccountProfileCard,
            shape = RoundedCornerShape(22.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
            modifier = Modifier.fillMaxWidth()
        ) { Column(content = content) }
    }
}

@Composable
private fun AccountProfileDivider() {
    HorizontalDivider(Modifier.padding(start = 72.dp), color = CastDooPalette.Rule)
}

@Composable
private fun AccountProfileRow(icon: ImageVector, tint: Color, title: String, subtitle: String, onClick: () -> Unit) {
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
            Text(subtitle, color = AccountProfileMuted, fontSize = 13.sp, maxLines = 2)
        }
        Text("›", color = AccountProfileBlue, fontSize = 24.sp)
    }
}

@Composable
private fun AccountProfileSwitchRow(title: String, subtitle: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = AccountProfileMuted, fontSize = 13.sp)
        }
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}
