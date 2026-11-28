package app.streamforge.notifications

import android.content.Context
import java.util.UUID

/**
 * Stable per-installation identifier. It is deliberately independent of Firebase
 * authentication so logout/login cycles never create a new device identity.
 */
object CastDooInstallationIdentity {
    private const val PREFS = "castdoo_device_identity"
    private const val KEY_INSTALLATION_ID = "installation_id"

    fun get(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return synchronized(this) {
            prefs.getString(KEY_INSTALLATION_ID, null)?.takeIf { it.isNotBlank() }
                ?: UUID.randomUUID().toString().also { id ->
                    prefs.edit().putString(KEY_INSTALLATION_ID, id).commit()
                }
        }
    }
}
