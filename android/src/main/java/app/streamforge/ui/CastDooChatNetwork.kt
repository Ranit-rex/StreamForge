package app.streamforge.ui

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal object CastDooChatNetwork {
    private val messageSendScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    const val BASE_URL = "https://castdoo-chat-relay-01.gameyt444.workers.dev"
    private const val SUPABASE_CHAT_URL = "https://gpqvxqtqqsqfheecermk.supabase.co/functions/v1/castdoo-chat"
    private const val SUPABASE_CHAT_API_KEY = "sb_publishable_E0oh5JkKpt69FrB4_1V_AQ_9uXgOgVr"
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    suspend fun currentAccessToken(context: Context): String = withContext(Dispatchers.IO) {
        val provider = context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
            .getString("active_provider", "").orEmpty()
        if (provider == "google") {
            val user = FirebaseAuth.getInstance().currentUser
                ?: throw IllegalStateException("Please sign in again.")
            suspendCancellableCoroutine { continuation ->
                user.getIdToken(false)
                    .addOnSuccessListener { result ->
                        val token = result.token
                        if (token.isNullOrBlank()) continuation.resumeWithException(IllegalStateException("Session token missing."))
                        else continuation.resume(token)
                    }
                    .addOnFailureListener { continuation.resumeWithException(it) }
            }
        } else if (provider == "supabase") {
            getCastDooSupabaseAccessToken(context)
                ?: throw IllegalStateException("Your session expired. Please sign in again.")
        } else throw IllegalStateException("Please sign in to use CastDoo Chat.")
    }

    suspend fun request(context: Context, path: String, method: String = "GET", body: JSONObject? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val token = currentAccessToken(context)
            val requestUrl = BASE_URL + path
            val requestStartedAt = android.os.SystemClock.elapsedRealtime()
            var statusCode = -1
            val builder = Request.Builder().url(requestUrl)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
            if (method == "GET") builder.get()
            else if (method == "DELETE") builder.delete()
            else builder.method(method, (body ?: JSONObject()).toString().toRequestBody(jsonType))
            try {
                http.newCall(builder.build()).execute().use { response ->
                    statusCode = response.code
                    val raw = response.body?.string().orEmpty()
                    val data = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
                    val elapsedMs = android.os.SystemClock.elapsedRealtime() - requestStartedAt
                    if (path == "/v1/messages/direct") {
                        android.util.Log.i("CastDooChatTiming", "direct POST total=${elapsedMs}ms server=${data.optJSONObject("timing") ?: JSONObject()}")
                    } else if (path.startsWith("/v1/keys/") || path == "/v1/chat/warm" || path == "/v1/messages/pending") {
                        android.util.Log.i("CastDooChatTiming", "${method} ${if (path.startsWith("/v1/keys/")) "/v1/keys/{peer}" else path} took ${elapsedMs}ms")
                    }
                    if (!response.isSuccessful || !data.optBoolean("ok", true)) {
                        throw IllegalStateException(data.optString("error").ifBlank { "Chat server unavailable (" + response.code + ")." })
                    }
                    data
                }
            } finally {
                val feature = when {
                    path.startsWith("/v1/calls") || path.startsWith("/v1/groups/") && path.contains("/members") -> "Calling"
                    path.startsWith("/v1/messages") || path.startsWith("/v1/groups") -> "Chat"
                    path.startsWith("/v1/keys") -> "Chat security"
                    else -> "Chat"
                }
                ApiUsageMonitor.record(feature, method, requestUrl, statusCode,
                    android.os.SystemClock.elapsedRealtime() - requestStartedAt)
            }
        }

    suspend fun chatAction(context: Context, action: String, body: JSONObject = JSONObject()): JSONObject =
        withContext(Dispatchers.IO) {
            val token = currentAccessToken(context)
            val payload = JSONObject(body.toString()).put("action", action)
            val request = Request.Builder().url(SUPABASE_CHAT_URL)
                .header("Authorization", "Bearer " + token)
                .header("apikey", SUPABASE_CHAT_API_KEY)
                .header("Accept", "application/json")
                .post(payload.toString().toRequestBody(jsonType))
                .build()
            http.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                val data = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
                if (!response.isSuccessful || !data.optBoolean("ok", true)) {
                    throw IllegalStateException(data.optString("message").ifBlank {
                        data.optString("error").ifBlank { "Supabase chat unavailable (" + response.code + ")." }
                    })
                }
                data
            }
        }

    suspend fun pendingMessages(context: Context): JSONObject = chatAction(context, "pending")
    suspend fun acknowledgeMessage(context: Context, messageId: String) =
        chatAction(context, "ack", JSONObject().put("messageId", messageId))
    suspend fun acknowledgeAction(context: Context, id: String) =
        chatAction(context, "ack_action", JSONObject().put("id", id))

    suspend fun registerIdentity(context: Context): String {
        val result = chatAction(context, "register_key", JSONObject().put("publicKey", CastDooChatCrypto.publicKey(context)))
        val profileId = result.optString("profileId")
        if (profileId.isNotBlank()) context.getSharedPreferences("castdoo_chat_identity", Context.MODE_PRIVATE).edit().putString("profile_id", profileId).apply()
        return profileId
    }

    suspend fun warmChat(context: Context) {
        chatAction(context, "pending")
    }

    suspend fun publicKey(context: Context, profileId: String): String {
        CastDooChatCrypto.cachedPeerPublicKey(context, profileId)?.let { cached ->
            if (CastDooChatCrypto.pinPeerKey(context, profileId, cached)) return cached
        }
        val data = try {
            chatAction(context, "public_key", JSONObject().put("profileId", profileId))
        } catch (error: Exception) {
            if (error.message.orEmpty().contains("NOT_FOUND") || error.message.orEmpty().contains("(404)")) {
                throw IllegalStateException("This contact has not activated secure chat on this app version yet. Ask them to update CastDoo and open it once, then retry.")
            }
            throw error
        }
        val key = data.getString("publicKey")
        if (!CastDooChatCrypto.pinPeerKey(context, profileId, key)) {
            throw IllegalStateException("This contact's encryption key changed. Verify their identity before sending.")
        }
        return key
    }

    suspend fun verifyGroupMembers(context: Context, memberIds: List<String>) {
        memberIds.distinct().forEach { publicKey(context, it) }
    }

    suspend fun sendDirect(context: Context, recipientId: String, messageId: String, plainText: String, senderName: String = "CastDoo User") {
        val started = android.os.SystemClock.elapsedRealtime()
        val keyStarted = android.os.SystemClock.elapsedRealtime()
        val publicKey = publicKey(context, recipientId)
        val keyMs = android.os.SystemClock.elapsedRealtime() - keyStarted
        val cryptoStarted = android.os.SystemClock.elapsedRealtime()
        val envelope = CastDooChatCrypto.encryptFor(publicKey, recipientId, plainText)
        val cryptoMs = android.os.SystemClock.elapsedRealtime() - cryptoStarted
        chatAction(context, "send_direct", JSONObject()
            .put("recipientId", recipientId)
            .put("messageId", messageId)
            .put("senderName", senderName.take(64))
            .put("envelope", envelope))
        android.util.Log.i("CastDooChatTiming", "sendDirect total=${android.os.SystemClock.elapsedRealtime() - started}ms key=${keyMs}ms crypto=${cryptoMs}ms")
    }

    fun sendMessageInBackground(
        context: Context,
        conversationId: String,
        isGroup: Boolean,
        memberIds: List<String>,
        profileId: String,
        messageId: String,
        text: String,
        senderName: String,
        onSuccess: () -> Unit = {},
        onFailure: (String) -> Unit
    ) {
        val appContext = context.applicationContext
        messageSendScope.launch {
            val result = runCatching {
                if (isGroup) {
                    val key = CastDooChatCrypto.groupKey(appContext, conversationId)
                        ?: throw IllegalStateException("This group’s encryption key is missing.")
                    sendGroup(appContext, conversationId, memberIds.filter { it != profileId }, key, messageId, text, senderName)
                } else {
                    sendDirect(appContext, conversationId, messageId, text, senderName)
                }
            }
            result.exceptionOrNull()?.let { error ->
                withContext(Dispatchers.Main.immediate) { onFailure(error.message ?: "Message could not be sent.") }
            } ?: withContext(Dispatchers.Main.immediate) { onSuccess() }
        }
    }

    suspend fun startPrivateCall(context: Context, recipientId: String, displayName: String): String {
        val result = request(context, "/v1/calls", "POST", JSONObject()
            .put("recipientId", recipientId)
            .put("displayName", displayName))
        return result.getString("callId")
    }

    suspend fun updatePrivateCall(context: Context, callId: String, action: String): JSONObject {
        require(action in setOf("accept", "decline", "end"))
        return request(context, "/v1/calls/" + java.net.URLEncoder.encode(callId, "UTF-8") + "/" + action, "POST", JSONObject())
    }

    suspend fun addCallParticipants(context: Context, callId: String, memberIds: List<String>, displayName: String): JSONObject {
        val members = memberIds.distinct().filter { it.isNotBlank() }
        require(members.isNotEmpty()) { "Select at least one eligible contact." }
        return request(context, "/v1/groups/" + java.net.URLEncoder.encode(callId, "UTF-8") + "/members", "POST",
            JSONObject().put("members", JSONArray(members)).put("callInvite", true).put("displayName", displayName.take(64)))
    }

    suspend fun syncMessageAction(context: Context, conversationId: String, isGroup: Boolean, messageId: String, action: String, value: String = ""): JSONObject {
        require(action == "delete_for_everyone" || action == "reaction")
        return chatAction(context, "message_action", JSONObject()
            .put("messageId", messageId)
            .put("conversationId", conversationId)
            .put("isGroup", isGroup)
            .put("actionType", action)
            .put("value", value.take(16)))
    }

    suspend fun privateCall(context: Context, callId: String): JSONObject =
        request(context, "/v1/calls/" + java.net.URLEncoder.encode(callId, "UTF-8"))

    suspend fun createGroup(context: Context, name: String, members: List<String>): String {
        val data = chatAction(context, "create_group", JSONObject()
            .put("name", name)
            .put("members", JSONArray(members.distinct())))
        return data.getString("groupId")
    }

    suspend fun groupInfo(context: Context, groupId: String): JSONObject =
        chatAction(context, "group_info", JSONObject().put("groupId", groupId))

    suspend fun addGroupMembers(context: Context, groupId: String, members: List<String>): JSONObject {
        return chatAction(context, "add_group_members", JSONObject()
            .put("groupId", groupId).put("members", JSONArray(members.distinct().filter { it.isNotBlank() })))
    }

    suspend fun removeGroupMember(context: Context, groupId: String, targetProfileId: String): JSONObject {
        return chatAction(context, "remove_group_member", JSONObject()
            .put("groupId", groupId).put("targetProfileId", targetProfileId))
    }

    suspend fun leaveGroup(context: Context, groupId: String, profileId: String): JSONObject =
        removeGroupMember(context, groupId, profileId)

    suspend fun distributeGroupKey(context: Context, groupId: String, members: List<String>, key: ByteArray) {
        val envelopes = JSONArray()
        for (member in members.distinct()) {
            val publicKey = publicKey(context, member)
            val encrypted = CastDooChatCrypto.encryptFor(
                publicKey, member, android.util.Base64.encodeToString(key, android.util.Base64.NO_WRAP)
            )
            envelopes.put(JSONObject()
                .put("recipientId", member)
                .put("ciphertext", encrypted.getString("ciphertext"))
                .put("ephemeralPublicKey", encrypted.getString("ephemeralPublicKey"))
                .put("salt", encrypted.getString("salt"))
                .put("nonce", encrypted.getString("nonce")))
        }
        chatAction(context, "send_group", JSONObject()
            .put("groupId", groupId)
            .put("messageId", java.util.UUID.randomUUID().toString())
            .put("kind", "group_key")
            .put("envelopes", envelopes))
    }

    suspend fun sendGroup(context: Context, groupId: String, members: List<String>, key: ByteArray, messageId: String, plainText: String, senderName: String = "CastDoo User") {
        val encrypted = CastDooChatCrypto.encryptGroup(groupId, key, plainText)
        val envelopes = JSONArray()
        members.distinct().forEach { recipient ->
            envelopes.put(JSONObject()
                .put("recipientId", recipient)
                .put("ciphertext", encrypted.getString("ciphertext"))
                .put("ephemeralPublicKey", "")
                .put("salt", "")
                .put("nonce", encrypted.getString("nonce")))
        }
        chatAction(context, "send_group", JSONObject()
            .put("groupId", groupId)
            .put("messageId", messageId)
            .put("senderName", senderName.take(64))
            .put("kind", "group_message")
            .put("envelopes", envelopes))
    }

    suspend fun connect(
        context: Context,
        onPacket: (JSONObject) -> Unit,
        onFailure: (String) -> Unit,
        onConnected: () -> Unit = {},
        onClosed: () -> Unit = {}
    ): WebSocket = withContext(Dispatchers.IO) {
        val token = currentAccessToken(context)
        val socketUrl = BASE_URL.replace("https://", "wss://") + "/v1/ws"
        val socketStartedAt = android.os.SystemClock.elapsedRealtime()
        val request = Request.Builder().url(socketUrl)
            .header("Authorization", "Bearer " + token).build()
        http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                ApiUsageMonitor.record("Chat & calls", "GET", socketUrl, response.code,
                    android.os.SystemClock.elapsedRealtime() - socketStartedAt, "WS_CONNECT")
                onConnected()
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val packet = runCatching { JSONObject(text) }.getOrNull() ?: return
                onPacket(packet)
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                ApiUsageMonitor.record("Chat & calls", "GET", socketUrl, response?.code ?: -1,
                    android.os.SystemClock.elapsedRealtime() - socketStartedAt, "WS_CONNECT")
                onFailure(t.message ?: "Chat connection lost.")
                onClosed()
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { onClosed() }
        })
    }
}
