package app.streamforge.ui

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.style.TextAlign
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
                    Text("Demo mode, no charge", Modifier.padding(12.dp), color = CastDooPalette.Text, fontWeight = FontWeight.SemiBold)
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

    val gradients = mapOf(
        "free" to (Color(0xFF53668A) to Color(0xFF8EA2C4)),
        "plus" to (Color(0xFF1763C6) to Color(0xFF8E7CE8)),
        "studio" to (Color(0xFFD96A9D) to Color(0xFF7C6BE0))
    )
    val target = gradients[chosen.id] ?: gradients.getValue("plus")
    val from by animateColorAsState(target.first, tween(420), label = "pass-from")
    val to by animateColorAsState(target.second, tween(420), label = "pass-to")
    val isCurrent = chosen.id == activePlan

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(onClick = onBack, modifier = Modifier.size(32.dp)) { Icon(Icons.Outlined.ChevronLeft, contentDescription = "Back") }
            Column(Modifier.weight(1f)) {
                Text("Membership", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = CastDooPalette.Text)
                Text(
                    if (activePlan == "free") "You're on Free" else "You're on " + active.name + (if (expiry > System.currentTimeMillis()) " until " + java.text.SimpleDateFormat("dd MMM", java.util.Locale.getDefault()).format(java.util.Date(expiry)) else ""),
                    color = CastDooPalette.Muted, fontSize = 11.sp
                )
            }
        }

        // The pass: one bold object that changes colour with the plan you are looking at.
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(listOf(from, to)))
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.WorkspacePremium, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("CastDoo pass", color = Color.White.copy(alpha = .85f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    if (isCurrent) Text("Your plan", Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = .22f)).padding(horizontal = 10.dp, vertical = 4.dp), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    else if (chosen.popular) Text("Most picked", Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = .22f)).padding(horizontal = 10.dp, vertical = 4.dp), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(chosen.name, color = Color.White, fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.Black)
                Text(chosen.tagline, color = Color.White.copy(alpha = .9f), fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                Canvas(Modifier.fillMaxWidth().height(2.dp)) {
                    drawLine(Color.White.copy(alpha = .55f), Offset(0f, 1f), Offset(size.width, 1f), strokeWidth = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 12f)))
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (chosen.id == "free") "Free" else "Price coming later", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(if (chosen.id == "free") "Always free" else "Monthly plan", color = Color.White.copy(alpha = .8f), fontSize = 11.sp)
                    }
                    Text(chosen.features.size.toString() + " perks", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Plan switcher
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CastDooPalette.SurfaceRaised).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            castDooDemoPlans.forEach { plan ->
                val on = plan.id == selected
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                        .background(if (on) CastDooPalette.Surface else Color.Transparent)
                        .clickable { selected = plan.id }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(plan.name, color = if (on) plan.accent.let { if (plan.id == "free") CastDooPalette.Text else it } else CastDooPalette.Muted, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, textAlign = TextAlign.Center)
                }
            }
        }

        Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("What you get", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                chosen.features.forEach { feature ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = target.first, modifier = Modifier.size(15.dp))
                        Text(feature, color = CastDooPalette.Text, fontSize = 12.sp)
                    }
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
            enabled = !(selected == activePlan),
            modifier = Modifier.fillMaxWidth().height(44.dp),
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(containerColor = target.first, contentColor = Color.White)
        ) { Text(if (selected == activePlan) "This is your plan" else if (selected == "free") "Switch to Free" else "Try " + chosen.name + " demo", fontSize = 14.sp, fontWeight = FontWeight.Bold) }
        if (activePlan != "free") TextButton(onClick = { manage = true }, modifier = Modifier.align(Alignment.CenterHorizontally).height(30.dp), contentPadding = PaddingValues(0.dp)) { Text("Manage demo plan", fontSize = 12.sp) }

        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = CastDooPalette.Muted, modifier = Modifier.size(14.dp))
            Text("Demo only. No payment is taken. Google Play billing connects later.", color = CastDooPalette.Muted, fontSize = 11.sp, lineHeight = 14.sp)
        }
        if (message.isNotBlank()) Text(message, color = CastDooPalette.Accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
