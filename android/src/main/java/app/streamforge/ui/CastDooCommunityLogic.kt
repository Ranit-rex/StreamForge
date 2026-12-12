package app.streamforge.ui

import org.json.JSONArray
import org.json.JSONObject

data class CommunityMember(
    val id: String,
    val name: String,
    val role: String = "Member",
    val online: Boolean = false
)

data class CommunityMessage(
    val id: Long,
    val authorId: String,
    val authorName: String,
    val text: String,
    val createdAt: Long,
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val pinned: Boolean = false,
    val replyTo: Long? = null,
    val reactions: Map<String, Int> = emptyMap()
)

data class CommunityChannel(
    val id: String,
    val name: String,
    val kind: String = "TEXT",
    val category: String = "GENERAL",
    val topic: String = "",
    val slowModeSeconds: Int = 0,
    val messages: List<CommunityMessage> = emptyList(),
    val readOnly: Boolean = false
)

data class CommunityServer(
    val id: String,
    val name: String,
    val description: String,
    val inviteCode: String,
    val channels: List<CommunityChannel>,
    val members: List<CommunityMember>,
    val muted: Boolean = false,
    val logoUrl: String = "",
    val bannerUrl: String = "",
    val accentHex: String = "#246FE5",
    val backgroundHex: String = "#E0EAF7",
    val borderHex: String = "#BDCEE3",
    val customRoles: List<String> = listOf("Owner", "Moderator", "Creator", "Member"),
    val categories: List<String> = emptyList(),
    val rolePermissions: Map<String, List<String>> = emptyMap(),
    val featureSettings: Map<String, Boolean> = emptyMap(),
    val logoPreset: String = "",
    val bannerPreset: String = "castdoo"
)

data class CommunityState(val servers: List<CommunityServer>, val currentUserId: String = "local-user")

object CastDooCommunityLogic {
    fun demoState(): CommunityState {
        val now = System.currentTimeMillis()
        val members = listOf(
            CommunityMember("local-user", "You", "Owner", true),
            CommunityMember("mira", "Mira Sen", "Moderator", true),
            CommunityMember("aarav", "Aarav Das", "Member", true),
            CommunityMember("zoya", "Zoya Khan", "Creator", false),
            CommunityMember("dev", "Dev Patel", "Member", false)
        )
        fun channel(id: String, name: String, kind: String = "TEXT", category: String = "GENERAL", topic: String = "") =
            CommunityChannel(id, name, kind, category, topic)
        val creator = CommunityServer(
            "creator-lab", "Creator Lab", "A space for creators to share work, get feedback and meet collaborators.",
            "CAST-CREATOR", listOf(
                channel("welcome", "welcome", category = "START HERE", topic = "Start here and introduce yourself."),
                channel("announcements", "announcements", "ANNOUNCEMENT", "START HERE", "Official community updates."),
                channel("creator-chat", "creator-chat", category = "COMMUNITY", topic = "Talk about streaming and creator life."),
                channel("showcase", "showcase", "FORUM", "COMMUNITY", "Share your latest work."),
                channel("voice-lounge", "Voice lounge", "VOICE", "HANGOUT")
            ), members
        )
        val gaming = CommunityServer(
            "gaming-lounge", "Gaming Lounge", "Find teammates, share clips and talk games.",
            "CAST-GAMING", listOf(
                channel("general", "general", category = "CHAT"),
                channel("looking-for-party", "looking-for-party", "FORUM", "CHAT"),
                channel("clips", "clips", category = "MEDIA"),
                channel("squad-voice", "Squad voice", "VOICE", "VOICE")
            ), members
        )
        val feedback = CommunityServer(
            "castdoo-hub", "CastDoo Hub", "Product feedback, help and community news.",
            "CAST-HUB", listOf(
                channel("hub-news", "news", "ANNOUNCEMENT", "UPDATES"),
                channel("feedback", "feedback", "FORUM", "SUPPORT"),
                channel("help-desk", "help-desk", category = "SUPPORT"),
                channel("stage", "Community stage", "STAGE", "VOICE")
            ), members
        )
        val seeded = creator.copy(channels = creator.channels.map { c ->
            when (c.id) {
                "welcome" -> c.copy(messages = listOf(
                    CommunityMessage(1, "mira", "Mira Sen", "Welcome to Creator Lab. Introduce yourself and tell us what you are building.", now - 3_600_000),
                    CommunityMessage(2, "aarav", "Aarav Das", "Hey everyone. I am testing my first mobile stream setup today.", now - 2_900_000, reactions = mapOf("👋" to 2, "🎮" to 1))
                ))
                "creator-chat" -> c.copy(messages = listOf(
                    CommunityMessage(3, "zoya", "Zoya Khan", "What is one feature you wish every creator tool had?", now - 1_800_000),
                    CommunityMessage(4, "local-user", "You", "A clean way to bring the audience together after a stream.", now - 1_500_000, replyTo = 3)
                ))
                "announcements" -> c.copy(messages = listOf(
                    CommunityMessage(5, "mira", "Mira Sen", "This is the announcements channel. Only moderators and owners should post updates here.", now - 86_400_000, pinned = true)
                ))
                else -> c
            }
        })
        return CommunityState(listOf(seeded, gaming, feedback))
    }

