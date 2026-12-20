package app.streamforge.ui

import android.app.Activity
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.PurchasesUpdatedListener
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import com.android.billingclient.api.QueryProductDetailsParams
import java.security.MessageDigest
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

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
    var perMonth by remember { mutableStateOf(false) }

    fun verifyPurchase(purchase: Purchase) {
        when (purchase.purchaseState) {
            Purchase.PurchaseState.PENDING -> {
                billingStatus = "Payment is pending. Plus will activate after Google Play confirms it."
                return
            }
            Purchase.PurchaseState.PURCHASED -> Unit
            else -> return
        }
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid.isNullOrBlank()) {
            billingStatus = "Sign in to CastDoo before verifying this purchase."
            return
        }
        val productId = purchase.products.firstOrNull()
        if (productId != CASTDOO_PLUS_PRODUCT_ID) {
            billingStatus = "This Google Play purchase is not a CastDoo Plus plan."
            return
        }
        billingStatus = "Verifying your purchase securely with Google Play…"
        FirebaseFunctions.getInstance("asia-south1")
            .getHttpsCallable("verifyCastDooSubscription")
            .call(mapOf("purchaseToken" to purchase.purchaseToken, "productId" to productId))
            .addOnSuccessListener { result ->
                val data = result.data as? Map<*, *>
                if (data?.get("verified") == true && data["active"] == true) {
                    val expiry = data["expiryTime"]?.toString().orEmpty()
                    billingStatus = "CastDoo Plus is active. Your purchase is verified.\nRenews or expires: $expiry"
                } else if (data?.get("verified") == true) {
                    billingStatus = "Purchase verified, but this subscription is no longer active."
                } else {
                    billingStatus = "Google Play could not confirm an active CastDoo Plus subscription."
                }
            }
            .addOnFailureListener { error ->
                billingStatus = error.localizedMessage?.take(180)
                    ?: "Purchase verification failed. Tap restore purchases to try again."
            }
    }

    val purchasesListener = remember {
        PurchasesUpdatedListener { result, purchases ->
            when {
                result.responseCode == BillingClient.BillingResponseCode.USER_CANCELED ->
                    billingStatus = "Checkout cancelled."
                result.responseCode == BillingClient.BillingResponseCode.OK && !purchases.isNullOrEmpty() ->
                    purchases.forEach(::verifyPurchase)
                result.responseCode == BillingClient.BillingResponseCode.OK ->
                    billingStatus = "Google Play completed the checkout. Checking purchase status…"
                else -> billingStatus = "Google Play: ${result.debugMessage}"
            }
        }
    }

    fun startPlusCheckout(plan: PlusPlanCard) {
        val client = billingClient
        val host = activity
        val product = plusProduct
        if (client == null || !client.isReady || host == null || product == null) {
            billingStatus = "Google Play is not ready yet. Please try again in a moment."
            return
        }
        val offer = product.subscriptionOfferDetails?.firstOrNull { it.basePlanId == plan.basePlanId }
        if (offer == null) {
            billingStatus = "This plan is not currently available in Google Play."
            return
        }
        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(product)
            .setOfferToken(offer.offerToken)
            .build()
        val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        val obfuscatedAccountId = MessageDigest.getInstance("SHA-256")
            .digest(uid.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val flowParams = BillingFlowParams.newBuilder()
            .setObfuscatedAccountId(obfuscatedAccountId)
            .setProductDetailsParamsList(listOf(productParams))
            .build()
        val result = client.launchBillingFlow(host, flowParams)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            billingStatus = "Could not start Google Play checkout: ${result.debugMessage}"
        } else {
            legalMessage = ""
            billingStatus = "Complete your secure purchase in Google Play."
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
                client.queryPurchasesAsync(
                    QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
                ) { purchasesResult, purchases ->
                    if (purchasesResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        purchases.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
                            .forEach(::verifyPurchase)
                    }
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
        val narrow = maxWidth < 340.dp
        val screenHeight = LocalConfiguration.current.screenHeightDp
        val metrics = when { screenHeight >= 800 -> RoomyMetrics; screenHeight >= 720 -> MediumMetrics; else -> TightMetrics }
        val big = screenHeight >= 800
        val plusPlansForStack = plusPlanCards.map { plan ->
            val phase = plusProduct?.subscriptionOfferDetails?.firstOrNull { it.basePlanId == plan.basePlanId }?.pricingPhases?.pricingPhaseList?.lastOrNull()
            val monthlyMicros = plusProduct?.subscriptionOfferDetails?.firstOrNull { it.basePlanId == "monthly" }?.pricingPhases?.pricingPhaseList?.lastOrNull()?.priceAmountMicros
            val micros = phase?.priceAmountMicros
            val code = phase?.priceCurrencyCode.orEmpty()
            val showMonthly = perMonth && micros != null && code.isNotEmpty()
            val price = when {
                showMonthly -> formatPlanPrice(perMonthMicros(micros!!, plan.months), code)
                phase != null -> phase.formattedPrice
                plusProduct == null -> "—"
                else -> "Unavailable"
            }
            val saving = plusSavingPercent(monthlyMicros, micros, plan.months)
            val reference = if (saving != null && monthlyMicros != null && code.isNotEmpty()) formatPlanPrice(monthlyMicros * plan.months, code) else null
            StackPlan(
                title = plan.title, price = price, suffix = if (showMonthly) "/mo" else "",
                saving = saving?.let { "Save $it%" }, reference = reference, cadence = plan.cadence,
                features = listOf("1080p · 60 FPS", "More AI credits", "Advanced controls", "No ads or watermark"),
                button = "Choose"
            )
        }
        val maxPlansForStack = maxPlans.map { plan ->
            StackPlan(
                title = plan.title, price = plan.samplePrice, suffix = "", saving = null, reference = null,
                cadence = "Preview price · not for sale",
                features = listOf(plan.feature, "4K recording", "Top AI credit allowance", "Priority support"),
                button = "Preview"
            )
        }
        val stack = if (selectedTier == 0) plusPlansForStack else maxPlansForStack
        val chosenIndex = selectedPlan.coerceIn(0, stack.lastIndex)

        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (big) 8.dp else 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Choose your CastDoo", color = CastDooPalette.Text, fontSize = if (big) 22.sp else 20.sp, fontWeight = FontWeight.ExtraBold)
                    Text("One membership. More ways to create.", color = CastDooPalette.Muted, fontSize = 12.sp)
                }
                if (onBack != null) {
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(CastDooPalette.SurfaceRaised).clickable(onClick = onBack),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Outlined.Close, contentDescription = "Close", tint = CastDooPalette.Text, modifier = Modifier.size(18.dp)) }
                }
            }

            Row(Modifier.fillMaxWidth().height(if (big) 38.dp else 36.dp).clip(RoundedCornerShape(50)).background(CastDooPalette.SurfaceRaised).padding(3.dp)) {
                listOf("Plus", "Max · Preview").forEachIndexed { index, label ->
                    val selected = selectedTier == index
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(50))
                            .then(if (selected) Modifier.background(Brush.horizontalGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink))) else Modifier)
                            .clickable { selectedTier = index },
                        contentAlignment = Alignment.Center
                    ) { Text(label, color = if (selected) Color.White else CastDooPalette.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                }
            }

            Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                stack.forEachIndexed { index, plan ->
                    PlanStackCard(
                        plan = plan, index = index, count = stack.size, selected = index == chosenIndex, isLast = index == stack.lastIndex,
                        narrow = narrow, metrics = metrics,
                        onSelect = { selectedPlan = index },
                        onChoose = {
                            if (index != chosenIndex) {
                                selectedPlan = index
                                legalMessage = ""
                            } else if (selectedTier == 0) {
                                startPlusCheckout(plusPlanCards[index])
                            } else {
                                legalMessage = "Max is a preview only. Sample prices are not offers and cannot be purchased."
                            }
                        }
                    )
                }
            }

            val chosen = plusPlanCards[chosenIndex.coerceAtMost(plusPlanCards.lastIndex)]
            val offer = plusProduct?.subscriptionOfferDetails?.firstOrNull { it.basePlanId == chosen.basePlanId }
            val billingNote = if (selectedTier != 0) "Max is a preview only. Sample prices are not offers and cannot be purchased."
            else if (plusProduct == null) billingStatus
            else if (offer == null) "This billing period is not active in Google Play yet."
            else billingStatus
            Text(
                legalMessage.ifBlank { billingNote },
                color = if (legalMessage.isBlank() && selectedTier == 0 && (plusProduct == null || offer == null)) CastDooPalette.Warning else CastDooPalette.Muted,
                fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
            )

            Row(Modifier.fillMaxWidth().height(if (big) 52.dp else 48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1.45f).fillMaxHeight().clip(RoundedCornerShape(50)).background(CastDooPalette.SurfaceRaised).padding(start = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(if (selectedTier == 0) "Price per month" else "Not on sale yet", color = CastDooPalette.Text, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1)
                    if (selectedTier == 0) {
                        Switch(
                            checked = perMonth, onCheckedChange = { perMonth = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = CastDooPalette.Accent, checkedThumbColor = Color.White, checkedBorderColor = CastDooPalette.Accent)
                        )
                    }
                }
                if (onBack != null) {
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(50)).border(1.dp, CastDooPalette.Rule, RoundedCornerShape(50)).clickable(onClick = onBack),
                        contentAlignment = Alignment.Center
                    ) { Text("Maybe later", color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                listOf("Payment policy", "Privacy policy", "Terms").forEachIndexed { index, label ->
                    if (index > 0) Text("·", color = CastDooPalette.Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp))
                    Text(label, color = CastDooPalette.Accent, fontSize = 12.sp, modifier = Modifier.clickable { legalMessage = "$label link will be connected here." })
                }
            }
            Text(
                "Restore purchases",
                color = CastDooPalette.Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.CenterHorizontally).clickable {
                    val client = billingClient
                    if (client == null || !client.isReady) {
                        billingStatus = "Google Play is not ready yet. Please try again."
                    } else {
                        billingStatus = "Checking your existing Google Play subscriptions…"
                        client.queryPurchasesAsync(
                            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
                        ) { result, purchases ->
                            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                                val owned = purchases.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
                                if (owned.isEmpty()) billingStatus = "No active CastDoo Plus purchase was found for this Play Store account."
                                else owned.forEach(::verifyPurchase)
                            } else {
                                billingStatus = "Could not restore purchases: ${result.debugMessage}"
                            }
                        }
                    }
                }
            )
        }
    }
}

