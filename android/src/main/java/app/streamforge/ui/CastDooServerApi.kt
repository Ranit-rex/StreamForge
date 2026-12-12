package app.streamforge.ui

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object CastDooServerApi {
    private const val ENDPOINT = "https://gpqvxqtqqsqfheecermk.supabase.co/functions/v1/castdoo-servers"
    private const val API_KEY = "sb_publishable_E0oh5JkKpt69FrB4_1V_AQ_9uXgOgVr"
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    suspend fun call(context: Context, action: String, values: JSONObject = JSONObject()): JSONObject = withContext(Dispatchers.IO) {
        val token = CastDooChatNetwork.currentAccessToken(context)
        val payload = JSONObject(values.toString()).put("action", action)
        val request = Request.Builder().url(ENDPOINT).header("Authorization", "Bearer $token").header("apikey", API_KEY).header("Accept", "application/json").post(payload.toString().toRequestBody(jsonType)).build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val data = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
            if (!response.isSuccessful || !data.optBoolean("ok", false)) throw IllegalStateException(data.optString("error").ifBlank { "Server service unavailable (" + response.code + ")." })
            data
        }
    }
    fun params(vararg pairs: Pair<String, Any?>): JSONObject = JSONObject().apply { pairs.forEach { (key, value) -> if (value != null) put(key, value) } }
}