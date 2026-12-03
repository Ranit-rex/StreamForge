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
    var message by remember { mutableStateOf("Loading beta testing data…") }

    fun loadOverview() {
        adminRequest(token, "GET", "/api/admin/testing/overview", JSONObject()) { ok, data ->
            if (ok) { overview = data; message = "Live · refreshed just now" }
            else message = data.optString("error", "Testing overview unavailable")
            loading = false
        }
        adminRequest(token, "GET", "/api/admin/testing/users", JSONObject()) { ok, data ->
            if (ok) users = data.optJSONArray("users").asBetaObjects()
            else message = data.optString("error", "Tester list unavailable")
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

    val day = overview.optInt("currentDay", 0)
    val days = overview.optInt("totalDays", 20).coerceAtLeast(1)
    val count = overview.optInt("testerCount", users.size)
    val target = overview.optInt("targetTesters", 12)
    val filtered = users.filter { u ->
        search.isBlank() || u.optString("username").contains(search, true) ||
            u.optString("email").contains(search, true) || u.optString("uid").contains(search, true)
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
            }
            TextButton(onClick = { loading = true; loadOverview() }) { Text(if (loading) "Loading" else "Refresh") }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            BetaMetric("Cooldown", "${overview.optInt("cooldownDays", 2)}", "days", Modifier.weight(1f))
            BetaMetric("Status", overview.optString("status", "—"), "beta cycle", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            BetaMetric("Testers", "$count / $target", "unique beta logins", Modifier.weight(1f))
            BetaMetric("Active today", overview.optInt("activeToday", 0).toString(), "today", Modifier.weight(1f))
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
            BetaMetric("Active time", betaDuration(overview.optLong("totalActiveSeconds",0L)), "all testers", Modifier.weight(1f))
            BetaMetric("Sessions · 24h", overview.optInt("sessions24h",0).toString(), "recent sessions", Modifier.weight(1f))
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
                color = if (user.optString("uid") == selectedUid) BetaPale else Color.White,
                shape = RoundedCornerShape(15.dp), shadowElevation = 1.dp,
                modifier = Modifier.fillMaxWidth().clickable { loadDetail(user.optString("uid")) }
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
                        Text("${user.optInt("daysActive",0)} active days", color = BetaMuted, fontSize = 10.sp)
                        Text("${user.optInt("sessions",0)} sessions", color = BetaMuted, fontSize = 10.sp)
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
    val sessions = data.optJSONArray("sessions").asBetaObjects()
    val events = data.optJSONArray("events").asBetaObjects()
    val activeDays = daily.count { it.optString("status") == "ACTIVE" }
    val skippedDays = daily.count { it.optString("status") == "SKIPPED" }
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
                BetaMetric("Sessions", sessions.size.toString(), "recorded", Modifier.weight(1f))
            }
            Text("DAILY ACTIVITY", color = BetaInk, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            daily.forEach { item ->
                val state = item.optString("status")
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Day ${item.optInt("dayNumber")} · ${item.optString("day")}", color = BetaInk, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text("${betaDuration(item.optLong("activeSeconds",0L))} · ${item.optInt("sessions")} sessions · ${item.optInt("streamStarts")} streams", color = BetaMuted, fontSize = 9.sp)
                    }
                    Text(state, color = if (state=="ACTIVE") Color(0xFF1F7157) else if (state=="SKIPPED") Color(0xFFB36B00) else BetaMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                HorizontalDivider(color = Color(0xFFE9EEF5))
            }
            Text("SESSION TIMELINE", color = BetaInk, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            if (sessions.isEmpty()) Text("No session data yet.", color = BetaMuted, fontSize = 10.sp)
            sessions.take(25).forEach { session ->
                Column(Modifier.fillMaxWidth().background(BetaPale, RoundedCornerShape(9.dp)).padding(9.dp)) {
                    Text(betaStamp(session.optString("startedAt")) + "  →  " + betaStamp(session.optString("lastHeartbeatAt")), color = BetaInk, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    Text("${betaDuration(session.optLong("activeSeconds",0L))} active · ${session.optString("status","")}", color = BetaMuted, fontSize = 9.sp)
                }
            }
            Text("RECENT EVENTS", color = BetaInk, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            if (events.isEmpty()) Text("No feature events recorded yet.", color = BetaMuted, fontSize = 10.sp)
            events.take(25).forEach { event ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(event.optString("type").replace('_',' '), color = BetaInk, fontSize = 10.sp, modifier = Modifier.weight(1f))
                    Text(betaStamp(event.optString("createdAt")), color = BetaMuted, fontSize = 9.sp)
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

private fun betaStamp(value: String): String {
    if (value.isBlank() || value == "null") return "—"
    return runCatching {
        DateTimeFormatter.ofPattern("dd MMM, hh:mm a", Locale.getDefault())
            .withZone(ZoneId.systemDefault()).format(Instant.parse(value))
    }.getOrElse { value }
}