// ───────────────────────── Look ─────────────────────────
// Stacked plan cards, in the app's own colours and theme: each card has a raised tab at the top left
// that dips into the card below, the chosen plan opens up in the blue-to-pink brand gradient, and the
// rest alternate the blue and pink tints. Everything is sized to fit one screen without scrolling.

/** Sizes for one stack: roomy for tall phones, tight for short ones. */
private class StackMetrics(
    val minHeight: Dp, val overlap: Dp, val drop: Dp, val corner: Dp,
    val pillTop: Dp, val pillHeight: Dp, val pillWidth: Dp, val priceSp: Int
)

private val RoomyMetrics = StackMetrics(98.dp, 27.dp, 24.dp, 22.dp, 39.dp, 34.dp, 92.dp, 27)
private val MediumMetrics = StackMetrics(90.dp, 24.dp, 21.dp, 20.dp, 35.dp, 32.dp, 88.dp, 25)
private val TightMetrics = StackMetrics(80.dp, 21.dp, 18.dp, 18.dp, 31.dp, 29.dp, 80.dp, 21)

/** A card with a raised tab at the top left that steps down, along a smooth S-curve, to the right-hand side. */
private class PlanCardShape(private val dropDp: Dp, private val cornerDp: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { cornerDp.toPx() }
        val bottomR = r * 1.1f
        val drop = with(density) { dropDp.toPx() }
        val w = size.width
        val h = size.height
        val tabEnd = w * 0.46f
        val half = drop * 1.4f
        val path = Path().apply {
            moveTo(0f, r)
            quadraticBezierTo(0f, 0f, r, 0f)
            lineTo(tabEnd - half, 0f)
            cubicTo(tabEnd, 0f, tabEnd, drop, tabEnd + half, drop)
            lineTo(w - r, drop)
            quadraticBezierTo(w, drop, w, drop + r)
            lineTo(w, h - bottomR)
            quadraticBezierTo(w, h, w - bottomR, h)
            lineTo(bottomR, h)
            quadraticBezierTo(0f, h, 0f, h - bottomR)
            close()
        }
        return Outline.Generic(path)
    }
}

