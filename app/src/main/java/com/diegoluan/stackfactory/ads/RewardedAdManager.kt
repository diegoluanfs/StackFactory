package com.diegoluan.stackfactory.ads

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback

/** Read-only counters for an opted-in demo lab; never expose production ad data. */
internal data class DemoRewardedSnapshot(
    val enabled: Boolean, val loading: Boolean, val ready: Boolean, val showing: Boolean,
    val requests: Int, val loads: Int, val lastLoadErrorCode: Int?,
    val shown: Int, val impressions: Int, val earnedCallbacks: Int, val dismissed: Int,
    val lastShowErrorCode: Int?
)

/** Recompensa apenas no callback onUserEarnedReward; anúncio sempre voluntário. */
class RewardedAdManager(
    private val activity: Activity,
    private val onAdStarted: () -> Unit = {},
    private val onAdFinished: () -> Unit = {}
) {
    private val handler = Handler(Looper.getMainLooper())
    private var rewarded: RewardedAd? = null
    private var loadedAt = 0L
    private var loading = false
    private var enabled = false
    private var showing = false
    private var retry: Runnable? = null
    private var retries = 0
    private var epoch = 0
    private var demoRequests = 0
    private var demoLoads = 0
    private var demoLoadError: Int? = null
    private var demoShown = 0
    private var demoImpressions = 0
    private var demoEarnedCallbacks = 0
    private var demoDismissed = 0
    private var demoShowError: Int? = null

    /** Called on the main thread by the isolated test host. Does not request or show an ad. */
    internal fun demoSnapshot(): DemoRewardedSnapshot? {
        if (!AdReleasePolicy.isDemo(activity)) return null
        return DemoRewardedSnapshot(
            enabled, loading, enabled && rewarded != null && !expired() && !showing, showing,
            demoRequests, demoLoads, demoLoadError, demoShown, demoImpressions,
            demoEarnedCallbacks, demoDismissed, demoShowError
        )
    }

    fun load() {
        if (!AdReleasePolicy.approved(activity)) { clear(); return }
        val unitId = AdConfig.unit(activity, AdConfig.Format.REWARDED) ?: return
        enabled = true // MainActivity só chama após aprovação do UMP.
        if (loading || showing || activity.isFinishing || activity.isDestroyed) return
        if (rewarded != null && !expired()) return
        rewarded = null
        retry?.let(handler::removeCallbacks)
        retry = null
        loading = true
        val token = epoch
        if (AdReleasePolicy.isDemo(activity)) demoRequests++
        AdDiagnostics.event("rewarded", "request", context = activity)
        RewardedAd.load(
            activity,
            unitId,
            AdRequest.Builder().build(),
            object : RewardedAdLoadCallback() {
                override fun onAdLoaded(ad: RewardedAd) {
                    if (!enabled || token != epoch) return
                    loading = false
                    retries = 0
                    loadedAt = SystemClock.elapsedRealtime()
                    rewarded = ad
                    ad.setOnPaidEventListener { value ->
                        AdDiagnostics.paid("rewarded", value, AdReleasePolicy.isDemo(activity))
                    }
                    if (AdReleasePolicy.isDemo(activity)) { demoLoads++; demoLoadError = null }
                    AdDiagnostics.event("rewarded", "loaded", context = activity)
                }
                override fun onAdFailedToLoad(error: LoadAdError) {
                    if (token != epoch) return
                    loading = false
                    if (AdReleasePolicy.isDemo(activity)) demoLoadError = error.code
                    AdDiagnostics.event("rewarded", "load_failed", "code=${error.code}", context = activity)
                    scheduleRetry()
                }
            }
        )
    }

    private fun expired() =
        SystemClock.elapsedRealtime() - loadedAt >= 55 * 60_000L

    private fun scheduleRetry() {
        if (!enabled || retry != null || activity.isDestroyed) return
        retries = (retries + 1).coerceAtMost(5)
        val delayMs = (15_000L shl (retries - 1)).coerceAtMost(180_000L)
        val task = Runnable { retry = null; if (enabled) load() }
        retry = task
        handler.postDelayed(task, delayMs)
    }

    fun show(onEarned: () -> Unit, onUnavailable: () -> Unit = {}) {
        if (showing) return
        if (!AdReleasePolicy.approved(activity) || !enabled) { clear(); onUnavailable(); return }
        if (rewarded != null && expired()) rewarded = null
        val ad = rewarded ?: run {
            if (enabled) load()
            onUnavailable()
            return
        }
        rewarded = null
        showing = true
        if (AdReleasePolicy.isDemo(activity)) demoShowError = null
        var rewardedOnce = false
        var started = false
        var completed = false
        fun finish() {
            if (completed) return
            completed = true
            showing = false
            if (started) onAdFinished()
            if (enabled) load()
        }
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                started = true
                onAdStarted()
                if (AdReleasePolicy.isDemo(activity)) demoShown++
                AdDiagnostics.event("rewarded", "shown", context = activity)
            }
            override fun onAdImpression() {
                if (AdReleasePolicy.isDemo(activity)) demoImpressions++
                AdDiagnostics.event("rewarded", "impression", context = activity)
            }
            override fun onAdDismissedFullScreenContent() {
                if (AdReleasePolicy.isDemo(activity)) demoDismissed++
                finish()
            }
            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                if (AdReleasePolicy.isDemo(activity)) demoShowError = error.code
                AdDiagnostics.event("rewarded", "show_failed", "code=${error.code}", context = activity)
                finish()
                onUnavailable()
            }
        }
        try {
            ad.show(activity) {
                if (AdReleasePolicy.isDemo(activity)) demoEarnedCallbacks++
                if (!rewardedOnce) {
                    rewardedOnce = true
                    AdDiagnostics.event("rewarded", "earned", context = activity)
                    onEarned()
                }
            }
        } catch (exception: Exception) {
            if (AdReleasePolicy.isDemo(activity)) demoShowError = -1
            AdDiagnostics.event("rewarded", "show_exception", context = activity)
            finish()
            onUnavailable()
        }
    }

    fun clear() {
        epoch++
        enabled = false
        retry?.let(handler::removeCallbacks)
        retry = null
        rewarded = null
        loading = false
        showing = false
        retries = 0
    }
}
