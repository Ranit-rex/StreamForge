package app.streamforge.ui

import android.content.Context
import android.util.Base64
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private const val CHAT_RELAY_URL = "https://castdoo-chat-relay-01.gameyt444.workers.dev"
private const val CHAT_KEY_PREFS = "castdoo_chat_e2ee_keys"
private const val CHAT_E2EE_INFO = "CastDoo E2EE v1"
private val CHAT_JSON = "application/json; charset=utf-8".toMediaType()

internal class CastDooChatConnection {
    @Volatile var connected: Boolean = false
        private set
    @Volatile var closed: Boolean = false
        private set
    private var socket: WebSocket? = null

    internal fun attach(value: WebSocket) { socket = value }
    internal fun setConnected(value: Boolean) { connected = value; if (value) closed = false }
    internal fun setClosed() { connected = false; closed = true }
    internal fun ack(messageId: String, read: Boolean) {
        socket?.send(JSONObject().put("type", "ack").put("messageId", messageId).put("read", read).toString())
    }
    fun close() { socket?.close(1000, "Chat screen closed"); setClosed() }
}

internal object CastDooChatNetwork {
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private fun authToken(context: Context): String {
        val provider = context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
            .getString("active_provider", "").orEmpty()
        val token = if (provider == "supabase") {
            getCastDooSupabaseAccessToken(context)
        } else {
            val user = FirebaseAuth.getInstance().currentUser ?: throw IOException("Please sign in again.")
            Tasks.await(user.getIdToken(true)).token
        }
        return token?.takeIf { it.isNotBlank() } ?: throw IOException("Your CastDoo session expired. Sign in again.")
    }

    private fun keyPrefs(context: Context) = run {
        val master = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, CHAT_KEY_PREFS, master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun identityKeyPair(context: Context): KeyPair {
        val prefs = keyPrefs(context)
        val factory = KeyFactory.getInstance("EC")
        val savedPrivate = prefs.getString("private_pkcs8", null)
        val savedPublic = prefs.getString("public_x509", null)
        if (!savedPrivate.isNullOrBlank() && !savedPublic.isNullOrBlank()) {
            val privateKey = factory.generatePrivate(PKCS8EncodedKeySpec(Base64.decode(savedPrivate, Base64.NO_WRAP)))
            val publicKey = factory.generatePublic(X509EncodedKeySpec(Base64.decode(savedPublic, Base64.NO_WRAP)))
            return KeyPair(publicKey, privateKey)
        }
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val pair = generator.generateKeyPair()
        prefs.edit()
            .putString("private_pkcs8", Base64.encodeToString(pair.private.encoded, Base64.NO_WRAP))
            .putString("public_x509", Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP))
            .apply()
        return pair
    }

    private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unb64(value: String) = Base64.decode(value, Base64.NO_WRAP)

