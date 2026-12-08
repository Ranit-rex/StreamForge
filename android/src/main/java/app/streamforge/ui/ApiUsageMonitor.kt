package app.streamforge.ui

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

internal data class ApiUsageEndpoint(
    val feature: String, val host: String, val path: String, val method: String,
    val kind: String, val count: Int, val failures: Int, val averageMs: Long, val lastAt: Long
)
internal data class ApiUsageSnapshot(
    val httpRequests: Int, val httpFailures: Int, val websocketConnections: Int,
    val websocketFailures: Int, val averageMs: Long, val endpoints: List<ApiUsageEndpoint>
)

/** Device-local endpoint diagnostics. No tokens, bodies, query strings or message content are stored. */
internal object ApiUsageMonitor {
    private const val PREFS = "castdoo_api_usage_monitor"
    private const val EVENTS_KEY = "events"
    private const val MAX_EVENTS = 3000
    private const val RETENTION_MS = 24L * 60L * 60L * 1000L
    private val lock = Any()
    @Volatile private var appContext: Context? = null

    fun initialize(context: Context) { appContext = context.applicationContext }

    fun record(feature: String, method: String, url: String, statusCode: Int, elapsedMs: Long, kind: String = "HTTP") {
        val context = appContext ?: return
        val uri = runCatching { Uri.parse(url) }.getOrNull()
        val host = uri?.host?.lowercase(Locale.US).orEmpty().ifBlank { "unknown-host" }
        val rawPath = uri?.encodedPath.orEmpty().ifBlank { "/" }
        val pathSegments = rawPath.split("/")
        val idParents = setOf("keys", "calls", "groups", "rooms", "messages", "users", "profiles", "friends")
        val staticChildRoutes = setOf("direct", "pending", "join", "leave", "members", "monitor", "index")
        val safePath = pathSegments.mapIndexed { index, segment ->
            val followsIdParent = index > 0 && pathSegments[index - 1] in idParents && segment !in staticChildRoutes
            when {
                followsIdParent -> "{id}"
                segment.matches(Regex("[0-9]{4,}")) -> "{id}"
                segment.matches(Regex("(?i)[0-9a-f]{8}-[0-9a-f-]{27,}")) -> "{id}"
                segment.length > 48 -> "{id}"
                else -> segment
            }
        }.joinToString("/").take(180)
        val now = System.currentTimeMillis()
        val event = JSONObject().put("at", now).put("feature", feature.take(48))
            .put("host", host.take(120)).put("path", safePath)
            .put("method", method.uppercase(Locale.US).take(12))
            .put("status", statusCode).put("ms", elapsedMs.coerceAtLeast(0)).put("kind", kind.take(20))
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val old = runCatching { JSONArray(prefs.getString(EVENTS_KEY, "[]")) }.getOrDefault(JSONArray())
            val next = JSONArray()
            for (i in 0 until old.length()) {
                val item = old.optJSONObject(i) ?: continue
                if (now - item.optLong("at") <= RETENTION_MS) next.put(item)
            }
            next.put(event)
            while (next.length() > MAX_EVENTS) next.remove(0)
            prefs.edit().putString(EVENTS_KEY, next.toString()).apply()
        }
        val failed = !(statusCode in 200..299 || statusCode == 101)
        if (failed && feature !in setOf("Testing analytics", "Product telemetry", "App session telemetry")) {
            CastDooTelemetry.track(
                context, "api_error", feature = feature,
                statusCode = statusCode, latencyMs = elapsedMs
            )
        }
    }

    fun clear(context: Context) {
        synchronized(lock) {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(EVENTS_KEY).apply()
        }
    }

    fun snapshot(context: Context, windowMs: Long): ApiUsageSnapshot = synchronized(lock) {
        val now = System.currentTimeMillis()
        val stored = runCatching {
            JSONArray(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(EVENTS_KEY, "[]"))
        }.getOrDefault(JSONArray())
        data class Bucket(
            val feature: String, val host: String, val path: String, val method: String, val kind: String,
            var count: Int = 0, var failures: Int = 0, var totalMs: Long = 0, var lastAt: Long = 0
        )
        val buckets = LinkedHashMap<String, Bucket>()
        var httpCount = 0
        var httpFailures = 0
        var wsCount = 0
        var wsFailures = 0
        var allHttpMs = 0L
        for (i in 0 until stored.length()) {
            val item = stored.optJSONObject(i) ?: continue
            val at = item.optLong("at")
            if (now - at > windowMs || at > now + 60_000L) continue
            val kind = item.optString("kind", "HTTP")
            val status = item.optInt("status", -1)
            val failed = !(status in 200..299 || status == 101)
            if (kind == "HTTP") {
                httpCount++
                if (failed) httpFailures++
                allHttpMs += item.optLong("ms")
            } else if (kind == "WS_CONNECT") {
                wsCount++
                if (failed) wsFailures++
            }
            val feature = item.optString("feature", "Other")
            val host = item.optString("host", "unknown-host")
            val path = item.optString("path", "/")
            val method = item.optString("method", "GET")
            val key = listOf(feature, host, path, method, kind).joinToString("|")
            val bucket = buckets.getOrPut(key) { Bucket(feature, host, path, method, kind) }
            bucket.count++
            if (failed) bucket.failures++
            bucket.totalMs += item.optLong("ms")
            bucket.lastAt = maxOf(bucket.lastAt, at)
        }
        val endpoints = buckets.values.map { b ->
            ApiUsageEndpoint(b.feature, b.host, b.path, b.method, b.kind, b.count, b.failures,
                if (b.count == 0) 0 else b.totalMs / b.count, b.lastAt)
        }.sortedWith(compareByDescending<ApiUsageEndpoint> { it.count }.thenBy { it.feature })
        ApiUsageSnapshot(httpCount, httpFailures, wsCount, wsFailures,
            if (httpCount == 0) 0 else allHttpMs / httpCount, endpoints)
    }
}

