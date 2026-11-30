package app.streamforge.ui

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One message in a saved AI chat. */
internal data class AiMsg(val role: String, val text: String, val at: Long, val who: String = "Playovia AI")

internal data class AiChat(
    val id: String,
    val title: String,
    val updatedAt: Long,
    val pinned: Boolean = false,
    val messages: List<AiMsg> = emptyList()
)

internal data class AiReminder(val id: Long, val title: String, val atMillis: Long, val done: Boolean = false)

internal const val AI_MAX_CHATS = 60
internal const val AI_MAX_MESSAGES = 200
internal const val AI_MAX_REMINDERS = 40

internal fun aiChatTitle(messages: List<AiMsg>): String {
    val first = messages.firstOrNull { it.role == "user" }?.text?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
    if (first.isBlank()) return "New chat"
    return if (first.length > 38) first.take(37).trimEnd() + "…" else first
}

internal fun encodeAiChats(chats: List<AiChat>): String {
    val arr = JSONArray()
    chats.forEach { c ->
        val msgs = JSONArray()
        c.messages.takeLast(AI_MAX_MESSAGES).forEach { m ->
            msgs.put(JSONObject().put("r", m.role).put("t", m.text).put("a", m.at).put("w", m.who))
        }
        arr.put(JSONObject().put("id", c.id).put("title", c.title).put("u", c.updatedAt).put("p", c.pinned).put("m", msgs))
    }
    return arr.toString()
}

/** Tolerant decoder: bad entries are skipped, never thrown. */
internal fun decodeAiChats(raw: String?): List<AiChat> {
    if (raw.isNullOrBlank()) return emptyList()
    val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
    val out = ArrayList<AiChat>()
    val seen = HashSet<String>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val id = o.optString("id")
        if (id.isBlank()) continue
        if (!seen.add(id)) continue
        val msgs = ArrayList<AiMsg>()
        val ma = o.optJSONArray("m") ?: JSONArray()
        for (j in 0 until ma.length()) {
            val m = ma.optJSONObject(j) ?: continue
            val role = m.optString("r")
            val text = m.optString("t")
            if ((role != "user" && role != "assistant") || text.isBlank()) continue
            msgs += AiMsg(role, text, m.optLong("a"), m.optString("w").ifBlank { "Playovia AI" })
        }
        out += AiChat(id, o.optString("title").ifBlank { aiChatTitle(msgs) }, o.optLong("u"), o.optBoolean("p"), msgs)
    }
    return sortAiChats(out).take(AI_MAX_CHATS)
}

internal fun sortAiChats(chats: List<AiChat>): List<AiChat> =
    chats.sortedWith(compareByDescending<AiChat> { it.pinned }.thenByDescending { it.updatedAt })

/** Saves a chat; chats without a user message are not worth keeping. */
internal fun upsertAiChat(chats: List<AiChat>, chat: AiChat): List<AiChat> {
    val rest = chats.filter { it.id != chat.id }
    if (chat.messages.none { it.role == "user" }) return sortAiChats(rest)
    return sortAiChats(rest + chat).take(AI_MAX_CHATS)
}

internal fun deleteAiChat(chats: List<AiChat>, id: String): List<AiChat> = chats.filter { it.id != id }

internal fun searchAiChats(chats: List<AiChat>, query: String): List<AiChat> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return chats
    return chats.filter { c -> c.title.lowercase().contains(q) || c.messages.any { it.text.lowercase().contains(q) } }
}

internal fun aiChatAsText(chat: AiChat): String = buildString {
    append(chat.title).append("\n\n")
    chat.messages.forEach { m ->
        append(if (m.role == "user") "You" else m.who).append(": ").append(m.text.trim()).append("\n\n")
    }
    append("Saved from CastDoo")
}.trim()

internal fun encodeAiReminders(items: List<AiReminder>): String {
    val arr = JSONArray()
    items.forEach { arr.put(JSONObject().put("id", it.id).put("t", it.title).put("at", it.atMillis).put("d", it.done)) }
    return arr.toString()
}

internal fun decodeAiReminders(raw: String?): List<AiReminder> {
    if (raw.isNullOrBlank()) return emptyList()
    val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
    val out = ArrayList<AiReminder>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val title = o.optString("t").trim()
        val at = o.optLong("at")
        if (title.isEmpty() || at <= 0L) continue
        out += AiReminder(o.optLong("id", at), title.take(80), at, o.optBoolean("d"))
    }
    return out.distinctBy { it.id }.sortedBy { it.atMillis }.take(AI_MAX_REMINDERS)
}

/** Reminder ids double as alarm request codes, so they must fit an Int and never collide. */
internal fun nextReminderId(existing: List<AiReminder>, now: Long): Long {
    var id = now % 1_000_000_000L
    while (existing.any { it.id == id }) id++
    return id
}

internal fun pendingReminders(items: List<AiReminder>, now: Long): List<AiReminder> =
    items.filter { !it.done && it.atMillis > now }.sortedBy { it.atMillis }

