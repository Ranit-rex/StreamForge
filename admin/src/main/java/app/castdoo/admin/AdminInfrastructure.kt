package app.castdoo.admin
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Shared colours for the admin screens that have been reorganised. */
internal object AdminTheme {
    val Card = Color(0xFFF0F5FC)
    val Accent = Color(0xFF246FE5)
    val Text = Color(0xFF1E1F27)
    val Muted = Color(0xFF53566A)
    val Good = Color(0xFF1F7157)
    val Bad = Color(0xFFB0384A)
    val Warn = Color(0xFFB36B00)
}

private enum class InfraTab(val label: String) {
    Overview("Overview"), Trends("Trends"), Routing("Routing"), Reports("Reports")
}

// ---------------------------------------------------------------------------------------------
// Data
// ---------------------------------------------------------------------------------------------

/** Everything the infrastructure screens show, loaded from the admin API. */
private class InfraModel(private val token: String) {
    var servers by mutableStateOf(JSONArray())
    var serverMetrics by mutableStateOf(JSONArray())
    var metrics by mutableStateOf(JSONObject())
    var archives by mutableStateOf(JSONArray())
    var connections by mutableStateOf(JSONObject())
    var renderWeight by mutableStateOf("20")
    var cf1Weight by mutableStateOf("30")
    var cf2Weight by mutableStateOf("50")
    var creationPaused by mutableStateOf(false)
    var autoMode by mutableStateOf(false)
    var range by mutableStateOf("24h")
    var loading by mutableStateOf(false)
    var metricsLoading by mutableStateOf(false)
    var message by mutableStateOf("")
    var metricsMessage by mutableStateOf("")
    var lastMetricsAt by mutableLongStateOf(0L)

    fun refreshMetrics() {
        metricsLoading = true
        adminRequest(token, "GET", "/api/admin/infrastructure/metrics?range=$range", JSONObject()) { ok, data ->
            metricsLoading = false
            if (ok) {
                metrics = data.optJSONObject("metrics") ?: JSONObject()
                serverMetrics = data.optJSONArray("serverMetrics") ?: JSONArray()
                connections = data.optJSONObject("providerConnections") ?: JSONObject()
                lastMetricsAt = serverMetrics.objects().mapNotNull { item ->
                    val stamp = item.optJSONObject("latest")?.optString("captured_at").orEmpty()
                    runCatching {
                        java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
                            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                            .parse(stamp.take(19))?.time
                    }.getOrNull()
                }.maxOrNull() ?: 0L
                metricsMessage = data.optString("status", "")
            } else {
                metricsMessage = data.optString("error", "Live provider metrics are not available.")
            }
        }
    }

    fun refreshArchives() {
        adminRequest(token, "GET", "/api/admin/infrastructure/archives", JSONObject()) { ok, data ->
            if (ok) archives = data.optJSONArray("archives") ?: JSONArray()
        }
    }

    fun refresh() {
        loading = true
        adminRequest(token, "GET", "/api/admin/infrastructure/overview", JSONObject()) { ok, data ->
            loading = false
            if (ok) {
                servers = data.optJSONArray("servers") ?: JSONArray()
                data.optJSONObject("config")?.let { c ->
                    renderWeight = c.optDouble("render_weight", 20.0).toString().removeSuffix(".0")
                    cf1Weight = c.optDouble("cloudflare_1_weight", 30.0).toString().removeSuffix(".0")
                    cf2Weight = c.optDouble("cloudflare_2_weight", 50.0).toString().removeSuffix(".0")
                    creationPaused = c.optBoolean("creation_paused", false)
                    autoMode = c.optBoolean("auto_mode", false)
                }
            } else message = data.optString("error", "Infrastructure could not be loaded.")
        }
        refreshMetrics()
        refreshArchives()
    }

    fun updateServer(serverId: String, patch: JSONObject) {
        adminRequest(token, "PATCH", "/api/admin/infrastructure/servers/$serverId", patch) { ok, data ->
            message = if (ok) "Server policy saved. New rooms follow it from now on." else data.optString("error", "Server update failed.")
            refresh()
        }
    }

    fun routingTotal(): Double? {
        val a = renderWeight.toDoubleOrNull() ?: return null
        val b = cf1Weight.toDoubleOrNull() ?: return null
        val c = cf2Weight.toDoubleOrNull() ?: return null
        return a + b + c
    }

    fun saveRouting() {
        val total = routingTotal()
        if (total == null || kotlin.math.abs(total - 100.0) > 0.001) {
            message = "Percentages must add up to exactly 100."
            return
        }
        loading = true
        val payload = JSONObject()
            .put("render_weight", renderWeight.toDouble()).put("cloudflare_1_weight", cf1Weight.toDouble())
            .put("cloudflare_2_weight", cf2Weight.toDouble()).put("creation_paused", creationPaused).put("auto_mode", autoMode)
        adminRequest(token, "PUT", "/api/admin/infrastructure/config", payload) { ok, data ->
            loading = false
            message = if (ok) data.optString("note", "Routing saved.") else data.optString("error", "Save failed.")
            refresh()
        }
    }
}

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

