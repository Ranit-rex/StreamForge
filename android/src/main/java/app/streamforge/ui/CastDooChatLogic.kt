package app.streamforge.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

internal data class ChatContact(val id: String, val name: String, val avatarUrl: String = "", val avatarId: String = "photo", val bannerId: String = "castdoo", val publicId: String = "")

/** status: 0 sent, 1 delivered, 2 read. replyTo is a message id in the same chat (0 = none). */
internal data class ChatEntry(
    val id: Long,
    val mine: Boolean,
    val text: String,
    val at: Long,
    val status: Int = 0,
    val replyTo: Long = 0L,
    val reaction: String = "",
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val starred: Boolean = false,
    val forwarded: Boolean = false,
    val image: String = "",
    val remoteId: String = "",
    val senderId: String = "",
    val senderName: String = ""
)

internal data class ChatConvo(
    val id: String,
    val name: String,
    val pinned: Boolean = false,
    val muted: Boolean = false,
    val archived: Boolean = false,
    val unread: Int = 0,
    val draft: String = "",
    val messages: List<ChatEntry> = emptyList(),
    val isGroup: Boolean = false,
    val members: List<String> = emptyList(),
    val ownerId: String = ""
)

internal const val CHAT_MAX_CONVOS = 100
internal const val CHAT_MAX_MESSAGES = 500
internal const val CHAT_MAX_LENGTH = 2000

/** Shared between social contacts, the app header and the chat page. */
internal object CastDooChatBridge {
    var contacts by mutableStateOf<List<ChatContact>>(emptyList())
    var messageContactsLoaded by mutableStateOf(false)
    var myProfileId by mutableStateOf("")
    var myDisplayName by mutableStateOf("")
    var pendingRoomId by mutableStateOf("")
    var pendingRoomKind by mutableStateOf("")
    var pendingCallId by mutableStateOf("")
    var pendingCallFromId by mutableStateOf("")
    var pendingCallFromName by mutableStateOf("")
    var pendingCallAction by mutableStateOf("")
    // The chat screen is not always mounted; the Activity-level call listener and
    // overlay use these fields so calls can be answered from any app tab.
    var chatPageActive by mutableStateOf(false)
    var activePrivateCallId by mutableStateOf("")
    var activePrivateCallName by mutableStateOf("")
    var activePrivateCallStatus by mutableStateOf("")
    var activePrivateCallPeerId by mutableStateOf("")
    var activeGroupCallRoomId by mutableStateOf("")
    var activeGroupCallName by mutableStateOf("")
    var activeVoiceCallMinimized by mutableStateOf(false)
    var refreshChats by mutableIntStateOf(0)
    var openWith by mutableStateOf<ChatContact?>(null)
    var openCreatorProfileId by mutableStateOf("")
    var openPartyRoomId by mutableStateOf("")
    var unread by mutableIntStateOf(0)
}

// ---- storage -----------------------------------------------------------------------------

internal fun encodeChats(convos: List<ChatConvo>): String {
    val arr = JSONArray()
    convos.take(CHAT_MAX_CONVOS).forEach { c ->
        val msgs = JSONArray()
        c.messages.takeLast(CHAT_MAX_MESSAGES).forEach { m ->
            msgs.put(
                JSONObject().put("i", m.id).put("m", m.mine).put("t", m.text).put("a", m.at).put("s", m.status)
                    .put("r", m.replyTo).put("x", m.reaction).put("e", m.edited).put("d", m.deleted)
                    .put("st", m.starred).put("f", m.forwarded).put("im", m.image).put("rid", m.remoteId).put("sid", m.senderId).put("sn", m.senderName)
            )
        }
        arr.put(
            JSONObject().put("id", c.id).put("n", c.name).put("p", c.pinned).put("mu", c.muted).put("ar", c.archived)
                .put("u", c.unread).put("dr", c.draft).put("ms", msgs).put("g", c.isGroup).put("members", JSONArray(c.members)).put("owner", c.ownerId)
        )
    }
    return arr.toString()
}

