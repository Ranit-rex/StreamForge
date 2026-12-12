package app.streamforge.ui

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Public server directory client. Only public server metadata is fetched here;
 * chat messages and authentication remain on their existing backends.
 */
object CastDooServerRegistryClient {
    private const val BASE_URL = "https://castdoo-server-registry.onrender.com"
    private const val TAG = "CastDooServerRegistry"

    suspend fun fetchServers(
        context: Context,
        currentUserId: String,
        currentUserName: String
    ): List<CommunityServer> = withContext(Dispatchers.IO) {
        val directory = requestJson("$BASE_URL/api/servers")
        val entries = directory.optJSONArray("servers") ?: JSONArray()
        val result = mutableListOf<CommunityServer>()
        for (index in 0 until entries.length()) {
            val entry = entries.optJSONObject(index) ?: continue
            val id = entry.optString("id").trim()
            if (id.isBlank()) continue
            try {
                val detail = requestJson("$BASE_URL/api/servers/$id")
                result += toCommunityServer(detail, currentUserId, currentUserName)
            } catch (error: Exception) {
                Log.w(TAG, "Could not load server detail: $id", error)
            }
        }
        result
    }

    private fun requestJson(endpoint: String): JSONObject {
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                throw IllegalStateException("Server registry returned HTTP $status")
            }
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun toCommunityServer(
        source: JSONObject,
        currentUserId: String,
        currentUserName: String
    ): CommunityServer {
        val rolesJson = source.optJSONArray("roles") ?: JSONArray()
        val roleNames = mutableListOf<String>()
        val permissions = linkedMapOf<String, List<String>>()
        for (index in 0 until rolesJson.length()) {
            val role = rolesJson.optJSONObject(index) ?: continue
            val name = role.optString("name").ifBlank { "Member" }
            roleNames += name
            val raw = role.optJSONArray("permissions") ?: JSONArray()
            val mapped = linkedSetOf<String>()
            for (permissionIndex in 0 until raw.length()) {
                mapped += mapPermission(raw.optString(permissionIndex))
            }
            if (raw.toString().contains("\"*\"")) {
                mapped += listOf(
                    "Manage server", "Manage channels", "Manage roles", "Manage messages",
                    "Moderate members", "Kick members", "Ban members", "Timeout members",
                    "View channels", "Send messages", "Send messages in threads",
                    "Create public threads", "Create private threads", "Manage threads",
                    "Embed links", "Attach files", "Add reactions", "Use external emojis",
                    "Mention everyone", "Connect to voice", "Speak", "Stream video",
                    "Mute members", "Deafen members", "Move members", "Create invites",
                    "Manage invites", "Manage events", "View audit log", "Change nickname"
                )
            }
            permissions[name] = mapped.toList()
        }

        val categoriesJson = source.optJSONArray("categories") ?: JSONArray()
        val channels = mutableListOf<CommunityChannel>()
        val categoryNames = mutableListOf<String>()
        for (categoryIndex in 0 until categoriesJson.length()) {
            val category = categoriesJson.optJSONObject(categoryIndex) ?: continue
            val categoryName = category.optString("name").ifBlank { "COMMUNITY" }
            categoryNames += categoryName
            val channelList = category.optJSONArray("channels") ?: JSONArray()
            for (channelIndex in 0 until channelList.length()) {
                val item = channelList.optJSONObject(channelIndex) ?: continue
                val type = item.optString("type", "text").lowercase()
                val kind = when (type) {
                    "announcement" -> "ANNOUNCEMENT"
                    "voice" -> "VOICE"
                    "stage" -> "STAGE"
                    "media", "forum" -> "FORUM"
                    else -> "TEXT"
                }
                channels += CommunityChannel(
                    id = item.optString("id"),
                    name = item.optString("name"),
                    kind = kind,
                    category = categoryName,
                    topic = item.optString("topic"),
                    slowModeSeconds = 0,
                    messages = emptyList(),
                    readOnly = item.optBoolean("readOnly", false)
                )
            }
        }

        val settings = source.optJSONObject("settings") ?: JSONObject()
        val featureSettings = linkedMapOf<String, Boolean>()
        settings.keys().forEach { key ->
            val value = settings.opt(key)
            if (value is Boolean) featureSettings[key] = value
        }

        return CommunityServer(
            id = source.optString("id"),
            name = source.optString("name"),
            description = source.optString("description"),
            inviteCode = source.optString("inviteCode"),
            channels = channels,
            members = listOf(CommunityMember(currentUserId, currentUserName, "Member", true)),
            logoUrl = source.optString("iconUrl"),
            bannerUrl = source.optString("bannerUrl"),
            customRoles = roleNames.ifEmpty { listOf("Owner", "Admin", "Moderator", "Member") },
            categories = categoryNames.distinct(),
            rolePermissions = permissions,
            featureSettings = featureSettings
        )
    }

    private fun mapPermission(value: String): String = when (value) {
        "server.manage" -> "Manage server"
        "channels.manage" -> "Manage channels"
        "roles.manage" -> "Manage roles"
        "members.manage" -> "Moderate members"
        "messages.moderate", "messages.delete" -> "Manage messages"
        "members.timeout" -> "Timeout members"
        "members.kick" -> "Kick members"
        "invites.manage" -> "Manage invites"
        "channels.view", "messages.read" -> "View channels"
        "messages.send" -> "Send messages"
        "reactions.add" -> "Add reactions"
        "voice.join" -> "Connect to voice"
        "reports.review" -> "Moderate members"
        else -> value
    }
}
