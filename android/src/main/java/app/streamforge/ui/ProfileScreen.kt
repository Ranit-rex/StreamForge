package app.streamforge.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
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
    var legalPage by remember { mutableStateOf("") }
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

    if (legalPage.isNotBlank()) {
        val isPrivacy = legalPage == "privacy"
        AlertDialog(
            onDismissRequest = { legalPage = "" },
            title = { Text(if (isPrivacy) "Privacy policy" else "Terms & conditions") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        if (isPrivacy) CASTDOO_PRIVACY_TEXT else CASTDOO_TERMS_TEXT,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
            },
            confirmButton = { TextButton(onClick = { legalPage = "" }) { Text("Close") } }
        )
    }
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

    if (showSignOut) AlertDialog(
        onDismissRequest = { showSignOut = false },
        title = { Text("Sign out of CastDoo?") },
        text = { Text("Your profile and settings remain saved. You can sign in again with the same Google account.") },
        confirmButton = { TextButton(onClick = { showSignOut = false; auth.signOut() }) { Text("Sign out", color = CastDooPalette.Danger) } },
        dismissButton = { TextButton(onClick = { showSignOut = false }) { Text("Cancel") } }
    )

    var profileSection by remember { mutableStateOf("Profile") }

    // The parent app owns scrolling. Keep the account header visible while the small
    // profile tabs switch between the account, recordings and settings destinations.
    Column(
        Modifier.fillMaxWidth().background(ProfileBg).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Surface(
            color = ProfileCard,
            shape = RoundedCornerShape(24.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
            modifier = Modifier.fillMaxWidth().castDooEntrance(0)
        ) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        Modifier.size(68.dp).background(
                            Brush.sweepGradient(listOf(CastDooPalette.AccentAlt, CastDooPalette.Accent, CastDooPalette.AccentPink, CastDooPalette.AccentAlt)),
                            CircleShape
                        ).padding(3.dp)
                    ) {
                        Box(Modifier.fillMaxSize().clip(CircleShape).background(ProfileCardAlt), contentAlignment = Alignment.Center) {
                            if (user?.photoUrl != null) {
                                AsyncImage(model = user.photoUrl, contentDescription = "Your profile photo", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                            } else {
                                Text(displayName.trim().firstOrNull()?.uppercase() ?: "C", color = ProfileBlue, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(displayName.ifBlank { "CastDoo User" }, color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                        Text(user?.email ?: "Signed in with Google", color = ProfileMuted, fontSize = 13.sp, maxLines = 1)
                    }
                    IconButton(enabled = !loading, onClick = {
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
                    }) { Icon(Icons.Outlined.Refresh, contentDescription = "Refresh profile", tint = ProfileMuted) }
                }
                Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Your CastDoo ID", color = ProfileMuted, fontSize = 12.sp)
                            Text(publicId, color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp, maxLines = 1)
                        }
                        Surface(
                            color = CastDooPalette.Ink,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.castDooPress(cue = CastDooCue.Success) {
                                val manager = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                manager?.setPrimaryClip(android.content.ClipData.newPlainText("CastDoo ID", publicId))
                                message = "ID copied."
                            }
                        ) { Text("Copy", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = CastDooPalette.LightSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(color = CastDooPalette.SuccessSurface, shape = RoundedCornerShape(50)) {
                        Text("● $accountStatus", Modifier.padding(horizontal = 11.dp, vertical = 5.dp), color = ProfileGreen, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                    Text("Member since $createdAt", color = ProfileMuted, fontSize = 12.sp, maxLines = 1)
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf("Profile", "Friends", "Recording", "Settings").forEach { tab ->
                FilterChip(
                    selected = profileSection == tab,
                    onClick = { profileSection = tab },
                    label = { Text(tab) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        when (profileSection) {
            "Friends" -> {
                CastDooFriendsSection()
            }
            "Recording" -> {
                RecordingLibrary()
            }
            "Settings" -> {
                ProfileFlatRow("Studio settings", "Video quality, bitrate, audio and recording", onOpenSettings)
                HorizontalDivider(color = CastDooPalette.Rule)
                ProfileFlatRow("App permissions", "Manage CastDoo permissions", onClick = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))) }
                })
                HorizontalDivider(color = CastDooPalette.Rule)
                ProfileFlatRow("Notifications", "Manage app notifications", onClick = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                })
            }
            else -> {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    ProfileFlatRow("Display name", displayName.ifBlank { "Add your name" }, { editName = displayName; showEdit = true })
                    HorizontalDivider(color = CastDooPalette.Rule)
                    ProfileFlatRow("CastDoo Free", "See what Plus and Studio add", { showPlans = true })
                    HorizontalDivider(color = CastDooPalette.Rule)
                    ProfileFlatRow("Privacy policy", "How CastDoo uses your data", { legalPage = "privacy" })
                    HorizontalDivider(color = CastDooPalette.Rule)
                    ProfileFlatRow("Terms and conditions", "The rules for using CastDoo", { legalPage = "terms" })
                    HorizontalDivider(color = CastDooPalette.Rule)
                    ProfileFlatRow("Sign out", "Sign out from this device", { showSignOut = true }, danger = true)
                }
            }
        }

        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = ProfileBlue)
        if (message.isNotBlank()) Text(message, color = if (message.contains("success", true) || message.contains("copied", true)) ProfileGreen else ProfileMuted, fontSize = 11.sp)
        Text("CastDoo account center", color = ProfileMuted, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
private fun ProfileFlatRow(title: String, subtitle: String, onClick: () -> Unit, danger: Boolean = false) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).castDooPress(cue = CastDooCue.Select, onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = if (danger) CastDooPalette.Danger else CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = ProfileMuted, fontSize = 13.sp)
        }
        Text("›", color = if (danger) CastDooPalette.Danger else ProfileBlue, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}
@Composable
private fun ProfileInfoTile(title: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, color = ProfileCard, shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = ProfileMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Text(value, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ProfileSectionTitle(title: String) {
    Text(title, color = ProfileBlue, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
}

@Composable
private fun ProfileActionCard(title: String, subtitle: String, trailing: String, onClick: () -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick), color = ProfileCard, shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = ProfileMuted, fontSize = 10.sp)
            }
            Text(trailing, color = ProfileBlue, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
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
