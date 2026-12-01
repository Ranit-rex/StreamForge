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
            if (UnifiedPush.getDistributors(appContext).isEmpty()) {
                Log.w("CastDooPush", "No UnifiedPush distributor installed. Install ntfy or another distributor for background notifications.")
                return
            }
            if (UnifiedPush.getAckDistributor(appContext) != null) {
                UnifiedPush.register(appContext, messageForDistributor = PUSH_INSTANCE_MESSAGE)
            } else {
                UnifiedPush.tryUseCurrentOrDefaultDistributor(appContext) { selected ->
                    if (selected) {
                        runCatching {
                            UnifiedPush.register(appContext, messageForDistributor = PUSH_INSTANCE_MESSAGE)
                        }.onFailure { Log.e("CastDooPush", "Cloudflare push registration failed", it) }
                    } else {
                        Log.w("CastDooPush", "No UnifiedPush distributor selected")
                    }
                }
            }
        } catch (error: Exception) {
            Log.e("CastDooPush", "Cloudflare push setup failed", error)
        }
    }
}
