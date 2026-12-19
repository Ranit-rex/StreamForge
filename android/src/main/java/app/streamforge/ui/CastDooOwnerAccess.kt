package app.streamforge.ui

import android.content.Context
import com.google.firebase.auth.FirebaseAuth

/**
 * Owner-only tools are available only to the two explicitly authorized CastDoo accounts.
 * Resolve the active identity provider so a stale cached account cannot grant access.
 */
internal fun castDooIsOwner(context: Context): Boolean {
    val prefs = context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
    val provider = prefs.getString("active_provider", "").orEmpty()
    val firebaseEmail = FirebaseAuth.getInstance().currentUser?.email.orEmpty()
    val supabaseEmail = runCatching { readCastDooSupabaseProfile(context)?.optString("email").orEmpty() }
        .getOrDefault("")
    val email = when (provider) {
        "google" -> firebaseEmail
        "supabase" -> supabaseEmail
        else -> firebaseEmail.ifBlank { supabaseEmail }
    }.trim().lowercase()
    return email == "mranit66@gmail.com" || email == "firegamingugw@gmail.com"
}

/** Strict primary-owner check for temporary diagnostics that must never appear to other admins. */
internal fun castDooIsPrimaryOwner(context: Context): Boolean {
    val prefs = context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
    val provider = prefs.getString("active_provider", "").orEmpty()
    val firebaseEmail = FirebaseAuth.getInstance().currentUser?.email.orEmpty()
    val supabaseEmail = runCatching { readCastDooSupabaseProfile(context)?.optString("email").orEmpty() }
        .getOrDefault("")
    val email = when (provider) {
        "google" -> firebaseEmail
        "supabase" -> supabaseEmail
        else -> firebaseEmail.ifBlank { supabaseEmail }
    }.trim().lowercase()
    return email == "mranit66@gmail.com"
}
