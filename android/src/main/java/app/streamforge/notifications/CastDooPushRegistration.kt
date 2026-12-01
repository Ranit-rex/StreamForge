package app.streamforge.notifications

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.auth.FirebaseAuth
import org.unifiedpush.android.connector.UnifiedPush
import java.util.concurrent.atomic.AtomicBoolean

private const val PUSH_INSTANCE_MESSAGE = "CastDoo notifications"
// Must match the public key paired with VAPID_PRIVATE_KEY_PKCS8 on the chat relay.
private const val CASTDOO_VAPID_PUBLIC_KEY = "BLLuWYrN_TzGDeH2-Ww-rUd14SjeLTfU-jFE3Li1X0qEZsPW6SO46eIbQxtvQknEoElEy9Ubak5LjrBM-TPnsao"

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

object CastDooPushRegistration {
    private val registrationInFlight = AtomicBoolean(false)

    fun register(context: Context) {
        val appContext = context.applicationContext
        val activityContext = context.findActivity()
        val provider = appContext.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
            .getString("active_provider", "").orEmpty()
        val hasSession = provider == "supabase" ||
            (provider == "google" && FirebaseAuth.getInstance().currentUser != null)
        if (!hasSession) {
            Log.d("CastDooPush", "Registration deferred: no active CastDoo session")
            return
        }
        if (!NotificationManagerCompat.from(appContext).areNotificationsEnabled()) {
            Log.w("CastDooPush", "Android notifications are disabled for CastDoo; push can arrive but cannot be shown")
        }
        if (!registrationInFlight.compareAndSet(false, true)) return

        try {
            val acknowledged = UnifiedPush.getAckDistributor(appContext)
            val saved = UnifiedPush.getSavedDistributor(appContext)
            if (acknowledged != null || saved != null) {
                Log.i("CastDooPush", "Re-registering with saved distributor (acknowledged=${acknowledged != null})")
                UnifiedPush.register(appContext, messageForDistributor = PUSH_INSTANCE_MESSAGE, vapid = CASTDOO_VAPID_PUBLIC_KEY)
                registrationInFlight.set(false)
            } else {
                val activity = activityContext ?: run {
                    Log.w("CastDooPush", "Waiting for foreground Activity to select the embedded FCM/default distributor")
                    registrationInFlight.set(false)
                    return
                }
                UnifiedPush.tryUseCurrentOrDefaultDistributor(activity) { selected ->
                    try {
                        if (selected) {
                            UnifiedPush.register(appContext, messageForDistributor = PUSH_INSTANCE_MESSAGE)
                            Log.i("CastDooPush", "Distributor selected; registration requested")
                        } else {
                            Log.e("CastDooPush", "No UnifiedPush distributor or embedded FCM fallback selected")
                        }
                    } catch (error: Exception) {
                        Log.e("CastDooPush", "UnifiedPush registration failed after distributor selection", error)
                    } finally {
                        registrationInFlight.set(false)
                    }
                }
            }
        } catch (error: Exception) {
            registrationInFlight.set(false)
            Log.e("CastDooPush", "UnifiedPush registration setup failed", error)
        }
    }
}
