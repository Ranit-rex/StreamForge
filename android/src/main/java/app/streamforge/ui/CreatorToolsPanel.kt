package app.streamforge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * Creator tools: alerts, polls, reactions, schedule, moderation, analytics, clip markers,
 * co-stream invites, plus the overlay template and stream preset catalogues.
 *
 * Clip markers only remember a timestamp on the local recording; video never leaves the device.
 * Donations are intentionally not part of this panel: they need a payment provider and KYC.
 *
 * @param liveSeconds seconds elapsed in the current recording, used to place clip markers.
 */
@Composable
internal fun CreatorToolsPanel(liveSeconds: Long = 0L) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var channelId by remember { mutableStateOf(CreatorToolsClient.channelId(context)) }

    fun launchTool(block: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            status = try {
                block()
            } catch (e: CreatorApiException) {
                e.message ?: "Request failed."
            } catch (e: Exception) {
                "Network problem. Check your connection and try again."
            }
            channelId = CreatorToolsClient.channelId(context)
            busy = false
        }
    }

    var alertName by remember { mutableStateOf("") }
    var alertsText by remember { mutableStateOf("") }
    var pollQuestion by remember { mutableStateOf("") }
    var pollOptions by remember { mutableStateOf("") }
    var pollText by remember { mutableStateOf("") }
    var reactionsText by remember { mutableStateOf("") }
    var scheduleTitle by remember { mutableStateOf("") }
    var scheduleMinutes by remember { mutableStateOf("60") }
    var scheduleText by remember { mutableStateOf("") }
    var blockedWords by remember { mutableStateOf("") }
    var viewers by remember { mutableStateOf("") }
    var analyticsText by remember { mutableStateOf("") }
    var clipTitle by remember { mutableStateOf("") }
    var clipsText by remember { mutableStateOf("") }
    var guestLabel by remember { mutableStateOf("") }
    var costreamText by remember { mutableStateOf("") }
    var catalogText by remember { mutableStateOf("") }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("CREATOR TOOLS", color = CastDooPalette.Accent, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.8.sp)
        Text("Run your stream like a pro.", color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(
            if (channelId.isBlank()) "A private tools channel is created the first time you use a tool."
            else "Your tools channel: $channelId. It expires after 12 hours without use.",
            color = CastDooPalette.Muted, fontSize = 11.sp
        )
        if (status.isNotBlank()) Text(status, color = CastDooPalette.Warning, fontSize = 12.sp)

        ToolCard("Stream alerts", "Show a follow, subscribe or custom alert on your overlay.") {
            OutlinedTextField(alertName, { alertName = it }, Modifier.fillMaxWidth(), label = { Text("Viewer name") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("follow" to "Follow", "subscribe" to "Subscribe", "custom" to "Custom").forEach { (type, label) ->
                    Button(enabled = !busy && alertName.isNotBlank(), onClick = {
                        launchTool {
                            CreatorToolsClient.call(context, "POST", "alerts", JSONObject().put("type", type).put("name", alertName.trim()))
                            alertName = ""
                            alertsText = describeAlerts(CreatorToolsClient.call(context, "GET", "alerts", null, "since=0"))
                            "Alert sent."
                        }
                    }) { Text(label, fontSize = 12.sp) }
                }
            }
            if (alertsText.isNotBlank()) Text(alertsText, color = CastDooPalette.Muted, fontSize = 11.sp)
        }

        ToolCard("Polls and reactions", "Let viewers vote live. Separate options with commas (2 to 6).") {
            OutlinedTextField(pollQuestion, { pollQuestion = it }, Modifier.fillMaxWidth(), label = { Text("Question") }, singleLine = true)
            OutlinedTextField(pollOptions, { pollOptions = it }, Modifier.fillMaxWidth(), label = { Text("Options, comma separated") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy && pollQuestion.isNotBlank(), onClick = {
                    launchTool {
                        val options = JSONArray(pollOptions.split(",").map { it.trim() }.filter { it.isNotEmpty() })
                        val poll = CreatorToolsClient.call(context, "POST", "polls", JSONObject().put("question", pollQuestion.trim()).put("options", options))
                        pollText = describePoll(poll)
                        "Poll started."
                    }
                }) { Text("Start poll", fontSize = 12.sp) }
                OutlinedButton(enabled = !busy, onClick = {
                    launchTool { pollText = describePoll(CreatorToolsClient.call(context, "GET", "polls").optJSONObject("poll")); "Results updated." }
                }) { Text("Results", fontSize = 12.sp) }
                OutlinedButton(enabled = !busy, onClick = {
                    launchTool { pollText = describePoll(CreatorToolsClient.call(context, "POST", "polls/close", JSONObject()).optJSONObject("poll")); "Poll closed." }
                }) { Text("Close", fontSize = 12.sp) }
            }
            if (pollText.isNotBlank()) Text(pollText, color = CastDooPalette.Text, fontSize = 12.sp)
            OutlinedButton(enabled = !busy, onClick = {
                launchTool {
                    val counts = CreatorToolsClient.call(context, "GET", "reactions").optJSONObject("reactions") ?: JSONObject()
                    reactionsText = counts.keys().asSequence().joinToString("   ") { key -> "$key ${counts.optInt(key)}" }
                    "Reactions updated."
                }
            }) { Text("Show reaction counts", fontSize = 12.sp) }
            if (reactionsText.isNotBlank()) Text(reactionsText, color = CastDooPalette.Text, fontSize = 14.sp)
        }

        ToolCard("Stream schedule", "Plan your next streams so friends know when to join.") {
            OutlinedTextField(scheduleTitle, { scheduleTitle = it }, Modifier.fillMaxWidth(), label = { Text("Stream title") }, singleLine = true)
            OutlinedTextField(scheduleMinutes, { scheduleMinutes = it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth(), label = { Text("Starts in (minutes)") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy && scheduleTitle.isNotBlank() && scheduleMinutes.isNotBlank(), onClick = {
                    launchTool {
                        val startsAt = Instant.now().plusSeconds((scheduleMinutes.toLongOrNull() ?: 0L).coerceIn(1L, 60L * 24L * 60L) * 60L)
                        CreatorToolsClient.call(context, "POST", "schedule", JSONObject().put("title", scheduleTitle.trim()).put("startsAt", startsAt.toString()))
                        scheduleTitle = ""
                        scheduleText = describeSchedule(CreatorToolsClient.call(context, "GET", "schedule"))
                        "Stream scheduled."
                    }
                }) { Text("Schedule", fontSize = 12.sp) }
                OutlinedButton(enabled = !busy, onClick = {
                    launchTool { scheduleText = describeSchedule(CreatorToolsClient.call(context, "GET", "schedule")); "Schedule updated." }
                }) { Text("Refresh", fontSize = 12.sp) }
            }
            if (scheduleText.isNotBlank()) Text(scheduleText, color = CastDooPalette.Muted, fontSize = 11.sp)
        }

        ToolCard("Chat moderation", "Blocked words, link blocking and flood control for your chat.") {
            OutlinedTextField(blockedWords, { blockedWords = it }, Modifier.fillMaxWidth(), label = { Text("Blocked words, comma separated") }, singleLine = true)
            Button(enabled = !busy, onClick = {
                launchTool {
                    val words = JSONArray(blockedWords.split(",").map { it.trim() }.filter { it.isNotEmpty() })
                    val saved = CreatorToolsClient.call(context, "PUT", "moderation", JSONObject().put("blockedWords", words).put("maxLinks", 0).put("floodLimit", 8))
                    "Moderation saved: ${saved.optJSONArray("blockedWords")?.length() ?: 0} blocked words, links blocked."
                }
            }) { Text("Save rules", fontSize = 12.sp) }
        }

        ToolCard("Analytics", "Log your viewer count during a stream, then see peak and average.") {
            OutlinedTextField(viewers, { viewers = it.filter(Char::isDigit).take(8) }, Modifier.fillMaxWidth(), label = { Text("Current viewers") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy && viewers.isNotBlank(), onClick = {
                    launchTool {
                        CreatorToolsClient.call(context, "POST", "analytics", JSONObject().put("viewers", viewers.toLongOrNull() ?: 0L))
                        analyticsText = describeAnalytics(CreatorToolsClient.call(context, "GET", "analytics"))
                        "Sample logged."
                    }
                }) { Text("Log sample", fontSize = 12.sp) }
                OutlinedButton(enabled = !busy, onClick = {
                    launchTool { analyticsText = describeAnalytics(CreatorToolsClient.call(context, "GET", "analytics")); "Analytics updated." }
                }) { Text("Summary", fontSize = 12.sp) }
            }
            if (analyticsText.isNotBlank()) Text(analyticsText, color = CastDooPalette.Muted, fontSize = 11.sp)
        }

        ToolCard("Clip markers", "Mark highlights while you stream, then trim them in the Video Editor. Current recording time: ${formatSeconds(liveSeconds)}.") {
            OutlinedTextField(clipTitle, { clipTitle = it }, Modifier.fillMaxWidth(), label = { Text("Highlight name") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = {
                    launchTool {
                        CreatorToolsClient.call(context, "POST", "clips", JSONObject().put("atSeconds", liveSeconds).put("durationSec", 30).put("title", clipTitle.trim()))
                        clipTitle = ""
                        clipsText = describeClips(CreatorToolsClient.call(context, "GET", "clips"))
                        "Marker saved at ${formatSeconds(liveSeconds)}."
                    }
                }) { Text("Mark now", fontSize = 12.sp) }
                OutlinedButton(enabled = !busy, onClick = {
                    launchTool { clipsText = describeClips(CreatorToolsClient.call(context, "GET", "clips")); "Markers updated." }
                }) { Text("List", fontSize = 12.sp) }
            }
            if (clipsText.isNotBlank()) Text(clipsText, color = CastDooPalette.Muted, fontSize = 11.sp)
        }

        ToolCard("Co-streaming guests", "Invite up to 3 friends. Share the 6-digit code; they join with their name.") {
            OutlinedTextField(guestLabel, { guestLabel = it }, Modifier.fillMaxWidth(), label = { Text("Guest label (optional)") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = {
                    launchTool {
                        val invite = CreatorToolsClient.call(context, "POST", "costream/invite", JSONObject().put("label", guestLabel.trim()))
                        guestLabel = ""
                        costreamText = "Invite code: ${invite.optString("code")}"
                        "Invite created."
                    }
                }) { Text("New invite", fontSize = 12.sp) }
                OutlinedButton(enabled = !busy, onClick = {
                    launchTool {
                        val state = CreatorToolsClient.call(context, "GET", "costream")
                        val guests = state.optJSONArray("guests") ?: JSONArray()
                        costreamText = "Guests joined: ${guests.length()} of 3"
                        "Guests updated."
                    }
                }) { Text("Guests", fontSize = 12.sp) }
            }
            if (costreamText.isNotBlank()) Text(costreamText, color = CastDooPalette.Text, fontSize = 13.sp)
        }

        ToolCard("Overlays and presets", "Overlay templates and low-latency / quality presets for your stream settings.") {
            OutlinedButton(enabled = !busy, onClick = {
                launchTool {
                    val templates = CreatorToolsClient.catalog("/api/creator/overlays/templates").optJSONArray("templates") ?: JSONArray()
                    val presets = CreatorToolsClient.catalog("/api/creator/presets").optJSONArray("presets") ?: JSONArray()
                    catalogText = buildString {
                        append("Overlays: ")
                        append((0 until templates.length()).joinToString(", ") { templates.getJSONObject(it).optString("name") })
                        append("\n\nPresets:")
                        for (i in 0 until presets.length()) {
                            val p = presets.getJSONObject(i)
                            append("\n• ${p.optString("name")}: ${p.optInt("width")}x${p.optInt("height")} ${p.optInt("fps")}fps, ${p.optInt("videoKbps")} kbps")
                        }
                    }
                    "Catalog loaded."
                }
            }) { Text("Load catalog", fontSize = 12.sp) }
            if (catalogText.isNotBlank()) Text(catalogText, color = CastDooPalette.Muted, fontSize = 11.sp)
        }

        TextButton(enabled = !busy && channelId.isNotBlank(), onClick = {
            CreatorToolsClient.forgetChannel(context)
            channelId = ""
            status = "Channel reset. A fresh one is created on next use."
        }) { Text("Reset my tools channel", fontSize = 12.sp) }
    }
}

@Composable
private fun ToolCard(title: String, subtitle: String, content: @Composable () -> Unit) {
    Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(title, color = CastDooPalette.Text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(subtitle, color = CastDooPalette.Muted, fontSize = 11.sp)
            content()
        }
    }
}

