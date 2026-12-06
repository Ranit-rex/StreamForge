package app.streamforge.ui

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.PurchasesUpdatedListener

private const val CASTDOO_BILLING_TEST_PRODUCT = "castdoo_test_product"

/**
 * Temporary sandbox-only screen. The test item is consumed after a successful purchase
 * so the license tester can repeat the purchase flow. No production entitlement is granted.
 */
@Composable
fun CastDooBillingTestPanel() {
    val context = LocalContext.current
    val activity = context as? Activity
    var billingClient by remember { mutableStateOf<BillingClient?>(null) }
    var productDetails by remember { mutableStateOf<ProductDetails?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Connecting to Google Play Billing…") }

    val listener = remember {
        PurchasesUpdatedListener { result, purchases ->
            when {
                result.responseCode == BillingClient.BillingResponseCode.OK && !purchases.isNullOrEmpty() -> {
                    val purchase = purchases.first()
                    when (purchase.purchaseState) {
                        com.android.billingclient.api.Purchase.PurchaseState.PURCHASED -> {
                            status = "Sandbox purchase completed. Clearing the test item for repeat testing…"
                            val client = billingClient
                            if (client != null && purchase.products.contains(CASTDOO_BILLING_TEST_PRODUCT)) {
                                val consume = ConsumeParams.newBuilder()
                                    .setPurchaseToken(purchase.purchaseToken)
                                    .build()
                                client.consumeAsync(consume) { consumeResult, _ ->
                                    busy = false
                                    status = if (consumeResult.responseCode == BillingClient.BillingResponseCode.OK) {
                                        "SUCCESS: Google Play test purchase completed and consumed. You can test again."
                                    } else {
                                        "Purchase succeeded, but test-item cleanup failed: ${consumeResult.debugMessage}"
                                    }
                                }
                            } else {
                                busy = false
                                status = "Purchase completed, but BillingClient is not ready to clear the test item."
                            }
                        }
                        com.android.billingclient.api.Purchase.PurchaseState.PENDING -> {
                            busy = false
                            status = "Purchase is pending. No access is granted until Google Play confirms it."
                        }
                        else -> {
                            busy = false
                            status = "Purchase was not completed."
                        }
                    }
                }
                result.responseCode == BillingClient.BillingResponseCode.USER_CANCELED -> {
                    busy = false
                    status = "Purchase cancelled."
                }
                else -> {
                    busy = false
                    status = "Billing error: ${result.debugMessage} (code ${result.responseCode})"
                }
            }
        }
    }

    DisposableEffect(context) {
        val client = BillingClient.newBuilder(context)
            .setListener(listener)
            .enablePendingPurchases(
                PendingPurchasesParams.newBuilder().enableOneTimeProducts().build()
            )
            .enableAutoServiceReconnection()
            .build()
        billingClient = client
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    status = "Connected. Looking for the Play Console test product…"
                    val product = QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(CASTDOO_BILLING_TEST_PRODUCT)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                    val params = QueryProductDetailsParams.newBuilder()
                        .setProductList(listOf(product))
                        .build()
                    client.queryProductDetailsAsync(params) { queryResult, detailsResult ->
                        if (queryResult.responseCode == BillingClient.BillingResponseCode.OK) {
                            productDetails = detailsResult.productDetailsList.firstOrNull()
                            status = if (productDetails != null) {
                                "Product found. Ready for sandbox purchase."
                            } else {
                                "Product not found. Create and activate '$CASTDOO_BILLING_TEST_PRODUCT' as a one-time product in Play Console, then try again."
                            }
                        } else {
                            status = "Product lookup failed: ${queryResult.debugMessage}"
                        }
                    }
                } else {
                    status = "Could not connect to Google Play: ${result.debugMessage}"
                }
            }

            override fun onBillingServiceDisconnected() {
                status = "Google Play connection lost. Tap Refresh to reconnect."
            }
        })
        onDispose {
            client.endConnection()
            billingClient = null
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Google Play Billing · Test", style = MaterialTheme.typography.titleLarge)
        Text(
            "Sandbox-only purchase check. This temporary test item is consumed after purchase so it can be bought again. It does not unlock a CastDoo feature.",
            style = MaterialTheme.typography.bodyMedium
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Product ID: $CASTDOO_BILLING_TEST_PRODUCT", style = MaterialTheme.typography.labelLarge)
                Text(
                    productDetails?.let { "${it.name} · ${it.oneTimePurchaseOfferDetails?.formattedPrice ?: "Price unavailable"}" }
                        ?: "One-time product not loaded",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(status, style = MaterialTheme.typography.bodySmall)
                if (busy) CircularProgressIndicator()
                Button(
                    onClick = {
                        val client = billingClient
                        val details = productDetails
                        if (activity == null || client == null || details == null) {
                            status = "Not ready. Refresh product details and ensure the product is active."
                            return@Button
                        }
                        busy = true
                        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
                            .setProductDetails(details)
                            .build()
                        val flow = BillingFlowParams.newBuilder()
                            .setProductDetailsParamsList(listOf(productParams))
                            .build()
                        val launchResult = client.launchBillingFlow(activity, flow)
                        if (launchResult.responseCode != BillingClient.BillingResponseCode.OK) {
                            busy = false
                            status = "Could not open Google Play checkout: ${launchResult.debugMessage}"
                        } else {
                            status = "Google Play checkout opened. Complete or cancel the test purchase."
                        }
                    },
                    enabled = productDetails != null && !busy && billingClient?.isReady == true,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Buy test item")
                }
                OutlinedButton(
                    onClick = {
                        productDetails = null
                        status = "Reconnecting to Google Play Billing…"
                        billingClient?.startConnection(object : BillingClientStateListener {
                            override fun onBillingSetupFinished(result: BillingResult) {
                                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                                    val product = QueryProductDetailsParams.Product.newBuilder()
                                        .setProductId(CASTDOO_BILLING_TEST_PRODUCT)
                                        .setProductType(BillingClient.ProductType.INAPP)
                                        .build()
                                    val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()
                                    billingClient?.queryProductDetailsAsync(params) { queryResult, detailsResult ->
                                        productDetails = detailsResult.productDetailsList.firstOrNull()
                                        status = if (queryResult.responseCode == BillingClient.BillingResponseCode.OK && productDetails != null) {
                                            "Product found. Ready for sandbox purchase."
                                        } else "Product unavailable: ${queryResult.debugMessage}"
                                    }
                                } else status = "Billing reconnect failed: ${result.debugMessage}"
                            }
                            override fun onBillingServiceDisconnected() {
                                status = "Google Play connection lost."
                            }
                        })
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Refresh product") }
            }
        }
        Text(
            "Testing requires an active Play Console one-time product and a license-tester Google account. Install this build from the Play testing track, not by sideloading.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}
