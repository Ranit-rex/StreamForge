package app.streamforge.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.google.firebase.auth.FirebaseAuth
import com.revenuecat.purchases.PurchaseParams
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesErrorCode
import com.revenuecat.purchases.PurchasesException
import com.revenuecat.purchases.awaitCustomerInfo
import com.revenuecat.purchases.awaitOfferings
import com.revenuecat.purchases.awaitPurchase
import com.revenuecat.purchases.awaitRestore
import com.revenuecat.purchases.interfaces.UpdatedCustomerInfoListener
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Currency
import java.util.Date
import java.util.concurrent.TimeUnit
import java.util.Locale

// Device-local UI snapshot only. Never use this cache as proof of purchase
// for server-side credits or privileged actions.
internal object CastDooLocalMembership {
    private const val PREFS = "castdoo_firebase_membership_v2"
    private const val DAY_MS = 24L * 60 * 60 * 1000

    fun verifiedRecently(context: android.content.Context, uid: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        if (prefs.getString("uid", null) != uid) return false
        val verifiedAt = prefs.getLong("verified_at", 0L)
        val now = System.currentTimeMillis()
        val expiry = prefs.getLong("expiry_at", 0L)
        return (expiry == 0L || expiry > now) && verifiedAt > 0 && verifiedAt <= now && now - verifiedAt < DAY_MS
    }

    fun tier(context: android.content.Context, uid: String): String {
        val prefs = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        val expiry = read(context, uid) ?: return "free"
        return if (expiry > System.currentTimeMillis()) {
            prefs.getString("tier", "plus").let { if (it == "max") "max" else "plus" }
        } else "free"
    }

    fun read(context: android.content.Context, uid: String): Long? {
        val prefs = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        if (prefs.getString("uid", null) != uid) return null
        val verifiedAt = prefs.getLong("verified_at", 0L)
        val expiry = prefs.getLong("expiry_at", 0L)
        val now = System.currentTimeMillis()
        if (verifiedAt <= 0 || verifiedAt > now || now - verifiedAt >= DAY_MS) return null
        return expiry.takeIf { it > now }
    }

    fun write(context: android.content.Context, uid: String, expiry: Date?, tier: String = "plus") {
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit()
            .putString("uid", uid)
            .putString("tier", if (tier == "max") "max" else if (expiry != null) "plus" else "free")
            .putLong("verified_at", System.currentTimeMillis())
            .putLong("expiry_at", expiry?.time ?: 0L)
            .apply()
    }
}

private const val CASTDOO_PLUS_ENTITLEMENT = "castdoo_plus"
private const val CASTDOO_PLUS_PRODUCT_PREFIX = "castdoo_plus:"

private data class PlusPlanCard(
    val basePlanId: String,
    val title: String,
    val fallbackPrice: String,
    val months: Int,
    val cadence: String
)