    private fun request(context: Context, method: String, path: String, body: JSONObject? = null): JSONObject {
        val builder = Request.Builder()
            .url(CHAT_RELAY_URL + path)
            .header("Authorization", "Bearer " + authToken(context))
            .header("Accept", "application/json")
        if (body != null) builder.header("Content-Type", "application/json")
        val request = when (method) {
            "GET" -> builder.get().build()
            "DELETE" -> builder.delete().build()
            else -> builder.post((body ?: JSONObject()).toString().toRequestBody(CHAT_JSON)).build()
        }
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val data = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
            if (!response.isSuccessful || data.optBoolean("ok", true).not()) {
                val message = data.optString("error").ifBlank { "Chat server returned HTTP " + response.code }
                throw IOException(message)
            }
            return data
        }
    }

    private fun publishIdentityKey(context: Context, pair: KeyPair): String {
        return request(context, "POST", "/v1/keys", JSONObject().put("publicKey", b64(pair.public.encoded)))
            .optString("profileId").takeIf { it.isNotBlank() } ?: throw IOException("Could not identify your secure chat account.")
    }

    private fun peerPublicKey(context: Context, profileId: String): java.security.PublicKey {
        val data = request(context, "GET", "/v1/keys/" + java.net.URLEncoder.encode(profileId, "UTF-8"))
        val encoded = data.optString("publicKey")
        if (encoded.isBlank()) throw IOException("This friend has not activated secure chat yet.")
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(unb64(encoded)))
    }

    private fun hkdf(secret: ByteArray, salt: ByteArray): ByteArray {
        val extract = Mac.getInstance("HmacSHA256")
        extract.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = extract.doFinal(secret)
        val expand = Mac.getInstance("HmacSHA256")
        expand.init(SecretKeySpec(prk, "HmacSHA256"))
        return expand.doFinal(CHAT_E2EE_INFO.toByteArray(Charsets.UTF_8) + byteArrayOf(1))
    }

    private fun sharedSecret(privateKey: java.security.PrivateKey, publicKey: java.security.PublicKey): ByteArray {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(publicKey, true)
        return agreement.generateSecret()
    }

    private fun encrypt(context: Context, recipientKey: java.security.PublicKey, plainText: String): JSONObject {
        val ephemeralGenerator = KeyPairGenerator.getInstance("EC")
        ephemeralGenerator.initialize(ECGenParameterSpec("secp256r1"))
        val ephemeral = ephemeralGenerator.generateKeyPair()
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val key = hkdf(sharedSecret(ephemeral.private, recipientKey), salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        val ciphertext = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("ciphertext", b64(ciphertext))
            .put("ephemeralPublicKey", b64(ephemeral.public.encoded))
            .put("salt", b64(salt))
            .put("nonce", b64(nonce))
    }

    private fun decrypt(context: Context, envelope: JSONObject): String {
        val pair = identityKeyPair(context)
        val ephemeral = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(unb64(envelope.getString("ephemeralPublicKey"))))
        val salt = unb64(envelope.getString("salt"))
        val nonce = unb64(envelope.getString("nonce"))
        val key = hkdf(sharedSecret(pair.private, ephemeral), salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        return String(cipher.doFinal(unb64(envelope.getString("ciphertext"))), Charsets.UTF_8)
    }

    suspend fun connect(
        context: Context,
        onStatus: (String) -> Unit,
        onIncoming: (conversationId: String, senderId: String, text: String) -> Unit,
        onReceipt: (conversationId: String, messageId: String, read: Boolean) -> Unit,
        isConversationOpen: (String) -> Boolean
    ): CastDooChatConnection = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val token = authToken(appContext)
        val pair = identityKeyPair(appContext)
        publishIdentityKey(appContext, pair)
        val connection = CastDooChatConnection()
        onStatus("Connecting…")
        val wsUrl = CHAT_RELAY_URL.replaceFirst("https://", "wss://") + "/v1/ws"
        val req = Request.Builder().url(wsUrl).header("Authorization", "Bearer " + token).build()
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                connection.attach(webSocket)
                connection.setConnected(true)
                onStatus("Connected")
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val packet = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (packet.optString("type")) {
                    "envelope" -> {
                        val messageId = packet.optString("messageId").ifBlank { packet.optString("message_id") }
                        val senderId = packet.optString("senderId").ifBlank { packet.optString("sender_id") }
                        val roomId = packet.optString("roomId").ifBlank { packet.optString("room_id") }
                        val kind = packet.optString("kind")
                        val envelope = packet.optJSONObject("envelope") ?: return
                        val conversationId = if (kind == "direct_message") senderId else "group:" + roomId
                        val plain = runCatching { decrypt(appContext, envelope) }.getOrNull() ?: return
                        onIncoming(conversationId, senderId, plain)
                        connection.ack(messageId, isConversationOpen(conversationId))
                    }
                    "delivered", "read" -> {
                        val room = packet.optString("roomId")
                        val conversationId = if (packet.optString("kind").startsWith("group")) "group:" + room else room
                        onReceipt(conversationId, packet.optString("messageId"), packet.optString("type") == "read")
                    }
                }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                connection.setClosed()
                onStatus("Connection lost")
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                connection.setClosed()
                onStatus("Connection lost")
            }
        }
        connection.attach(http.newWebSocket(req, listener))
        connection
    }

    suspend fun loadFriends(context: Context): List<ChatContact> = withContext(Dispatchers.IO) {
        val token = authToken(context)
        val request = Request.Builder()
            .url("https://gpqvxqtqqsqfheecermk.supabase.co/functions/v1/castdoo-social")
            .header("apikey", "sb_publishable_E0oh5JkKpt69FrB4_1V_AQ_9uXgOgVr")
            .header("Authorization", "Bearer " + token)
            .post(JSONObject().put("action", "friends").toString().toRequestBody(CHAT_JSON))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Could not load friends (HTTP " + response.code + ").")
            val friends = JSONObject(raw).optJSONArray("friends") ?: JSONArray()
            (0 until friends.length()).mapNotNull { index ->
                val item = friends.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optString("id")
                if (id.isBlank()) null else ChatContact(id, item.optString("display_name").ifBlank { "CastDoo User" })
            }
        }
    }

    suspend fun registerIdentityKey(context: Context) = withContext(Dispatchers.IO) {
        val pair = identityKeyPair(context)
        publishIdentityKey(context, pair)
    }

    suspend fun createGroup(context: Context, name: String, memberIds: List<String>): String = withContext(Dispatchers.IO) {
        val data = request(context, "POST", "/v1/groups", JSONObject()
            .put("name", name.trim().take(80).ifBlank { "New group" })
            .put("members", JSONArray(memberIds.distinct())))
        data.optString("groupId").takeIf { it.isNotBlank() } ?: throw IOException("Group creation did not return an ID.")
    }

    suspend fun sendText(context: Context, conversationId: String, text: String): String = withContext(Dispatchers.IO) {
        val clean = text.trim().take(CHAT_MAX_LENGTH)
        if (clean.isEmpty()) return@withContext ""
        val pair = identityKeyPair(context)
        val ownProfileId = publishIdentityKey(context, pair)
        val messageId = UUID.randomUUID().toString()
        val expiresAt = System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000
        if (conversationId.startsWith("group:")) {
            val groupId = conversationId.removePrefix("group:")
            val meta = request(context, "GET", "/v1/groups/" + java.net.URLEncoder.encode(groupId, "UTF-8"))
            val members = meta.optJSONArray("members") ?: JSONArray()
            val envelopes = JSONArray()
            for (i in 0 until members.length()) {
                val memberId = members.optString(i)
                if (memberId.isBlank() || memberId == ownProfileId) continue
                val key = peerPublicKey(context, memberId)
                val envelope = encrypt(context, key, clean)
                envelope.put("recipientId", memberId)
                envelopes.put(envelope)
            }
            request(context, "POST", "/v1/groups/" + java.net.URLEncoder.encode(groupId, "UTF-8") + "/messages",
                JSONObject().put("messageId", messageId).put("expiresAt", expiresAt).put("envelopes", envelopes))
        } else {
            val recipientKey = peerPublicKey(context, conversationId)
            val envelope = encrypt(context, recipientKey, clean)
            request(context, "POST", "/v1/messages/direct",
                JSONObject().put("recipientId", conversationId).put("messageId", messageId)
                    .put("expiresAt", expiresAt).put("envelope", envelope))
        }
        messageId
    }
}
