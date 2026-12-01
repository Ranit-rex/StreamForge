package app.streamforge.notifications

import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import org.unifiedpush.android.connector.UnifiedPush
import app.streamforge.ui.getCastDooSupabaseAccessToken

private const val PUSH_INSTANCE_MESSAGE = "CastDoo notifications"

object CastDooPushRegistration {
    fun register(context: Context) {
        val appContext = context.applicationContext
        val provider = appContext.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
            .getString("active_provider", "").orEmpty()
        val hasSession = if (provider == "supabase") {
            getCastDooSupabaseAccessToken(appContext) != null
        } else {
            FirebaseAuth.getInstance().currentUser != null
        }
        if (!hasSession) {
            Log.d("CastDooPush", "Registration deferred until sign-in")
            return
        }
        try {
            if (UnifiedPush.getDistributors(appContext).isEmpty()) {
                Log.w("CastDooPush", "No UnifiedPush distributor installed; install ntfy or another UnifiedPush distributor")
                return
            }
            if (UnifiedPush.getAckDistributor(appContext) != null) {
                UnifiedPush.register(appContext, messageForDistributor = PUSH_INSTANCE_MESSAGE)
            } else {
                UnifiedPush.tryUseCurrentOrDefaultDistributor(appContext) { selected ->
                    if (selected) runCatching {
                        UnifiedPush.register(appContext, messageForDistributor = PUSH_INSTANCE_MESSAGE)
                    }.onFailure { Log.e("CastDooPush", "UnifiedPush registration request failed", it) }
                    else Log.w("CastDooPush", "No UnifiedPush distributor selected or available")
                }
            }
        } catch (error: Exception) {
            Log.e("CastDooPush", "UnifiedPush setup failed", error)
        }
    }
}