    fun createServer(state: CommunityState, name: String, description: String): CommunityState {
        val clean = name.trim().take(32)
        if (clean.isBlank()) return state
        val id = "server-" + (state.servers.size + 1) + "-" + clean.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        if (state.servers.any { it.name.equals(clean, true) }) return state
        val owner = CommunityMember(state.currentUserId, "You", "Owner", true)
        val server = CommunityServer(id, clean, description.trim().take(120), "CAST-" + id.takeLast(8).uppercase(),
            listOf(CommunityChannel("general-$id", "general")), listOf(owner))
        return state.copy(servers = state.servers + server)
    }

    fun joinByInvite(state: CommunityState, invite: String): CommunityState {
        val code = invite.trim().uppercase()
        val target = state.servers.firstOrNull { it.inviteCode.equals(code, true) } ?: return state
        if (target.members.any { it.id == state.currentUserId }) return state
        return state.copy(servers = state.servers.map { server ->
            if (server.id == target.id) server.copy(members = server.members + CommunityMember(state.currentUserId, "You", "Member", true)) else server
        })
    }

    fun createChannel(server: CommunityServer, name: String, kind: String, category: String): CommunityServer {
        val clean = name.trim().lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-').take(32)
        if (clean.isBlank() || server.channels.any { it.name.equals(clean, true) }) return server
        val categoryName = category.trim().uppercase().ifBlank { "GENERAL" }
        return server.copy(channels = server.channels + CommunityChannel("${server.id}-${clean}", clean, kind, categoryName), categories = (server.categories + categoryName).distinct())
    }

    fun sendMessage(server: CommunityServer, channelId: String, authorId: String, authorName: String, text: String, now: Long, replyTo: Long? = null): CommunityServer {
        val clean = text.trim().take(4000)
        if (clean.isBlank()) return server
        return server.copy(channels = server.channels.map { channel ->
            if (channel.id != channelId || channel.kind == "VOICE" || channel.kind == "STAGE" || !canPost(channel, server, authorId)) channel
            else channel.copy(messages = (channel.messages + CommunityMessage(
                id = (channel.messages.maxOfOrNull { it.id } ?: 0L) + 1L,
                authorId = authorId, authorName = authorName, text = clean, createdAt = now,
                replyTo = replyTo?.takeIf { id -> channel.messages.any { it.id == id } }
            )).takeLast(500))
        })
    }

