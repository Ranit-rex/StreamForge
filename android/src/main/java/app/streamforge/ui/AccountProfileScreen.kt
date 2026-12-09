package app.streamforge.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.google.firebase.auth.FirebaseAuth

@Composable
fun CastDooProfileScreen(onOpenSettings: () -> Unit = {}, onOpenSubscription: () -> Unit = {}, onOpenHelp: () -> Unit = {}) {
    val context = LocalContext.current
    val user = FirebaseAuth.getInstance().currentUser
    val authPrefs = context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
    val supabase = remember { readCastDooSupabaseProfile(context) }
    val supabaseActive = authPrefs.getString("active_provider", "").orEmpty() == "supabase"
    val supabaseName = supabase?.optString("display_name")?.takeIf { it.isNotBlank() }
        ?: supabase?.optString("username")?.takeIf { it.isNotBlank() }
    val name = user?.displayName?.takeIf { it.isNotBlank() }
        ?: (if (supabaseActive) supabaseName else null)
        ?: CastDooChatBridge.myDisplayName.ifBlank { "CastDoo User" }
    val publicId = if (supabaseActive) {
        supabase?.optString("public_id")?.takeIf { it.isNotBlank() } ?: "Unavailable"
    } else {
        user?.uid?.take(6)?.uppercase() ?: "Unavailable"
    }
    val avatar = user?.photoUrl?.toString()
        ?: (if (supabaseActive) supabase?.optString("avatar_url")?.takeIf { it.isNotBlank() } else null)
    val planPrefs = remember(context) { context.getSharedPreferences("castdoo_demo_subscription", Context.MODE_PRIVATE) }
    var plan by remember { mutableStateOf(planPrefs.getString("active_plan", "free") ?: "free") }
    var showSignOut by remember { mutableStateOf(false) }

    if (showSignOut) {
        AlertDialog(
            onDismissRequest = { showSignOut = false },
            title = { Text("Sign out of CastDoo?") },
            text = { Text("You can sign in again whenever you are ready.") },
            confirmButton = {
                TextButton(onClick = {
                    showSignOut = false
                    clearCastDooSupabaseSession(context)
                    FirebaseAuth.getInstance().signOut()
                }) { Text("Sign out", color = CastDooPalette.Danger) }
            },
            dismissButton = { TextButton(onClick = { showSignOut = false }) { Text("Cancel") } }
        )
    }

    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Account", color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Surface(
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(20.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(62.dp).clip(CircleShape).background(CastDooPalette.LavenderTint), contentAlignment = Alignment.Center) {
                    if (!avatar.isNullOrBlank()) {
                        AsyncImage(avatar, contentDescription = "Account photo", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                    } else {
                        Text(name.take(1).uppercase(), color = CastDooPalette.Accent, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(name, color = CastDooPalette.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text("CastDoo ID · $publicId", color = CastDooPalette.Muted, fontSize = 12.sp)
                    Text(if (user != null || supabaseActive) "Signed in" else "Guest account", color = CastDooPalette.Success, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        AccountAction(Icons.Outlined.WorkspacePremium, "Membership", "Current plan: " + plan.replaceFirstChar { it.uppercase() }, onOpenSubscription)
        AccountAction(Icons.Outlined.Settings, "App settings", "Appearance, stream quality, audio and controls", onOpenSettings)
        AccountAction(Icons.Outlined.HelpOutline, "Help and support", "Guides and contact CastDoo support", onOpenHelp)
        AccountAction(Icons.Outlined.PrivacyTip, "Privacy and legal", "Privacy policy, terms and safety standards") {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://playovia.xyz/castdoo-privacy.html"))) }
        }
        AccountAction(Icons.Outlined.Lock, "App permissions", "Manage camera, microphone and notifications") {
            runCatching {
                context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
            }
        }
        OutlinedButton(
            onClick = { showSignOut = true },
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = CastDooPalette.Danger)
        ) {
            Icon(Icons.Outlined.Logout, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Sign out")
        }
    }
}

@Composable
private fun AccountAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    detail: String,
    onClick: () -> Unit
) {
    Surface(
        color = CastDooPalette.Surface,
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, contentDescription = null, tint = CastDooPalette.Accent, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(detail, color = CastDooPalette.Muted, fontSize = 11.sp)
            }
            Text("›", color = CastDooPalette.Accent, fontSize = 22.sp)
        }
    }
}
