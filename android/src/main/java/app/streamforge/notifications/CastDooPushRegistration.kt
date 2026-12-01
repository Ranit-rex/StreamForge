package app.streamforge.notifications

import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import org.unifiedpush.android.connector.UnifiedPush

private const val PUSH_INSTANCE_MESSAGE = "CastDoo notifications"

object CastDooPushRegistration {
    fun register(context: Context) {
        val appContext = context.applicationContext
        val provider = appContext.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
            .getString("active_provider", "").orEmpty()
        val hasSession = provider == "supabase" ||
            (provider == "google" && FirebaseAuth.getInstance().currentUser != null)
        if (!hasSession) return

        try {
            // Do not gate on getDistributors(): it only reports external installed distributors
            // and can be empty even when the embedded FCM fallback is bundled in this APK.
            if (UnifiedPush.getAckDistributor(appContext) != null) {
                UnifiedPush.register(appContext, messageForDistributor = PUSH_INSTANCE_MESSAGE)
            } else {
                UnifiedPush.tryUseCurrentOrDefaultDistributor(appContext) { selected ->
                    if (selected) {
                        runCatching {
                            UnifiedPush.register(appContext, messageForDistributor = PUSH_INSTANCE_MESSAGE)
                            Log.i("CastDooPush", "UnifiedPush registration requested (external or embedded FCM)")
                        }.onFailure { Log.e("CastDooPush", "UnifiedPush registration failed", it) }
                    } else {
                        Log.e("CastDooPush", "No UnifiedPush distributor or embedded FCM fallback available")
                    }
                }
            }
        } catch (error: Exception) {
            Log.e("CastDooPush", "Cloudflare push setup failed", error)
        }
    }
}
