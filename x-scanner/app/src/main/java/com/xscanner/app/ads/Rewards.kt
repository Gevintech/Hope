package com.xscanner.app.ads

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.xscanner.app.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.thread

/** One rewarded ad opens every Pro tool for this long. */
const val REWARD_MINUTES = 30

/**
 * Decides which breaks get a full-screen ad. Google limits how often they may appear, and people leave
 * apps that overdo it, so there is never one at the first break, twice in a row, or soon after another ad.
 */
class AdPace(private val clock: () -> Long) {
    private var breaks = 0
    private var lastAd: Long? = null

    fun due(): Boolean {
        breaks++
        return breaks >= EVERY && (lastAd?.let { clock() - it >= GAP_MS } ?: true)
    }

    fun shown() { breaks = 0; lastAd = clock() }

    companion object { const val EVERY = 2; const val GAP_MS = 120_000L }
}

/**
 * Rewarded ads, always started by the user. Call from the main thread.
 *
 * If no ad can be shown (offline, or no advertiser), the tool is opened once without one:
 * a scanner that refuses to work on a plane costs more in reviews than the missed ad earns.
 *
 * Full-screen ads also appear at some breaks, see [breather]. They need their own ad unit.
 */
class Rewards(private val context: Context) {
    enum class Outcome { EARNED, CLOSED_EARLY, UNAVAILABLE }

    private val prefs = context.getSharedPreferences("rewards", Context.MODE_PRIVATE)
    private val _proUntil = MutableStateFlow(prefs.getLong(KEY, 0L))
    val proUntil: StateFlow<Long> = _proUntil

    /** Whether Settings must offer a way to change the ad consent choice. */
    val privacyOptionsRequired = MutableStateFlow(false)

    val isPro: Boolean
        get() {
            val left = _proUntil.value - System.currentTimeMillis()
            // The upper bound stops an unlock from lasting forever when the clock is moved back.
            return left in 1..REWARD_MINUTES * 60_000L
        }

    private var ad: RewardedAd? = null
    private var loadedAt = 0L
    private var loading: CompletableDeferred<RewardedAd?>? = null
    private var sdkStarted = false

    /**
     * Asks for consent where the law requires it, then starts the ad SDK and loads the first ad.
     * The result completes when the user has dealt with the form, or when it turns out none is needed.
     */
    fun start(activity: Activity): CompletableDeferred<Unit> {
        val done = CompletableDeferred<Unit>()
        val info = UserMessagingPlatform.getConsentInformation(context)
        info.requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(), {
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { onConsent(info); done.complete(Unit) }
        }, { error ->
            Log.w(TAG, "Consent update failed: ${error.message}")
            onConsent(info)
            done.complete(Unit)
        })
        onConsent(info) // A choice made in an earlier session is still valid.
        return done
    }

    fun showPrivacyOptions(activity: Activity) = UserMessagingPlatform.showPrivacyOptionsForm(activity) {
        onConsent(UserMessagingPlatform.getConsentInformation(context))
    }

    private fun onConsent(info: ConsentInformation) {
        privacyOptionsRequired.value = info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        if (sdkStarted || !info.canRequestAds()) return
        sdkStarted = true
        thread { MobileAds.initialize(context) }
        load()
    }

    private val pace = AdPace(SystemClock::elapsedRealtime)
    private var page: InterstitialAd? = null
    private var pageAt = 0L
    private var pageLoading = false

    /** Shows a full-screen ad if one is due and already loaded. It never makes the user wait for one. */
    fun breather(activity: Activity) {
        if (!sdkStarted || BuildConfig.INTERSTITIAL_ID.isEmpty()) return
        if (SystemClock.elapsedRealtime() - pageAt > 55 * 60_000L) page = null
        val due = pace.due()
        val ready = page
        if (!due || ready == null) return loadPage()
        page = null
        ready.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() = pace.shown()
            override fun onAdDismissedFullScreenContent() { pace.shown(); loadPage() }
            override fun onAdFailedToShowFullScreenContent(error: AdError) { Log.w(TAG, "Ad not shown: ${error.message}") }
        }
        ready.show(activity)
    }

    private fun loadPage() {
        if (page != null || pageLoading) return
        pageLoading = true
        InterstitialAd.load(context, BuildConfig.INTERSTITIAL_ID, AdRequest.Builder().build(), object : InterstitialAdLoadCallback() {
            override fun onAdLoaded(loaded: InterstitialAd) {
                page = loaded
                pageAt = SystemClock.elapsedRealtime()
                pageLoading = false
            }

            override fun onAdFailedToLoad(error: LoadAdError) {
                Log.w(TAG, "No ad: ${error.message}")
                pageLoading = false
            }
        })
    }

    private fun load(): CompletableDeferred<RewardedAd?> {
        loading?.let { return it }
        val result = CompletableDeferred<RewardedAd?>()
        if (!sdkStarted) return result.apply { complete(null) }
        loading = result
        RewardedAd.load(context, BuildConfig.REWARDED_ID, AdRequest.Builder().build(), object : RewardedAdLoadCallback() {
            override fun onAdLoaded(loaded: RewardedAd) {
                ad = loaded
                loadedAt = System.currentTimeMillis()
                loading = null
                result.complete(loaded)
            }

            override fun onAdFailedToLoad(error: LoadAdError) {
                Log.w(TAG, "No ad: ${error.message}")
                loading = null
                result.complete(null)
            }
        })
        return result
    }

    suspend fun watch(activity: Activity): Outcome {
        // The first launch may have been offline, in which case consent still has to be asked for.
        // The form waits for an answer, but a form that never reports back must not block the app.
        if (!sdkStarted) withTimeoutOrNull(120_000) { start(activity).await() }
        // Rewarded ads expire an hour after loading.
        if (System.currentTimeMillis() - loadedAt > 55 * 60_000L) ad = null
        val ready = ad ?: withTimeoutOrNull(10_000) { load().await() } ?: return Outcome.UNAVAILABLE
        ad = null
        val done = CompletableDeferred<Outcome>()
        var earned = false
        ready.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                pace.shown()
                done.complete(if (earned) Outcome.EARNED else Outcome.CLOSED_EARLY)
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                Log.w(TAG, "Ad not shown: ${error.message}")
                done.complete(Outcome.UNAVAILABLE)
            }
        }
        ready.show(activity) {
            earned = true
            grant()
        }
        return done.await().also { load() }
    }

    private fun grant() {
        val until = System.currentTimeMillis() + REWARD_MINUTES * 60_000L
        prefs.edit().putLong(KEY, until).apply()
        _proUntil.value = until
    }

    private companion object {
        const val TAG = "Rewards"
        const val KEY = "proUntil"
    }
}