    fun editMessage(server: CommunityServer, channelId: String, messageId: Long, authorId: String, text: String): CommunityServer {
        val clean = text.trim().take(4000)
        if (clean.isBlank()) return server
        return server.copy(channels = server.channels.map { channel ->
            if (channel.id != channelId) channel else channel.copy(messages = channel.messages.map { message ->
                if (message.id == messageId && message.authorId == authorId && !message.deleted) message.copy(text = clean, edited = true) else message
            })
        })
    }

    fun deleteMessage(server: CommunityServer, channelId: String, messageId: Long, actorId: String): CommunityServer =
        server.copy(channels = server.channels.map { channel ->
            if (channel.id != channelId) channel else channel.copy(messages = channel.messages.map { message ->
                if (message.id == messageId && (message.authorId == actorId || hasPermission(server, actorId, "Manage messages", channelId)))
                    message.copy(text = "", deleted = true, pinned = false, reactions = emptyMap()) else message
            })
        })

    fun togglePin(server: CommunityServer, channelId: String, messageId: Long, actorId: String): CommunityServer {
        if (!hasPermission(server, actorId, "Manage messages", channelId)) return server
        return server.copy(channels = server.channels.map { channel ->
            if (channel.id != channelId) channel else channel.copy(messages = channel.messages.map { if (it.id == messageId) it.copy(pinned = !it.pinned) else it })
        })
    }

    fun toggleReaction(server: CommunityServer, channelId: String, messageId: Long, emoji: String): CommunityServer =
        server.copy(channels = server.channels.map { channel ->
            if (channel.id != channelId) channel else channel.copy(messages = channel.messages.map { message ->
                if (message.id != messageId || message.deleted) message else {
                    val reactions = message.reactions.toMutableMap()
                    val count = reactions[emoji] ?: 0
                    if (count <= 1) reactions.remove(emoji) else reactions[emoji] = count - 1
                    if (count == 0) reactions[emoji] = 1
                    message.copy(reactions = reactions)
                }
            })
        })

    fun search(server: CommunityServer, query: String): List<Pair<CommunityChannel, CommunityMessage>> {
        val q = query.trim()
        if (q.isBlank()) return emptyList()
        return server.channels.flatMap { channel -> channel.messages.filter { !it.deleted && it.text.contains(q, true) }.map { channel to it } }
    }

    private fun defaultPermissions(role: String): Set<String> = when (role) {
        "Owner" -> setOf("Manage server", "Manage channels", "Manage roles", "Manage webhooks", "View audit log", "Create invites", "Manage invites", "Manage events", "Manage emojis and stickers", "Change nickname", "Manage nicknames", "Kick members", "Ban members", "Timeout members", "Moderate members", "Manage messages", "Pin messages", "View channels", "Send messages", "Send messages in threads", "Create public threads", "Create private threads", "Manage threads", "Embed links", "Attach files", "Add reactions", "Use external emojis", "Mention everyone", "Connect to voice", "Speak", "Stream video", "Mute members", "Deafen members", "Move members", "Priority speaker")
        "Moderator" -> setOf("Manage channels", "Moderate members", "Manage messages", "Pin messages", "View channels", "Send messages", "Send messages in threads", "Create public threads", "Create private threads", "Manage threads", "Embed links", "Attach files", "Add reactions", "Use external emojis", "Mention everyone", "Connect to voice", "Speak", "Stream video", "Mute members", "Deafen members", "Move members", "Create invites", "Manage invites", "Manage events", "Change nickname")
        "Creator" -> setOf("View channels", "Send messages", "Send messages in threads", "Create public threads", "Embed links", "Attach files", "Add reactions", "Use external emojis", "Connect to voice", "Speak", "Stream video", "Create invites")
        else -> setOf("View channels", "Send messages", "Send messages in threads", "Embed links", "Attach files", "Add reactions", "Use external emojis", "Connect to voice", "Speak")
    }

