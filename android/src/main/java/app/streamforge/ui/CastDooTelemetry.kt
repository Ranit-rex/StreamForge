package app.streamforge.ui

import android.content.Context
import android.util.Log
import app.streamforge.BuildConfig
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Consent-aware product telemetry.
 * Stores only event names, coarse screen/feature labels and durations; never content, tokens or stream keys.
 */
internal object CastDooTelemetry {
    private const val API_BASE = "https://streamforge-admin-api-y6ie.onrender.com"
    private const val PREFS = "castdoo_product_telemetry"
    private const val EVENTS_KEY = "pending_events"
    private const val LAST_SESSION_PING = "last_session_ping_at"
    private const val LAST_SESSION_ATTEMPT = "last_session_ping_attempt"
    private const val MAX_PENDING = 300
    private const val BATCH_SIZE = 30
    private val lock = Any()
    @Volatile private var flushing = false
    @Volatile private var pingingSession = false

    fun track(
        context: Context,
        type: String,
        durationSeconds: Int = 0,
        screen: String = "",
        feature: String = "",
        sessionId: String = "",
        statusCode: Int = -1,
        latencyMs: Long = -1L
    ) {
        val app = context.applicationContext
        if (!app.getSharedPreferences("castdoo_testing_analytics", Context.MODE_PRIVATE)
                .getBoolean("consent", false) ||
                app.getSharedPreferences("castdoo_testing_analytics", Context.MODE_PRIVATE).getInt("consent_version", 0) < 2) return

        val event = JSONObject()
            .put("eventId", UUID.randomUUID().toString())
            .put("type", type.take(40))
            .put("occurredAt", java.time.Instant.now().toString())
            .put("durationSeconds", durationSeconds.coerceIn(0, 3600))
            .put("sessionId", sessionId.take(64))
            .put("releaseTrack", BuildConfig.APP_TRACK)

        if (screen.matches(Regex("[a-zA-Z0-9_-]{1,48}"))) event.put("screen", screen)
        if (feature.matches(Regex("[a-zA-Z0-9_-]{1,64}"))) event.put("feature", feature)
        if (statusCode in 100..599) event.put("statusCode", statusCode)
        if (latencyMs in 0L..600000L) event.put("latencyMs", latencyMs)

        synchronized(lock) {
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val current = runCatching { JSONArray(prefs.getString(EVENTS_KEY, "[]")) }.getOrDefault(JSONArray())
            val next = JSONArray()
            val first = (current.length() - (MAX_PENDING - 1)).coerceAtLeast(0)
            for (index in first until current.length()) {
                current.optJSONObject(index)?.let { next.put(it) }
            }
            next.put(event)
            prefs.edit().putString(EVENTS_KEY, next.toString()).apply()
        }

        if (type == "app_session" || type == "active_time" || pendingCount(app) >= 8) {
            flush(app)
        }
    }

    fun clear(context: Context, resetSessionPing: Boolean = false) {
        synchronized(lock) {
            val editor = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().remove(EVENTS_KEY)
            if (resetSessionPing) editor.remove(LAST_SESSION_PING).remove(LAST_SESSION_ATTEMPT)
            editor.apply()
        }
    }

    fun flush(context: Context) {
        val app = context.applicationContext
        synchronized(lock) {
            if (flushing) return
            flushing = true
        }
        Thread({
            try {
                while (true) {
                    val consentPrefs = app.getSharedPreferences("castdoo_testing_analytics", Context.MODE_PRIVATE)
                    if (!consentPrefs.getBoolean("consent", false) || consentPrefs.getInt("consent_version", 0) < 2) {
                        clear(app)
                        break
                    }
                    val batch = pendingBatch(app)
                    if (batch.length() == 0) break
                    val auth = accessToken(app) ?: break
                    val payload = JSONObject()
                        .put("consent", true)
                        .put("consentVersion", 2)
                        .put("platform", "android")
                        .put("appVersion", BuildConfig.VERSION_NAME)
                        .put("releaseTrack", BuildConfig.APP_TRACK)
                        .put("events", batch)

                    var connection: HttpURLConnection? = null
                    try {
                        connection = (URL("$API_BASE/api/usage/events").openConnection() as HttpURLConnection).apply {
                            requestMethod = "POST"
                            connectTimeout = 10000
                            readTimeout = 12000
                            setRequestProperty("Authorization", "Bearer " + auth.first)
                            setRequestProperty("X-CastDoo-Auth-Provider", auth.second)
                            setRequestProperty("Content-Type", "application/json")
                            doOutput = true
                        }
                        connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                        val status = connection.responseCode
                        if (status !in 200..299) {
                            Log.w("CastDooTelemetry", "Event batch rejected: HTTP $status")
                            break
                        }
                        removeUploaded(app, batch)
                        if (batch.length() < BATCH_SIZE) break
                    } catch (error: Exception) {
                        Log.w("CastDooTelemetry", "Event batch upload failed", error)
                        break
                    } finally {
                        connection?.disconnect()
                    }
                }
            } finally {
                synchronized(lock) { flushing = false }
            }
        }, "castdoo-product-telemetry").start()
    }