private fun formatSeconds(total: Long): String {
    val s = total.coerceAtLeast(0L)
    return "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
}

private fun describeAlerts(json: JSONObject): String {
    val alerts = json.optJSONArray("alerts") ?: return ""
    return (maxOf(0, alerts.length() - 5) until alerts.length()).joinToString("\n") {
        val a = alerts.getJSONObject(it)
        "• ${a.optString("type")}: ${a.optString("name")} ${a.optString("message")}".trim()
    }
}

private fun describePoll(poll: JSONObject?): String {
    if (poll == null) return "No poll yet."
    val options = poll.optJSONArray("options") ?: JSONArray()
    val lines = (0 until options.length()).joinToString("\n") {
        val o = options.getJSONObject(it)
        "• ${o.optString("text")}: ${o.optInt("votes")} (${o.optInt("percent")}%)"
    }
    val state = if (poll.optBoolean("closed")) "closed" else "open"
    return "${poll.optString("question")} [$state, ${poll.optInt("totalVotes")} votes]\n$lines"
}

private fun describeSchedule(json: JSONObject): String {
    val entries = json.optJSONArray("entries") ?: return ""
    if (entries.length() == 0) return "Nothing scheduled."
    return (0 until entries.length()).joinToString("\n") {
        val e = entries.getJSONObject(it)
        "• ${e.optString("title")} - ${e.optString("startsAt")}"
    }
}

private fun describeAnalytics(json: JSONObject): String =
    "Samples ${json.optInt("samples")} · Peak ${json.optInt("peakViewers")} · Average ${json.optInt("averageViewers")} viewers"

private fun describeClips(json: JSONObject): String {
    val clips = json.optJSONArray("clips") ?: return ""
    if (clips.length() == 0) return "No markers yet."
    return (0 until clips.length()).joinToString("\n") {
        val c = clips.getJSONObject(it)
        "• ${c.optString("title")} at ${formatSeconds(c.optLong("atSeconds"))}"
    }
}
