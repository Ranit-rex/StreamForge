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

private val TestingBlue = Color(0xFF246FE5)
private val TestingInk = Color(0xFF1E1F27)
private val TestingMuted = Color(0xFF53566A)
private val TestingCard = Color(0xFFF0F5FC)

@Composable
internal fun AdminTesting(token: String) {
    var overview by remember { mutableStateOf(JSONObject()) }
    var testers by remember { mutableStateOf(emptyList<JSONObject>()) }
    var detail by remember { mutableStateOf(JSONObject()) }
    var selectedUid by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var detailLoading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Loading beta testing data…") }

    fun refreshOverview() {
        adminRequest(token, "GET", "/api/admin/testing/overview", JSONObject()) { ok, data ->
            loading = false
            if (ok) {
                overview = data
                testers = data.optJSONArray("testers").asObjects()
                status = "Updated just now · auto-refresh every 30 seconds"
                if (selectedUid.isNotBlank()) {
                    val exists = testers.any { it.optString("uid") == selectedUid }
                    if (!exists) { selectedUid = ""; detail = JSONObject() }
                }
            } else status = data.optString("error", "Beta testing data is unavailable")
        }
    }

    fun loadTester(uid: String) {
        selectedUid = uid
        detailLoading = true
        adminRequest(token, "GET", "/api/admin/testing/testers/${java.net.URLEncoder.encode(uid, "UTF-8")}", JSONObject()) { ok, data ->
            detailLoading = false
            if (ok) detail = data else status = data.optString("error", "Could not load tester details")
        }
    }

    LaunchedEffect(token, selectedUid) {
        refreshOverview()
        while (true) {
            delay(30_000)
            refreshOverview()
            if (selectedUid.isNotBlank()) loadTester(selectedUid)
        }
    }

    val currentDay = overview.optInt("currentDay", 0)
    val totalDays = overview.optInt("totalDays", 20).coerceAtLeast(1)
    val progress = (currentDay.toFloat() / totalDays.toFloat()).coerceIn(0f, 1f)
    val testerCount = overview.optInt("testerCount", testers.size)
    val targetTesters = overview.optInt("targetTesters", 12)
    val activeToday = overview.optInt("activeToday", 0)
    val totalMinutes = overview.optLong("totalActiveSeconds", 0L) / 60L
    val filtered = testers.filter {
        query.isBlank() || it.optString("displayName").contains(query, true) ||
            it.optString("email").contains(query, true) || it.optString("uid").contains(query, true)
    }

    Column(
        Modifier.fillMaxWidth().padding(bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("BETA TESTING", color = TestingBlue, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.6.sp)
                Text("Testing command center", color = TestingInk, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Text(status, color = TestingMuted, fontSize = 11.sp)
            }
            TextButton(onClick = { loading = true; refreshOverview() }) { Text(if (loading) "Loading…" else "Refresh") }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            TestingStatCard("Cooldown", "${overview.optInt("cooldownDays", 2)}", "days", Modifier.weight(1f))
            TestingStatCard("Status", overview.optString("status", "—"), "beta phase", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            TestingStatCard("Testers", "$testerCount / $targetTesters", "unique beta logins", Modifier.weight(1f))
            TestingStatCard("Active today", activeToday.toString(), "of $testerCount testers", Modifier.weight(1f))
        }

        Surface(color = Color.White, shape = RoundedCornerShape(18.dp), shadowElevation = 1.dp) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Current Day", color = TestingInk, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("$currentDay / $totalDays", color = TestingBlue, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                Box(Modifier.fillMaxWidth().height(8.dp).background(Color(0xFFE5ECF6), RoundedCornerShape(20.dp))) {
                    Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(TestingBlue, RoundedCornerShape(20.dp)))
                }
                Text("Beta testing timeline · 20-day tracking window", color = TestingMuted, fontSize = 11.sp)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            TestingStatCard("Total active time", testingDuration(overview.optLong("totalActiveSeconds", 0L)), "all testers", Modifier.weight(1f))
            TestingStatCard("Sessions · 24h", overview.optInt("sessionCount24h", 0).toString(), "recent sessions", Modifier.weight(1f))
        }

        if (selectedUid.isNotBlank()) {
            TesterDetailPanel(detail, detailLoading, onBack = { selectedUid = ""; detail = JSONObject() })
        }

        Text("TESTER DIRECTORY", color = TestingMuted, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Search name, email or Firebase ID") },
            shape = RoundedCornerShape(14.dp)
        )
        if (filtered.isEmpty()) {
            Surface(color = Color.White, shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    Text(if (loading) "Loading testers…" else "No beta testers found", color = TestingInk, fontWeight = FontWeight.SemiBold)
                    Text("New accounts will appear after they sign in to the beta build.", color = TestingMuted, fontSize = 12.sp)
                }
            }
        } else {
            filtered.forEach { tester ->
                val uid = tester.optString("uid")
                val isSelected = uid == selectedUid
                Surface(
                    color = if (isSelected) Color(0xFFEAF2FF) else Color.White,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().clickable { loadTester(uid) },
                    shadowElevation = 1.dp
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(tester.optString("displayName", "CastDoo Tester"), color = TestingInk, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(tester.optString("email", "Email unavailable"), color = TestingMuted, fontSize = 11.sp)
                            }
                            Text(testingDuration(tester.optLong("activeSeconds", 0L)), color = TestingBlue, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("${tester.optInt("daysActive", 0)} active days", color = TestingMuted, fontSize = 11.sp)
                            Text("${tester.optInt("sessions", 0)} sessions", color = TestingMuted, fontSize = 11.sp)
                            Text("${tester.optInt("streamStarts", 0)} streams", color = TestingMuted, fontSize = 11.sp)
                            Text("${tester.optInt("recordingStarts", 0)} recordings", color = TestingMuted, fontSize = 11.sp)
                            Text("${tester.optInt("partyJoins", 0)} party joins", color = TestingMuted, fontSize = 11.sp)
                            Text("${tester.optInt("skippedSteps", 0)} skipped steps", color = TestingMuted, fontSize = 11.sp)
                        }
                        Text("Last active · ${testingStamp(tester.optString("lastSeenAt"))}", color = TestingMuted, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun TestingStatCard(label: String, value: String, caption: String, modifier: Modifier = Modifier) {
    Surface(modifier, color = Color.White, shape = RoundedCornerShape(16.dp), shadowElevation = 1.dp) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, color = TestingMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Text(value, color = TestingInk, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(caption, color = TestingMuted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun TesterDetailPanel(data: JSONObject, loading: Boolean, onBack: () -> Unit) {
    val tester = data.optJSONObject("tester") ?: JSONObject()
    val sessions = data.optJSONArray("sessions").asObjects()
    val daily = data.optJSONArray("daily").asObjects()
    val events = data.optJSONArray("events").asObjects()
    val activeDays = daily.count { it.optString("status") == "ACTIVE" }
    val skippedDays = daily.count { it.optString("status") == "SKIPPED" }
    val totalSeconds = daily.sumOf { it.optLong("activeSeconds", 0L) }
    Surface(color = Color.White, shape = RoundedCornerShape(18.dp), shadowElevation = 1.dp) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("TESTER PROFILE", color = TestingBlue, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
                    Text(tester.optString("displayName", "Tester details"), color = TestingInk, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(tester.optString("email", ""), color = TestingMuted, fontSize = 11.sp)
                }
                TextButton(onClick = onBack) { Text("Close") }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TestingMiniMetric("Active", "$activeDays days", Modifier.weight(1f))
                TestingMiniMetric("Skipped", "$skippedDays days", Modifier.weight(1f))
                TestingMiniMetric("Total", testingDuration(totalSeconds), Modifier.weight(1f))
            }
            Text("Daily activity · local times shown in device timezone", color = TestingInk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            daily.forEach { row ->
                val status = row.optString("status")
                val color = when (status) {
                    "ACTIVE" -> Color(0xFF1F7157)
                    "SKIPPED" -> Color(0xFFB36B00)
                    else -> TestingMuted
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Day ${row.optInt("dayNumber")} · ${row.optString("day")}", color = TestingInk, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text("${testingDuration(row.optLong("activeSeconds", 0L))} · ${row.optInt("sessions")} sessions · ${row.optInt("streamStarts")} streams · ${row.optInt("recordingStarts")} recordings · ${row.optInt("screenShareStarts")} screen shares · ${row.optInt("partyJoins")} party joins · ${row.optInt("skippedSteps")} skipped actions", color = TestingMuted, fontSize = 10.sp)
                    }
                    Text(status, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                HorizontalDivider(color = Color(0xFFE9EEF5))
            }
            Text("SESSION TIMELINE", color = TestingInk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (sessions.isEmpty()) Text("No session details yet.", color = TestingMuted, fontSize = 11.sp)
            sessions.take(30).forEach { session ->
                Column(Modifier.fillMaxWidth().background(TestingCard, RoundedCornerShape(10.dp)).padding(10.dp)) {
                    Text("${testingStamp(session.optString("startedAt"))} → ${if (session.isNull("endedAt")) "In progress" else testingStamp(session.optString("endedAt"))}", color = TestingInk, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text("${testingDuration(session.optLong("activeSeconds", 0L))} active · ${session.optString("status")}", color = TestingMuted, fontSize = 10.sp)
                }
            }
            Text("RECENT EVENTS", color = TestingInk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (events.isEmpty()) Text("No feature events recorded yet.", color = TestingMuted, fontSize = 11.sp)
            events.take(30).forEach { event ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(event.optString("type").replace('_', ' '), color = TestingInk, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    Text(testingStamp(event.optString("createdAt")), color = TestingMuted, fontSize = 10.sp)
                }
            }
            Text("First beta login · ${testingStamp(tester.optString("firstBetaLoginAt"))}", color = TestingMuted, fontSize = 10.sp)
            Text("Last seen · ${testingStamp(tester.optString("lastSeenAt"))}", color = TestingMuted, fontSize = 10.sp)
            Text("Device · ${tester.optString("device", "Not reported")}   Build · ${tester.optString("appVersion", "Unknown")} (${tester.optInt("versionCode", 0)})", color = TestingMuted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun TestingMiniMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, color = TestingCard, shape = RoundedCornerShape(10.dp)) {
        Column(Modifier.padding(9.dp)) {
            Text(label, color = TestingMuted, fontSize = 10.sp)
            Text(value, color = TestingInk, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }
}

private fun JSONArray?.asObjects(): List<JSONObject> {
    val array = this ?: return emptyList()
    return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
}

private fun testingDuration(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0)
    val hours = safe / 3600
    val minutes = (safe % 3600) / 60
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}

private fun testingStamp(value: String): String {
    if (value.isBlank() || value == "null") return "—"
    return runCatching {
        DateTimeFormatter.ofPattern("dd MMM, hh:mm a", Locale.getDefault())
            .withZone(ZoneId.systemDefault()).format(Instant.parse(value))
    }.getOrElse { value }
}
