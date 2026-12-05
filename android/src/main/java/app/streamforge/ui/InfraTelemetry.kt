package app.streamforge.ui

import android.os.SystemClock
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Low-volume infrastructure telemetry. Polls are counted locally and uploaded
 * as one authenticated batch per minute; no per-poll analytics request is sent.
 */
internal object InfraTelemetry {
    private const val INGEST_URL = "https://streamforge-admin-api-y6ie.onrender.com/api/infra/telemetry"
    private val polls = AtomicInteger(0)
    private val requests = AtomicInteger(0)
    private val errors = AtomicInteger(0)
    private val latencySamples = ConcurrentLinkedQueue<Long>()

    fun recordLobbyPoll(success: Boolean, elapsedMs: Long) {
        polls.incrementAndGet()
        requests.incrementAndGet()
        if (!success) errors.incrementAndGet()
        val safe = elapsedMs.coerceAtLeast(0)
        latencySamples.add(safe)
    }

    suspend fun flush(activeRooms: Int, provider: String) = withContext(Dispatchers.IO) {
        val user = FirebaseAuth.getInstance().currentUser ?: return@withContext
        val pollCount = polls.getAndSet(0)
        val requestCount = requests.getAndSet(0)
        val errorCount = errors.getAndSet(0)
        val samples = mutableListOf<Long>()
        while (true) samples.add(latencySamples.poll() ?: break)
        samples.sort()
        if (requestCount == 0) return@withContext
        try {
            val token = Tasks.await(user.getIdToken(false)).token ?: return@withContext
            val payload = JSONObject()
                .put("appVersion", app.streamforge.BuildConfig.VERSION_NAME)
                .put("provider", provider)
                .put("activeRooms", activeRooms.coerceAtLeast(0))
                .put("roomPollCount", pollCount)
                .put("pollWindowSeconds", 300)
                .put("requestCount", requestCount)
                .put("errorCount", errorCount.coerceAtMost(requestCount))
                .put("latencyP50Ms", samples.getOrNull(((samples.size - 1) * 0.50).toInt()) ?: 0)
                .put("latencyP95Ms", samples.getOrNull(((samples.size - 1) * 0.95).toInt()) ?: 0)
                .put("streamBytes", 0)
            val telemetryStartedAt = SystemClock.elapsedRealtime()
            var telemetryStatusCode = -1
            val connection = URL(INGEST_URL).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 7000
                connection.readTimeout = 7000
                connection.doOutput = true
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                telemetryStatusCode = connection.responseCode
            } finally {
                ApiUsageMonitor.record("Party telemetry", "POST", INGEST_URL, telemetryStatusCode,
                    SystemClock.elapsedRealtime() - telemetryStartedAt)
                connection.disconnect()
            }
        } catch (_: Throwable) {
            // Telemetry is best-effort and must never interrupt Party.
        }
    }
}