internal fun decodeChats(raw: String?): List<ChatConvo> {
    if (raw.isNullOrBlank()) return emptyList()
    val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
    val out = ArrayList<ChatConvo>()
    val seen = HashSet<String>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val id = o.optString("id")
        if (id.isBlank() || !seen.add(id)) continue
        val msgs = ArrayList<ChatEntry>()
        val ids = HashSet<Long>()
        val ma = o.optJSONArray("ms") ?: JSONArray()
        for (j in 0 until ma.length()) {
            val m = ma.optJSONObject(j) ?: continue
            val mid = m.optLong("i")
            if (mid <= 0L || !ids.add(mid)) continue
            msgs += ChatEntry(
                mid, m.optBoolean("m"), m.optString("t"), m.optLong("a"), m.optInt("s").coerceIn(0, 2), m.optLong("r"),
                m.optString("x"), m.optBoolean("e"), m.optBoolean("d"), m.optBoolean("st"), m.optBoolean("f"), m.optString("im"), m.optString("rid"), m.optString("sid"), m.optString("sn")
            )
        }
        val membersArray = o.optJSONArray("members") ?: JSONArray()
        val members = (0 until membersArray.length()).mapNotNull { membersArray.optString(it).takeIf { value -> value.isNotBlank() } }
        out += ChatConvo(id, o.optString("n").ifBlank { "Chat" }, o.optBoolean("p"), o.optBoolean("mu"), o.optBoolean("ar"),
            o.optInt("u").coerceAtLeast(0), o.optString("dr"), msgs.sortedBy { it.at }, o.optBoolean("g"), members, o.optString("owner"))
    }
    return out.take(CHAT_MAX_CONVOS)
}

internal object CastDooChatStore {
    private fun prefs(c: Context) = c.getSharedPreferences("castdoo_chat", Context.MODE_PRIVATE)
    fun load(c: Context): List<ChatConvo> {
        val p = prefs(c)
        val encrypted = p.getString("convos_encrypted", null)
        if (!encrypted.isNullOrBlank()) return decodeChats(CastDooChatCrypto.decryptLocalText(encrypted))
        val legacy = p.getString("convos", null)
        val decoded = decodeChats(legacy)
        if (!legacy.isNullOrBlank()) save(c, decoded)
        return decoded
    }
    fun save(c: Context, convos: List<ChatConvo>) {
        val encrypted = CastDooChatCrypto.encryptLocalText(encodeChats(convos))
        prefs(c).edit().putString("convos_encrypted", encrypted).remove("convos").apply()
    }

    /** Background push sync uses commit so the ciphertext is on disk before the server ACK. */
    fun saveDurably(c: Context, convos: List<ChatConvo>): Boolean {
        val encrypted = CastDooChatCrypto.encryptLocalText(encodeChats(convos))
        return prefs(c).edit().putString("convos_encrypted", encrypted).remove("convos").commit()
    }
}

// ---- operations (all return new lists, never mutate) -----------------------------------------

private fun List<ChatConvo>.change(id: String, f: (ChatConvo) -> ChatConvo) = map { if (it.id == id) f(it) else it }

internal fun ensureConvo(convos: List<ChatConvo>, contact: ChatContact): List<ChatConvo> =
    if (convos.any { it.id == contact.id }) convos else convos + ChatConvo(contact.id, contact.name)

internal fun ensureGroupConvo(convos: List<ChatConvo>, groupId: String, name: String, members: List<String>, ownerId: String = ""): List<ChatConvo> =
    if (convos.any { it.id == groupId }) convos.map { current ->
        if (current.id == groupId) current.copy(name = name.ifBlank { current.name }, isGroup = true,
            members = members.distinct(), ownerId = ownerId.ifBlank { current.ownerId }) else current
    } else convos + ChatConvo(groupId, name, isGroup = true, members = members.distinct(), ownerId = ownerId)

internal fun nextMsgId(convo: ChatConvo?, now: Long): Long = maxOf(now, (convo?.messages?.maxOfOrNull { it.id } ?: 0L) + 1L)

internal fun sendMessage(convos: List<ChatConvo>, convoId: String, text: String, now: Long, replyTo: Long = 0L, image: String = "", forwarded: Boolean = false, remoteId: String = ""): List<ChatConvo> {
    val clean = text.trim().take(CHAT_MAX_LENGTH)
    if (clean.isEmpty() && image.isEmpty()) return convos
    return convos.change(convoId) { c ->
        val valid = if (replyTo != 0L && c.messages.any { it.id == replyTo }) replyTo else 0L
        c.copy(messages = (c.messages + ChatEntry(nextMsgId(c, now), true, clean, now, 0, valid, image = image, forwarded = forwarded, remoteId = remoteId)).takeLast(CHAT_MAX_MESSAGES), draft = "", archived = false)
    }
}

