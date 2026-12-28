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
import kotlinx.coroutines.sync.withLock

private const val CASTDOO_REVENUECAT_PUBLIC_KEY = "goog_IyTHQSnfEEFnapTpGMtatXGUQcB"

class CastDooApplication : Application() {
    private val revenueCatScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val billingLock = kotlinx.coroutines.sync.Mutex()

    override fun onCreate() {
        super.onCreate()
        Purchases.logLevel = if (BuildConfig.DEBUG) LogLevel.DEBUG else LogLevel.INFO
        Purchases.configure(
            PurchasesConfiguration.Builder(this, CASTDOO_REVENUECAT_PUBLIC_KEY).build()
        )
        FirebaseAuth.getInstance().addAuthStateListener { auth ->
            revenueCatScope.launch {
                billingLock.withLock {
                    val uid = auth.currentUser?.uid
                    val client = Purchases.sharedInstance
                    try {
                        if (uid != null && client.appUserID != uid) client.awaitLogIn(uid)
                        if (uid == null && !client.isAnonymous) client.awaitLogOut()
                    } catch (error: Exception) {
                        android.util.Log.w("CastDooRevenueCat", "Account sync failed", error)
                    }
                }
            }
        }
    }
}
