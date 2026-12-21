package app.streamforge

import android.app.Application
import com.revenuecat.purchases.LogLevel
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration

/**
 * Initializes RevenueCat once for the Android process.
 *
 * The public Google Play SDK key is safe to embed in a client app.
 * The existing Play Billing implementation remains in place during migration.
 */
class CastDooApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        Purchases.logLevel = if (BuildConfig.DEBUG) LogLevel.DEBUG else LogLevel.ERROR
        Purchases.configure(
            PurchasesConfiguration.Builder(
                this,
                "goog_IyTHQSnfEEFnapTpGMtatXGUQcB"
            ).build()
        )
    }
}
