package app.streamforge.ui

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal class CreatorApiException(val status: Int, message: String) : Exception(message)

/**
 * Talks to the CastDoo chat-backend "creator tools" API (alerts, polls, schedule, moderation,
 * analytics, clip markers, co-stream invites). Nothing here carries stream keys or payment data.
 * The owner token only controls an ephemeral channel on the server and lives in app-private prefs.
 */
internal object CreatorToolsClient {
    const val DEFAULT_API = "https://streamforge-chat-api.onrender.com"
    private const val PREFS = "castdoo_creator_tools"
    private const val KEY_ID = "channel_id"
    private const val KEY_TOKEN = "owner_token"

    fun channelId(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ID, "").orEmpty()

    private fun token(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TOKEN, "").orEmpty()

    fun forgetChannel(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_ID).remove(KEY_TOKEN).apply()
    }

    /** Creates a channel on first use, or when the stored one expired on the server. */
    suspend fun ensureChannel(context: Context): String {
        val existing = channelId(context)
        if (existing.isNotBlank() && token(context).isNotBlank()) return existing
        val created = raw("POST", "/api/creator/channels", null, null)
        val id = created.optString("channelId")
        val ownerToken = created.optString("ownerToken")
        if (id.isBlank() || ownerToken.isBlank()) throw CreatorApiException(502, "Unexpected server reply.")
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_ID, id).putString(KEY_TOKEN, ownerToken).apply()
        return id
    }

    /** Calls a channel endpoint. If the channel expired (404) it is recreated and the call retried once. */
    suspend fun call(context: Context, method: String, area: String, body: JSONObject? = null, query: String = ""): JSONObject {
        repeat(2) { attempt ->
            val id = ensureChannel(context)
            val path = "/api/creator/channels/$id/$area" + if (query.isBlank()) "" else "?$query"
            try {
                return raw(method, path, body, token(context))
            } catch (e: CreatorApiException) {
                if (e.status == 404 && e.message?.contains("Channel not found") == true && attempt == 0) {
                    forgetChannel(context)
                } else throw e
            }
        }
        throw CreatorApiException(500, "Request failed.")
    }

    suspend fun catalog(path: String): JSONObject = raw("GET", path, null, null)

    private suspend fun raw(method: String, path: String, body: JSONObject?, ownerToken: String?): JSONObject =
        withContext(Dispatchers.IO) {
            val connection = (URL(DEFAULT_API + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15000
                readTimeout = 20000
                setRequestProperty("Accept", "application/json")
                if (!ownerToken.isNullOrBlank()) setRequestProperty("X-Owner-Token", ownerToken)
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }
            try {
                if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val json = runCatching { JSONObject(text.ifBlank { "{}" }) }.getOrDefault(JSONObject())
                if (code !in 200..299) throw CreatorApiException(code, json.optString("error", "Request failed ($code)."))
                json
            } finally {
                connection.disconnect()
            }
        }
}
