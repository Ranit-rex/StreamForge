package app.castdoo.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val BetaBlue = Color(0xFF246FE5)
private val BetaInk = Color(0xFF1E1F27)
private val BetaMuted = Color(0xFF53566A)
private val BetaPale = Color(0xFFEAF2FF)

@Composable
internal fun AdminTesting(token: String) {
    var overview by remember { mutableStateOf(JSONObject()) }
    var users by remember { mutableStateOf(emptyList<JSONObject>()) }
    var selectedUid by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf(JSONObject()) }
    var search by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf("Connecting to Cloudflare…") }
    var overviewStatus by remember { mutableStateOf("Loading…") }
    var listStatus by remember { mutableStateOf("Loading…") }

    fun loadOverview() {
        adminRequest(token, "GET", "/api/admin/testing/overview", JSONObject()) { ok, data ->
            if (ok) { overview = data; overviewStatus = "Connected · Cloudflare"; message = "Live · refreshed just now" }
            else { overviewStatus = data.optString("error").ifBlank { "Unavailable" }; message = "Cloudflare overview request failed" }
            loading = false
        }
        adminRequest(token, "GET", "/api/admin/testing/users", JSONObject()) { ok, data ->
            if (ok) { users = data.optJSONArray("users").asBetaObjects(); listStatus = "Connected · ${users.size} testers" }
            else listStatus = data.optString("error").ifBlank { "Unavailable" }
        }
    }
    fun loadDetail(uid: String) {
        selectedUid = uid
        adminRequest(token, "GET", "/api/admin/testing/users/${android.net.Uri.encode(uid)}", JSONObject()) { ok, data ->
            if (ok) detail = data else message = data.optString("error", "Tester details unavailable")
        }
    }
    LaunchedEffect(token) {
        loadOverview()
        while (true) {
            delay(30_000)
            loadOverview()
            if (selectedUid.isNotBlank()) loadDetail(selectedUid)
        }
    }

    val firstDate = users.mapNotNull { betaLocalDate(it.optString("firstSeenAt")) }.minOrNull()
    val today = LocalDate.now(ZoneId.of("Asia/Kolkata"))
    val day = firstDate?.let { (ChronoUnit.DAYS.between(it, today) + 1).toInt().coerceIn(1,20) } ?: 0
    val days = 20
    val count = overview.optInt("totalUsers", users.size)
    val target = 12
    val activeToday = overview.optJSONArray("daily").asBetaObjects().firstOrNull { it.optString("event_day") == today.toString() }?.optInt("active_users") ?: 0
    val filtered = users.filter { u ->
        search.isBlank() || u.optString("username").contains(search, true) ||
            u.optString("email").contains(search, true) || u.optString("userId").contains(search, true)
    }

    Column(
        Modifier.fillMaxWidth().padding(bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("BETA PROGRAM", color = BetaBlue, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp)
                Text("Testing command center", color = BetaInk, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(message, color = BetaMuted, fontSize = 11.sp)
                Text("Testing Overview · $overviewStatus", color = if (overviewStatus.startsWith("Connected")) Color(0xFF1F7157) else BetaMuted, fontSize = 10.sp)
                Text("Testing List · $listStatus", color = if (listStatus.startsWith("Connected")) Color(0xFF1F7157) else BetaMuted, fontSize = 10.sp)
            }
            TextButton(onClick = { loading = true; loadOverview() }) { Text(if (loading) "Loading" else "Refresh") }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            BetaMetric("Cooldown", "${overview.optInt("cooldownDays", 2)}", "days", Modifier.weight(1f))
            BetaMetric("Status", if (day >= 20) "REVIEW" else "LIVE", "beta cycle", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            BetaMetric("Testers", "$count / $target", "unique beta logins", Modifier.weight(1f))
            BetaMetric("Active today", activeToday.toString(), "today", Modifier.weight(1f))
        }
        Surface(color = Color.White, shape = RoundedCornerShape(17.dp), shadowElevation = 1.dp) {
            Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Current Day", color = BetaInk, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("$day / $days", color = BetaBlue, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
                Box(Modifier.fillMaxWidth().height(8.dp).background(Color(0xFFE6EDF7), RoundedCornerShape(20.dp))) {
                    Box(Modifier.fillMaxWidth((day.toFloat() / days).coerceIn(0f,1f)).fillMaxHeight().background(BetaBlue, RoundedCornerShape(20.dp)))
                }
                Text("20-day beta tracking window", color = BetaMuted, fontSize = 10.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            BetaMetric("Active time", betaDuration(overview.optLong("activeSeconds",0L)), "all testers", Modifier.weight(1f))
            BetaMetric("Sessions · 20d", overview.optInt("sessions",0).toString(), "recorded sessions", Modifier.weight(1f))
        }
        if (selectedUid.isNotBlank()) BetaTesterDetails(detail) {
            selectedUid = ""
            detail = JSONObject()
        }

        Text("TESTER DIRECTORY", color = BetaMuted, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.3.sp)
        OutlinedTextField(
            value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("Search username, email or user ID") },
            shape = RoundedCornerShape(13.dp)
        )
        if (filtered.isEmpty()) {
            Surface(color = Color.White, shape = RoundedCornerShape(15.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(if (loading) "Loading testers…" else "No beta testers yet", color = BetaInk, fontWeight = FontWeight.SemiBold)
                    Text("New accounts appear after their first sign-in on the beta build.", color = BetaMuted, fontSize = 11.sp)
                }
            }
        } else filtered.forEach { user ->
            Surface(
                color = if (user.optString("userId") == selectedUid) BetaPale else Color.White,
                shape = RoundedCornerShape(15.dp), shadowElevation = 1.dp,
                modifier = Modifier.fillMaxWidth().clickable { loadDetail(user.optString("userId")) }
            ) {
                Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(user.optString("username", "CastDoo Tester"), color = BetaInk, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(user.optString("email", "Email unavailable"), color = BetaMuted, fontSize = 10.sp)
                        }
                        Text(betaDuration(user.optLong("activeSeconds",0L)), color = BetaBlue, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("${user.optInt("sessions",0)} sessions", color = BetaMuted, fontSize = 10.sp)
                        Text("Recordings ${user.optInt("recordingStarts",0)}", color = BetaMuted, fontSize = 10.sp)
                        Text("Stream ${user.optInt("streamStarts",0)}", color = BetaMuted, fontSize = 10.sp)
                    }
                    Text("Last seen · ${betaStamp(user.optString("lastSeenAt"))}  ·  ${user.optString("appVersion","")}", color = BetaMuted, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun BetaMetric(label: String, value: String, caption: String, modifier: Modifier = Modifier) {
    Surface(modifier, color = Color.White, shape = RoundedCornerShape(15.dp), shadowElevation = 1.dp) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, color = BetaMuted, fontSize = 10.sp)
            Text(value, color = BetaInk, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(caption, color = BetaMuted, fontSize = 9.sp)
        }
    }
}

@Composable
private fun BetaTesterDetails(data: JSONObject, onClose: () -> Unit) {
    val user = data.optJSONObject("user") ?: JSONObject()
    val daily = data.optJSONArray("daily").asBetaObjects()
    val events = data.optJSONArray("events").asBetaObjects()
    val firstDate = betaLocalDate(user.optString("firstSeenAt")) ?: LocalDate.now(ZoneId.of("Asia/Kolkata"))
    val today = LocalDate.now(ZoneId.of("Asia/Kolkata"))
    val totalDays = (ChronoUnit.DAYS.between(firstDate, today) + 1).toInt().coerceIn(1,20)
    val dailyByDate = daily.associateBy { it.optString("day") }
    val activeDays = daily.count { it.optLong("activeSeconds",0L) > 0 || it.optInt("sessions") > 0 }
    val skippedDays = (totalDays - activeDays).coerceAtLeast(0)
    Surface(color = Color.White, shape = RoundedCornerShape(17.dp), shadowElevation = 1.dp) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("TESTER PROFILE", color = BetaBlue, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                    Text(user.optString("username","Tester"), color = BetaInk, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(user.optString("email",""), color = BetaMuted, fontSize = 10.sp)
                }
                TextButton(onClick = onClose) { Text("Close") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BetaMetric("Active days", "$activeDays", "of 20", Modifier.weight(1f))
                BetaMetric("Skipped", "$skippedDays", "days", Modifier.weight(1f))
                BetaMetric("Sessions", daily.sumOf { it.optInt("sessions") }.toString(), "recorded", Modifier.weight(1f))
            }
            Text("DAILY ACTIVITY", color = BetaInk, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            (0 until totalDays).forEach { index ->
                val date = firstDate.plusDays(index.toLong())
                val item = dailyByDate[date.toString()] ?: JSONObject()
                val state = if (item.optLong("activeSeconds",0L) > 0 || item.optInt("sessions") > 0) "ACTIVE" else "SKIPPED"
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Day ${index + 1} · $date", color = BetaInk, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text("${betaDuration(item.optLong("activeSeconds",0L))} · ${item.optInt("sessions")} sessions · ${item.optInt("streamStarts")} streams", color = BetaMuted, fontSize = 9.sp)
                    }
                    Text(state, color = if (state=="ACTIVE") Color(0xFF1F7157) else if (state=="SKIPPED") Color(0xFFB36B00) else BetaMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                HorizontalDivider(color = Color(0xFFE9EEF5))
            }
            Text("DAILY TIME WINDOW", color = BetaInk, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            (0 until totalDays).reversed().forEach { index ->
                val date = firstDate.plusDays(index.toLong()).toString()
                val dayEvents = events.filter { it.optString("day") == date }.sortedBy { it.optString("occurredAt") }
                val start = dayEvents.firstOrNull { it.optString("type") == "app_session" }?.optString("occurredAt").orEmpty()
                val end = dayEvents.lastOrNull { it.optString("type") == "active_time" }?.optString("occurredAt").orEmpty()
                if (start.isNotBlank() || end.isNotBlank()) Text("$date · ${betaStamp(start)} → ${betaStamp(end)}", color = BetaMuted, fontSize = 10.sp)
            }
            Text("RECENT EVENTS", color = BetaInk, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            if (events.isEmpty()) Text("No feature events recorded yet.", color = BetaMuted, fontSize = 10.sp)
            events.take(25).forEach { event ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(event.optString("type").replace('_',' '), color = BetaInk, fontSize = 10.sp, modifier = Modifier.weight(1f))
                    Text(betaStamp(event.optString("occurredAt")), color = BetaMuted, fontSize = 9.sp)
                }
            }
            Text("Device · ${user.optString("deviceModel","Unknown")}   Build · ${user.optString("appVersion","Unknown")}", color = BetaMuted, fontSize = 9.sp)
        }
    }
}

private fun JSONArray?.asBetaObjects(): List<JSONObject> {
    val a = this ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
}

private fun betaDuration(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0)
    val hours = safe / 3600
    val minutes = (safe % 3600) / 60
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}

private fun betaLocalDate(value: String): LocalDate? = runCatching {
    runCatching { OffsetDateTime.parse(value).atZoneSameInstant(ZoneId.of("Asia/Kolkata")).toLocalDate() }
        .getOrElse { Instant.parse(value).atZone(ZoneId.of("Asia/Kolkata")).toLocalDate() }
}.getOrNull()

private fun betaStamp(value: String): String {
    if (value.isBlank() || value == "null") return "—"
    return runCatching {
        DateTimeFormatter.ofPattern("dd MMM, hh:mm a", Locale.getDefault())
            .withZone(ZoneId.of("Asia/Kolkata")).format(Instant.parse(value))
    }.getOrElse { runCatching { DateTimeFormatter.ofPattern("dd MMM, hh:mm a", Locale.getDefault()).format(OffsetDateTime.parse(value)) }.getOrElse { value } }
}
