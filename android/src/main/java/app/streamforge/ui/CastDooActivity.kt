package app.streamforge.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local activity record: XP, level, daily quests, badges and a short feed. It only counts what
 * happens on this phone (recording, going live, joining a party, gaining followers, the daily flame).
 */
internal object CastDooActivity {
    private const val PREFS = "castdoo_activity"
    /** Bumped on every event so screens showing activity redraw. */
    val version = mutableIntStateOf(0)

    private val xpFor = mapOf("streak" to 20, "record" to 30, "live" to 40, "party" to 25, "follow" to 15)
    private val titleFor = mapOf(
        "streak" to "Claimed the daily flame",
        "record" to "Started a recording",
        "live" to "Went live",
        "party" to "Joined a party",
        "follow" to "Gained a follower"
    )

    private fun day(): Int {
        val now = System.currentTimeMillis()
        return ((now + java.util.TimeZone.getDefault().getOffset(now)) / 86_400_000L).toInt()
    }

    fun record(context: Context, kind: String) {
        val xp = xpFor[kind] ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val today = day()
        val doneToday = prefs.getStringSet("quests_$today", emptySet()).orEmpty().toMutableSet()
        doneToday.add(kind)
        val feed = JSONArray(prefs.getString("feed", "[]"))
        val next = JSONArray()
        next.put(JSONObject().put("k", kind).put("t", System.currentTimeMillis()))
        for (i in 0 until minOf(feed.length(), 24)) next.put(feed.get(i))
        prefs.edit()
            .putInt("xp", prefs.getInt("xp", 0) + xp)
            .putInt("count_$kind", prefs.getInt("count_$kind", 0) + 1)
            .putStringSet("quests_$today", doneToday)
            .putString("feed", next.toString())
            .apply()
        version.intValue = version.intValue + 1
    }

    fun xp(context: Context): Int = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("xp", 0)
    fun level(xp: Int): Int = xp / 100 + 1
    fun count(context: Context, kind: String): Int = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("count_$kind", 0)
    fun doneToday(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("quests_${day()}", emptySet()).orEmpty()

    data class FeedItem(val title: String, val time: Long)

    fun feed(context: Context): List<FeedItem> {
        val array = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("feed", "[]"))
        return (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            FeedItem(titleFor[item.optString("k")] ?: return@mapNotNull null, item.optLong("t"))
        }
    }
}

private data class Quest(val kind: String, val title: String, val hint: String, val alt: String? = null)

private data class Badge(val title: String, val hint: String, val color: Color, val unlocked: Boolean)

private fun timeAgo(time: Long): String {
    val minutes = ((System.currentTimeMillis() - time) / 60_000L).coerceAtLeast(0)
    return when {
        minutes < 1 -> "Just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 1440 -> "${minutes / 60} h ago"
        else -> "${minutes / 1440} d ago"
    }
}

