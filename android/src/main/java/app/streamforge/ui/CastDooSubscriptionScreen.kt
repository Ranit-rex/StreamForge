package app.streamforge.ui

import android.app.Activity
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams

private const val CASTDOO_PLUS_PRODUCT_ID = "castdoo_plus"
private val CASTDOO_PLUS_BASE_PLANS = listOf("monthly", "quarterly", "half-yearly", "yearly")

private data class PlusPlanCard(
    val basePlanId: String,
    val title: String,
    val fallbackPrice: String,
    val months: Int,
    val cadence: String
)

private val plusPlanCards = listOf(
    PlusPlanCard("monthly", "Monthly", "₹349", 1, "Billed monthly"),
    PlusPlanCard("quarterly", "3 Months", "₹899", 3, "Billed every 3 months"),
    PlusPlanCard("half-yearly", "6 Months", "₹1,599", 6, "Billed every 6 months"),
    PlusPlanCard("yearly", "Yearly", "₹2,999", 12, "Billed yearly")
)

private data class MaxPreviewPlan(
    val title: String,
    val samplePrice: String,
    val feature: String
)

@Composable
fun CastDooSubscriptionScreen(onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val activity = context as? Activity
    var selectedTier by remember { mutableIntStateOf(0) } // Plus first; Max is a preview.
    var selectedPlan by remember { mutableIntStateOf(3) }
    var billingClient by remember { mutableStateOf<BillingClient?>(null) }
    var plusProduct by remember { mutableStateOf<ProductDetails?>(null) }
    var billingStatus by remember { mutableStateOf("Connecting to Google Play…") }
    var isLoading by remember { mutableStateOf(true) }
    var legalMessage by remember { mutableStateOf("") }

    val purchasesListener = remember {
        PurchasesUpdatedListener { result, purchases ->
            when {
                result.responseCode == BillingClient.BillingResponseCode.USER_CANCELED ->
                    billingStatus = "Checkout cancelled."
                result.responseCode == BillingClient.BillingResponseCode.OK && !purchases.isNullOrEmpty() ->
                    billingStatus = "Payment received by Google Play. Subscription access is not activated until secure server verification is configured."
                else -> billingStatus = "Google Play: ${result.debugMessage}"
            }
        }
    }

    fun loadPlusProduct(client: BillingClient) {
        isLoading = true
        billingStatus = "Fetching current CastDoo Plus prices from Google Play…"
        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(CASTDOO_PLUS_PRODUCT_ID)
            .setProductType(BillingClient.ProductType.SUBS)
            .build()
        val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()
        client.queryProductDetailsAsync(params) { result, details ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                plusProduct = details.productDetailsList.firstOrNull()
                isLoading = false
                billingStatus = if (plusProduct == null) {
                    "CastDoo Plus is not available in this Play Store account yet. Check that the subscription and base plans are active."
                } else {
                    "Prices synced from Google Play."
                }
            } else {
                isLoading = false
                billingStatus = "Could not load Play Store prices: ${result.debugMessage}"
            }
        }
    }

    DisposableEffect(context) {
        val client = BillingClient.newBuilder(context)
            .setListener(purchasesListener)
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableAutoServiceReconnection()
            .build()
        billingClient = client
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    loadPlusProduct(client)
                } else {
                    isLoading = false
                    billingStatus = "Google Play Billing unavailable: ${result.debugMessage}"
                }
            }
            override fun onBillingServiceDisconnected() {
                billingStatus = "Google Play disconnected. Reconnecting automatically…"
            }
        })
        onDispose {
            client.endConnection()
            billingClient = null
        }
    }

    val maxPlans = remember {
        listOf(
            MaxPreviewPlan("Monthly", "₹499", "Higher AI credit allowance"),
            MaxPreviewPlan("3 Months", "₹1,299", "Priority creator workflows"),
            MaxPreviewPlan("6 Months", "₹2,299", "Advanced stream controls"),
            MaxPreviewPlan("Yearly", "₹3,999", "Premium creator toolkit")
        )
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxHeight < 760.dp
        Column(
            Modifier.fillMaxWidth().animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("Choose your CastDoo", color = CastDooPalette.Text, fontSize = if (compact) 19.sp else 22.sp, fontWeight = FontWeight.Bold)
                    Text("One membership. More ways to create.", color = CastDooPalette.Muted, fontSize = 10.sp)
                }
                if (onBack != null) {
                    Text("Close", color = CastDooPalette.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable(onClick = onBack).padding(6.dp))
                }
            }

            Surface(
                color = CastDooPalette.SurfaceRaised,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("PLUS", "MAX").forEachIndexed { index, name ->
                        val selected = selectedTier == index
                        Surface(
                            color = if (selected) CastDooPalette.Accent else androidx.compose.ui.graphics.Color.Transparent,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).clickable { selectedTier = index }
                        ) {
                            Column(Modifier.padding(vertical = if (compact) 7.dp else 9.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(name, color = if (selected) androidx.compose.ui.graphics.Color.White else CastDooPalette.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text(if (index == 0) "Available plan" else "Preview · Coming soon", color = if (selected) androidx.compose.ui.graphics.Color.White.copy(alpha = .85f) else CastDooPalette.Muted, fontSize = 8.sp)
                            }
                        }
                    }
                }
            }

            if (selectedTier == 0) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("PLUS", color = CastDooPalette.Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                        Text("For everyday creators looking to level up.", color = CastDooPalette.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Surface(color = CastDooPalette.BlueTint, shape = RoundedCornerShape(20.dp)) {
                        Text("1080p · 60 FPS", color = CastDooPalette.Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    plusPlanCards.forEachIndexed { index, plan ->
                        val selected = selectedPlan == index
                        val livePrice = plusProduct?.subscriptionOfferDetails
                            ?.firstOrNull { it.basePlanId == plan.basePlanId }
                            ?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice
                        val displayPrice = livePrice ?: if (plusProduct == null) "—" else "Unavailable"
                        Surface(
                            color = if (selected) CastDooPalette.Ink else CastDooPalette.Surface,
                            shape = RoundedCornerShape(topStart = 17.dp, topEnd = 17.dp, bottomStart = 13.dp, bottomEnd = 13.dp),
                            border = BorderStroke(1.dp, if (selected) CastDooPalette.Ink else CastDooPalette.Rule),
                            modifier = Modifier.weight(1f).clickable { selectedPlan = index }
                        ) {
                            Column(Modifier.padding(horizontal = 5.dp, vertical = if (compact) 8.dp else 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(plan.title, color = if (selected) androidx.compose.ui.graphics.Color.White else CastDooPalette.Text, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text(displayPrice, color = if (selected) androidx.compose.ui.graphics.Color.White else CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                val saving = remember(plusProduct, plan.basePlanId) {
                                    val monthly = plusProduct?.subscriptionOfferDetails?.firstOrNull { it.basePlanId == "monthly" }?.pricingPhases?.pricingPhaseList?.lastOrNull()?.priceAmountMicros
                                    val current = plusProduct?.subscriptionOfferDetails?.firstOrNull { it.basePlanId == plan.basePlanId }?.pricingPhases?.pricingPhaseList?.lastOrNull()?.priceAmountMicros
                                    if (monthly != null && current != null && plan.months > 1 && monthly * plan.months > 0) {
                                        (((monthly * plan.months - current).toDouble() / (monthly * plan.months).toDouble()) * 100).toInt().coerceAtLeast(0)
                                    } else null
                                }
                                Text(
                                    if (saving != null && saving > 0) "Save $saving%" else if (index == 0) "Flexible" else "Plan",
                                    color = if (selected) CastDooPalette.SuccessSurface else CastDooPalette.Accent,
                                    fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 1
                                )
                            }
                        }
                    }
                }

                val chosen = plusPlanCards[selectedPlan]
                val offer = plusProduct?.subscriptionOfferDetails?.firstOrNull { it.basePlanId == chosen.basePlanId }
                val pricePhase = offer?.pricingPhases?.pricingPhaseList?.lastOrNull()
                val monthlyMicros = plusProduct?.subscriptionOfferDetails?.firstOrNull { it.basePlanId == "monthly" }?.pricingPhases?.pricingPhaseList?.lastOrNull()?.priceAmountMicros
                val currentMicros = pricePhase?.priceAmountMicros
                val referenceMicros = monthlyMicros?.times(chosen.months.toLong())
                val savingsMicros = if (referenceMicros != null && currentMicros != null && referenceMicros > currentMicros) referenceMicros - currentMicros else null
                Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(15.dp), border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(if (compact) 10.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text("YOUR PLAN", color = CastDooPalette.Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                Text("CastDoo Plus · ${chosen.title}", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(pricePhase?.formattedPrice ?: if (plusProduct == null) "—" else "Unavailable", color = CastDooPalette.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                                Text(chosen.cadence, color = CastDooPalette.Muted, fontSize = 8.sp)
                            }
                        }
                        if (savingsMicros != null && referenceMicros != null) {
                            val savingPercent = (savingsMicros.toDouble() / referenceMicros.toDouble() * 100).toInt()
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text("Reference: ${pricePhase?.priceCurrencyCode ?: ""} ${"%.2f".format(referenceMicros / 1_000_000.0)}", color = CastDooPalette.Muted, fontSize = 9.sp, textDecoration = TextDecoration.LineThrough)
                                Text("Save $savingPercent%", color = CastDooPalette.Success, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        val features = listOf(
                            "Full HD 1080p at 60 FPS",
                            "Extended AI credits",
                            "Advanced app controls",
                            "Ad-free · No watermark"
                        )
                        features.forEach { feature ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Outlined.Check, contentDescription = null, tint = CastDooPalette.Success, modifier = Modifier.size(13.dp))
                                Text(feature, color = CastDooPalette.Text, fontSize = 9.sp, maxLines = 1)
                            }
                        }
                    }
                }
                Text(
                    if (plusProduct == null) billingStatus else if (offer == null) "This billing period is not active in Google Play yet." else billingStatus,
                    color = if (plusProduct == null || offer == null) CastDooPalette.Warning else CastDooPalette.Muted,
                    fontSize = 8.sp, maxLines = 2
                )
                Button(
                    onClick = { legalMessage = "Google Play checkout will be enabled after secure purchase verification is configured." },
                    enabled = false,
                    modifier = Modifier.fillMaxWidth().height(if (compact) 42.dp else 46.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.Accent, disabledContainerColor = CastDooPalette.Accent.copy(alpha = .45f))
                ) { Text("Subscribe · Coming Soon", color = androidx.compose.ui.graphics.Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            } else {
                Text("MAX", color = CastDooPalette.Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                Text("For creators who want the full production suite.", color = CastDooPalette.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    maxPlans.forEachIndexed { index, plan ->
                        val selected = selectedPlan == index
                        Surface(
                            color = if (selected) CastDooPalette.Ink else CastDooPalette.Surface,
                            shape = RoundedCornerShape(topStart = 17.dp, topEnd = 17.dp, bottomStart = 13.dp, bottomEnd = 13.dp),
                            border = BorderStroke(1.dp, if (selected) CastDooPalette.Ink else CastDooPalette.Rule),
                            modifier = Modifier.weight(1f).clickable { selectedPlan = index }
                        ) {
                            Column(Modifier.padding(horizontal = 5.dp, vertical = if (compact) 8.dp else 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(plan.title, color = if (selected) androidx.compose.ui.graphics.Color.White else CastDooPalette.Text, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text(plan.samplePrice, color = if (selected) androidx.compose.ui.graphics.Color.White else CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text("Preview", color = if (selected) CastDooPalette.SuccessSurface else CastDooPalette.Accent, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                val selectedMax = maxPlans[selectedPlan]
                Surface(color = CastDooPalette.Surface, shape = RoundedCornerShape(15.dp), border = BorderStroke(1.dp, CastDooPalette.Rule), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(if (compact) 10.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("MAX PREVIEW", color = CastDooPalette.Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                Text("CastDoo Max · ${selectedMax.title}", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            Text(selectedMax.samplePrice, color = CastDooPalette.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        }
                        listOf(
                            selectedMax.feature,
                            "4K recording and advanced FPS controls",
                            "Highest AI credit allowance",
                            "Priority creator support"
                        ).forEach { feature ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Outlined.Check, contentDescription = null, tint = CastDooPalette.Success, modifier = Modifier.size(13.dp))
                                Text(feature, color = CastDooPalette.Text, fontSize = 9.sp, maxLines = 1)
                            }
                        }
                        Text("Illustrative features and prices only. Max is not available for purchase yet.", color = CastDooPalette.Warning, fontSize = 8.sp)
                    }
                }
                Button(
                    onClick = { },
                    enabled = false,
                    modifier = Modifier.fillMaxWidth().height(if (compact) 42.dp else 46.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.Accent, disabledContainerColor = CastDooPalette.Accent.copy(alpha = .45f))
                ) { Text("MAX · Coming Soon", color = androidx.compose.ui.graphics.Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                listOf("Payment policy", "Privacy policy", "Terms").forEachIndexed { index, label ->
                    if (index > 0) {
                        Text("·", color = CastDooPalette.Muted, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 6.dp))
                    }
                    Text(label, color = CastDooPalette.Accent, fontSize = 8.sp, modifier = Modifier.clickable { legalMessage = "$label link will be connected here." })
                }
            }
            Text(
                legalMessage.ifBlank { if (selectedTier == 0) "Prices are supplied by Google Play where available. Renewal and cancellation are managed in Google Play." else "Max is a preview only. Sample prices are not offers and cannot be purchased." },
                color = CastDooPalette.Muted, fontSize = 8.sp, lineHeight = 11.sp, maxLines = 2
            )
        }
    }
}
