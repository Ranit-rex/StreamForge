package app.streamforge

import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Privacy-respecting event telemetry for the opt-in CastDoo beta test. */
internal object BetaUsageAnalytics {
    fun trackEvent(context: Context, type: String, feature: String = "") {
        val appContext = context.applicationContext
        val releasePrefs = appContext.getSharedPreferences("castdoo_release_policy", Context.MODE_PRIVATE)
        if (!releasePrefs.getString("selected_track", "stable").equals("beta", ignoreCase = true)) return
        val prefs = appContext.getSharedPreferences("castdoo_beta_analytics", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("consent", false)) return
        val user = FirebaseAuth.getInstance().currentUser ?: return
        val sessionId = prefs.getString("beta_session_id", "").orEmpty()
        user.getIdToken(false).addOnSuccessListener { tokenResult ->
            val token = tokenResult.token ?: return@addOnSuccessListener
            Thread {
                var connection: HttpURLConnection? = null
                try {
                    connection = (URL("https://streamforge-admin-api-y6ie.onrender.com/api/usage/event").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 10000
                        readTimeout = 10000
                        setRequestProperty("Authorization", "Bearer $token")
                        setRequestProperty("Content-Type", "application/json")
                        doOutput = true
                    }
                    val metadata = JSONObject().put("feature", feature.take(60))
                    val payload = JSONObject().put("type", type).put("sessionId", sessionId).put("metadata", metadata)
                    connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                    if (connection.responseCode !in 200..299) Log.w("CastDooAnalytics", "Beta event was not accepted: $type")
                } catch (error: Exception) {
                    Log.w("CastDooAnalytics", "Beta event failed: $type", error)
                } finally { connection?.disconnect() }
            }.start()
        }
    }
}