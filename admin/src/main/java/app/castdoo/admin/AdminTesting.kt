// Build 1223 baseline: compact D1-D20 testing analytics layout.
package app.castdoo.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val BetaBlue = Color(0xFF246FE5)
private val BetaInk = Color(0xFF1E1F27)
private val BetaMuted = Color(0xFF53566A)
private val BetaPale = Color(0xFFEAF2FF)
private val BetaGreen = Color(0xFF1F8A61)
private val BetaRed = Color(0xFFC04452)
private val BetaNeutral = Color(0xFF8A8D98)
private val BetaNoData = Color(0xFF05070A)

@Composable
internal fun AdminTesting(
    savedPassword: String = "",
    savePassword: (String) -> Unit = {},
    onBack: (() -> Unit)? = null
) {
    var sessionToken by remember { mutableStateOf("") }
    var password by remember { mutableStateOf(savedPassword) }
    var rememberPassword by remember { mutableStateOf(savedPassword.isNotBlank()) }
    var loggingIn by remember { mutableStateOf(false) }
    var loginError by remember { mutableStateOf("") }

    if (sessionToken.isBlank()) {
        Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (onBack != null) TextButton(onClick = onBack) { Text("Back to Admin login") }
            Text("CASTDOO · BETA", color = BetaBlue, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
            Text("Testing Analytics", color = BetaInk, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("Enter the private testing password to open the beta dashboard.", color = BetaMuted, fontSize = 13.sp)
            OutlinedTextField(value = password, onValueChange = { password = it; loginError = "" }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Testing password") }, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), shape = RoundedCornerShape(13.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = rememberPassword, onCheckedChange = { rememberPassword = it; if (!it) savePassword("") })
                Column(Modifier.weight(1f)) {
                    Text("Remember on this device", color = BetaInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text("Encrypted storage · only on this Admin device", color = BetaMuted, fontSize = 10.sp)
                }
            }
            if (loginError.isNotBlank()) Text(loginError, color = BetaRed, fontSize = 12.sp)
            Button(onClick = {
                loggingIn = true
                testingCloudflareLogin(password) { ok, data ->
                    loggingIn = false
                    if (ok && data.optString("token").isNotBlank()) {
                        sessionToken = data.optString("token")
                        if (rememberPassword) savePassword(password) else savePassword("")
                        password = ""
                    } else loginError = data.optString("error", "Incorrect password or service unavailable.")
                }
            }, enabled = password.isNotBlank() && !loggingIn, modifier = Modifier.fillMaxWidth()) { Text(if (loggingIn) "Verifying…" else "Unlock Testing Analytics") }
        }
        return
    }
    AdminTestingDashboard(sessionToken)
}

@Composable
private fun AdminTestingDashboard(token: String) {
    var overview by remember { mutableStateOf(JSONObject()) }
    var users by remember { mutableStateOf(emptyList<JSONObject>()) }
    var selectedUid by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf(JSONObject()) }
    var search by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf("Connecting to Cloudflare…") }
    var page by remember { mutableStateOf("ALL") }

    fun refresh() {
        loading = true
        testingCloudflareRequest(token, "GET", "/admin/overview") { ok, data ->
            if (ok) { overview = data; message = "Live · refreshed just now" }
            else message = data.optString("error", "Overview unavailable")
            loading = false
        }
        testingCloudflareRequest(token, "GET", "/admin/users") { ok, data ->
            if (ok) users = data.optJSONArray("users").asBetaObjects()
            else message = data.optString("error", "Tester list unavailable")
        }
    }
    fun openTester(uid: String) {
        selectedUid = uid
        page = "DETAIL"
        detail = JSONObject()
        testingCloudflareRequest(token, "GET", "/admin/users/${android.net.Uri.encode(uid)}") { ok, data ->
            if (ok) detail = data else message = data.optString("error", "Tester details unavailable")
        }
    }
    LaunchedEffect(token) {
        refresh()
        while (true) {
            delay(30_000)
            refresh()
            if (selectedUid.isNotBlank()) {
                testingCloudflareRequest(token, "GET", "/admin/users/${android.net.Uri.encode(selectedUid)}") { ok, data -> if (ok) detail = data }
            }
        }
    }

    val today = LocalDate.now(ZoneId.of("Asia/Kolkata"))
    val activeToday = overview.optInt("activeToday", 0)
    val filtered = users.filter { u ->
        search.isBlank() || u.optString("username").contains(search, true) ||
            u.optString("email").contains(search, true) || u.optString("userId").contains(search, true)
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("CASTDOO · BETA", color = BetaBlue, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.4.sp)
                Text("Testing Analytics", color = BetaInk, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(message, color = BetaMuted, fontSize = 10.sp)
            }
            TextButton(onClick = { refresh() }) { Text(if (loading) "Loading…" else "Refresh") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BetaMetric("Total testers", users.size.toString(), "unlimited · no 12-user cap", Modifier.weight(1f))
            BetaMetric("Active today", activeToday.toString(), "today", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BetaMetric("Activity time", betaDuration(overview.optLong("activeSeconds", 0L)), "all testers · 20-day window", Modifier.weight(1f))
            BetaMetric("Sessions", overview.optInt("sessions", 0).toString(), "recorded", Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().background(Color(0xFFF1F4F9), RoundedCornerShape(12.dp)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("ALL" to "All Testers", "DETAIL" to "Tester Details").forEach { (key, label) ->
                Surface(
                    modifier = Modifier.weight(1f).clickable { page = key },
                    color = if (page == key) Color.White else Color.Transparent,
                    shape = RoundedCornerShape(9.dp), shadowElevation = if (page == key) 1.dp else 0.dp
                ) { Text(label, modifier = Modifier.padding(vertical = 10.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = if (page == key) BetaInk else BetaMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            }
        }

        if (page == "ALL") {
            Text("ALL TESTERS · 20 DAY VIEW", color = BetaInk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text("All 20 testing days fit on one screen. Black means no app activity recorded.", color = BetaMuted, fontSize = 10.sp)
            OutlinedTextField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Search username, email or CastDoo ID") }, shape = RoundedCornerShape(12.dp))
            if (filtered.isEmpty()) {
                Surface(color = Color.White, shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(if (loading) "Loading testers…" else "No beta testers yet", color = BetaInk, fontWeight = FontWeight.SemiBold)
                        Text("New accounts appear after their first sign-in on the beta build.", color = BetaMuted, fontSize = 11.sp)
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(12.dp)).padding(vertical = 7.dp, horizontal = 7.dp)) {
                    filtered.forEach { user ->
                        val first = betaLocalDate(user.optString("firstSeenAt")) ?: today
                        val dailyRecords = user.optJSONArray("daily").asBetaObjects()
                        val dailyByDate = dailyRecords.associateBy { it.optString("day") }
                        val hasOpenedApp = user.optInt("sessions", 0) > 0 ||
                            dailyRecords.any { it.optInt("sessions", 0) > 0 || it.optLong("activeSeconds", 0L) > 0L }
                        Column(
                            Modifier.fillMaxWidth().clickable { openTester(user.optString("userId")) }.padding(vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(user.optString("username", "CastDoo Tester"), color = BetaInk, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text(user.optString("email", "Email unavailable"), color = BetaMuted, fontSize = 9.sp, maxLines = 1)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp), verticalAlignment = Alignment.CenterVertically) {
                                (0 until 20).forEach { index ->
                                    val date = first.plusDays(index.toLong())
                                    val dayRecord = dailyByDate[date.toString()]
                                    val seconds = dayRecord?.optLong("activeSeconds", 0L) ?: 0L
                                    val dayHasActivity = dayRecord != null &&
                                        (dayRecord.optInt("sessions", 0) > 0 || seconds > 0L ||
                                            dayRecord.optInt("streamStarts") > 0 || dayRecord.optInt("recordingStarts") > 0 ||
                                            dayRecord.optInt("chatMessages") > 0 || dayRecord.optInt("partyJoins") > 0 ||
                                            dayRecord.optInt("partyHosts") > 0 || dayRecord.optInt("crashes") > 0)
                                    val state = when {
                                        date.isAfter(today) -> "WAIT"
                                        !dayHasActivity -> "NO_DATA"
                                        seconds >= 120 -> "PASS"
                                        date.isEqual(today) -> "WORK"
                                        else -> "FAIL"
                                    }
                                    BetaDayCell("D${index + 1}", state, Modifier.weight(1f))
                                }
                            }
                        }
                        HorizontalDivider(color = Color(0xFFF0F2F6))
                    }
                }
            }
            Text("Tap any tester row to open their D1–D20 report.", color = BetaBlue, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        } else {
            if (selectedUid.isBlank()) {
                Text("Choose a tester from All Testers to view their report.", color = BetaMuted, fontSize = 12.sp)
                OutlinedButton(onClick = { page = "ALL" }) { Text("Select tester") }
            } else if (!detail.has("user")) {
                Text("Loading tester details…", color = BetaMuted, fontSize = 12.sp)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                BetaTesterDetails(detail, onBack = { page = "ALL"; selectedUid = ""; detail = JSONObject() })
            }
        }
    }
}

@Composable
private fun BetaDayCell(label: String, state: String, modifier: Modifier = Modifier) {
    val color = when (state) { "PASS" -> BetaGreen; "FAIL" -> BetaRed; "WORK" -> BetaBlue; "NO_DATA" -> BetaNoData; else -> BetaNeutral }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(Modifier.fillMaxWidth().height(19.dp).background(if (state == "NO_DATA") BetaNoData else color.copy(alpha = 0.13f), RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
            Text(when (state) { "PASS" -> "✓"; "FAIL" -> "×"; "WORK" -> "•"; else -> "—" }, color = if (state == "NO_DATA") Color.White else color, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Text(label, color = color, fontSize = 7.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun BetaTesterDetails(data: JSONObject, onBack: () -> Unit) {
    val user = data.optJSONObject("user") ?: JSONObject()
    val daily = data.optJSONArray("daily").asBetaObjects()
    val events = data.optJSONArray("events").asBetaObjects()
    val first = betaLocalDate(user.optString("firstSeenAt")) ?: LocalDate.now(ZoneId.of("Asia/Kolkata"))
    val today = LocalDate.now(ZoneId.of("Asia/Kolkata"))
    var selectedDay by remember(user.optString("userId")) { mutableIntStateOf(0) }
    var showLogs by remember { mutableStateOf(false) }
    val dailyByDate = daily.associateBy { it.optString("day") }
    val selectedDate = first.plusDays(selectedDay.toLong())
    val selectedRecord = dailyByDate[selectedDate.toString()] ?: JSONObject()
    val selectedEvents = events.filter { it.optString("day") == selectedDate.toString() }.sortedBy { it.optString("occurredAt") }
    val selectedSeconds = selectedRecord.optLong("activeSeconds", 0L).coerceAtMost(900L)
    val selectedHasActivity = selectedRecord.optInt("sessions", 0) > 0 || selectedSeconds > 0L ||
        selectedRecord.optInt("streamStarts") > 0 || selectedRecord.optInt("recordingStarts") > 0 ||
        selectedRecord.optInt("chatMessages") > 0 || selectedRecord.optInt("partyJoins") > 0 ||
        selectedRecord.optInt("partyHosts") > 0 || selectedRecord.optInt("crashes") > 0 ||
        events.any { it.optString("day") == selectedDate.toString() }
    val state = when {
        selectedDate.isAfter(today) -> "NOT STARTED"
        !selectedHasActivity -> "NO APP OPEN"
        selectedSeconds >= 120 -> "PASSED"
        selectedDate.isEqual(today) -> "WORKING"
        else -> "FAILED"
    }
    val stateColor = when (state) { "PASSED" -> BetaGreen; "WORKING" -> BetaBlue; "FAILED" -> BetaRed; "NO APP OPEN" -> BetaNoData; else -> BetaNeutral }

    Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("TESTER DETAILS", color = BetaBlue, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                Text(user.optString("username", "Tester"), color = BetaInk, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(user.optString("email", "Email unavailable"), color = BetaMuted, fontSize = 10.sp)
                Text("ID · ${user.optString("userId", "—")}", color = BetaMuted, fontSize = 9.sp)
            }
            TextButton(onClick = onBack) { Text("Back") }
        }
        Text("D1–D20 PROGRESS", color = BetaInk, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text("Select a day to see its activity. Daily activity capture is capped at 15 minutes.", color = BetaMuted, fontSize = 10.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            (0 until 20).forEach { index ->
                val date = first.plusDays(index.toLong())
                val dayRecord = dailyByDate[date.toString()]
                val seconds = (dayRecord?.optLong("activeSeconds", 0L) ?: 0L).coerceAtMost(900L)
                val dayHasActivity = dayRecord != null &&
                    (dayRecord.optInt("sessions", 0) > 0 || seconds > 0L ||
                        dayRecord.optInt("streamStarts") > 0 || dayRecord.optInt("recordingStarts") > 0 ||
                        dayRecord.optInt("chatMessages") > 0 || dayRecord.optInt("partyJoins") > 0 ||
                        dayRecord.optInt("partyHosts") > 0 || dayRecord.optInt("crashes") > 0 ||
                        events.any { it.optString("day") == date.toString() })
                val dayState = when {
                    date.isAfter(today) -> "WAIT"
                    !dayHasActivity -> "NO_DATA"
                    seconds >= 120 -> "PASS"
                    date.isEqual(today) -> "WORK"
                    else -> "FAIL"
                }
                val dayColor = when (dayState) { "PASS" -> BetaGreen; "FAIL" -> BetaRed; "WORK" -> BetaBlue; "NO_DATA" -> BetaNoData; else -> BetaNeutral }
                Surface(
                    modifier = Modifier.weight(1f).clickable { selectedDay = index },
                    color = if (selectedDay == index) BetaPale else Color(0xFFF7F8FA),
                    shape = RoundedCornerShape(5.dp),
                    border = if (selectedDay == index) androidx.compose.foundation.BorderStroke(1.dp, BetaBlue) else null
                ) {
                    Column(Modifier.padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("D${index + 1}", color = dayColor, fontSize = 7.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(when (dayState) { "PASS" -> "✓"; "FAIL" -> "×"; "WORK" -> "•"; else -> "—" }, color = if (dayState == "NO_DATA") Color.White else dayColor, fontSize = 10.sp)
                    }
                }
            }
        }
        HorizontalDivider(color = Color(0xFFE8ECF2))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("D${selectedDay + 1} · $selectedDate", color = BetaInk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(state, color = stateColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = { showLogs = true }) { Text("View Logs") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            BetaMetric("Activity", betaDuration(selectedSeconds), "max 15 min", Modifier.weight(1f))
            BetaMetric("Sessions", selectedRecord.optInt("sessions").toString(), "this day", Modifier.weight(1f))
            BetaMetric("Events", selectedEvents.size.toString(), "this day", Modifier.weight(1f))
        }
        Text("STREAMS ${selectedRecord.optInt("streamStarts")} · RECORDINGS ${selectedRecord.optInt("recordingStarts")}", color = BetaMuted, fontSize = 10.sp)
        Text("CHAT ${selectedRecord.optInt("chatMessages")} · PARTY JOINS ${selectedRecord.optInt("partyJoins")} · HOSTS ${selectedRecord.optInt("partyHosts")} · CRASHES ${selectedRecord.optInt("crashes")}", color = BetaMuted, fontSize = 10.sp)
        Text("First seen · ${betaStamp(user.optString("firstSeenAt"))}    Last seen · ${betaStamp(user.optString("lastSeenAt"))}", color = BetaMuted, fontSize = 9.sp)
        Text("Device · ${user.optString("deviceModel", "Unknown")}    Build · ${user.optString("appVersion", "Unknown")}", color = BetaMuted, fontSize = 9.sp)
    }
    if (showLogs) {
        Dialog(onDismissRequest = { showLogs = false }) {
            Surface(color = Color.White, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Tester Logs", color = BetaInk, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text("D${selectedDay + 1} · $selectedDate", color = BetaMuted, fontSize = 10.sp)
                        }
                        TextButton(onClick = { showLogs = false }) { Text("Close") }
                    }
                    HorizontalDivider(color = Color(0xFFE8ECF2))
                    if (selectedEvents.isEmpty()) Text("No logs recorded for this day.", color = BetaMuted, fontSize = 12.sp)
                    else Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        selectedEvents.forEach { event ->
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(event.optString("type").replace('_', ' ').uppercase(), color = BetaInk, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text("${betaStamp(event.optString("occurredAt"))} · ${betaDuration(event.optLong("durationSeconds", 0L))}", color = BetaMuted, fontSize = 9.sp)
                                val metadata = runCatching { JSONObject(event.optString("metadata", "{}")) }.getOrElse { JSONObject() }
                                if (metadata.length() > 0) Text(metadata.toString(), color = BetaMuted, fontSize = 9.sp)
                            }
                            HorizontalDivider(color = Color(0xFFF0F2F6))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BetaMetric(label: String, value: String, caption: String, modifier: Modifier = Modifier) {
    Surface(modifier, color = Color.White, shape = RoundedCornerShape(13.dp), shadowElevation = 1.dp) {
        Column(Modifier.fillMaxWidth().padding(11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, color = BetaMuted, fontSize = 9.sp)
            Text(value, color = BetaInk, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(caption, color = BetaMuted, fontSize = 8.sp, maxLines = 2)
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
    val remaining = safe % 60
    return if (hours > 0) "${hours}h ${minutes}m" else if (minutes > 0) "${minutes}m" else "${remaining}s"
}
private fun betaLocalDate(value: String): LocalDate? = runCatching {
    runCatching { OffsetDateTime.parse(value).atZoneSameInstant(ZoneId.of("Asia/Kolkata")).toLocalDate() }
        .getOrElse { Instant.parse(value).atZone(ZoneId.of("Asia/Kolkata")).toLocalDate() }
}.getOrNull()
private fun betaStamp(value: String): String {
    if (value.isBlank() || value == "null") return "—"
    return runCatching {
        DateTimeFormatter.ofPattern("dd MMM, hh:mm a", Locale.getDefault()).withZone(ZoneId.of("Asia/Kolkata")).format(Instant.parse(value))
    }.getOrElse { runCatching { DateTimeFormatter.ofPattern("dd MMM, hh:mm a", Locale.getDefault()).format(OffsetDateTime.parse(value)) }.getOrElse { value } }
}