private data class PlusBillingOffer(
    val revenueCatPackage: com.revenuecat.purchases.Package,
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
    val scope = rememberCoroutineScope()
    var selectedTier by remember { mutableIntStateOf(0) }
    var selectedPlan by remember { mutableIntStateOf(3) }
    var currentOffers by remember { mutableStateOf<Map<String, PlusBillingOffer>>(emptyMap()) }
    var billingStatus by remember { mutableStateOf("Connecting to subscriptions…") }
    var isLoading by remember { mutableStateOf(true) }
    var legalMessage by remember { mutableStateOf("") }
    var perMonth by remember { mutableStateOf(false) }
    var hasActivePlus by remember { mutableStateOf(false) }
    var activePlusExpiry by remember { mutableStateOf<Date?>(null) }
    var activePlusWillRenew by remember { mutableStateOf<Boolean?>(null) }
    var activePlusProductId by remember { mutableStateOf<String?>(null) }
    var isPurchasing by remember { mutableStateOf(false) }
    val account = remember { FirebaseAuth.getInstance().currentUser?.uid }
    var activeTier by remember { mutableStateOf("free") }
    fun linked() = account != null && account == FirebaseAuth.getInstance().currentUser?.uid &&
        Purchases.sharedInstance.appUserID == account

    fun showMembership(uid: String) {
        val tier = CastDooLocalMembership.tier(context, uid)
        if (activeTier != tier) selectedTier = if (tier == "max") 1 else 0
        activeTier = tier
        hasActivePlus = tier != "free"
        activePlusExpiry = CastDooLocalMembership.read(context, uid)?.let { Date(it) }
    }
    LaunchedEffect(account) {
        val uid = account ?: return@LaunchedEffect
        while (true) {
            showMembership(uid)
            kotlinx.coroutines.delay(2000)
        }
    }

    fun applyCustomerInfo(info: com.revenuecat.purchases.CustomerInfo) {
        if (!linked()) return
        val entitlement = info.entitlements.active["castdoo_max"] ?: info.entitlements.active[CASTDOO_PLUS_ENTITLEMENT]
        activePlusWillRenew = entitlement?.willRenew
        activePlusProductId = entitlement?.productIdentifier
        val expected = when {
            info.entitlements.active["castdoo_max"] != null -> "max"
            entitlement != null -> "plus"
            else -> "free"
        }
        scope.launch {
            for (wait in listOf(0L, 3000L, 12000L, 45000L)) {
                kotlinx.coroutines.delay(wait)
                if (!linked()) return@launch
                if (wait > 0 && CastDooLocalMembership.tier(context, account!!) == expected) break
                refreshCastDooPlusStatus(context) { tier ->
                    if (linked()) {
                        showMembership(account!!)
                        billingStatus = if (tier == expected) "Membership refreshed." else "Waiting for membership sync…"
                    }
                }
            }
        }
    }

    suspend fun loadRevenueCatData() {
        isLoading = true
        billingStatus = "Loading plans and prices from Google Play…"
        try {
            val packages = Purchases.sharedInstance.awaitOfferings().current?.availablePackages.orEmpty()
            currentOffers = plusPlanCards.mapNotNull { plan ->
                val pkg = packages.firstOrNull {
                    it.product.id == "$CASTDOO_PLUS_PRODUCT_PREFIX${plan.basePlanId}"
                } ?: packages.firstOrNull { it.identifier.endsWith(plan.basePlanId, ignoreCase = true) }
                val price = pkg?.product?.price
                if (pkg == null || price == null) null
                else plan.basePlanId to PlusBillingOffer(pkg, price.formatted, price.amountMicros, price.currencyCode)
            }.toMap()
            if (currentOffers.isEmpty()) billingStatus = "No CastDoo Plus plans are available in the current offering."
            else if (!hasActivePlus) billingStatus = "Plans and localized prices loaded through RevenueCat."
        } catch (error: Exception) {
            billingStatus = "Could not load subscriptions: ${error.message ?: "Please try again."}"
        } finally {
            isLoading = false
        }
    }

    fun openGooglePlaySubscriptions() {
        val sku = activePlusProductId.orEmpty()
        val url = if (sku.isNotBlank()) {
            "https://play.google.com/store/account/subscriptions?sku=${Uri.encode(sku)}&package=com.castdoo.app"
        } else "https://play.google.com/store/account/subscriptions"
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            legalMessage = "Could not open Google Play subscriptions. Open Play Store → Payments & subscriptions → Subscriptions."
        }
    }

    fun restorePlusPurchases() {
        if (!linked()) {
            billingStatus = "Wait for your billing account to connect, then retry."
            return
        }
        scope.launch {
            isPurchasing = true
            billingStatus = "Restoring purchases from Google Play…"
            try {
                val info = Purchases.sharedInstance.awaitRestore()
                applyCustomerInfo(info)
                billingStatus = "Checking restored membership…"
            } catch (error: Exception) {
                billingStatus = "Restore failed: ${error.message ?: "Please try again."}"
            } finally {
                isPurchasing = false
            }
        }
    }

    fun startPlusCheckout(plan: PlusPlanCard) {
        if (hasActivePlus) {
            legalMessage = "Your CastDoo Plus membership is already active. Manage renewal in Google Play subscriptions; Max is currently a preview."
            return
        }
        val host = activity
        val pkg = currentOffers[plan.basePlanId]?.revenueCatPackage
        if (host == null || pkg == null) {
            billingStatus = "This plan is not currently available. Please refresh and try again."
            return
        }
        if (!linked()) {
            billingStatus = "Your CastDoo sign-in session expired. Please sign in again, then retry."
            return
        }
        scope.launch {
            isPurchasing = true
            billingStatus = "Opening secure Google Play checkout…"
            try {
                Purchases.sharedInstance.awaitPurchase(PurchaseParams.Builder(host, pkg).build())
                val info = Purchases.sharedInstance.awaitCustomerInfo()
                applyCustomerInfo(info)

                if (info.entitlements.active[CASTDOO_PLUS_ENTITLEMENT] != null) {
                    billingStatus = "Payment verified. Checking membership…"
                } else billingStatus = "Payment received; membership activation is syncing. Please refresh shortly."
            } catch (error: PurchasesException) {
                billingStatus = if (error.code == PurchasesErrorCode.PurchaseCancelledError) "Checkout cancelled."
                else "Purchase failed: ${error.message ?: "Please try again."}"
            } catch (error: Exception) {
                billingStatus = "Purchase failed: ${error.message ?: "Please try again."}"
            } finally {
                isPurchasing = false
            }
        }
    }

    LaunchedEffect(Unit) { loadRevenueCatData() }

    DisposableEffect(Unit) {
        Purchases.sharedInstance.updatedCustomerInfoListener = UpdatedCustomerInfoListener { info ->
            scope.launch { applyCustomerInfo(info) }
        }
        onDispose { Purchases.sharedInstance.updatedCustomerInfoListener = null }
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
                listOf("Plus" to "Plus", "Max" to (if (activeTier == "max") "Max" else "Max · Preview")).forEachIndexed { index, (_, label) ->
                    val selected = selectedTier == index
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(50))
                            .background(if (selected) SubInk else Color.Transparent)
                            .clickable { selectedTier = index; selectedPlan = 3 },
                        contentAlignment = Alignment.Center
                    ) { Text(label, color = if (selected) SubLimeSoft else SubInk, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                }
            }
            if (hasActivePlus && (selectedTier == 0 || activeTier == "max")) {
                ActivePlusMembershipCard(
                    tier = activeTier,
                    expiry = activePlusExpiry,
                    willRenew = activePlusWillRenew,
                    onManage = { openGooglePlaySubscriptions() }
                )
            } else Column(Modifier.fillMaxWidth()) {
                stack.forEachIndexed { index, plan ->
                    PlanStackCard(
                        plan = plan, index = index, selected = index == chosenIndex, isLast = index == stack.lastIndex, narrow = narrow,
                        onSelect = { selectedPlan = index },
                        buttonLabel = if (hasActivePlus && selectedTier == 0) "Active" else if (selectedTier == 0) { if (index == chosenIndex) "Subscribe" else "Select plan" } else "Preview",
                        onChoose = {
                            if (hasActivePlus && selectedTier == 0) {
                                legalMessage = "Your CastDoo Plus membership is already active. Manage renewal in Google Play subscriptions; Max is currently a preview."
                            } else if (index != chosenIndex) {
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
                activeTier == "max" -> "Your CastDoo Max membership is active."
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
                listOf(
                    "Billing terms" to "https://castdoo.com/castdoo-billing-terms.html",
                    "Privacy policy" to "https://castdoo.com/castdoo-privacy.html",
                    "Terms" to "https://castdoo.com/castdoo-terms.html"
                ).forEachIndexed { index, (label, url) ->
                    if (index > 0) Text("·", color = SubInk.copy(alpha = .5f), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 7.dp))
                    Text(label, color = SubInk.copy(alpha = .75f), fontSize = 12.sp, textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }.onFailure { legalMessage = "Could not open $label. Please try again." }
                        })
                }
            }
            Text(
                if (isPurchasing) "Processing purchase…" else "Restore purchases",
                color = SubInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline,
                modifier = Modifier.align(Alignment.CenterHorizontally).clickable { restorePlusPurchases() }
            )
            if (hasActivePlus) {
                Text(if (activeTier == "max") "CastDoo Max active" else "CastDoo Plus active", color = Color(0xFF287A42), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

@Composable
private fun ActivePlusMembershipCard(
    tier: String,
    expiry: Date?,
    willRenew: Boolean?,
    onManage: () -> Unit
) {
    val now = System.currentTimeMillis()
    val remainingDays = expiry?.let {
        TimeUnit.MILLISECONDS.toDays((it.time - now).coerceAtLeast(0L) + TimeUnit.DAYS.toMillis(1) - 1)
    }
    val expiryLabel = expiry?.let {
        java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG).format(it)
    } ?: "No expiry date available"
    val remainingLabel = when {
        expiry == null -> "Expiry details are syncing"
        expiry.time <= now -> "Membership expired"
        remainingDays == 0L -> "Less than a day remaining"
        remainingDays == 1L -> "1 day remaining"
        else -> "$remainingDays days remaining"
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Color.White.copy(alpha = .92f)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (tier == "max") "CASTDOO MAX" else "CASTDOO PLUS", color = SubInk.copy(alpha = .58f), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("Your membership is active", color = SubInk, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.clip(RoundedCornerShape(50)).background(SubLimeSoft).padding(horizontal = 11.dp, vertical = 6.dp)) {
                Text("ACTIVE", color = SubInk, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text(expiryLabel, color = SubInk, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(remainingLabel, color = if (remainingDays != null && remainingDays <= 3L) Color(0xFF9B5A00) else SubInk.copy(alpha = .68f), fontSize = 13.sp)
        Text(
            when (willRenew) {
                true -> "Auto-renew is on. Google Play will manage your next payment."
                false -> "Auto-renew is off. Your access remains until the expiry date."
                null -> "Renewal status is syncing from Google Play."
            },
            color = SubInk.copy(alpha = .72f), fontSize = 12.sp, lineHeight = 16.sp
        )
        Box(
            Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(50)).background(SubInk).clickable(onClick = onManage),
            contentAlignment = Alignment.Center
        ) {
            Text("Manage subscription in Google Play", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        Text("To change or cancel your plan, use Google Play subscriptions.", color = SubInk.copy(alpha = .55f), fontSize = 11.sp)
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