    /** Minimal operational session ping; it is separate from optional feature analytics. */
    fun pingSession(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val previous = prefs.getLong(LAST_SESSION_PING, 0L)
        if (previous > 0L && now - previous < 10 * 60 * 1000L) return
        val lastAttempt = prefs.getLong(LAST_SESSION_ATTEMPT, 0L)
        if (lastAttempt > 0L && now - lastAttempt < 60 * 1000L) return
        synchronized(lock) {
            if (pingingSession) return
            pingingSession = true
        }
        prefs.edit().putLong(LAST_SESSION_ATTEMPT, now).apply()

        Thread({
            var connection: HttpURLConnection? = null
            try {
                val auth = accessToken(app) ?: return@Thread
                val payload = JSONObject()
                    .put("platform", "android")
                    .put("appVersion", BuildConfig.VERSION_NAME)
                    .put("releaseTrack", BuildConfig.APP_TRACK)
                connection = (URL("$API_BASE/api/usage/session").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10000
                    readTimeout = 12000
                    setRequestProperty("Authorization", "Bearer " + auth.first)
                    setRequestProperty("X-CastDoo-Auth-Provider", auth.second)
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                }
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                if (connection.responseCode in 200..299) {
                    prefs.edit().putLong(LAST_SESSION_PING, System.currentTimeMillis()).remove(LAST_SESSION_ATTEMPT).apply()
                } else {
                    Log.w("CastDooTelemetry", "Session ping rejected: HTTP " + connection.responseCode)
                }
            } catch (error: Exception) {
                Log.w("CastDooTelemetry", "Session ping failed", error)
            } finally {
                connection?.disconnect()
                synchronized(lock) { pingingSession = false }
            }
        }, "castdoo-session-ping").start()
    }

    private fun accessToken(context: Context): Pair<String, String>? {
        val provider = context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
            .getString("active_provider", "").orEmpty()
        if (provider == "supabase") {
            val token = getCastDooSupabaseAccessToken(context) ?: return null
            return token to "supabase"
        }
        return try {
            val user = FirebaseAuth.getInstance().currentUser ?: return null
            val token = Tasks.await(user.getIdToken(false)).token ?: return null
            token to "google"
        } catch (error: Exception) {
            Log.w("CastDooTelemetry", "Could not obtain app identity token", error)
            null
        }
    }

    private fun pendingCount(context: Context): Int = synchronized(lock) {
        runCatching {
            JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(EVENTS_KEY, "[]")).length()
        }.getOrDefault(0)
    }

    private fun pendingBatch(context: Context): JSONArray = synchronized(lock) {
        val stored = runCatching {
            JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(EVENTS_KEY, "[]"))
        }.getOrDefault(JSONArray())
        JSONArray().apply {
            for (index in 0 until minOf(stored.length(), BATCH_SIZE)) {
                stored.optJSONObject(index)?.let { put(it) }
            }
        }
    }

    private fun removeUploaded(context: Context, uploaded: JSONArray) {
        val ids = buildSet {
            for (index in 0 until uploaded.length()) {
                uploaded.optJSONObject(index)?.optString("eventId")?.takeIf { it.isNotBlank() }?.let(::add)
            }
        }
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val stored = runCatching { JSONArray(prefs.getString(EVENTS_KEY, "[]")) }.getOrDefault(JSONArray())
            val remaining = JSONArray()
            for (index in 0 until stored.length()) {
                val event = stored.optJSONObject(index) ?: continue
                if (event.optString("eventId") !in ids) remaining.put(event)
            }
            prefs.edit().putString(EVENTS_KEY, remaining.toString()).apply()
        }
    }
}
