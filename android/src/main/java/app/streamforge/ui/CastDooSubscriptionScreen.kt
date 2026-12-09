package app.streamforge.ui

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class CastDooDemoPlan(val id: String, val name: String, val tagline: String, val features: List<String>, val accent: Color, val popular: Boolean = false)
private val castDooDemoPlans = listOf(
    CastDooDemoPlan("free", "Free", "Start creating at no cost", listOf("Core streaming and recording", "Standard video presets", "Basic creator profile", "Friends and Party access"), CastDooPalette.Muted),
    CastDooDemoPlan("plus", "Plus", "More control for growing creators", listOf("Everything in Free", "Higher quality presets when supported", "Extended stream insights", "More profile customization", "Priority feature previews"), CastDooPalette.Accent, true),
    CastDooDemoPlan("studio", "Studio", "A deeper creator workspace", listOf("Everything in Plus", "Advanced creator tools", "Expanded stream controls", "Advanced recording options", "Studio feature previews"), CastDooPalette.AccentPink)
)

@Composable
fun CastDooSubscriptionScreen(onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("castdoo_demo_subscription", Context.MODE_PRIVATE) }
    var activePlan by remember { mutableStateOf(prefs.getString("active_plan", "free") ?: "free") }
    var expiry by remember { mutableLongStateOf(prefs.getLong("expires_at", 0L)) }
    var selected by remember { mutableStateOf("plus") }
    var checkout by remember { mutableStateOf(false) }
    var manage by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val active = castDooDemoPlans.firstOrNull { it.id == activePlan } ?: castDooDemoPlans.first()
    val chosen = castDooDemoPlans.firstOrNull { it.id == selected } ?: castDooDemoPlans[1]

    if (checkout) AlertDialog(
        onDismissRequest = { checkout = false },
        title = { Text("Activate " + chosen.name + " demo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("This preview checkout saves a demo entitlement on this device.")
                Text("No payment method, Google Play transaction or automatic renewal is involved.", color = CastDooPalette.Muted, fontSize = 12.sp)
                Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(12.dp)) {
                    Text("DEMO MODE · NO CHARGE", Modifier.padding(12.dp), color = CastDooPalette.Text, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val until = System.currentTimeMillis() + 30L * 24L * 60L * 60L * 1000L
                activePlan = selected
                expiry = until
                prefs.edit().putString("active_plan", selected).putLong("expires_at", until).putBoolean("demo_entitlement", true).apply()
                message = chosen.name + " demo is active on this device."
                checkout = false
            }) { Text("Activate demo") }
        },
        dismissButton = { TextButton(onClick = { checkout = false }) { Text("Not now") } }
    )

    if (manage) AlertDialog(
        onDismissRequest = { manage = false },
        title = { Text("Manage demo subscription") },
        text = { Text("Your current demo plan is " + active.name + ". Switch to Free at any time. This demo does not renew or charge you.") },
        confirmButton = {
            TextButton(onClick = {
                activePlan = "free"; expiry = 0L
                prefs.edit().putString("active_plan", "free").putLong("expires_at", 0L).putBoolean("demo_entitlement", false).apply()
                message = "Demo plan ended. You are now on Free."
                manage = false
            }) { Text("Switch to Free") }
        },
        dismissButton = { TextButton(onClick = { manage = false }) { Text("Close") } }
    )

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (onBack != null) Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Outlined.ChevronLeft, contentDescription = "Back") }
            Text("Subscriptions", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = CastDooPalette.Text)
        }
        Surface(color = CastDooPalette.Ink, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.WorkspacePremium, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text("CASTDOO MEMBERSHIP", color = Color.White.copy(alpha = .72f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(Modifier.weight(1f))
                    Surface(color = Color.White.copy(alpha = .12f), shape = RoundedCornerShape(50)) {
                        Text("DEMO", Modifier.padding(horizontal = 10.dp, vertical = 5.dp), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Text("Create more. Stream your way.", color = Color.White, fontSize = 25.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
                Text("Choose the CastDoo experience that fits your creator journey. Plans and checkout are in preview mode.", color = Color.White.copy(alpha = .72f), fontSize = 13.sp, lineHeight = 19.sp)
                Text("✓  No payment required for this demo", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
        Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("YOUR CURRENT PLAN", color = CastDooPalette.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = .8.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(active.name, color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Surface(color = CastDooPalette.SuccessSurface, shape = RoundedCornerShape(50.dp)) {
                        Text(if (activePlan == "free") "Active" else "Demo active", Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = CastDooPalette.Success, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Text(if (expiry > System.currentTimeMillis()) "Demo access ends " + java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(expiry)) else "No paid subscription is active.", color = CastDooPalette.Muted, fontSize = 12.sp)
                if (activePlan != "free") TextButton(onClick = { manage = true }, contentPadding = PaddingValues(0.dp)) { Text("Manage demo plan") }
            }
        }
        Text("Choose your plan", color = CastDooPalette.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        castDooDemoPlans.forEach { plan ->
            val isSelected = selected == plan.id
            Surface(
                color = CastDooPalette.Surface,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(if (isSelected) 2.dp else 1.dp, if (isSelected) plan.accent else CastDooPalette.Rule),
                modifier = Modifier.fillMaxWidth().clickable { selected = plan.id }
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(plan.name, color = CastDooPalette.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                                if (plan.popular) Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(50.dp)) {
                                    Text("POPULAR", Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = CastDooPalette.Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Text(plan.tagline, color = CastDooPalette.Muted, fontSize = 12.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(if (plan.id == "free") "Free" else "Price coming later", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(if (plan.id == "free") "Always free" else "Monthly plan", color = CastDooPalette.Muted, fontSize = 10.sp)
                        }
                    }
                    HorizontalDivider(color = CastDooPalette.Rule)
                    plan.features.forEach { feature ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = plan.accent, modifier = Modifier.size(17.dp))
                            Text(feature, color = CastDooPalette.Text, fontSize = 12.sp)
                        }
                    }
                    if (isSelected) Text("Selected", color = CastDooPalette.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Button(
            onClick = {
                if (selected == "free") {
                    activePlan = "free"; expiry = 0L
                    prefs.edit().putString("active_plan", "free").putLong("expires_at", 0L).putBoolean("demo_entitlement", false).apply()
                    message = "Free plan selected."
                } else if (selected == activePlan) message = "This demo plan is already active."
                else checkout = true
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(16.dp)
        ) { Text(if (selected == activePlan) "Current plan" else if (selected == "free") "Switch to Free" else "Continue with " + chosen.name) }
        Surface(color = CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = CastDooPalette.Muted, modifier = Modifier.size(18.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Purchase page preview", color = CastDooPalette.Text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text("The checkout layout and plan management are ready for review. Google Play subscriptions, live prices, receipt validation and renewals will be connected after product setup.", color = CastDooPalette.Muted, fontSize = 11.sp, lineHeight = 16.sp)
                }
            }
        }
        if (message.isNotBlank()) Text(message, color = CastDooPalette.Accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(10.dp))
    }
}
