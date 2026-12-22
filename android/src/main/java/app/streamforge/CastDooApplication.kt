package app.streamforge

import android.app.Application
import com.google.firebase.auth.FirebaseAuth
import com.revenuecat.purchases.LogLevel
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration

private const val CASTDOO_REVENUECAT_PUBLIC_KEY = "goog_IyTHQSnfEEFnapTpGMtatXGUQcB"

class CastDooApplication : Application() {
    private var linkedRevenueCatUid: String? = null

    override fun onCreate() {
        super.onCreate()
        Purchases.logLevel = if (BuildConfig.DEBUG) LogLevel.DEBUG else LogLevel.INFO
        Purchases.configure(
            PurchasesConfiguration.Builder(this, CASTDOO_REVENUECAT_PUBLIC_KEY).build()
        )
        FirebaseAuth.getInstance().addAuthStateListener { auth ->
            val uid = auth.currentUser?.uid
            when {
                !uid.isNullOrBlank() && uid != linkedRevenueCatUid -> {
                    Purchases.sharedInstance.logIn(
                        uid,
                        onError = { error -> android.util.Log.w("CastDooRevenueCat", "User linking failed: ${error.code}") },
                        onSuccess = { _, _ -> linkedRevenueCatUid = uid }
                    )
                }
                uid == null && linkedRevenueCatUid != null -> {
                    Purchases.sharedInstance.logOut(
                        onError = { error -> android.util.Log.w("CastDooRevenueCat", "User unlink failed: ${error.code}") },
                        onSuccess = { linkedRevenueCatUid = null }
                    )
                }
            }
        }
    }
}