private fun isHealthy(server: JSONObject) = server.optString("health", "unknown").lowercase() in setOf("reachable", "healthy", "ok", "live")

private fun isCloudflare(server: JSONObject?) = server?.optString("provider").equals("cloudflare", ignoreCase = true)

private fun isTrafficNode(server: JSONObject?) = server != null && server.optString("id") != "render-admin-api" && server.optString("role") != "admin-api"

private fun metricFor(serverMetrics: JSONArray, id: String): JSONObject? = serverMetrics.objects().firstOrNull { it.optString("id") == id }

private fun cleanTime(stamp: String): String = runCatching {
    java.time.Instant.parse(stamp).atZone(java.time.ZoneId.of("Asia/Kolkata"))
        .format(java.time.format.DateTimeFormatter.ofPattern("dd MMM HH:mm", Locale.US)) + " IST"
}.getOrElse { stamp.take(16).replace("T", " ") + " UTC" }

private fun pct(v: Double) = if (v >= 0) "${v.toInt()}%" else "—"

/** Average (or sum) of one metric across all servers, per timestamp. */
private fun combinedTrend(serverMetrics: JSONArray, key: String, provider: String = "", divisor: Double = 1.0, sum: Boolean = false): List<Pair<String, Float>> {
    val buckets = sortedMapOf<String, MutableList<Double>>()
    serverMetrics.objects().forEach { server ->
        if (provider.isNotBlank() && server.optString("provider") != provider) return@forEach
        val series = server.optJSONArray("series") ?: return@forEach
        series.objects().forEach { sample ->
            if (key == "requests" && sample.optJSONObject("metadata")?.optBoolean("requestsReported", true) == false) return@forEach
            val value = sample.optDouble(key, -1.0)
            val stamp = sample.optString("captured_at")
            if (value >= 0 && value.isFinite() && stamp.isNotBlank()) buckets.getOrPut(stamp) { mutableListOf() }.add(value / divisor)
        }
    }
    return buckets.map { (t, v) -> t to (if (sum) v.sum() else v.average()).toFloat() }
}

/** One server's own history for a metric. */
private fun serverTrend(series: JSONArray, key: String, divisor: Double = 1.0): List<Pair<String, Float>> =
    series.objects().mapNotNull { s ->
        if (key == "requests" && s.optJSONObject("metadata")?.optBoolean("requestsReported", true) == false) return@mapNotNull null
        val v = s.optDouble(key, -1.0)
        if (v < 0 || !v.isFinite()) null else s.optString("captured_at") to (v / divisor).toFloat()
    }

// ---------------------------------------------------------------------------------------------
// Small building blocks
// ---------------------------------------------------------------------------------------------

@Composable
private fun SectionTitle(text: String, hint: String = "") {
    Column(Modifier.padding(top = 6.dp)) {
        Text(text, color = AdminTheme.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        if (hint.isNotBlank()) Text(hint, color = AdminTheme.Muted, fontSize = 12.sp, lineHeight = 17.sp)
    }
}

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = AdminTheme.Card), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun Dot(color: Color, size: Int = 9) = Box(Modifier.size(size.dp).background(color, CircleShape))

@Composable
private fun SwitchRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = AdminTheme.Text, fontSize = 14.sp)
            Text(hint, color = AdminTheme.Muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ChipRow(items: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (key, label) -> FilterChip(selected = selected == key, onClick = { onSelect(key) }, label = { Text(label) }) }
    }
}

@Composable
private fun TileRow(vararg tiles: Pair<String, String>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.forEach { (label, value) -> MetricTile(label, value, Modifier.weight(1f)) }
    }
}

