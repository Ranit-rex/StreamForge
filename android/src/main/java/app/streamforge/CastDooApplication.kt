package app.streamforge

import android.app.Application
import com.google.firebase.auth.FirebaseAuth
import com.revenuecat.purchases.LogLevel
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration
import com.revenuecat.purchases.interfaces.LogInCallback
import com.revenuecat.purchases.interfaces.ReceiveCustomerInfoCallback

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
                    Purchases.sharedInstance.logIn(uid, object : LogInCallback {
                        override fun onError(error: com.revenuecat.purchases.PurchasesError) {
                            android.util.Log.w("CastDooRevenueCat", "User linking failed: ${error.code}")
                        }

                        override fun onReceived(
                            customerInfo: com.revenuecat.purchases.CustomerInfo,
                            created: Boolean
                        ) {
                            linkedRevenueCatUid = uid
                        }
                    })
                }
                uid == null && linkedRevenueCatUid != null -> {
                    Purchases.sharedInstance.logOut(object : ReceiveCustomerInfoCallback {
                        override fun onError(error: com.revenuecat.purchases.PurchasesError) {
                            android.util.Log.w("CastDooRevenueCat", "User unlink failed: ${error.code}")
                        }

                        override fun onReceived(customerInfo: com.revenuecat.purchases.CustomerInfo) {
                            linkedRevenueCatUid = null
                        }
                    })
                }
            }
        }
    }
}
