package com.xscanner.app.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClient.ProductType
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.NumberFormat
import java.util.Currency

/** One way to pay. Prices come from Google Play, in the buyer's own currency, and are never written in the app. */
data class Plan(
    val yearly: Boolean,
    val price: String,
    val micros: Long,
    val currency: String,
    /** Days of free trial this buyer can still get. Google Play leaves the offer out once it has been used. */
    val trialDays: Int,
    val offerToken: String = "",
    val details: ProductDetails? = null,
) {
    /** For example "$0.00". */
    val nothing: String get() = money(0)
    val monthlyPrice: String get() = money(if (yearly) micros / 12 else micros)

    private fun money(micros: Long) = NumberFormat.getCurrencyInstance().also { it.currency = Currency.getInstance(currency) }.format(micros / 1_000_000.0)
}

/** Whole percent saved by paying yearly, or 0 when it isn't cheaper. */
fun saving(monthly: Plan?, yearly: Plan?): Int =
    if (monthly == null || yearly == null || monthly.micros == 0L || monthly.currency != yearly.currency) 0
    else ((monthly.micros * 12 - yearly.micros) * 100 / (monthly.micros * 12)).toInt().coerceAtLeast(0)

/** Length in days of a period such as P5D or P1W. */
fun days(period: String): Int = Regex("""(\d+)([DWMY])""").findAll(period).sumOf {
    it.groupValues[1].toInt() * when (it.groupValues[2]) { "D" -> 1; "W" -> 7; "M" -> 30; else -> 365 }
}

/**
 * The Premium subscription, sold by Google Play as product "premium". Google Play is asked again each
 * time the app opens, so cancellations and purchases made on another phone are picked up.
 */
class Premium(context: Context) {
    private val prefs = context.getSharedPreferences("premium", Context.MODE_PRIVATE)
    private val _active = MutableStateFlow(prefs.getBoolean(KEY, false))
    val active: StateFlow<Boolean> = _active
    private val _plans = MutableStateFlow(samplePlans())
    val plans: StateFlow<List<Plan>> = _plans

    /** Set by the view model to show a short message. */
    var tell: (String) -> Unit = {}

    private var connecting = false
    private val client = BillingClient.newBuilder(context)
        .setListener { result, purchases ->
            when (result.responseCode) {
                BillingResponseCode.OK -> {
                    val list = purchases.orEmpty()
                    if (list.any { it.purchaseState == Purchase.PurchaseState.PENDING }) tell("Payment pending. Premium opens when it goes through.")
                    if (list.any(::counts)) { take(list); tell("Welcome to Premium") }
                }
                BillingResponseCode.USER_CANCELED -> Unit
                BillingResponseCode.ITEM_ALREADY_OWNED -> refresh()
                else -> { Log.w(TAG, "Purchase failed: ${result.debugMessage}"); tell("The purchase didn't go through. You haven't been charged.") }
            }
        }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    /** Reads what the user owns and what is for sale. [asked] is true when the user tapped Restore. */
    fun refresh(asked: Boolean = false) {
        if (client.isReady) return query(asked)
        if (connecting) return
        connecting = true
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                connecting = false
                if (result.responseCode == BillingResponseCode.OK) query(asked)
                else { Log.w(TAG, "No billing: ${result.debugMessage}"); if (asked) tell("Google Play isn't available right now") }
            }

            override fun onBillingServiceDisconnected() { connecting = false }
        })
    }

    private fun query(asked: Boolean) {
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(ProductType.SUBS).build()) { result, purchases ->
            if (result.responseCode == BillingResponseCode.OK) {
                take(purchases)
                if (asked) tell(if (_active.value) "Premium is active" else "No subscription found for this Google account")
            } else if (asked) tell("Google Play isn't available right now")
        }
        val product = QueryProductDetailsParams.Product.newBuilder().setProductId(PRODUCT).setProductType(ProductType.SUBS).build()
        client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()) { result, found ->
            if (result.responseCode == BillingResponseCode.OK) found.productDetailsList.firstOrNull()?.let { _plans.value = plansOf(it) }
        }
    }

    private fun plansOf(product: ProductDetails): List<Plan> = product.subscriptionOfferDetails.orEmpty().groupBy { it.basePlanId }.values.mapNotNull { offers ->
        fun trial(o: ProductDetails.SubscriptionOfferDetails) = o.pricingPhases.pricingPhaseList.firstOrNull { it.priceAmountMicros == 0L }?.let { days(it.billingPeriod) * it.billingCycleCount.coerceAtLeast(1) } ?: 0
        val best = offers.maxByOrNull(::trial)?.takeIf { trial(it) > 0 } ?: offers.firstOrNull { it.offerId == null } ?: return@mapNotNull null
        val full = best.pricingPhases.pricingPhaseList.last()
        val yearly = when (full.billingPeriod) { "P1Y" -> true; "P1M" -> false; else -> return@mapNotNull null }
        Plan(yearly, full.formattedPrice, full.priceAmountMicros, full.priceCurrencyCode, trial(best), best.offerToken, product)
    }.sortedByDescending { it.yearly }

    fun buy(activity: Activity, plan: Plan) {
        val details = plan.details ?: return tell("Subscriptions only work in the version from Google Play")
        val item = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details).setOfferToken(plan.offerToken).build()
        val result = client.launchBillingFlow(activity, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(item)).build())
        if (result.responseCode != BillingResponseCode.OK) { Log.w(TAG, "Can't buy: ${result.debugMessage}"); tell("Google Play isn't available right now"); refresh() }
    }

    private fun counts(p: Purchase) = PRODUCT in p.products && p.purchaseState == Purchase.PurchaseState.PURCHASED && !p.isSuspended

    private fun take(purchases: List<Purchase>) {
        val owned = purchases.any(::counts)
        _active.value = owned
        prefs.edit().putBoolean(KEY, owned).apply()
        // Google refunds a purchase that isn't acknowledged within three days. A failure is tried again at the next start.
        purchases.filter { counts(it) && !it.isAcknowledged }.forEach { p ->
            client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { r ->
                if (r.responseCode != BillingResponseCode.OK) Log.w(TAG, "Not acknowledged: ${r.debugMessage}")
            }
        }
    }

    companion object {
        const val PRODUCT = "premium"
        private const val TAG = "Premium"
        private const val KEY = "active"
    }
}
