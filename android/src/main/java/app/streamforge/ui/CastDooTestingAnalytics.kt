package app.streamforge.ui

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import app.streamforge.BuildConfig
import app.streamforge.MainActivity
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object CastDooTestingAnalytics {
    fun track(context: Context, type: String, durationSeconds: Int = 0) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences("castdoo_testing_analytics", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("consent", false) || prefs.getInt("consent_version", 0) < 2) return

        val sessionId = (context as? MainActivity)?.currentAnalyticsSessionId().orEmpty()
        CastDooTelemetry.track(app, type, durationSeconds, sessionId = sessionId)

        val provider = app.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
            .getString("active_provider", "").orEmpty()
        if (provider == "supabase") {
            val token = getCastDooSupabaseAccessToken(app) ?: return
            val profile = readCastDooSupabaseProfile(app)
            val username = profile?.optString("username").orEmpty()
                .ifBlank { profile?.optString("display_name").orEmpty() }
                .ifBlank { profile?.optString("email")?.substringBefore("@").orEmpty() }
                .ifBlank { "CastDoo User" }
            post(app, token, "supabase", username, sessionId, type, durationSeconds)
            return
        }

        val user = FirebaseAuth.getInstance().currentUser ?: return
        val username = user.displayName ?: user.email?.substringBefore("@") ?: "CastDoo User"
        user.getIdToken(false)
            .addOnSuccessListener { result ->
                val token = result.token ?: return@addOnSuccessListener
                post(app, token, "google", username, sessionId, type, durationSeconds)
            }
            .addOnFailureListener { error ->
                Log.w("CastDooTestingAnalytics", "Could not authenticate event", error)
            }
    }

    private fun post(
        context: Context,
        idToken: String,
        authProvider: String,
        username: String,
        sessionId: String,
        type: String,
        durationSeconds: Int
    ) {
        Thread {
            var connection: HttpURLConnection? = null
            val requestUrl = "https://castdoo-testing-analytics.mranit66.workers.dev/v1/events"
            val startedAt = SystemClock.elapsedRealtime()
            var statusCode = -1
            try {
                val event = JSONObject()
                    .put("type", type)
                    .put("durationSeconds", durationSeconds.coerceIn(0, 3600))
                    .put("occurredAt", java.time.Instant.now().toString())
                val payload = JSONObject()
                    .put("appVersion", BuildConfig.VERSION_NAME)
                    .put("consentVersion", 2)
                    .put("deviceModel", (Build.MANUFACTURER + " " + Build.MODEL).take(100))
                    .put("username", username)
                    .put("sessionId", sessionId)
                    .put("events", JSONArray().put(event))
                connection = (URL(requestUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10000
                    readTimeout = 10000
                    setRequestProperty("Authorization", "Bearer " + idToken)
                    setRequestProperty("X-CastDoo-Auth-Provider", authProvider)
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                }
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                statusCode = connection.responseCode
                if (statusCode !in 200..299) Log.w("CastDooTestingAnalytics", "Event upload rejected: HTTP $statusCode")
            } catch (error: Exception) {
                Log.w("CastDooTestingAnalytics", "Event upload failed", error)
            } finally {
                ApiUsageMonitor.record(
                    "Testing analytics", "POST", requestUrl, statusCode,
                    SystemClock.elapsedRealtime() - startedAt
                )
                connection?.disconnect()
            }
        }.start()
    }
}
