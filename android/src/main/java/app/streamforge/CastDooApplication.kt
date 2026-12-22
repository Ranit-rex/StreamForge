package app.streamforge

import android.app.Application
import com.google.firebase.auth.FirebaseAuth
import com.revenuecat.purchases.LogLevel
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration
import com.revenuecat.purchases.awaitLogIn
import com.revenuecat.purchases.awaitLogOut
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val CASTDOO_REVENUECAT_PUBLIC_KEY = "goog_IyTHQSnfEEFnapTpGMtatXGUQcB"

class CastDooApplication : Application() {
    private val revenueCatScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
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
                    revenueCatScope.launch {
                        try {
                            Purchases.sharedInstance.awaitLogIn(uid)
                            linkedRevenueCatUid = uid
                        } catch (error: Exception) {
                            android.util.Log.w(
                                "CastDooRevenueCat",
                                "User linking failed: ${error.message}"
                            )
                        }
                    }
                }
                uid == null && linkedRevenueCatUid != null -> {
                    revenueCatScope.launch {
                        try {
                            Purchases.sharedInstance.awaitLogOut()
                            linkedRevenueCatUid = null
                        } catch (error: Exception) {
                            android.util.Log.w(
                                "CastDooRevenueCat",
                                "User unlink failed: ${error.message}"
                            )
                        }
                    }
                }
            }
        }
    }
}
