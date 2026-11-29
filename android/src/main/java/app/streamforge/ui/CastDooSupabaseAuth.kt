package app.streamforge.ui

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class CastDooSupabaseSession(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val publicId: String,
    val username: String,
    val displayName: String,
    val email: String
)

object CastDooSupabaseAuth {
    private const val BASE_URL = "https://gpqvxqtqqsqfheecermk.supabase.co"
    private const val PUBLISHABLE_KEY = "sb_publishable_E0oh5JkKpt69FrB4_1V_AQ_9uXgOgVr"
    private const val PREFS = "castdoo_supabase_session"
    private const val SESSION_KEY = "encrypted_session"
    private const val KEY_ALIAS = "castdoo_supabase_session_key"
    var onSessionCleared: (() -> Unit)? = null

    fun load(context: Context): CastDooSupabaseSession? = runCatching {
        val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(SESSION_KEY, null) ?: return null
        val packed = Base64.decode(encoded, Base64.NO_WRAP)
        val iv = packed.copyOfRange(0, 12)
        val encrypted = packed.copyOfRange(12, packed.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        val json = JSONObject(String(cipher.doFinal(encrypted), Charsets.UTF_8))
        CastDooSupabaseSession(
            accessToken = json.getString("access_token"),
            refreshToken = json.getString("refresh_token"),
            userId = json.getString("user_id"),
            publicId = json.optString("public_id"),
            username = json.optString("username"),
            displayName = json.optString("display_name", "CastDoo User"),
            email = json.optString("email")
        )
    }.getOrNull()

    fun save(context: Context, session: CastDooSupabaseSession) {
        val json = JSONObject().apply {
            put("access_token", session.accessToken)
            put("refresh_token", session.refreshToken)
            put("user_id", session.userId)
            put("public_id", session.publicId)
            put("username", session.username)
            put("display_name", session.displayName)
            put("email", session.email)
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(SESSION_KEY, Base64.encodeToString(packed, Base64.NO_WRAP)).apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(SESSION_KEY).apply()
        onSessionCleared?.invoke()
    }

    private fun deviceId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val existing = prefs.getString("device_id", null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString("device_id", created).apply()
        return created
    }

    fun signup(context: Context, email: String, username: String, password: String): CastDooSupabaseSession {
        val device = deviceId(context)
        val challenge = post(
            "$BASE_URL/functions/v1/castdoo-social",
            JSONObject().put("action", "challenge").put("device_id", device)
        )
        val nonce = challenge.getString("nonce")
        val difficulty = challenge.optInt("difficulty", 16)
        var proof = ""
        val digest = MessageDigest.getInstance("SHA-256")
        for (candidate in 0..4_000_000) {
            val bytes = digest.digest("$nonce:$device:$candidate".toByteArray(Charsets.UTF_8))
            var valid = true
            for (bit in 0 until difficulty) {
                val byteIndex = bit / 8
                val mask = 1 shl (7 - (bit % 8))
                if ((bytes[byteIndex].toInt() and 0xff and mask) != 0) {
                    valid = false
                    break
                }
            }
            if (valid) {
                proof = candidate.toString()
                break
            }
        }
        if (proof.isBlank()) throw IllegalStateException("Could not complete the signup security check. Try again.")
        val payload = JSONObject()
            .put("action", "signup")
            .put("email", email.trim())
            .put("username", username.trim())
            .put("password", password)
            .put("display_name", username.trim())
            .put("device_id", device)
            .put("challenge_nonce", nonce)
            .put("proof", proof)
        val response = post("$BASE_URL/functions/v1/castdoo-social", payload)
        val session = response.getJSONObject("session")
        val user = response.getJSONObject("user")
        val profile = response.getJSONObject("profile")
        return CastDooSupabaseSession(
            accessToken = session.getString("access_token"),
            refreshToken = session.getString("refresh_token"),
            userId = user.getString("id"),
            publicId = profile.optString("public_id"),
            username = profile.optString("username"),
            displayName = profile.optString("display_name", username),
            email = user.optString("email")
        )
    }

    fun login(identifier: String, password: String): CastDooSupabaseSession {
        val payload = JSONObject().put("action", "login")
            .put("identifier", identifier.trim()).put("password", password)
        val response = post("$BASE_URL/functions/v1/castdoo-social", payload)
        val session = response.getJSONObject("session")
        val user = response.getJSONObject("user")
        val profile = response.getJSONObject("profile")
        return CastDooSupabaseSession(
            accessToken = session.getString("access_token"),
            refreshToken = session.getString("refresh_token"),
            userId = user.getString("id"),
            publicId = profile.optString("public_id"),
            username = profile.optString("username"),
            displayName = profile.optString("display_name", "CastDoo User"),
            email = user.optString("email")
        )
    }

    fun refresh(session: CastDooSupabaseSession): CastDooSupabaseSession {
        val payload = JSONObject().put("refresh_token", session.refreshToken)
        val response = post("$BASE_URL/auth/v1/token?grant_type=refresh_token", payload)
        val user = response.getJSONObject("user")
        val updated = session.copy(
            accessToken = response.getString("access_token"),
            refreshToken = response.optString("refresh_token", session.refreshToken),
            userId = user.getString("id")
        )
        return runCatching {
            val profileResponse = post(
                "$BASE_URL/functions/v1/castdoo-social",
                JSONObject().put("action", "sync_profile"),
                updated.accessToken
            ).getJSONObject("profile")
            updated.copy(
                publicId = profileResponse.optString("public_id", updated.publicId),
                username = profileResponse.optString("username", updated.username),
                displayName = profileResponse.optString("display_name", updated.displayName)
            )
        }.getOrDefault(updated)
    }

    private fun post(url: String, body: JSONObject, bearer: String? = null): JSONObject {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 15000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("apikey", PUBLISHABLE_KEY)
            setRequestProperty("Authorization", "Bearer ${bearer ?: PUBLISHABLE_KEY}")
        }
        return try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message = runCatching { JSONObject(text).optString("message").ifBlank { JSONObject(text).optString("error") } }.getOrNull()
                throw IllegalStateException(message?.takeIf { it.isNotBlank() } ?: "Email sign-in failed ($code).")
            }
            JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