/** A message from the other person. Unread only counts while the chat is not open and not muted. */
internal fun receiveMessage(
    convos: List<ChatConvo>, convoId: String, text: String, now: Long, chatOpen: Boolean, remoteId: String = "",
    senderId: String = "", senderName: String = "", image: String = ""
): List<ChatConvo> =
    convos.change(convoId) { c ->
        // Cloudflare can replay an unacknowledged envelope after reconnect/app resume.
        // Keep its server ID locally so the same envelope never creates a second bubble.
        if (remoteId.isNotBlank() && c.messages.any { !it.mine && it.remoteId == remoteId }) c
        else {
            val clean = text.trim().take(CHAT_MAX_LENGTH)
            // Migrate an identical bubble created by the older app version before IDs were stored.
            val legacyIndex = if (remoteId.isBlank()) -1 else c.messages.indexOfLast {
                !it.mine && it.remoteId.isBlank() && it.text == clean && kotlin.math.abs(it.at - now) <= 5_000L
            }
            if (legacyIndex >= 0) {
                c.copy(messages = c.messages.mapIndexed { index, entry ->
                    if (index == legacyIndex) entry.copy(remoteId = remoteId) else entry
                })
            } else c.copy(
                messages = (c.messages + ChatEntry(nextMsgId(c, now), false, clean, now, image = image, remoteId = remoteId, senderId = senderId, senderName = senderName)).takeLast(CHAT_MAX_MESSAGES),
                unread = if (chatOpen || c.muted) c.unread else c.unread + 1
            )
        }
    }

internal fun markOpened(convos: List<ChatConvo>, convoId: String): List<ChatConvo> = convos.change(convoId) { c -> c.copy(unread = 0) }

/** Their side has now seen everything I sent. */
internal fun markMineRead(convos: List<ChatConvo>, convoId: String): List<ChatConvo> =
    convos.change(convoId) { c -> c.copy(messages = c.messages.map { if (it.mine && it.status < 2) it.copy(status = 2) else it }) }

internal fun markMineDelivered(convos: List<ChatConvo>, convoId: String): List<ChatConvo> =
    convos.change(convoId) { c -> c.copy(messages = c.messages.map { if (it.mine && it.status < 1) it.copy(status = 1) else it }) }

internal fun markMessageStatus(convos: List<ChatConvo>, convoId: String, messageId: String, status: Int): List<ChatConvo> {
    if (messageId.isBlank()) return convos
    // New messages use UUIDs; retain timestamp-ID matching for messages sent by older APKs.
    val legacyLocalId = messageId.toLongOrNull()
    return convos.change(convoId) { c ->
        c.copy(messages = c.messages.map { message ->
            if (message.mine && (message.remoteId == messageId || (legacyLocalId != null && message.id == legacyLocalId))) {
                message.copy(status = maxOf(message.status, status.coerceIn(0, 2)))
            } else message
        })
    }
}

private fun List<ChatConvo>.changeMsg(cid: String, mid: Long, f: (ChatEntry) -> ChatEntry) =
    change(cid) { c -> c.copy(messages = c.messages.map { if (it.id == mid) f(it) else it }) }

internal fun editMessage(convos: List<ChatConvo>, cid: String, mid: Long, text: String): List<ChatConvo> {
    val clean = text.trim().take(CHAT_MAX_LENGTH)
    if (clean.isEmpty()) return convos
    return convos.changeMsg(cid, mid) { if (it.mine && !it.deleted && it.image.isEmpty() && it.text != clean) it.copy(text = clean, edited = true) else it }
}

internal fun deleteForEveryone(convos: List<ChatConvo>, cid: String, mid: Long): List<ChatConvo> =
    convos.changeMsg(cid, mid) { if (it.mine) it.copy(deleted = true, text = "", image = "", reaction = "", starred = false) else it }

internal fun deleteForMe(convos: List<ChatConvo>, cid: String, mid: Long): List<ChatConvo> =
    convos.change(cid) { c -> c.copy(messages = c.messages.filter { it.id != mid }) }