/** Reads relative times such as "in 30 minutes", "in 2 hours", "tomorrow 18:30". Returns null if unclear. */
internal fun parseReminderOffset(text: String, now: Long): Long? {
    val t = text.trim().lowercase()
    val rel = Regex("in\\s+(\\d{1,3})\\s*(min|minute|minutes|m|hour|hours|h|day|days|d)\\b").find(t) ?: return null
    val n = rel.groupValues[1].toLongOrNull() ?: return null
    if (n <= 0) return null
    val unit = rel.groupValues[2]
    val ms = when {
        unit.startsWith("m") -> n * 60_000L
        unit.startsWith("h") -> n * 3_600_000L
        else -> n * 86_400_000L
    }
    return now + ms
}

/** Layer kinds the AI may create. Anything needing a file, link or media permission stays manual. */
internal val AI_SCENE_KINDS = setOf("text", "timer", "camera", "screen", "background", "frame")

private fun extractJsonObject(reply: String): String? {
    val start = reply.indexOf('{')
    if (start < 0) return null
    var depth = 0
    var inString = false
    var escaped = false
    for (i in start until reply.length) {
        val c = reply[i]
        if (inString) {
            if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') inString = false
            continue
        }
        when (c) {
            '"' -> inString = true
            '{' -> depth++
            '}' -> { depth--; if (depth == 0) return reply.substring(start, i + 1) }
        }
    }
    return null
}

/**
 * Turns an AI reply containing {"name":..,"layers":[{"kind","text","x","y","w","h"}]} into a safe scene.
 * Unknown kinds are dropped, numbers are clamped, and the result is null when nothing usable remains.
 */
internal fun parseAiScene(reply: String, idGen: () -> Long = SceneIds::next): SceneModel? {
    val json = extractJsonObject(reply) ?: return null
    val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
    val arr = obj.optJSONArray("layers") ?: return null
    val seen = HashSet<Long>()
    val layers = ArrayList<SceneLayer>()
    for (i in 0 until arr.length()) {
        if (layers.size >= 12) break
        val l = arr.optJSONObject(i) ?: continue
        val kind = l.optString("kind").lowercase()
        if (kind !in AI_SCENE_KINDS) continue
        val b = defaultBounds(kind)
        val layer = SceneLayer(
            id = freshId(seen, idGen),
            name = l.optString("name").ifBlank { defaultLayerName(kind) },
            kind = kind,
            text = if (kind == "text" || kind == "timer") l.optString("text").take(80) else "",
            x = l.optDouble("x", b.x.toDouble()).toFloat(),
            y = l.optDouble("y", b.y.toDouble()).toFloat(),
            width = l.optDouble("w", b.w.toDouble()).toFloat(),
            height = l.optDouble("h", b.h.toDouble()).toFloat(),
            textColor = l.optString("color").takeIf { Regex("#[0-9A-Fa-f]{6,8}").matches(it) } ?: "#FFFFFFFF"
        )
        layers += sanitizeLayer(layer)
    }
    if (layers.isEmpty()) return null
    return SceneModel(freshId(seen, idGen), normalizeName(obj.optString("name"), "AI scene"), layers)
}

/** Ready-made multi-step jobs. Each step receives the previous answer as context. */
internal data class AiWorkflow(val id: String, val title: String, val summary: String, val steps: List<String>)

internal val AI_WORKFLOWS = listOf(
    AiWorkflow(
        "golive", "Go-live kit", "Title, description and a first chat message for your stream.",
        listOf(
            "Write 3 short stream titles for my current stream. Use the app context if it helps.",
            "Using the best title above, write a 2 line stream description and 5 hashtags.",
            "Write a friendly opening chat message that welcomes viewers and asks one question."
        )
    ),
    AiWorkflow(
        "health", "Stream health check", "Reads your bitrate, resolution and fps and suggests fixes.",
        listOf(
            "Check my live settings from the app context. Say what is fine and what could cause lag or blur.",
            "Give me 3 concrete changes to try, in order, for mobile data and for Wi-Fi."
        )
    ),
    AiWorkflow(
        "wrapup", "Post-stream wrap-up", "Recap, a short clip idea and a thank-you post.",
        listOf(
            "Ask me nothing. Write a short recap template I can fill in after a stream.",
            "Suggest 3 clip ideas I should cut from a stream and a title for each.",
            "Write a thank-you post for my community in 3 lines."
        )
    )
)

/** Local device storage for chats and reminders (SharedPreferences, never leaves the phone). */
internal object CastDooAiStore {
    private const val PREFS = "castdoo_ai"
    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun loadChats(c: Context): List<AiChat> = decodeAiChats(prefs(c).getString("chats", null))
    fun saveChats(c: Context, chats: List<AiChat>) { prefs(c).edit().putString("chats", encodeAiChats(chats)).apply() }
    /** The chat the user last had open, so leaving and returning never starts a fresh one. */
    fun currentChatId(c: Context): String? = prefs(c).getString("current_chat", null)
    fun setCurrentChatId(c: Context, id: String) { prefs(c).edit().putString("current_chat", id).apply() }
    fun loadReminders(c: Context): List<AiReminder> = decodeAiReminders(prefs(c).getString("reminders", null))
    fun saveReminders(c: Context, items: List<AiReminder>) { prefs(c).edit().putString("reminders", encodeAiReminders(items)).apply() }
}