@Composable
internal fun CastDooActivityTab() {
    val context = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val tick = CastDooActivity.version.intValue
    val xp = CastDooActivity.xp(context)
    val level = CastDooActivity.level(xp)
    val into = xp % 100
    val done = CastDooActivity.doneToday(context)
    val streak = CastDooDailyStreak.streak(context)
    val followerCount = CastDooSocialCache.myProfile?.followersCount ?: 0
    val quests = listOf(
        Quest("streak", "Claim the daily flame", "Tap the flame in the top bar"),
        Quest("record", "Record a clip", "Start a screen recording"),
        Quest("live", "Go live or join a party", "Stream, or hop into a party room", alt = "party")
    )
    val badges = listOf(
        Badge("First clip", "Record once", Color(0xFF3D7BE8), CastDooActivity.count(context, "record") >= 1),
        Badge("On air", "Go live once", Color(0xFFD96A9D), CastDooActivity.count(context, "live") >= 1),
        Badge("Party starter", "Join a party", Color(0xFF8E7CE8), CastDooActivity.count(context, "party") >= 1),
        Badge("Social", "Reach 3 followers", Color(0xFF2FA878), followerCount >= 3),
        Badge("3 day streak", "Keep the flame 3 days", Color(0xFFE8754A), streak >= 3),
        Badge("Week warrior", "Keep the flame 7 days", Color(0xFFE8754A), streak >= 7),
        Badge("Level 5", "Reach level 5", Color(0xFF1763C6), level >= 5)
    )
    val feed = remember(tick) { CastDooActivity.feed(context).take(6) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Level card
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF1763C6), Color(0xFFD96A9D))))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Level $level", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                    Text("$into of 100 xp to level ${level + 1}", color = Color.White.copy(alpha = .88f), fontSize = 12.sp)
                }
                Text("$xp xp", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = .28f))) {
                Box(Modifier.fillMaxWidth(into / 100f).height(8.dp).clip(RoundedCornerShape(50)).background(Color.White))
            }
        }
        // Daily quests
        ActivityCard("Today's quests") {
            quests.forEach { quest ->
                val ok = quest.kind in done || (quest.alt != null && quest.alt in done)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(if (ok) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, contentDescription = null, tint = if (ok) Color(0xFF2FA878) else CastDooPalette.Muted, modifier = Modifier.size(20.dp))
                    Column(Modifier.weight(1f)) {
                        Text(quest.title, color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(quest.hint, color = CastDooPalette.Muted, fontSize = 11.sp)
                    }
                    Text(if (ok) "Done" else "+${when (quest.kind) { "streak" -> 20; "record" -> 30; else -> 40 }} xp", color = if (ok) Color(0xFF2FA878) else CastDooPalette.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        // Badges
        ActivityCard("Badges") {
            badges.chunked(4).forEach { rowItems ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowItems.forEach { badge ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Box(
                                Modifier.size(44.dp).clip(CircleShape)
                                    .background(if (badge.unlocked) badge.color else CastDooPalette.SurfaceRaised)
                                    .border(1.dp, if (badge.unlocked) badge.color else CastDooPalette.Rule, CircleShape),
                                contentAlignment = Alignment.Center
                            ) { Text(badge.title.first().toString(), color = if (badge.unlocked) Color.White else CastDooPalette.Muted, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
                            Text(badge.title, color = if (badge.unlocked) CastDooPalette.Text else CastDooPalette.Muted, fontSize = 10.sp, maxLines = 1, fontWeight = FontWeight.Medium)
                        }
                    }
                    repeat(4 - rowItems.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
        // Recent activity
        ActivityCard("Recent activity") {
            if (feed.isEmpty()) Text("Nothing yet. Claim the flame, record a clip or go live and it shows up here.", color = CastDooPalette.Muted, fontSize = 12.sp, lineHeight = 17.sp)
            feed.forEach { item ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(CastDooPalette.Accent))
                    Text(item.title, Modifier.padding(start = 10.dp).weight(1f), color = CastDooPalette.Text, fontSize = 13.sp)
                    Text(timeAgo(item.time), color = CastDooPalette.Muted, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun ActivityCard(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CastDooPalette.Surface)
            .border(1.dp, CastDooPalette.Rule, RoundedCornerShape(18.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Text(title, color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        content()
    }
}

/** Its own page: a week of flames on top, then level, quests, badges and the recent feed. */
@Composable
internal fun CastDooActivityScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val tick = CastDooActivity.version.intValue
    val claimed = remember { androidx.compose.runtime.mutableStateOf(CastDooDailyStreak.claimedToday(context)) }
    val streak = remember(claimed.value) { CastDooDailyStreak.streak(context) }
    val letters = "SMTWTFS"
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(CastDooPalette.SurfaceRaised).clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) { Text("‹", color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
            Text("Activity", color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        }
        // The week: lit circles are days the flame was kept
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CastDooPalette.PeachTint).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (streak == 0) "Start your flame" else "$streak day flame", color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    Text(if (claimed.value) "Kept for today. Come back tomorrow." else "Claim today to keep it going.", color = CastDooPalette.Muted, fontSize = 12.sp)
                }
                if (!claimed.value) Box(
                    Modifier.clip(RoundedCornerShape(50)).background(Brush.linearGradient(listOf(Color(0xFFE8754A), Color(0xFFD96A9D))))
                        .clickable {
                            CastDooDailyStreak.claim(context)
                            CastDooActivity.record(context, "streak")
                            claimed.value = true
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) { Text("Claim", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                for (i in 6 downTo 0) {
                    val lit = if (claimed.value) i < streak else i >= 1 && i - 1 < streak
                    val dow = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, -i) }.get(java.util.Calendar.DAY_OF_WEEK)
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            Modifier.size(34.dp).clip(CircleShape)
                                .background(if (lit) Color(0xFFE8754A) else Color.White.copy(alpha = .7f))
                                .border(if (i == 0) 2.dp else 0.dp, if (i == 0) CastDooPalette.Text else Color.Transparent, CircleShape),
                            contentAlignment = Alignment.Center
                        ) { if (lit) Text("✓", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                        Text(letters[dow - 1].toString(), color = CastDooPalette.Muted, fontSize = 11.sp)
                    }
                }
            }
        }
        CastDooActivityTab()
    }
}
