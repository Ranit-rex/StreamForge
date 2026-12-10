package app.streamforge.ui

import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/** Daily visit streak: opening the app and tapping the flame once a day keeps it going. */
internal object CastDooDailyStreak {
    private const val PREFS = "castdoo_daily_streak"

    private fun today(): Int {
        val now = System.currentTimeMillis()
        return ((now + java.util.TimeZone.getDefault().getOffset(now)) / 86_400_000L).toInt()
    }

    fun streak(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val gap = today() - prefs.getInt("last_day", -1)
        // A missed day ends the streak even before the next check-in.
        return if (gap > 1) 0 else prefs.getInt("streak", 0)
    }

    fun claimedToday(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("last_day", -1) == today()

    /** Returns the new streak length. Safe to call more than once a day. */
    fun claim(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val day = today()
        val last = prefs.getInt("last_day", -1)
        if (last == day) return prefs.getInt("streak", 1)
        val next = if (day - last == 1) prefs.getInt("streak", 0) + 1 else 1
        prefs.edit().putInt("last_day", day).putInt("streak", next).apply()
        return next
    }
}

private val StreakFlame = Color(0xFFE8754A)
private val PlusViolet = Color(0xFF8E7CE8)

/**
 * Top-right controls: a daily flame, the membership pass and the account avatar.
 * The flame pulses with a pink dot until today's check-in is done, which is the reason to open
 * the app every day. The pass chip shows the plan colour; Free invites an upgrade.
 */
@Composable
fun CastDooHeaderActions(planLabel: String, photoUrl: String?, onMembership: () -> Unit, onProfile: () -> Unit) {
    val context = LocalContext.current
    val fancy = remember { CastDooPerformance.animationsEnabled(context) }
    var streak by remember { mutableIntStateOf(CastDooDailyStreak.streak(context)) }
    var claimed by remember { androidx.compose.runtime.mutableStateOf(CastDooDailyStreak.claimedToday(context)) }
    val plan = planLabel.lowercase()
    val planName = when (plan) { "plus" -> "Plus"; "studio" -> "Studio"; else -> "Go Plus" }
    val planColors = when (plan) {
        "plus" -> listOf(Color(0xFF1763C6), PlusViolet)
        "studio" -> listOf(CastDooPalette.AccentPink, PlusViolet)
        else -> listOf(CastDooPalette.Accent, CastDooPalette.AccentPink)
    }
    val pulse = if (fancy && !claimed) rememberInfiniteTransition(label = "streak-pulse").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Reverse), label = "pulse"
    ).value else 0f

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        // Daily flame
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(if (claimed) CastDooPalette.PeachTint else CastDooPalette.Surface)
                .border(1.dp, if (claimed) StreakFlame.copy(alpha = .5f) else CastDooPalette.Rule, RoundedCornerShape(50))
                .castDooPress(cue = CastDooCue.Success) {
                    if (!claimed) {
                        streak = CastDooDailyStreak.claim(context)
                        CastDooActivity.record(context, "streak")
                        claimed = true
                    }
                }
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(Icons.Outlined.LocalFireDepartment, contentDescription = "Daily streak", tint = if (claimed) StreakFlame else CastDooPalette.Muted, modifier = Modifier.size(17.dp))
                Text(if (claimed) streak.toString() else "Claim", color = CastDooPalette.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            if (!claimed) Box(
                Modifier.align(Alignment.TopEnd).size(8.dp)
                    .background(CastDooPalette.AccentPink.copy(alpha = .55f + .45f * pulse), CircleShape)
            )
        }
        // Membership pass
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(Brush.linearGradient(planColors))
                .castDooPress(cue = CastDooCue.Select, onClick = onMembership)
                .padding(horizontal = 11.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Outlined.WorkspacePremium, contentDescription = "Membership", tint = Color.White, modifier = Modifier.size(16.dp))
                Text(planName, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        // Account avatar with a gradient ring
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Brush.sweepGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink, CastDooPalette.GlowLilac, CastDooPalette.Accent)))
                .castDooPress(cue = CastDooCue.Select, onClick = onProfile)
                .padding(2.5.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(35.dp).clip(CircleShape).background(CastDooPalette.Surface), contentAlignment = Alignment.Center) {
                if (!photoUrl.isNullOrBlank()) AsyncImage(
                    model = photoUrl, contentDescription = "Account profile",
                    modifier = Modifier.size(35.dp).clip(CircleShape), contentScale = ContentScale.Crop
                ) else Icon(Icons.Outlined.AccountCircle, contentDescription = "Account profile", tint = CastDooPalette.Accent, modifier = Modifier.size(30.dp))
            }
        }
    }
}