internal fun toggleReaction(convos: List<ChatConvo>, cid: String, mid: Long, emoji: String): List<ChatConvo> =
    convos.changeMsg(cid, mid) { if (it.deleted) it else it.copy(reaction = if (it.reaction == emoji) "" else emoji) }

internal fun applyRemoteMessageAction(convos: List<ChatConvo>, convoId: String, remoteId: String, action: String, value: String): List<ChatConvo> =
    convos.change(convoId) { convo ->
        convo.copy(messages = convo.messages.map { message ->
            if (message.remoteId != remoteId) message else when (action) {
                "delete_for_everyone" -> message.copy(deleted = true, text = "", image = "", reaction = "", starred = false)
                "reaction" -> message.copy(reaction = value.take(16))
                else -> message
            }
        })
    }

internal fun toggleStar(convos: List<ChatConvo>, cid: String, mid: Long): List<ChatConvo> =
    convos.changeMsg(cid, mid) { if (it.deleted) it else it.copy(starred = !it.starred) }

internal fun setPinned(convos: List<ChatConvo>, id: String, value: Boolean) = convos.change(id) { it.copy(pinned = value) }
internal fun setMuted(convos: List<ChatConvo>, id: String, value: Boolean) = convos.change(id) { it.copy(muted = value) }
internal fun setArchived(convos: List<ChatConvo>, id: String, value: Boolean) = convos.change(id) { it.copy(archived = value, pinned = if (value) false else it.pinned) }
internal fun setDraft(convos: List<ChatConvo>, id: String, value: String) = convos.change(id) { if (it.draft == value) it else it.copy(draft = value.take(CHAT_MAX_LENGTH)) }
internal fun clearChat(convos: List<ChatConvo>, id: String) = convos.change(id) { it.copy(messages = emptyList(), unread = 0) }
internal fun deleteChat(convos: List<ChatConvo>, id: String) = convos.filter { it.id != id }

internal fun forwardMessage(convos: List<ChatConvo>, fromId: String, mid: Long, toId: String, now: Long): List<ChatConvo> {
    val msg = convos.firstOrNull { it.id == fromId }?.messages?.firstOrNull { it.id == mid } ?: return convos
    if (msg.deleted || (msg.text.isEmpty() && msg.image.isEmpty())) return convos
    return sendMessage(convos, toId, msg.text, now, image = msg.image, forwarded = true)
}

// ---- reading -----------------------------------------------------------------------------------

internal fun previewOf(c: ChatConvo): String {
    val last = c.messages.lastOrNull() ?: return "No messages yet"
    val body = when {
        last.deleted -> "Message deleted"
        last.image.isNotEmpty() && last.text.isEmpty() -> "Photo"
        last.image.isNotEmpty() -> "Photo, ${last.text}"
        else -> last.text
    }
    return (if (last.mine) "You: " else "") + body
}

/** Pinned first, then newest activity. Search matches names and message text. */
internal fun visibleChats(convos: List<ChatConvo>, query: String, archived: Boolean, unreadOnly: Boolean = false): List<ChatConvo> {
    val q = query.trim().lowercase()
    return convos.filter { it.archived == archived }
        .filter { !unreadOnly || it.unread > 0 }
        .filter { q.isEmpty() || it.name.lowercase().contains(q) || it.messages.any { m -> !m.deleted && m.text.lowercase().contains(q) } }
        .sortedWith(compareByDescending<ChatConvo> { it.pinned }.thenByDescending { it.messages.lastOrNull()?.at ?: 0L })
}

internal fun searchInChat(c: ChatConvo, query: String): List<Long> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    return c.messages.filter { !it.deleted && it.text.lowercase().contains(q) }.map { it.id }
}

internal fun totalUnread(convos: List<ChatConvo>): Int = convos.filter { !it.muted && !it.archived }.sumOf { it.unread }

internal fun dayLabel(at: Long, now: Long): String {
    fun day(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    val d = day(at)
    val today = day(now)
    val diff = ((today.timeInMillis - d.timeInMillis) / 86_400_000.0).let { Math.round(it) }
    return when {
        diff == 0L -> "Today"
        diff == 1L -> "Yesterday"
        else -> {
            val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
            "${d.get(Calendar.DAY_OF_MONTH)} ${months[d.get(Calendar.MONTH)]}" + if (d.get(Calendar.YEAR) != today.get(Calendar.YEAR)) " ${d.get(Calendar.YEAR)}" else ""
        }
    }
}