/** A titled line chart. Tap the chart to read the value of any sample. */
@Composable
private fun TrendBlock(title: String, unit: String, points: List<Pair<String, Float>>, waiting: String) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = AdminTheme.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        }
        if (points.isEmpty()) {
            Text(waiting, color = AdminTheme.Muted, fontSize = 12.sp)
            return@Panel
        }
        val peak = points.indices.maxByOrNull { points[it].second } ?: 0
        var selected by remember(points.size, title) { mutableIntStateOf(peak) }
        val shown = points.getOrNull(selected) ?: points[peak]
        val low = points.minOf { it.second }
        val high = points.maxOf { it.second }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Max ${String.format(Locale.US, "%.1f", high)}$unit", color = AdminTheme.Muted, fontSize = 10.sp)
            Text("Min ${String.format(Locale.US, "%.1f", low)}$unit", color = AdminTheme.Muted, fontSize = 10.sp)
        }
        InteractiveActivityGraph(points.map { it.second }, selected, { selected = it })
        Text(
            "${String.format(Locale.US, "%.1f", shown.second)}$unit · ${cleanTime(shown.first)} · point ${selected + 1}/${points.size}" + if (selected == peak) " · peak" else "",
            color = AdminTheme.Muted, fontSize = 12.sp
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(cleanTime(points.first().first), color = AdminTheme.Muted, fontSize = 10.sp)
            Text(cleanTime(points.last().first), color = AdminTheme.Muted, fontSize = 10.sp)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Screen
// ---------------------------------------------------------------------------------------------

@Composable
internal fun AdminInfrastructure(token: String) {
    val context = LocalContext.current
    val model = remember(token) { InfraModel(token) }
    var tab by remember { mutableStateOf(InfraTab.Overview) }
    var selectedServerId by remember { mutableStateOf("") }
    var downloadMessage by remember { mutableStateOf("") }
    var downloadPath by remember { mutableStateOf("") }
    val downloadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null && downloadPath.isNotBlank()) {
            downloadMessage = "Preparing royal PNG report…"
            downloadInfrastructurePng(token, downloadPath, context, uri) { _, result -> downloadMessage = result }
        }
    }

    fun downloadReport(serverId: String? = null, date: String? = null) {
        val day = date ?: java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata") }.format(java.util.Date())
        downloadPath = buildString {
            append("/api/admin/infrastructure/export?date=").append(java.net.URLEncoder.encode(day, "UTF-8"))
            if (!serverId.isNullOrBlank()) append("&serverId=").append(java.net.URLEncoder.encode(serverId, "UTF-8"))
        }
        downloadLauncher.launch("CastDoo-Infrastructure-" + day + "-" + (if (serverId.isNullOrBlank()) "all-servers" else serverId) + ".png")
    }

    LaunchedEffect(model) {
        model.refresh()
        while (true) {
            delay(15000)
            model.refreshMetrics()
        }
    }

    val servers = model.servers.objects()
    val healthy = servers.count { isHealthy(it) }
    val ageSeconds = if (model.lastMetricsAt > 0L) ((System.currentTimeMillis() - model.lastMetricsAt).coerceAtLeast(0L) / 1000L) else -1L
    val live = ageSeconds in 0..90
    val selected = servers.firstOrNull { it.optString("id") == selectedServerId }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Header: one line of status, one refresh.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (selected != null) selected.optString("name", selectedServerId) else "Infrastructure", color = AdminTheme.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (selected != null) {
                        Dot(if (isHealthy(selected)) AdminTheme.Good else AdminTheme.Bad)
                        Text(if (isHealthy(selected)) "Healthy" else "Needs attention", color = AdminTheme.Muted, fontSize = 13.sp)
                    } else if (servers.isEmpty()) {
                        Text(if (model.loading) "Loading servers…" else "No servers loaded yet", color = AdminTheme.Muted, fontSize = 13.sp)
                    } else {
                        Dot(if (healthy == servers.size) AdminTheme.Good else AdminTheme.Bad)
                        Text(if (healthy == servers.size) "All ${servers.size} servers healthy" else "$healthy of ${servers.size} servers healthy", color = AdminTheme.Muted, fontSize = 13.sp)
                    }
                    Text("·", color = AdminTheme.Muted, fontSize = 13.sp)
                    Dot(if (live) AdminTheme.Good else AdminTheme.Warn, 7)
                    Text(if (ageSeconds >= 0) (if (live) "Live, ${ageSeconds}s ago" else "Delayed, ${ageSeconds / 60} min old") else "No samples", color = AdminTheme.Muted, fontSize = 13.sp)
                }
            }
            if (selected != null) OutlinedButton(onClick = { selectedServerId = "" }) { Text("All servers") }
            else OutlinedButton(onClick = { model.refresh() }, enabled = !model.loading) { Text(if (model.loading) "Loading" else "Refresh") }
        }
        if (model.loading || model.metricsLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (model.message.isNotBlank()) Text(model.message, color = AdminTheme.Muted, fontSize = 13.sp)

        if (selected != null) {
            ServerDetail(model, selected, onDownload = { downloadReport(serverId = selectedServerId, date = it) })
        } else {
            ChipRow(InfraTab.values().map { it.name to it.label }, tab.name) { tab = InfraTab.valueOf(it) }
            when (tab) {
                InfraTab.Overview -> OverviewTab(model, servers) { selectedServerId = it }
                InfraTab.Trends -> TrendsTab(model)
                InfraTab.Routing -> RoutingTab(model)
                InfraTab.Reports -> ReportsTab(model) { downloadReport(date = it) }
            }
        }
        if (downloadMessage.isNotBlank()) Text(downloadMessage, color = AdminTheme.Muted, fontSize = 13.sp)
    }
}

// ---------------------------------------------------------------------------------------------
// Tabs
// ---------------------------------------------------------------------------------------------