    private fun hasPermission(server: CommunityServer, actorId: String, permission: String, channelId: String? = null): Boolean {
        val member = server.members.firstOrNull { it.id == actorId } ?: return false
        val base = server.rolePermissions[member.role]?.toSet() ?: defaultPermissions(member.role)
        val channelKey = channelId?.let { it + ":" + member.role }
        val effective = channelKey?.let { server.rolePermissions[it]?.toSet() } ?: base
        return permission in effective
    }

    fun canManageServer(server: CommunityServer, actorId: String): Boolean =
        hasPermission(server, actorId, "Manage server")

    fun canManageRoles(server: CommunityServer, actorId: String): Boolean =
        hasPermission(server, actorId, "Manage roles")

    fun canMentionEveryone(server: CommunityServer, actorId: String): Boolean =
        hasPermission(server, actorId, "Mention everyone")

    fun canManageChannels(server: CommunityServer, actorId: String, channelId: String? = null): Boolean =
        hasPermission(server, actorId, "Manage channels", channelId)

    fun canPost(channel: CommunityChannel, server: CommunityServer, actorId: String): Boolean {
        if (channel.readOnly) {
            val role = server.members.firstOrNull { it.id == actorId }?.role
            if (role !in setOf("Owner", "Admin", "Moderator")) return false
        }
        if (!hasPermission(server, actorId, "View channels", channel.id)) return false
        if (!hasPermission(server, actorId, "Send messages", channel.id)) return false
        if (channel.kind == "ANNOUNCEMENT" && !hasPermission(server, actorId, "Manage messages", channel.id)) return false
        return true
    }

    fun setMemberRole(server: CommunityServer, actorId: String, memberId: String, role: String): CommunityServer {
        if (!hasPermission(server, actorId, "Manage roles") || role !in (server.customRoles + listOf("Moderator", "Creator", "Member")).distinct()) return server
        return server.copy(members = server.members.map { member ->
            if (member.id == memberId && member.role != "Owner") member.copy(role = role) else member
        })
    }

    fun encode(state: CommunityState): String {
        val root = JSONObject().put("currentUserId", state.currentUserId)
        val servers = JSONArray()
        state.servers.forEach { server ->
            val s = JSONObject().put("id", server.id).put("name", server.name).put("description", server.description)
                 .put("inviteCode", server.inviteCode).put("muted", server.muted)
                .put("logoUrl", server.logoUrl).put("bannerUrl", server.bannerUrl).put("logoPreset", server.logoPreset).put("bannerPreset", server.bannerPreset)
                .put("accentHex", server.accentHex).put("backgroundHex", server.backgroundHex).put("borderHex", server.borderHex)
                .put("customRoles", JSONArray(server.customRoles))
                .put("categories", JSONArray((server.categories + server.channels.map { it.category }).distinct()))
            val permissions = JSONObject()
            server.rolePermissions.forEach { (role, values) -> permissions.put(role, JSONArray(values)) }
            s.put("rolePermissions", permissions)
            val features = JSONObject(); server.featureSettings.forEach { (key, enabled) -> features.put(key, enabled) }; s.put("featureSettings", features)
            val members = JSONArray()
            server.members.forEach { members.put(JSONObject().put("id", it.id).put("name", it.name).put("role", it.role).put("online", it.online)) }
            val channels = JSONArray()
            server.channels.forEach { channel ->
                val c = JSONObject().put("id", channel.id).put("name", channel.name).put("kind", channel.kind)
                    .put("category", channel.category).put("topic", channel.topic).put("slowModeSeconds", channel.slowModeSeconds).put("readOnly", channel.readOnly)
                val messages = JSONArray()
                channel.messages.forEach { message ->
                    val reactions = JSONObject()
                    message.reactions.forEach { (emoji, count) -> reactions.put(emoji, count) }
                    messages.put(JSONObject().put("id", message.id).put("authorId", message.authorId).put("authorName", message.authorName)
                        .put("text", message.text).put("createdAt", message.createdAt).put("edited", message.edited)
                        .put("deleted", message.deleted).put("pinned", message.pinned).put("replyTo", message.replyTo ?: JSONObject.NULL).put("reactions", reactions))
                }
                c.put("messages", messages); channels.put(c)
            }
            s.put("members", members).put("channels", channels); servers.put(s)
        }
        root.put("servers", servers)
        return root.toString()
    }

