package app.streamforge.notifications

import app.streamforge.R

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.util.Log
import android.graphics.BitmapFactory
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
import app.streamforge.ui.CastDooChatBridge
import app.streamforge.ui.CastDooChatCrypto
import app.streamforge.ui.CastDooChatStore
import app.streamforge.ui.ChatContact
import app.streamforge.ui.ensureConvo
import app.streamforge.ui.ensureGroupConvo
import app.streamforge.ui.receiveMessage
import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL

private const val CASTDOO_CHAT_RELAY = "https://castdoo-chat-relay-01.gameyt444.workers.dev"

class CastDooUnifiedPushService : PushService() {
    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        val keys = endpoint.pubKeySet
        if (keys == null) {
            Log.e("CastDooPush", "Distributor returned an endpoint without Web Push encryption keys")
            return
        }
        Thread({
            val payload = JSONObject().put("endpoint", endpoint.url).put("p256dh", keys.pubKey)
                .put("auth", keys.auth).put("instance", instance)
            var lastError: Exception? = null
            // Endpoint callbacks can race the auth callback immediately after login.
            // Retry token acquisition and server registration instead of silently losing
            // the only NEW_ENDPOINT event.
            for (attempt in 0 until 8) {
                try {
                    val token = accessToken()
                    if (token.isNullOrBlank()) {
                        Thread.sleep(1000L * (attempt + 1).coerceAtMost(3))
                        continue
                    }
                    var registered = false
                    for (networkAttempt in 0 until 4) {
                        var connection: HttpURLConnection? = null
                        try {
                            connection = (URL("$CASTDOO_CHAT_RELAY/v1/push/register").openConnection() as HttpURLConnection).apply {
                                requestMethod = "POST"
                                connectTimeout = 10000
                                readTimeout = 12000
                                setRequestProperty("Authorization", "Bearer $token")
                                setRequestProperty("Content-Type", "application/json")
                                doOutput = true
                            }
                            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                            val status = connection.responseCode
                            val response = (if (status in 200..299) connection.inputStream else connection.errorStream)
                                ?.bufferedReader()?.use { it.readText() }.orEmpty()
                            if (status in 200..299) {
                                Log.i("CastDooPush", "UnifiedPush endpoint registered instance=$instance attempt=\${networkAttempt + 1}")
                                registered = true
                                break
                            }
                            lastError = IllegalStateException("Push endpoint registration rejected ($status): $response")
                        } catch (error: Exception) {
                            lastError = error
                        } finally {
                            connection?.disconnect()
                        }
                        Thread.sleep(1000L * (networkAttempt + 1))
                    }
                    if (registered) return@Thread
                } catch (error: Exception) {
                    lastError = error
                }
                Thread.sleep(1000L * (attempt + 1).coerceAtMost(3))
            }
            Log.e("CastDooPush", "UnifiedPush endpoint registration exhausted retries", lastError)
        }, "castdoo-push-endpoint-register").start()
    }

    private val syncLock = Any()

    private fun accessToken(): String? {
        val provider = getSharedPreferences("castdoo_auth_state", MODE_PRIVATE).getString("active_provider", "").orEmpty()
        return if (provider == "supabase") getCastDooSupabaseAccessToken(this) else {
            val user = FirebaseAuth.getInstance().currentUser ?: return null
            Tasks.await(user.getIdToken(false)).token
        }
    }

    private fun authorizedJson(token: String, path: String, method: String = "GET", body: JSONObject? = null): JSONObject {
        val connection = (URL("$CASTDOO_CHAT_RELAY$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 7000
            readTimeout = 25000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
        }
        try {
            val code = connection.responseCode
            val raw = (if (code in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            val result = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
            if (code !in 200..299 || !result.optBoolean("ok", true)) {
                throw IllegalStateException(result.optString("error").ifBlank { "Chat sync failed ($code)" })
            }
            return result
        } finally { connection.disconnect() }
    }

    /** Push is a wake-up hint; ciphertext stays in the server queue until local encrypted storage commits. */
    private fun syncPendingChatMessages() {
        Thread({
            synchronized(syncLock) {
                try {
                    val token = accessToken() ?: return@synchronized
                    val inbox = authorizedJson(token, "/v1/messages/pending")
                    val profileId = inbox.optString("profileId")
                    if (profileId.isBlank()) return@synchronized
                    getSharedPreferences("castdoo_chat_identity", MODE_PRIVATE).edit().putString("profile_id", profileId).apply()
                    val pending = inbox.optJSONArray("items") ?: return@synchronized
                    var convos = CastDooChatStore.load(this)
                    var saved = false
                    for (index in 0 until pending.length()) {
                        val item = pending.optJSONObject(index) ?: continue
                        val messageId = item.optString("message_id").ifBlank { item.optString("messageId") }
                        val senderId = item.optString("sender_id").ifBlank { item.optString("senderId") }
                        val roomId = item.optString("room_id").ifBlank { item.optString("roomId") }
                        val kind = item.optString("kind")
                        val createdAt = item.optLong("created_at", item.optLong("createdAt", System.currentTimeMillis()))
                        Log.i("CastDooChatTiming", "background pending kind=$kind ageMs=${(System.currentTimeMillis() - createdAt).coerceAtLeast(0)}")
                        val envelope = item.optJSONObject("envelope") ?: continue
                        if (messageId.isBlank() || roomId.isBlank()) continue
                        try {
                            when (kind) {
                                "direct_message" -> {
                                    val plain = CastDooChatCrypto.decryptFor(this, profileId, envelope)
                                    val contact = CastDooChatBridge.contacts.firstOrNull { it.id == senderId }
                                        ?: ChatContact(senderId, "CastDoo User")
                                    convos = receiveMessage(ensureConvo(convos, contact), senderId, plain, createdAt, false, messageId)
                                }
                                "group_key" -> {
                                    val rawKey = CastDooChatCrypto.decryptFor(this, profileId, envelope)
                                    if (!CastDooChatCrypto.saveGroupKeyDurably(this, roomId, Base64.decode(rawKey, Base64.NO_WRAP))) {
                                        throw IllegalStateException("Group encryption key did not commit")
                                    }
                                    val meta = authorizedJson(token, "/v1/groups/" + java.net.URLEncoder.encode(roomId, "UTF-8"))
                                    val members = meta.optJSONArray("members") ?: org.json.JSONArray()
                                    val ids = (0 until members.length()).map { members.optString(it) }
                                    convos = ensureGroupConvo(convos, roomId, meta.optString("name").ifBlank { "Group" }, ids)
                                }
                                "group_message" -> {
                                    val key = CastDooChatCrypto.groupKey(this, roomId) ?: continue
                                    val plain = CastDooChatCrypto.decryptGroup(roomId, key, envelope)
                                    val current = convos.firstOrNull { it.id == roomId }
                                    val group = current ?: runCatching {
                                        val meta = authorizedJson(token, "/v1/groups/" + java.net.URLEncoder.encode(roomId, "UTF-8"))
                                        val members = meta.optJSONArray("members") ?: org.json.JSONArray()
                                        val ids = (0 until members.length()).map { members.optString(it) }
                                        app.streamforge.ui.ChatConvo(roomId, meta.optString("name").ifBlank { "Group" }, isGroup = true, members = ids)
                                    }.getOrElse { app.streamforge.ui.ChatConvo(roomId, "Group", isGroup = true) }
                                    convos = receiveMessage(if (convos.any { it.id == roomId }) convos else convos + group, roomId, plain, createdAt, false, messageId)
                                }
                                else -> continue
                            }
                            if (!CastDooChatStore.saveDurably(this, convos)) throw IllegalStateException("Local chat save did not commit")
                            saved = true
                            authorizedJson(token, "/v1/messages/ack", "POST", JSONObject().put("messageId", messageId).put("read", false))
                            Log.i("CastDooPush", "Background chat message synced and acknowledged")
                        } catch (error: Exception) {
                            Log.w("CastDooPush", "Pending encrypted message retained for retry", error)
                        }
                    }
                    if (saved) {
                        Log.i("CastDooPush", "Background chat inbox sync completed")
                        android.os.Handler(mainLooper).post { CastDooChatBridge.refreshChats += 1 }
                    }
                } catch (error: Exception) {
                    Log.w("CastDooPush", "Background chat sync will retry when CastDoo reconnects", error)
                }
            }
        }, "castdoo-push-chat-sync").start()
    }

    /** Store the encrypted envelope carried by the push immediately; the pending endpoint is only a fallback. */
    private fun syncPushedEnvelope(data: JSONObject): Boolean {
        val envelope = data.optJSONObject("envelope") ?: return false
        val kind = data.optString("kind")
        if (kind !in setOf("direct_message", "group_key", "group_message")) return false
        val profileId = getSharedPreferences("castdoo_chat_identity", MODE_PRIVATE)
            .getString("profile_id", "").orEmpty()
        if (profileId.isBlank()) return false
        Thread({
            try {
                val messageId = data.optString("messageId")
                val senderId = data.optString("senderId")
                val messageRoomId = data.optString("messageRoomId").ifBlank { data.optString("roomId") }
                val createdAt = data.optLong("createdAt", System.currentTimeMillis())
                var convos = CastDooChatStore.load(this)
                when (kind) {
                    "direct_message" -> {
                        val plain = CastDooChatCrypto.decryptFor(this, profileId, envelope)
                        val contact = CastDooChatBridge.contacts.firstOrNull { it.id == senderId }
                            ?: ChatContact(senderId, "CastDoo User")
                        convos = receiveMessage(ensureConvo(convos, contact), senderId, plain, createdAt, false, messageId)
                    }
                    "group_key" -> {
                        val rawKey = CastDooChatCrypto.decryptFor(this, profileId, envelope)
                        if (!CastDooChatCrypto.saveGroupKeyDurably(this, messageRoomId, Base64.decode(rawKey, Base64.NO_WRAP))) {
                            throw IllegalStateException("Group encryption key did not commit")
                        }
                        val token = accessToken() ?: throw IllegalStateException("Chat session unavailable")
                        val meta = authorizedJson(token, "/v1/groups/" + java.net.URLEncoder.encode(messageRoomId, "UTF-8"))
                        val members = meta.optJSONArray("members") ?: org.json.JSONArray()
                        val ids = (0 until members.length()).map { members.optString(it) }
                        convos = ensureGroupConvo(convos, messageRoomId, meta.optString("name").ifBlank { "Group" }, ids)
                    }
                    "group_message" -> {
                        val key = CastDooChatCrypto.groupKey(this, messageRoomId)
                            ?: throw IllegalStateException("Group key is not available yet")
                        val plain = CastDooChatCrypto.decryptGroup(messageRoomId, key, envelope)
                        val current = convos.firstOrNull { it.id == messageRoomId }
                        val group = current ?: run {
                            val token = accessToken() ?: throw IllegalStateException("Chat session unavailable")
                            val meta = authorizedJson(token, "/v1/groups/" + java.net.URLEncoder.encode(messageRoomId, "UTF-8"))
                            val members = meta.optJSONArray("members") ?: org.json.JSONArray()
                            val ids = (0 until members.length()).map { members.optString(it) }
                            app.streamforge.ui.ChatConvo(messageRoomId, meta.optString("name").ifBlank { "Group" }, isGroup = true, members = ids)
                        }
                        convos = receiveMessage(if (convos.any { it.id == messageRoomId }) convos else convos + group,
                            messageRoomId, plain, createdAt, false, messageId)
                    }
                }
                if (!CastDooChatStore.saveDurably(this, convos)) throw IllegalStateException("Local chat save did not commit")
                android.os.Handler(mainLooper).post { CastDooChatBridge.refreshChats += 1 }
                Log.i("CastDooChatTiming", "push_envelope_saved kind=$kind ageMs=${(System.currentTimeMillis() - createdAt).coerceAtLeast(0)}")
                // ACK only after the encrypted message has been committed locally.
                try {
                    val token = accessToken()
                    if (token != null && messageId.isNotBlank()) authorizedJson(token, "/v1/messages/ack", "POST",
                        JSONObject().put("messageId", messageId).put("read", false))
                } catch (ackError: Exception) {
                    Log.w("CastDooPush", "Fast push ACK deferred; server queue will retry", ackError)
                }
            } catch (error: Exception) {
                Log.w("CastDooPush", "Fast push envelope sync failed; falling back to inbox fetch", error)
                syncPendingChatMessages()
            }
        }, "castdoo-push-envelope-sync").start()
        return true
    }

    override fun onMessage(message: PushMessage, instance: String) {
        if (!message.decrypted) { Log.w("CastDooPush", "Distributor delivered an undecrypted push message"); return }
        val data = runCatching { JSONObject(message.content.toString(Charsets.UTF_8)) }.getOrNull() ?: return
        val isIncomingCall = data.optString("kind") == "incoming_call"
        val senderId = data.optString("senderId").ifBlank { data.optString("callerId") }
        val senderName = data.optString("senderName").ifBlank { data.optString("callerName") }
        val resolvedSenderName = senderName.takeUnless { it.isBlank() || it == "CastDoo User" }
            ?: CastDooChatBridge.contacts.firstOrNull { it.id == senderId }?.name
            ?: "CastDoo User"
        val title = data.optString("title").takeUnless { it.isBlank() || it == "CastDoo User" }
            ?: resolvedSenderName.ifBlank { "CastDoo" }
        val body = data.optString("body").ifBlank { if (isIncomingCall) "is calling you on CastDoo." else "sent you a message." }
        val campaignId = data.optString("campaignId").ifBlank { title }
        if (!syncPushedEnvelope(data)) syncPendingChatMessages()
        if (getSharedPreferences("castdoo_app_state", MODE_PRIVATE).getBoolean("foreground", false)) {
            Log.i("CastDooPush", "Notification suppressed because CastDoo is already foreground; in-app event remains active")
            return
        }
        createNotificationChannel()
        val callId = data.optString("callId").ifBlank { data.optString("roomId") }
        val openApp = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_ACTION_URL, data.optString("actionUrl"))
            putExtra(EXTRA_CAMPAIGN_ID, campaignId)
            val notificationRoomId = when {
                isIncomingCall -> callId.ifBlank { data.optString("roomId") }
                data.optString("kind") == "direct_message" -> senderId.ifBlank { data.optString("roomId") }
                else -> data.optString("messageRoomId").ifBlank { data.optString("roomId") }
            }
            putExtra(EXTRA_ROOM_ID, notificationRoomId)
            putExtra(EXTRA_KIND, data.optString("kind"))
            putExtra(EXTRA_SENDER_ID, senderId)
            putExtra(EXTRA_SENDER_NAME, resolvedSenderName)
        }
        val pendingIntent = PendingIntent.getActivity(this, campaignId.hashCode(), openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(this, if (isIncomingCall) CALL_CHANNEL_ID else CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_castdoo)
            .setLargeIcon(BitmapFactory.decodeResource(resources, R.drawable.castdoo_logo))
            .setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(if (isIncomingCall || data.optString("priority") == "high") NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(!isIncomingCall).setContentIntent(pendingIntent)
        if (isIncomingCall) {
            val acceptIntent = Intent(this, MainActivity::class.java).apply {
                action = "app.streamforge.action.ACCEPT_PRIVATE_CALL"
                this.data = android.net.Uri.parse("castdoo://call/$callId/accept")
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtras(openApp)
                putExtra(EXTRA_CALL_ACTION, "accept")
            }
            val declineIntent = Intent(this, MainActivity::class.java).apply {
                action = "app.streamforge.action.DECLINE_PRIVATE_CALL"
                this.data = android.net.Uri.parse("castdoo://call/$callId/decline")
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtras(openApp)
                putExtra(EXTRA_CALL_ACTION, "decline")
            }
            val acceptPending = PendingIntent.getActivity(this, campaignId.hashCode() xor 0x41, acceptIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val declinePending = PendingIntent.getActivity(this, campaignId.hashCode() xor 0x42, declineIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            builder.setCategory(NotificationCompat.CATEGORY_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setTimeoutAfter(45_000L)
                .setFullScreenIntent(pendingIntent, true)
                .addAction(android.R.drawable.ic_menu_call, "Answer", acceptPending)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Decline", declinePending)
        }
        val notification = builder.build()
        runCatching { NotificationManagerCompat.from(this).notify(campaignId.hashCode(), notification) }
            .onFailure { Log.e("CastDooPush", "Android rejected the notification", it) }
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        Log.e("CastDooPush", "UnifiedPush registration failed: $reason ($instance)")
    }

    override fun onTempUnavailable(instance: String) {
        Log.w("CastDooPush", "UnifiedPush distributor temporarily unavailable ($instance)")
    }

    override fun onUnregistered(instance: String) {
        Thread {
            var connection: HttpURLConnection? = null
            try {
                val provider = getSharedPreferences("castdoo_auth_state", MODE_PRIVATE).getString("active_provider", "").orEmpty()
                val token = if (provider == "supabase") getCastDooSupabaseAccessToken(this) else {
                    val user = FirebaseAuth.getInstance().currentUser ?: return@Thread
                    Tasks.await(user.getIdToken(true)).token
                } ?: return@Thread
                connection = (URL("$CASTDOO_CHAT_RELAY/v1/push/unregister").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10000
                    readTimeout = 10000
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                }
                connection.outputStream.use { it.write(JSONObject().put("instance", instance).toString().toByteArray(Charsets.UTF_8)) }
                connection.responseCode
            } catch (error: Exception) {
                Log.w("CastDooPush", "Could not remove UnifiedPush subscription", error)
            } finally { connection?.disconnect() }
        }.start()
        Log.w("CastDooPush", "UnifiedPush registration was removed ($instance)")
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "CastDoo messages", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "New private and group chat messages"
                })
            manager.createNotificationChannel(
                NotificationChannel(CALL_CHANNEL_ID, "CastDoo incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Incoming private voice calls"
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 350, 180, 350)
                })
        }
    }

    companion object {
        const val EXTRA_ACTION_URL = "castdoo.notification.action_url"
        const val EXTRA_CAMPAIGN_ID = "castdoo.notification.campaign_id"
        const val EXTRA_ROOM_ID = "castdoo.notification.room_id"
        const val EXTRA_KIND = "castdoo.notification.kind"
        const val EXTRA_SENDER_ID = "castdoo.notification.sender_id"
        const val EXTRA_SENDER_NAME = "castdoo.notification.sender_name"
        const val EXTRA_CALL_ACTION = "castdoo.notification.call_action"
        private const val CHANNEL_ID = "castdoo_chat_messages"
        private const val CALL_CHANNEL_ID = "castdoo_calls"
    }
}