@Composable
private fun UsageProgress(title: String, current: Long, target: Long, hint: String = "", compact: Boolean = false) {
    val progress = if (current < 0L || target <= 0L) 0f else (current.toFloat() / target.toFloat()).coerceIn(0f, 1f)
    if (!compact) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = AdminTheme.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(if (current >= 0L) (current * 100L / target).toString() + "%" else "—", color = Color(0xFFD6B46A), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(if (current >= 0L) String.format(Locale.US, "%,d", current) else "No data", color = AdminTheme.Text, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Text(" / " + String.format(Locale.US, "%,d", target) + " requests", color = AdminTheme.Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 5.dp, bottom = 3.dp))
            }
            BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp).background(Color(0xFFD8DDE7), RoundedCornerShape(20.dp))) {
                if (current >= 0L && progress > 0f) Box(Modifier.width(maxWidth * progress).fillMaxHeight().background(Color(0xFFD6B46A), RoundedCornerShape(20.dp)))
            }
            if (hint.isNotBlank()) Text(hint, color = AdminTheme.Muted, fontSize = 11.sp, lineHeight = 15.sp)
        }
    } else {
        BoxWithConstraints(Modifier.width(116.dp).height(7.dp).background(Color(0xFFD8DDE7), RoundedCornerShape(20.dp))) {
            if (current >= 0L && progress > 0f) Box(Modifier.width(maxWidth * progress).fillMaxHeight().background(Color(0xFFD6B46A), RoundedCornerShape(20.dp)))
        }
    }
}

@Composable
private fun OverviewTab(model: InfraModel, servers: List<JSONObject>, onOpen: (String) -> Unit) {
    val m = model.metrics
    fun count(key: String) = if (m.isNull(key)) "—" else m.optInt(key).toString()
    val requestsToday = m.optLong("dailyApiRequests", -1L)
    val cloudflareDaily = listOf("cf-party-1", "cf-party-2").map { id ->
        metricFor(model.serverMetrics, id)?.optLong("dailyRequests", -1L) ?: -1L
    }
    val cloudflareTotalToday = if (cloudflareDaily.all { it >= 0L }) cloudflareDaily.sum() else -1L
    UsageProgress("Cloudflare combined daily usage", cloudflareTotalToday, 200_000L, "Combined cap · 100,000 requests per Cloudflare server · UTC day")
    TileRow("Active rooms" to count("activeRooms"), "API requests today" to count("dailyApiRequests"))
    TileRow("Requests, last 5 min" to count("requests5m"), "Errors, last 5 min" to count("errors5m"))
    TileRow(
        "Error rate" to (if (m.isNull("errorRatePercent")) "—" else "${m.optDouble("errorRatePercent")}%"),
        "Latency p95" to (if (m.optInt("latencyP95Ms", -1) >= 0) "${m.optInt("latencyP95Ms")} ms" else "—")
    )
    var more by remember { mutableStateOf(false) }
    TextButton(onClick = { more = !more }, contentPadding = PaddingValues(0.dp)) { Text(if (more) "Hide more numbers" else "Show more numbers") }
    if (more) {
        TileRow("Polls per min" to count("pollsPerMinute"), "Latency p50" to (if (m.optInt("latencyP50Ms", -1) >= 0) "${m.optInt("latencyP50Ms")} ms" else "—"))
        TileRow("Stream traffic" to (if (m.isNull("streamBytes5m")) "—" else formatInfraBytes(m.optLong("streamBytes5m"))))
    }

    SectionTitle("Servers", "Tap a server for its charts, controls and reports.")
    val groups = servers.groupBy { it.optString("provider").lowercase() }
    groups.forEach { (provider, list) ->
        Panel {
            Text(if (provider == "cloudflare") "Cloudflare" else if (provider == "render") "Render" else provider.replaceFirstChar { it.uppercase() }, color = AdminTheme.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            list.forEachIndexed { i, server ->
                if (i > 0) HorizontalDivider(color = Color(0x22000000))
                ServerRow(model, server) { onOpen(server.optString("id")) }
            }
        }
    }

    SectionTitle("Data sources", "Where the numbers above come from.")
    Panel {
        listOf("Render" to "render", "Cloudflare account 1" to "cloudflare1", "Cloudflare account 2" to "cloudflare2").forEach { (label, key) ->
            val text = model.connections.optString(key, "Not checked")
            val ok = text.contains("connected", true) || text.contains("ok", true) || text.contains("live", true)
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.padding(top = 5.dp)) { Dot(if (ok) AdminTheme.Good else AdminTheme.Warn, 8) }
                Column {
                    Text(label, color = AdminTheme.Text, fontSize = 14.sp)
                    Text(text, color = AdminTheme.Muted, fontSize = 12.sp, lineHeight = 16.sp)
                }
            }
        }
    }
    if (model.metricsMessage.isNotBlank()) Text("${model.metricsMessage} Samples arrive about every minute; this screen refreshes every 15 seconds.", color = AdminTheme.Muted, fontSize = 12.sp, lineHeight = 17.sp)
}

