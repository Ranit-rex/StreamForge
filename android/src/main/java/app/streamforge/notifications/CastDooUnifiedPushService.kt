package app.streamforge.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONObject
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage
import app.streamforge.MainActivity
import app.streamforge.ui.getCastDooSupabaseAccessToken
import java.net.HttpURLConnection
import java.net.URL

private const val CASTDOO_CHAT_RELAY = "https://castdoo-chat-relay-01.gameyt444.workers.dev"

class CastDooUnifiedPushService : PushService() {
    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        val keys = endpoint.pubKeySet ?: return
        val appContext = applicationContext
        Thread {
            var connection: HttpURLConnection? = null
            try {
                val provider = appContext.getSharedPreferences("castdoo_auth_state", MODE_PRIVATE)
                    .getString("active_provider", "").orEmpty()
                val token = if (provider == "supabase") {
                    getCastDooSupabaseAccessToken(appContext)
                } else {
                    val user = FirebaseAuth.getInstance().currentUser ?: return@Thread
                    Tasks.await(user.getIdToken(true)).token
                } ?: return@Thread
                connection = (URL("$CASTDOO_CHAT_RELAY/v1/push/register").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 15000
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                }
                val payload = JSONObject().put("endpoint", endpoint.url).put("p256dh", keys.pubKey)
                    .put("auth", keys.auth).put("instance", instance)
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                if (status !in 200..299) {
                    val response = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    Log.e("CastDooPush", "Cloudflare push registration rejected ($status): $response")
                } else Log.i("CastDooPush", "UnifiedPush endpoint registered with Cloudflare")
            } catch (error: Exception) {
                Log.e("CastDooPush", "Cloudflare push registration failed", error)
            } finally { connection?.disconnect() }
        }.start()
    }

    override fun onMessage(message: PushMessage, instance: String) {
        if (!message.decrypted) return
        val data = runCatching { JSONObject(message.content.toString(Charsets.UTF_8)) }.getOrNull() ?: return
        val title = data.optString("title").ifBlank { "CastDoo" }
        val body = data.optString("body").ifBlank { "You have a new message." }
        val messageId = data.optString("campaignId").ifBlank { title }
        val roomId = data.optString("roomId")
        val kind = data.optString("kind")
        createNotificationChannel()
        val openApp = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_ACTION_URL, "castdoo://chat")
            putExtra(EXTRA_CAMPAIGN_ID, messageId)
            putExtra(EXTRA_CHAT_ROOM_ID, roomId)
            putExtra(EXTRA_CHAT_KIND, kind)
        }
        val pendingIntent = PendingIntent.getActivity(this, messageId.hashCode(), openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true).setContentIntent(pendingIntent).build()
        runCatching { NotificationManagerCompat.from(this).notify(messageId.hashCode(), notification) }
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        Log.e("CastDooPush", "UnifiedPush registration failed: $reason ($instance)")
    }

    override fun onTempUnavailable(instance: String) {
        Log.w("CastDooPush", "UnifiedPush distributor temporarily unavailable ($instance)")
    }

    override fun onUnregistered(instance: String) {
        Log.w("CastDooPush", "UnifiedPush registration was removed ($instance)")
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "CastDoo messages", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "New private and group messages"
                })
        }
    }

    companion object {
        const val EXTRA_ACTION_URL = "castdoo.notification.action_url"
        const val EXTRA_CAMPAIGN_ID = "castdoo.notification.campaign_id"
        const val EXTRA_CHAT_ROOM_ID = "castdoo.notification.chat_room_id"
        const val EXTRA_CHAT_KIND = "castdoo.notification.chat_kind"
        private const val CHANNEL_ID = "castdoo_updates"
    }
}
