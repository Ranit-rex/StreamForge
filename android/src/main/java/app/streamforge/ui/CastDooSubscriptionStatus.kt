package app.streamforge.ui

import android.os.Handler
import android.os.Looper
import com.google.firebase.auth.FirebaseAuth
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException

private const val CASTDOO_SUBSCRIPTION_STATUS_URL =
    "https://castdoo-data-api.castdoo-dc.workers.dev/v1/subscriptions/status"
private val castDooStatusHttpClient = OkHttpClient()
private val castDooStatusMainHandler = Handler(Looper.getMainLooper())

// Keep the last known membership on transient network/API failures; only apply verified server responses.
internal fun refreshCastDooPlusStatus(context: android.content.Context? = null, onResult: (String) -> Unit) {
    val user = FirebaseAuth.getInstance().currentUser
    if (user == null) {
        onResult("free")
        return
    }
    user.getIdToken(false)
        .addOnSuccessListener { tokenResult ->
            val token = tokenResult.token
            if (token.isNullOrBlank()) {
                return@addOnSuccessListener
            }
            val request = Request.Builder()
                .url(CASTDOO_SUBSCRIPTION_STATUS_URL)
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            castDooStatusHttpClient.newCall(request).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                }

                override fun onResponse(call: Call, response: Response) {
                    val payload = response.use { it.body?.string().orEmpty() }
                    if (!response.isSuccessful) return
                    val data = runCatching { JSONObject(payload) }.getOrNull() ?: return
                    if (!data.optBoolean("ok") || data.opt("active") !is Boolean) return
                    val expiry = runCatching { java.util.Date(java.time.Instant.parse(data.getString("expiryTime")).toEpochMilli()) }.getOrNull()
                    val tier = if (data.optBoolean("active") && expiry != null && expiry.time > System.currentTimeMillis())
                        data.optString("tier").takeIf { it == "max" || it == "plus" } ?: "free"
                    else "free"
                    castDooStatusMainHandler.post {
                        if (FirebaseAuth.getInstance().currentUser?.uid == user.uid) {
                            if (context != null) CastDooLocalMembership.write(context, user.uid, expiry.takeUnless { tier == "free" }, tier)
                            onResult(tier)
                        }
                    }
                }
            })
        }
        .addOnFailureListener { }
}
