package app.streamforge.ui

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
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
import androidx.compose.ui.layout.layout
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
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryPurchasesParams
import com.google.firebase.auth.FirebaseAuth
import android.os.Handler
import android.os.Looper
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

private const val CASTDOO_PLUS_PRODUCT_ID = "castdoo_plus"
private const val CASTDOO_SUBSCRIPTION_VERIFY_URL = "https://castdoo-data-api.castdoo-dc.workers.dev/v1/subscriptions/verify"
private val castDooSubscriptionHttpClient = OkHttpClient()
private fun postCastDooSubscriptionUi(action: () -> Unit) { Handler(Looper.getMainLooper()).post(action) }
private val CASTDOO_PLUS_BASE_PLANS = listOf("monthly", "quarterly", "half-yearly", "yearly")

private data class PlusPlanCard(
    val basePlanId: String,
    val title: String,
    val fallbackPrice: String,
    val months: Int,
    val cadence: String
)

private data class PlusBillingOffer(
    val productDetails: ProductDetails,
    val offerToken: String,
    val formattedPrice: String,
    val priceAmountMicros: Long,
    val currencyCode: String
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
    var selectedTier by remember { mutableIntStateOf(0) }
    var selectedPlan by remember { mutableIntStateOf(3) }
    var billingClient by remember { mutableStateOf<BillingClient?>(null) }
    var currentOffers by remember { mutableStateOf<Map<String, PlusBillingOffer>>(emptyMap()) }
    var billingStatus by remember { mutableStateOf("Connecting to Google Play Billing…") }
    var isLoading by remember { mutableStateOf(true) }
    var legalMessage by remember { mutableStateOf("") }
    var perMonth by remember { mutableStateOf(false) }
    var hasActivePlus by remember { mutableStateOf(false) }
    var isPurchasing by remember { mutableStateOf(false) }

    fun verifyPlusPurchase(purchase: Purchase) {
        if (!purchase.products.contains(CASTDOO_PLUS_PRODUCT_ID)) return
        if (purchase.purchaseState == Purchase.PurchaseState.PENDING) {
            isPurchasing = false
            billingStatus = "Payment is pending. CastDoo Plus activates after Google Play confirms it."
            return
        }
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) {
            isPurchasing = false
            billingStatus = "Google Play has not completed this purchase."
            return
        }
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            isPurchasing = false
            billingStatus = "Sign in to CastDoo again to verify this purchase."
            return
        }
        isPurchasing = true
        billingStatus = "Verifying your Google Play purchase…"
        user.getIdToken(false).addOnSuccessListener { tokenResult ->
            val idToken = tokenResult.token
            if (idToken.isNullOrBlank()) {
                isPurchasing = false
                billingStatus = "Could not refresh your secure CastDoo session. Try Restore purchases."
                return@addOnSuccessListener
            }
            val payload = JSONObject().put("productId", CASTDOO_PLUS_PRODUCT_ID).put("purchaseToken", purchase.purchaseToken)
            val request = Request.Builder().url(CASTDOO_SUBSCRIPTION_VERIFY_URL)
                .header("Authorization", "Bearer $idToken")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
            castDooSubscriptionHttpClient.newCall(request).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    postCastDooSubscriptionUi {
                        isPurchasing = false
                        billingStatus = "Purchase verification could not connect. Use Restore purchases to retry."
                    }
                }
                override fun onResponse(call: Call, response: Response) {
                    val responseText = response.use { it.body?.string().orEmpty() }
                    val result = runCatching { JSONObject(responseText) }.getOrNull()
                    postCastDooSubscriptionUi {
                        isPurchasing = false
                        if (response.isSuccessful && result?.optBoolean("verified") == true) {
                            hasActivePlus = result.optBoolean("active")
                            val expiry = result.optString("expiryTime").takeIf { it.isNotBlank() && it != "null" }
                            billingStatus = if (hasActivePlus) "CastDoo Plus is active" + (expiry?.let { " · Expires $it" } ?: "")
                                else "Google Play verified this purchase, but the subscription is not currently active."
                        } else {
                            val code = result?.optString("error").orEmpty()
                            billingStatus = when {
                                code == "PLAY_API_PERMISSION_REQUIRED" -> "Google Play API permission is missing for CastDoo's service account."
                                code.startsWith("FIRESTORE_READ_FAILED") || code.startsWith("FIRESTORE_WRITE_FAILED") -> "Firebase subscription storage is temporarily unavailable. Restore purchases to retry."
                                else -> "Google Play purchase verification failed. Please retry Restore purchases."
                            }
                        }
                    }
                }
            })
        }.addOnFailureListener {
            isPurchasing = false
            billingStatus = "Could not refresh your CastDoo sign-in session. Try again."
        }
    }

    fun loadPlusPlans(client: BillingClient) {
        isLoading = true
        billingStatus = "Loading CastDoo Plus prices from Google Play…"
        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(CASTDOO_PLUS_PRODUCT_ID).setProductType(BillingClient.ProductType.SUBS).build()
        val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()
        client.queryProductDetailsAsync(params) { queryResult, detailsResult ->
            if (queryResult.responseCode != BillingClient.BillingResponseCode.OK) {
                isLoading = false
                currentOffers = emptyMap()
                billingStatus = "Google Play could not load subscription plans: ${queryResult.debugMessage}"
                return@queryProductDetailsAsync
            }
            val details = detailsResult.productDetailsList.firstOrNull()
            val offers = details?.subscriptionOfferDetails.orEmpty()
            currentOffers = CASTDOO_PLUS_BASE_PLANS.mapNotNull { basePlan ->
                val offer = offers.firstOrNull { it.basePlanId == basePlan && it.offerId == null }
                    ?: offers.firstOrNull { it.basePlanId == basePlan }
                val phase = offer?.pricingPhases?.pricingPhaseList?.lastOrNull()
                if (details == null || offer == null || phase == null) null
                else basePlan to PlusBillingOffer(details, offer.offerToken, phase.formattedPrice, phase.priceAmountMicros, phase.priceCurrencyCode)
            }.toMap()
            isLoading = false
            billingStatus = if (currentOffers.isEmpty()) "No active CastDoo Plus base plans were returned by Google Play."
                else "Plans and localized prices synced directly from Google Play."
        }
    }

    fun restorePlusPurchases(client: BillingClient) {
        isPurchasing = true
        billingStatus = "Checking your Google Play subscriptions…"
        val params = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
        client.queryPurchasesAsync(params) { result, purchases ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                isPurchasing = false
                billingStatus = "Could not restore purchases: ${result.debugMessage}"
                return@queryPurchasesAsync
            }
            val plusPurchases = purchases.filter { it.products.contains(CASTDOO_PLUS_PRODUCT_ID) }
            if (plusPurchases.isEmpty()) {
                isPurchasing = false
                hasActivePlus = false
                billingStatus = "No CastDoo Plus purchase was found in this Google Play account."
            } else plusPurchases.forEach(::verifyPlusPurchase)
        }
    }

    fun startPlusCheckout(plan: PlusPlanCard) {
        val host = activity
        val client = billingClient
        val offer = currentOffers[plan.basePlanId]
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (host == null || client == null || !client.isReady || offer == null) {
            billingStatus = "This plan is not currently available from Google Play."
            return
        }
        if (uid.isNullOrBlank()) {
            billingStatus = "Your CastDoo sign-in session expired. Please sign in again, then retry."
            return
        }
        isPurchasing = true
        billingStatus = "Opening secure Google Play checkout…"
        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(offer.productDetails).setOfferToken(offer.offerToken).build()
        val obfuscatedUid = MessageDigest.getInstance("SHA-256").digest(uid.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val flow = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(productParams))
            .setObfuscatedAccountId(obfuscatedUid).build()
        val launch = client.launchBillingFlow(host, flow)
        if (launch.responseCode != BillingClient.BillingResponseCode.OK) {
            isPurchasing = false
            billingStatus = "Could not open Google Play checkout: ${launch.debugMessage}"
        }
    }

    val purchasesListener = remember {
        PurchasesUpdatedListener { result, purchases ->
            when {
                result.responseCode == BillingClient.BillingResponseCode.OK && !purchases.isNullOrEmpty() ->
                    purchases.forEach(::verifyPlusPurchase)
                result.responseCode == BillingClient.BillingResponseCode.USER_CANCELED -> {
                    isPurchasing = false
                    billingStatus = "Checkout cancelled."
                }
                else -> {
                    isPurchasing = false
                    billingStatus = "Google Play Billing error: ${result.debugMessage}"
                }
            }
        }
    }

    DisposableEffect(context) {
        val client = BillingClient.newBuilder(context).setListener(purchasesListener)
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableAutoServiceReconnection().build()
        billingClient = client
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    loadPlusPlans(client)
                    restorePlusPurchases(client)
                } else {
                    isLoading = false
                    billingStatus = "Could not connect to Google Play Billing: ${result.debugMessage}"
                }
            }
            override fun onBillingServiceDisconnected() {
                billingStatus = "Google Play connection lost. Reconnecting when needed…"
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
        val plusPlansForStack = plusPlanCards.map { plan ->
            val price = currentOffers[plan.basePlanId]
            val formatted = when {
                price == null -> if (isLoading) "Loading…" else "Unavailable"
                perMonth && plan.months > 1 -> formatPlanPrice(price.priceAmountMicros / plan.months, price.currencyCode)
                else -> price.formattedPrice
            }
            val monthlyMicros = currentOffers["monthly"]?.priceAmountMicros
            val saving = plusSavingPercent(monthlyMicros, price?.priceAmountMicros, plan.months)
            val reference = if (saving != null && monthlyMicros != null && price != null) {
                formatPlanPrice(monthlyMicros * plan.months, price.currencyCode)
            } else null
            StackPlan(
                title = plan.title, price = formatted,
                suffix = if (perMonth && plan.months > 1) "/mo" else "",
                saving = saving?.let { "Save $it%" }, reference = reference, cadence = plan.cadence,
                features = listOf("Full HD 1080p at 60 FPS", "Extended AI credits", "Advanced app controls", "Ad-free · No watermark"),
                button = "Choose"
            )
        }
        val maxPlansForStack = maxPlans.map { plan ->
            StackPlan(
                title = plan.title, price = plan.samplePrice, suffix = "", saving = null, reference = null,
                cadence = "Preview price · not for sale",
                features = listOf(plan.feature, "4K recording and advanced FPS controls", "Highest AI credit allowance", "Priority creator support"),
                button = "Preview"
            )
        }
        val stack = if (selectedTier == 0) plusPlansForStack else maxPlansForStack
        val chosenIndex = selectedPlan.coerceIn(0, stack.lastIndex)

        Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Choose your CastDoo", color = SubInk, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("One membership. More ways to create.", color = SubInk.copy(alpha = .66f), fontSize = 12.sp)
                }
                if (onBack != null) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(Color.White).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close", tint = SubInk, modifier = Modifier.size(20.dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(50)).background(Color.White).padding(4.dp)) {
                listOf("Plus" to "Plus", "Max" to "Max · Preview").forEachIndexed { index, (_, label) ->
                    val selected = selectedTier == index
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(50))
                            .background(if (selected) SubInk else Color.Transparent)
                            .clickable { selectedTier = index; selectedPlan = 3 },
                        contentAlignment = Alignment.Center
                    ) { Text(label, color = if (selected) SubLimeSoft else SubInk, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                }
            }
            Column(Modifier.fillMaxWidth()) {
                stack.forEachIndexed { index, plan ->
                    PlanStackCard(
                        plan = plan, index = index, selected = index == chosenIndex, isLast = index == stack.lastIndex, narrow = narrow,
                        onSelect = { selectedPlan = index },
                        buttonLabel = if (selectedTier == 0) { if (index == chosenIndex) "Subscribe" else "Select plan" } else "Preview",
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
            val chosenPackage = currentOffers[chosen.basePlanId]
            val billingNote = when {
                selectedTier != 0 -> "Max is a preview only. Sample prices are not offers and cannot be purchased."
                isLoading -> "Loading plans and prices from Google Play…"
                chosenPackage == null -> "This billing period is not active in Google Play Console."
                hasActivePlus -> "Your CastDoo Plus membership is active."
                else -> billingStatus
            }
            Text(
                legalMessage.ifBlank { billingNote },
                color = if (legalMessage.isBlank() && selectedTier == 0 && chosenPackage == null) Color(0xFF8A5A00) else SubInk.copy(alpha = .7f),
                fontSize = 11.sp, lineHeight = 14.sp, maxLines = 3
            )
            Row(Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(50)).background(Color.White).padding(start = 22.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (selectedTier == 0) "Show price per month" else "Max is not on sale yet", color = SubInk, fontSize = 14.sp, modifier = Modifier.weight(1f))
                if (selectedTier == 0) {
                    Switch(
                        checked = perMonth, onCheckedChange = { perMonth = it },
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = SubLime, checkedThumbColor = Color.White, checkedBorderColor = SubLime,
                            uncheckedTrackColor = Color(0xFFE3E5DB), uncheckedThumbColor = Color.White, uncheckedBorderColor = Color.Transparent
                        )
                    )
                }
            }
            if (onBack != null && selectedTier == 1) BlackPill("Maybe later", onBack)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                listOf("Payment policy", "Privacy policy", "Terms").forEachIndexed { index, label ->
                    if (index > 0) Text("·", color = SubInk.copy(alpha = .5f), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 7.dp))
                    Text(label, color = SubInk.copy(alpha = .75f), fontSize = 12.sp, textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable { legalMessage = "$label link will be connected here." })
                }
            }
            Text(
                if (isPurchasing) "Processing purchase…" else "Restore purchases",
                color = SubInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline,
                modifier = Modifier.align(Alignment.CenterHorizontally).clickable {
                    val client = billingClient
                    if (client == null || !client.isReady) billingStatus = "Google Play is reconnecting. Try again in a moment."
                    else restorePlusPurchases(client)
                }
            )
            if (hasActivePlus) {
                Text("CastDoo Plus active", color = Color(0xFF287A42), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

// ───────────────────────── Look ─────────────────────────
// Stacked plan cards: each card has a raised tab at the top left that dips into the card below it,
// the selected card opens up and turns black, and the rest alternate lime and paper.

private val SubLime = Color(0xFFB6E94A)
private val SubLimeSoft = Color(0xFFDDF77D)
private val SubPaper = Color(0xFFF4F4F2)
private val SubInk = Color(0xFF1B1B1B)

/** The soft white-to-lime wash behind the whole page. Drawn by the app shell so it also fills the status bar. */
internal val CastDooSubscriptionBackground: Brush = Brush.verticalGradient(listOf(Color(0xFFFCFEF6), Color(0xFFEBF7C8), Color(0xFFDDF08F)))

private val CardMinHeight = 100.dp
private val CardOverlap = 24.dp

/** A card with a raised tab at the top left that steps down, along a smooth S-curve, to the right-hand side. */
private class PlanCardShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { 28.dp.toPx() }
        val bottomR = with(density) { 32.dp.toPx() }
        val drop = with(density) { 35.dp.toPx() }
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
    selected: Boolean,
    isLast: Boolean,
    narrow: Boolean,
    buttonLabel: String,
    onSelect: () -> Unit,
    onChoose: () -> Unit
) {
    val bg by animateColorAsState(if (selected) SubInk else if (index % 2 == 0) SubLime else SubPaper, label = "planCard")
    val text = if (selected) Color.White else SubInk
    val soft = if (selected) Color.White.copy(alpha = .62f) else SubInk.copy(alpha = .62f)
    val pillColor = if (selected) SubLimeSoft else Color.White
    val pillWidth = if (narrow) 84.dp else 96.dp
    Box(
        Modifier.fillMaxWidth()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val hidden = if (isLast) 0 else CardOverlap.roundToPx()
                layout(placeable.width, (placeable.height - hidden).coerceAtLeast(0)) { placeable.place(0, 0) }
            }
            .animateContentSize()
            .heightIn(min = CardMinHeight)
            .clip(PlanCardShape())
            .background(bg)
            .clickable(onClick = onSelect)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 11.dp, bottom = 14.dp + if (isLast) 0.dp else CardOverlap)
        ) {
            Text(plan.title, color = text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(plan.price, color = text, fontSize = if (narrow) 22.sp else 26.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
                if (plan.suffix.isNotEmpty()) Text(plan.suffix, color = soft, fontSize = 13.sp, modifier = Modifier.padding(start = 3.dp, bottom = 5.dp))
            }
            if (selected) {
                if (plan.saving != null) Text(plan.saving, color = SubLimeSoft, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp))
                if (plan.reference != null) Text(plan.reference, color = soft, fontSize = 12.sp, textDecoration = TextDecoration.LineThrough)
                Text(plan.cadence, color = soft, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                Spacer(Modifier.height(7.dp))
                plan.features.forEach { feature ->
                    Row(Modifier.padding(bottom = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Box(Modifier.size(20.dp).clip(CircleShape).background(SubLimeSoft), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Check, contentDescription = null, tint = SubInk, modifier = Modifier.size(13.dp))
                        }
                        Text(feature, color = text, fontSize = 13.sp, lineHeight = 16.sp)
                    }
                }
            }
        }
        ChooseButton(buttonLabel, pillColor, pillWidth, onChoose)
    }
}

@Composable
private fun BoxScope.ChooseButton(label: String, color: Color, width: Dp, onClick: () -> Unit) {
    Box(
        Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 42.dp)
            .width(width).height(34.dp).clip(RoundedCornerShape(50)).background(color).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, color = SubInk, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
}

@Composable
private fun BlackPill(label: String, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(50)).background(SubInk).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}
