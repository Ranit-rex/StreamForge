package app.streamforge.ui

import android.content.Context
import android.os.Build
import android.util.Log
import app.streamforge.BuildConfig
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object CastDooTestingAnalytics {
    fun track(context: Context, type: String, durationSeconds: Int = 0) {
        if (!context.getSharedPreferences("castdoo_testing_analytics", Context.MODE_PRIVATE).getBoolean("consent", false)) return
        val user = FirebaseAuth.getInstance().currentUser ?: return
        user.getIdToken(false).addOnSuccessListener { result ->
            val idToken = result.token ?: return@addOnSuccessListener
            Thread {
                var connection: HttpURLConnection? = null
                val requestUrl = "https://castdoo-testing-analytics.mranit66.workers.dev/v1/events"
                val startedAt = android.os.SystemClock.elapsedRealtime()
                var statusCode = -1
                try {
                    connection = (URL(requestUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 10000
                        readTimeout = 10000
                        setRequestProperty("Authorization", "Bearer " + idToken)
                        setRequestProperty("Content-Type", "application/json")
                        doOutput = true
                    }
                    val event = JSONObject().put("type", type).put("durationSeconds", durationSeconds)
                        .put("occurredAt", java.time.Instant.now().toString())
                    val payload = JSONObject()
                        .put("appVersion", BuildConfig.VERSION_NAME)
                        .put("deviceModel", (Build.MANUFACTURER + " " + Build.MODEL).take(100))
                        .put("username", CastDooChatBridge.myDisplayName.ifBlank { user.displayName ?: user.email?.substringBefore("@") ?: "CastDoo User" })
                        .put("events", JSONArray().put(event))
                    connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                    statusCode = connection.responseCode
                    if (statusCode !in 200..299) Log.w("CastDooTestingAnalytics", "Event upload rejected: " + statusCode)
                } catch (error: Exception) {
                    Log.w("CastDooTestingAnalytics", "Event upload failed", error)
                } finally {
                    ApiUsageMonitor.record("Testing analytics", "POST", requestUrl, statusCode,
                        android.os.SystemClock.elapsedRealtime() - startedAt)
                    connection?.disconnect()
                }
            }.start()
        }.addOnFailureListener { Log.w("CastDooTestingAnalytics", "Could not authenticate event", it) }
    }
}