@Composable
internal fun ApiUsageMonitorScreen() {
    val context = LocalContext.current
    var rangeMs by remember { mutableStateOf(5L * 60L * 1000L) }
    var snapshot by remember { mutableStateOf(ApiUsageMonitor.snapshot(context, rangeMs)) }
    LaunchedEffect(rangeMs) {
        while (true) {
            snapshot = ApiUsageMonitor.snapshot(context, rangeMs)
            delay(2000)
        }
    }
    val muted = Color(0xFF697586)
    val ink = Color(0xFF202938)
    val blue = Color(0xFF477FEA)
    val red = Color(0xFFCE4B58)
    val green = Color(0xFF21865A)
    Column(Modifier.fillMaxSize().background(Color(0xFFF4F6FA)).verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("API usage monitor", color = ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Live device diagnostics · stored only on this phone", color = muted, fontSize = 12.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5L * 60_000L to "5 min", 60L * 60_000L to "1 hour", 24L * 60L * 60_000L to "24 hours").forEach { (value, label) ->
                val selected = rangeMs == value
                Surface(color = if (selected) Color(0xFFE4ECFF) else Color.White, shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.clickable { rangeMs = value }) {
                    Text(label, color = if (selected) blue else muted, fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            UsageMetric("HTTP requests", snapshot.httpRequests.toString(), "Failed " + snapshot.httpFailures, Modifier.weight(1f), red)
            UsageMetric("WebSocket connects", snapshot.websocketConnections.toString(), "Failed " + snapshot.websocketFailures, Modifier.weight(1f), red)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            UsageMetric("Average latency", snapshot.averageMs.toString() + " ms", "HTTP requests only", Modifier.weight(1f), blue)
            UsageMetric("Tracked endpoints", snapshot.endpoints.size.toString(), "Grouped by feature and route", Modifier.weight(1f), green)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("Where requests go", color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("Sorted by request count · refreshes every 2 seconds", color = muted, fontSize = 11.sp)
            }
            Button(onClick = {
                ApiUsageMonitor.clear(context)
                snapshot = ApiUsageMonitor.snapshot(context, rangeMs)
            }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE8EDF5), contentColor = ink)) {
                Text("Clear", fontSize = 12.sp)
            }
        }
        if (snapshot.endpoints.isEmpty()) {
            Surface(color = Color.White, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("No requests captured yet", color = ink, fontWeight = FontWeight.SemiBold)
                    Text("Use Party, Calling or Chat, then return here to see endpoint counts.", color = muted, fontSize = 12.sp)
                }
            }
        } else {
            snapshot.endpoints.forEach { item ->
                Surface(color = Color.White, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.feature, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text(item.count.toString() + " ×", color = blue, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(item.method + "  " + item.host + item.path, color = ink, fontSize = 11.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (item.kind == "WS_CONNECT") "WebSocket handshake" else "HTTP · avg " + item.averageMs + " ms",
                                color = muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Text("Errors " + item.failures, color = if (item.failures > 0) red else green, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = Color(0xFFE2E7EF))
        Text("Privacy: request bodies, tokens, query strings, chat content and member IDs are not stored. WebSocket messages are live frames, not separate HTTP requests; this screen counts their connection handshakes only. Firebase/Supabase SDK internal traffic, WebRTC media packets and server-side Worker subrequests are not included in this device view.",
            color = muted, fontSize = 11.sp)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun UsageMetric(title: String, value: String, detail: String, modifier: Modifier, accent: Color) {
    Surface(color = Color.White, shape = RoundedCornerShape(15.dp), modifier = modifier) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = Color(0xFF697586), fontSize = 11.sp)
            Text(value, color = Color(0xFF202938), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = accent, fontSize = 10.sp)
        }
    }
}