@Composable
private fun ServerRow(model: InfraModel, server: JSONObject, onClick: () -> Unit) {
    val id = server.optString("id")
    val detail = metricFor(model.serverMetrics, id)
    val dailyRequests = detail?.optLong("dailyRequests", -1L) ?: -1L
    val sample = detail?.optJSONObject("latest") ?: JSONObject()
    val cpu = sample.optDouble("cpu_percent", -1.0)
    val p99 = sample.optDouble("cpu_time_p99_us", -1.0)
    val ram = sample.optDouble("memory_percent", -1.0)
    val sampleRooms = if (sample.isNull("active_rooms")) -1 else sample.optInt("active_rooms", -1)
    val rooms = if (sampleRooms >= 0) sampleRooms else server.optInt("roomCount", -1)
    val role = if (!isTrafficNode(server)) "Control plane, no room traffic" else "${server.optDouble("weight", 0.0).toString().removeSuffix(".0")}% of new rooms"
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Dot(if (isHealthy(server)) AdminTheme.Good else AdminTheme.Bad, 10)
        Column(Modifier.weight(1f)) {
            Text(server.optString("name", id), color = AdminTheme.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(role, color = AdminTheme.Muted, fontSize = 12.sp, maxLines = 1)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                listOfNotNull(
                    if (rooms >= 0) "$rooms rooms" else null,
                    if (cpu >= 0) "CPU ${pct(cpu)}" else if (p99 >= 0) "CPU ${(p99 / 1000.0).toInt()} ms" else null
                ).joinToString("  ").ifBlank { "No samples" },
                color = AdminTheme.Text, fontSize = 12.sp
            )
            if (dailyRequests >= 0) {
                Text("Today ${dailyRequests} API requests", color = AdminTheme.Muted, fontSize = 11.sp)
                UsageProgress("", dailyRequests, if (isCloudflare(server)) 100_000L else 20_000L, compact = true)
            }
            if (ram >= 0) Text("RAM ${pct(ram)}", color = AdminTheme.Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun RangeChips(model: InfraModel) {
    ChipRow(listOf("1h" to "1 hour", "24h" to "24 hours", "7d" to "7 days", "30d" to "30 days"), model.range) { model.range = it; model.refreshMetrics() }
}

@Composable
private fun TrendsTab(model: InfraModel) {
    RangeChips(model)
    val sm = model.serverMetrics
    TrendBlock("Render CPU", "%", combinedTrend(sm, "cpu_percent", "render"), "Waiting for Render metrics.")
    TrendBlock("Cloudflare CPU time (p99)", " ms", combinedTrend(sm, "cpu_time_p99_us", "cloudflare", 1000.0), "Waiting for Cloudflare analytics.")
    TrendBlock("Memory, average", "%", combinedTrend(sm, "memory_percent"), "Waiting for memory samples.")
    TrendBlock("Requests per sample, all servers", " req", combinedTrend(sm, "requests", sum = true), "Waiting for request samples.")
}

@Composable
private fun RoutingTab(model: InfraModel) {
    SectionTitle("Where new Party rooms go", "Set the share each provider gets. Existing rooms are never moved.")
    Panel {
        val total = model.routingTotal()
        val ok = total != null && kotlin.math.abs(total - 100.0) <= 0.001
        listOf(
            Triple("Render", model.renderWeight, { v: String -> model.renderWeight = v }),
            Triple("Cloudflare account 1", model.cf1Weight, { v: String -> model.cf1Weight = v }),
            Triple("Cloudflare account 2", model.cf2Weight, { v: String -> model.cf2Weight = v })
        ).forEach { (label, value, set) ->
            OutlinedTextField(value = value, onValueChange = { set(it.filter { ch -> ch.isDigit() || ch == '.' }.take(6)) }, label = { Text("$label (%)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        }
        Text(
            if (total == null) "Enter a number in every box." else "Total ${total.toString().removeSuffix(".0")}%" + if (ok) "" else ", needs to be 100%",
            color = if (ok) AdminTheme.Good else AdminTheme.Bad, fontSize = 13.sp, fontWeight = FontWeight.Medium
        )
    }
    SectionTitle("Safety switches")
    Panel {
        SwitchRow("Pause all new rooms", "Nobody can start a Party room until you turn this off.", model.creationPaused) { model.creationPaused = it }
        HorizontalDivider(color = Color(0x22000000))
        SwitchRow("Automatic balancing", "Shifts new rooms away from busy servers on its own.", model.autoMode) { model.autoMode = it }
    }
    Button(onClick = { model.saveRouting() }, enabled = !model.loading, modifier = Modifier.fillMaxWidth()) { Text("Save routing") }
    Text("Changing one server to 80% scales the others down to share the remaining 20%. Pause stops new rooms, drain lets existing rooms finish. Servers are never powered off from here.", color = AdminTheme.Muted, fontSize = 12.sp, lineHeight = 17.sp)
}

@Composable
private fun ReportsTab(model: InfraModel, onDownload: (String?) -> Unit) {
    SectionTitle("Today", "A polished PNG snapshot of actual provider samples and app telemetry.")
    Button(onClick = { onDownload(null) }, modifier = Modifier.fillMaxWidth()) { Text("Download today's image report") }
    SectionTitle("Earlier days")
    val archives = model.archives.objects()
    if (archives.isEmpty()) Text("No archived days yet. Today’s report is exported directly from live telemetry.", color = AdminTheme.Muted, fontSize = 13.sp)
    else Panel {
        archives.forEachIndexed { i, a ->
            if (i > 0) HorizontalDivider(color = Color(0x22000000))
            val date = a.optString("archive_date")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(date, color = AdminTheme.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("${a.optInt("metric_count")} samples, ${a.optInt("telemetry_count")} app batches", color = AdminTheme.Muted, fontSize = 12.sp)
                }
                OutlinedButton(onClick = { onDownload(date) }) { Text("Image") }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Single server
// ---------------------------------------------------------------------------------------------

@Composable
private fun ServerDetail(model: InfraModel, server: JSONObject, onDownload: (String?) -> Unit) {
    val id = server.optString("id")
    val cloudflare = isCloudflare(server)
    val detail = metricFor(model.serverMetrics, id)
    val latest = detail?.optJSONObject("latest") ?: JSONObject()
    val peaks = detail?.optJSONObject("peaks") ?: JSONObject()
    val series = detail?.optJSONArray("series") ?: JSONArray()
    val cpuKey = if (cloudflare) "cpu_time_p99_us" else "cpu_percent"
    val cpuDivisor = if (cloudflare) 1000.0 else 1.0
    val cpuUnit = if (cloudflare) " ms" else "%"
    val cpuNow = latest.optDouble(cpuKey, -1.0).let { if (it >= 0) it / cpuDivisor else -1.0 }
    val cpuSeries = serverTrend(series, cpuKey, cpuDivisor)
    val cpuPeak = if (cloudflare) (cpuSeries.maxOfOrNull { it.second.toDouble() } ?: -1.0) else peaks.optDouble("cpuPercent", -1.0)
    fun cpuText(v: Double) = if (v < 0) "—" else if (cloudflare) String.format(Locale.US, "%.1f ms", v) else "${v.toInt()}%"
    val meta = latest.optJSONObject("metadata") ?: JSONObject()

    Text("${server.optString("provider").replaceFirstChar { it.uppercase() }}  ·  ${server.optString("endpoint")}", color = AdminTheme.Muted, fontSize = 12.sp, maxLines = 2)

    SectionTitle("Right now")
    TileRow(
        (if (cloudflare) "CPU p99" else "CPU") to cpuText(cpuNow),
        "Memory" to pct(latest.optDouble("memory_percent", -1.0)),
        "Rooms" to (if (latest.isNull("active_rooms")) "—" else latest.optInt("active_rooms").toString())
    )
    val serverDailyRequests = if (detail?.isNull("dailyRequests") == false) detail.optLong("dailyRequests") else -1L
    val requestLimit = if (cloudflare) 100_000L else 20_000L
    UsageProgress(if (cloudflare) "Cloudflare daily usage" else "Live API usage today", serverDailyRequests, requestLimit,
        if (cloudflare) "Configured daily cap · 100,000 requests per Cloudflare server · UTC day" else "Per-server count · only shown when provider reports it")
    TileRow(
        "API requests today" to (if (serverDailyRequests >= 0L) serverDailyRequests.toString() else "—"),
        "Requests / min" to (if (meta.optBoolean("requestsReported", true)) latest.optLong("requests", 0L).toString() else "—")
    )
    TileRow(
        "Errors" to (if (meta.optBoolean("errorsReported", true)) latest.optLong("errors", 0L).toString() else "—"),
        "Latency p95" to (latest.optDouble("latency_p95_ms", -1.0).takeIf { it >= 0 }?.let { "${it.toInt()} ms" } ?: "—")
    )
    SectionTitle("Highest in this period")
    TileRow(
        "CPU" to cpuText(cpuPeak),
        "Memory" to pct(peaks.optDouble("memoryPercent", -1.0)),
        "Rooms" to (peaks.optInt("activeRooms", -1).takeIf { it >= 0 }?.toString() ?: "—")
    )
    Text(if (cloudflare) "CPU is the p99 time per request; memory is V8 isolate memory." else "CPU and memory come from Render service metrics.", color = AdminTheme.Muted, fontSize = 12.sp)

    SectionTitle("History")
    RangeChips(model)
    TrendBlock(if (cloudflare) "CPU time (p99)" else "CPU", cpuUnit, cpuSeries, "Waiting for provider metrics.")
    TrendBlock("Memory", "%", serverTrend(series, "memory_percent"), "Waiting for provider metrics.")
    TrendBlock("Requests per sample", " req", serverTrend(series, "requests"), "Waiting for provider metrics.")
    TrendBlock("Latency p95", " ms", serverTrend(series, "latency_p95_ms"), "Waiting for provider metrics.")

    val storageBytes = latest.optLong("disk_used_bytes", -1L)
    SectionTitle("Storage")
    Text(
        when {
            cloudflare && storageBytes >= 0L -> "Account R2 usage: ${formatInfraBytes(storageBytes)}"
            cloudflare -> meta.optString("storageStatus").ifBlank { "R2 usage unavailable. Enable R2 in this Cloudflare account." }
            latest.optDouble("disk_percent", -1.0) >= 0.0 -> "${latest.optDouble("disk_percent").toInt()}% of persistent disk used"
            else -> "This service has no persistent disk metric."
        },
        color = AdminTheme.Muted, fontSize = 13.sp
    )
    val networkIn = latest.optLong("network_in_bytes", -1L)
    val networkOut = latest.optLong("network_out_bytes", -1L)
    SectionTitle("Network")
    Text(
        if (networkIn < 0L && networkOut < 0L) "Network byte metrics are not available for this server yet."
        else "Inbound: ${if (networkIn >= 0L) formatInfraBytes(networkIn) else "—"} · Outbound: ${if (networkOut >= 0L) formatInfraBytes(networkOut) else "—"}",
        color = AdminTheme.Muted, fontSize = 13.sp
    )

    SectionTitle("Controls")
    if (isTrafficNode(server)) {
        Panel {
            SwitchRow("Accept new rooms", "Turn off to stop sending new rooms here.", server.optBoolean("enabled", true)) { model.updateServer(id, JSONObject().put("enabled", it)) }
            HorizontalDivider(color = Color(0x22000000))
            SwitchRow("Pause", "Blocks new rooms. Running rooms continue.", server.optBoolean("paused", false)) { model.updateServer(id, JSONObject().put("paused", it)) }
            HorizontalDivider(color = Color(0x22000000))
            SwitchRow("Drain", "Lets current rooms finish, then stops new ones.", server.optBoolean("drain", false)) { model.updateServer(id, JSONObject().put("drain", it)) }
            var share by remember(id, server.optDouble("weight", 0.0)) { mutableStateOf(server.optDouble("weight", 0.0).toString().removeSuffix(".0")) }
            OutlinedTextField(value = share, onValueChange = { share = it.filter { ch -> ch.isDigit() || ch == '.' }.take(6) }, label = { Text("Share of new rooms (%)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Button(onClick = {
                val w = share.toDoubleOrNull()
                if (w == null || w !in 0.0..100.0) model.message = "Share must be between 0 and 100."
                else model.updateServer(id, JSONObject().put("weight", w))
            }, modifier = Modifier.fillMaxWidth()) { Text("Save share") }
        }
    } else {
        Text("This is the Admin API. It is monitored here but never receives Party room traffic, so it has no controls.", color = AdminTheme.Muted, fontSize = 13.sp)
    }

    SectionTitle("Reports")
    Button(onClick = { onDownload(null) }, modifier = Modifier.fillMaxWidth()) { Text("Download server image report") }
    val archives = model.archives.objects()
    if (archives.isNotEmpty()) Panel {
        archives.forEachIndexed { i, a ->
            if (i > 0) HorizontalDivider(color = Color(0x22000000))
            val date = a.optString("archive_date")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(date, color = AdminTheme.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { onDownload(date) }) { Text("Download") }
            }
        }
    }
}

internal fun formatInfraBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> String.format(Locale.US, "%.2f GB", bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}


private fun downloadInfrastructurePng(token: String, path: String, context: Context, uri: Uri, done: (Boolean, String) -> Unit) {
    Thread {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL("https://streamforge-admin-api-y6ie.onrender.com" + path).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"; connectTimeout = 20000; readTimeout = 60000
                setRequestProperty("Authorization", "Bearer " + token)
                setRequestProperty("Accept", "text/csv")
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                val detail = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw IllegalStateException(runCatching { JSONObject(detail).optString("error") }.getOrNull().orEmpty().ifBlank { "Report export failed (HTTP " + code + ")." })
            }
            val csv = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (csv.isBlank()) throw IllegalStateException("The server returned an empty report; no image was saved.")
            val rows = parseInfrastructureCsv(csv)
            val bitmap = renderInfrastructureReport(rows)
            val output = context.contentResolver.openOutputStream(uri) ?: throw IllegalStateException("Could not open the selected save location.")
            output.use { if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IllegalStateException("PNG encoding failed."); it.flush() }
            bitmap.recycle()
            Handler(Looper.getMainLooper()).post { done(true, "Royal PNG report saved · " + rows.size + " CSV row(s).") }
        } catch (error: Exception) {
            Handler(Looper.getMainLooper()).post { done(false, error.message ?: "PNG report could not be created.") }
        } finally { connection?.disconnect() }
    }.start()
}

private fun parseInfrastructureCsv(csv: String): List<List<String>> {
    val rows = mutableListOf<List<String>>(); val row = mutableListOf<String>(); val cell = StringBuilder()
    var quoted = false; var i = 0
    while (i < csv.length) {
        val ch = csv[i]
        when {
            ch == '"' && quoted && i + 1 < csv.length && csv[i + 1] == '"' -> { cell.append('"'); i++ }
            ch == '"' -> quoted = !quoted
            ch == ',' && !quoted -> { row.add(cell.toString()); cell.setLength(0) }
            (ch == '\n' || ch == '\r') && !quoted -> {
                if (ch == '\r' && i + 1 < csv.length && csv[i + 1] == '\n') i++
                row.add(cell.toString()); cell.setLength(0)
                if (row.any { it.isNotBlank() }) rows.add(row.toList())
                row.clear()
            }
            else -> cell.append(ch)
        }
        i++
    }
    if (cell.isNotEmpty() || row.isNotEmpty()) { row.add(cell.toString()); if (row.any { it.isNotBlank() }) rows.add(row.toList()) }
    return rows
}

private fun renderInfrastructureReport(rows: List<List<String>>): Bitmap {
    val bitmap = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val navy = android.graphics.Color.rgb(13, 22, 43)
    val panel = android.graphics.Color.rgb(24, 37, 65)
    val gold = android.graphics.Color.rgb(218, 184, 111)
    val white = android.graphics.Color.rgb(246, 247, 250)
    val muted = android.graphics.Color.rgb(173, 184, 204)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    canvas.drawColor(navy); p.color = gold; canvas.drawRect(0f, 0f, 1600f, 12f, p)
    p.typeface = Typeface.create("sans-serif", Typeface.BOLD); p.textSize = 54f
    canvas.drawText("CASTDOO", 76f, 112f, p)
    p.color = muted; p.textSize = 27f; canvas.drawText("INFRASTRUCTURE · DAILY OPERATIONS REPORT", 78f, 158f, p)
    p.color = white; p.textSize = 23f
    val now = java.text.SimpleDateFormat("dd MMM yyyy · hh:mm a 'IST'", Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata") }.format(java.util.Date())
    canvas.drawText("Generated " + now, 78f, 210f, p)
    val header = rows.firstOrNull().orEmpty(); val data = rows.drop(1)
    val cards = listOf("EXPORT ROWS" to data.size.toString(), "COLUMNS" to header.size.toString(), "DATA STATUS" to if (data.isEmpty()) "NO DATA" else "AVAILABLE")
    cards.forEachIndexed { index, item ->
        val x = 78f + index * 490f
        p.color = panel; canvas.drawRoundRect(x, 250f, x + 460f, 380f, 22f, 22f, p)
        p.color = muted; p.textSize = 20f; p.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); canvas.drawText(item.first, x + 28f, 292f, p)
        p.color = gold; p.textSize = 40f; p.typeface = Typeface.create("sans-serif", Typeface.BOLD); canvas.drawText(item.second, x + 28f, 348f, p)
    }
    p.color = gold; p.textSize = 25f; p.typeface = Typeface.create("sans-serif", Typeface.BOLD); canvas.drawText("TELEMETRY EXPORT", 78f, 455f, p)
    val top = 485f; val left = 78f; val tableW = 1444f; val cols = header.take(6); val colW = tableW / cols.size.coerceAtLeast(1)
    p.color = panel; canvas.drawRoundRect(left, top, left + tableW, top + 54f, 12f, 12f, p)
    p.color = gold; p.textSize = 17f; p.typeface = Typeface.create("sans-serif", Typeface.BOLD)
    cols.forEachIndexed { col, v -> canvas.drawText(v.take(22), left + col * colW + 14f, top + 35f, p) }
    data.take(12).forEachIndexed { index, values ->
        val y = top + 62f + index * 43f
        if (index % 2 == 0) { p.color = android.graphics.Color.argb(30, 255, 255, 255); canvas.drawRoundRect(left, y - 25f, left + tableW, y + 10f, 8f, 8f, p) }
        p.color = white; p.textSize = 16f; p.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        cols.indices.forEach { col -> canvas.drawText(values.getOrNull(col).orEmpty().replace(Regex("\\s+"), " ").take(25), left + col * colW + 14f, y, p) }
    }
    if (data.isEmpty()) { p.color = muted; p.textSize = 22f; canvas.drawText("No telemetry rows were returned for this date.", left + 18f, top + 110f, p) }
    p.color = muted; p.textSize = 17f; canvas.drawText("Source: authenticated CastDoo Admin export · Values are not estimated.", 78f, 1130f, p)
    p.color = gold; canvas.drawRect(78f, 1150f, 1522f, 1153f, p)
    return bitmap
}