/** How much cheaper a plan is than paying the monthly price for the same months. Null when it isn't cheaper or the prices aren't known. */
internal fun plusSavingPercent(monthlyMicros: Long?, currentMicros: Long?, months: Int): Int? {
    if (monthlyMicros == null || currentMicros == null || months <= 1) return null
    val reference = monthlyMicros * months
    if (reference <= 0) return null
    val percent = (((reference - currentMicros).toDouble() / reference.toDouble()) * 100).toInt().coerceAtLeast(0)
    return if (percent > 0) percent else null
}

/** The price of one month of a plan, in micros. */
internal fun perMonthMicros(totalMicros: Long, months: Int): Long = if (months <= 1) totalMicros else totalMicros / months

private fun formatPlanPrice(micros: Long, currencyCode: String): String {
    val amount = micros / 1_000_000.0
    return runCatching {
        NumberFormat.getCurrencyInstance(Locale.getDefault()).apply { currency = Currency.getInstance(currencyCode) }.format(amount)
    }.getOrElse { "$currencyCode ${"%.2f".format(amount)}" }
}

private class StackPlan(
    val title: String,
    val price: String,
    val suffix: String,
    val saving: String?,
    val reference: String?,
    val cadence: String,
    val features: List<String>,
    val button: String
)

@Composable
private fun PlanStackCard(
    plan: StackPlan,
    index: Int,
    count: Int,
    selected: Boolean,
    isLast: Boolean,
    narrow: Boolean,
    metrics: StackMetrics,
    onSelect: () -> Unit,
    onChoose: () -> Unit
) {
    val indigo = Color(0xFF7779D8)
    val brand = Brush.linearGradient(listOf(CastDooPalette.Accent, lerp(CastDooPalette.Accent, indigo, .42f), indigo))
    val shape = PlanCardShape(metrics.drop, metrics.corner)
    // The stack runs from the app's blue to its pink: Monthly is blue, Yearly is pink
    val tone = lerp(CastDooPalette.Accent, Color(0xFF7779D8), if (count <= 1) 0f else index / (count - 1f))
    val text = if (selected) Color.White else CastDooPalette.Text
    val soft = if (selected) Color.White.copy(alpha = .78f) else CastDooPalette.Muted
    Box(
        Modifier.fillMaxWidth()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val hidden = if (isLast) 0 else metrics.overlap.roundToPx()
                layout(placeable.width, (placeable.height - hidden).coerceAtLeast(0)) { placeable.place(0, 0) }
            }
            .animateContentSize()
            .heightIn(min = metrics.minHeight)
            .clip(shape)
            .then(if (selected) Modifier.background(brand) else Modifier.background(tone.copy(alpha = .12f).compositeOver(CastDooPalette.Surface)))
            .then(if (selected) Modifier else Modifier.border(1.dp, tone.copy(alpha = .28f), shape))
            .clickable(onClick = onSelect)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp + if (isLast) 0.dp else metrics.overlap)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(plan.title, color = text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                val chip = if (plan.saving == null) null else if (isLast) "Best value" else plan.saving
                if (chip != null) {
                    Text(
                        chip, color = if (selected) Color.White else tone, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(if (selected) Color.White.copy(alpha = .24f) else tone.copy(alpha = .16f))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(plan.price, color = text, fontSize = metrics.priceSp.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
                if (plan.suffix.isNotEmpty()) Text(plan.suffix, color = soft, fontSize = 12.sp, modifier = Modifier.padding(start = 3.dp, bottom = 4.dp))
                if (selected && plan.reference != null && !narrow) {
                    Text(plan.reference, color = soft, fontSize = 11.sp, textDecoration = TextDecoration.LineThrough, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp), maxLines = 1)
                }
            }
            if (selected) {
                Text(
                    listOfNotNull(plan.saving, plan.cadence).joinToString("  ·  "),
                    color = soft, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    plan.features.chunked(2).forEach { column ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            column.forEach { feature ->
                                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(Modifier.padding(top = 1.dp).size(16.dp).clip(CircleShape).background(Color.White.copy(alpha = .26f)), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Outlined.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(11.dp))
                                    }
                                    Text(feature, color = text, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 2)
                                }
                            }
                        }
                    }
                }
            }
        }
        ChooseButton(plan.button, selected, tone, metrics, onChoose)
    }
}

@Composable
private fun BoxScope.ChooseButton(label: String, selected: Boolean, tone: Color, metrics: StackMetrics, onClick: () -> Unit) {
    Box(
        Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = metrics.pillTop)
            .width(metrics.pillWidth).height(metrics.pillHeight).clip(RoundedCornerShape(50))
            .background(if (selected) Color.White else tone)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, color = if (selected) tone else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
}