    fun decode(raw: String?): CommunityState {
        return try {
            val root = JSONObject(raw ?: return CommunityState(emptyList()))
            val serversJson = root.optJSONArray("servers") ?: return CommunityState(emptyList())
            val servers = (0 until serversJson.length()).mapNotNull { i ->
                val s = serversJson.optJSONObject(i) ?: return@mapNotNull null
                val membersJson = s.optJSONArray("members") ?: JSONArray()
                val members = (0 until membersJson.length()).mapNotNull { j ->
                    val m = membersJson.optJSONObject(j) ?: return@mapNotNull null
                    CommunityMember(m.optString("id"), m.optString("name"), m.optString("role", "Member"), m.optBoolean("online"))
                }.filter { it.id.isNotBlank() }
                val channelsJson = s.optJSONArray("channels") ?: JSONArray()
                val channels = (0 until channelsJson.length()).mapNotNull { j ->
                    val c = channelsJson.optJSONObject(j) ?: return@mapNotNull null
                    val messagesJson = c.optJSONArray("messages") ?: JSONArray()
                    val messages = (0 until messagesJson.length()).mapNotNull { k ->
                        val m = messagesJson.optJSONObject(k) ?: return@mapNotNull null
                        val r = m.optJSONObject("reactions") ?: JSONObject()
                        val reactions = r.keys().asSequence().associateWith { key -> r.optInt(key) }.filterValues { it > 0 }
                        CommunityMessage(m.optLong("id"), m.optString("authorId"), m.optString("authorName"), m.optString("text"),
                            m.optLong("createdAt"), m.optBoolean("edited"), m.optBoolean("deleted"), m.optBoolean("pinned"),
                            if (m.isNull("replyTo")) null else m.optLong("replyTo"), reactions)
                    }
                    CommunityChannel(c.optString("id"), c.optString("name"), c.optString("kind", "TEXT"), c.optString("category", "GENERAL"),
                        c.optString("topic"), c.optInt("slowModeSeconds"), messages, c.optBoolean("readOnly"))
                }.filter { it.id.isNotBlank() }
                CommunityServer(
                    s.optString("id"), s.optString("name"), s.optString("description"), s.optString("inviteCode"),
                    channels, members, s.optBoolean("muted"),
                    s.optString("logoUrl"), s.optString("bannerUrl"), s.optString("accentHex", "#246FE5"),
                    s.optString("backgroundHex", "#E0EAF7"), s.optString("borderHex", "#BDCEE3"),
                    (s.optJSONArray("customRoles") ?: JSONArray(listOf("Owner", "Moderator", "Creator", "Member"))).let { a -> (0 until a.length()).map { a.optString(it) } },
                    (s.optJSONArray("categories") ?: JSONArray()).let { a -> (0 until a.length()).map { a.optString(it) } },
                    (s.optJSONObject("rolePermissions") ?: JSONObject()).let { obj -> obj.keys().asSequence().associateWith { key ->
                        val a = obj.optJSONArray(key) ?: JSONArray(); (0 until a.length()).map { a.optString(it) }
                    } },
                    (s.optJSONObject("featureSettings") ?: JSONObject()).let { obj -> obj.keys().asSequence().associateWith { key -> obj.optBoolean(key) } },
                    s.optString("logoPreset", ""), s.optString("bannerPreset", "castdoo")
                )
            }.filter { it.id.isNotBlank() }
            CommunityState(servers, root.optString("currentUserId", "local-user"))
        } catch (_: Exception) { CommunityState(emptyList()) }
    }
}
