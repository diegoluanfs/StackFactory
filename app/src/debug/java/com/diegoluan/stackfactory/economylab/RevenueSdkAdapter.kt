package com.diegoluan.stackfactory.economylab

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import com.google.android.gms.ads.*
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.UserMessagingPlatform
import com.google.android.ump.ConsentRequestParameters

/** SDK seam for a future dedicated demo app. Not connected to MainActivity or workers.
 * All calls on main thread; host must forward lifecycle/focus and overlay visibility.
 * Only official demo ad units, no wallet callback. No automatic load/retry/show. */
class RevenueSdkAdapter(private val activity: Activity, private val policy: RevenuePolicy,
    private val event: (String, String) -> Unit) {
    private var ad: RewardedAd? = null
    private var banner: AdView? = null
    private var epoch = 0L
    private var loadedAt = 0L
    private var loading = false
    private var initialized = false
    private var initializing = false
    private var consenting = false
    private var showing = false
    private fun demoApp(): Boolean = try {
        activity.packageManager.getApplicationInfo(activity.packageName, android.content.pm.PackageManager.GET_META_DATA).metaData?.getString("com.google.android.gms.ads.APPLICATION_ID") == "ca-app-pub-3940256099942544~3347511713"
    } catch (_: Exception) { false }
    private fun foreground(): Boolean {
        if (!demoApp()) return false
        val power = activity.getSystemService(Context.POWER_SERVICE) as PowerManager
        val keyguard = activity.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        policy.unlocked = power.isInteractive && !keyguard.isKeyguardLocked
        policy.focused = activity.hasWindowFocus()
        return !activity.isFinishing && !activity.isDestroyed && policy.unlocked && policy.focused && policy.resumed
    }
    fun refreshConsent() {
        if (!foreground() || consenting || showing) return
        invalidate(); consenting = true; policy.consent = false
        val token = epoch
        val info = UserMessagingPlatform.getConsentInformation(activity)
        info.requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(), {
            if (token == epoch && foreground()) UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { err ->
                if (token == epoch) { consenting = false; policy.consent = err == null && info.canRequestAds(); event("consent", if (policy.consent) "allowed" else "blocked") }
            } else consenting = false
        }, { if (token == epoch) { consenting = false; event("consent", "failed") } })
    }
    fun privacyOptions() {
        if (!foreground() || showing || consenting) return
        invalidate(); consenting = true; policy.consent = false
        val token = epoch
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { err ->
            if (token == epoch) { consenting = false; policy.consent = err == null && UserMessagingPlatform.getConsentInformation(activity).canRequestAds() }
        }
    }
    private fun permitted(): Boolean = foreground() && policy.consent && UserMessagingPlatform.getConsentInformation(activity).canRequestAds()
    fun initialize() { if (permitted() && policy.config.enabled && !initialized && !initializing) { initializing = true; MobileAds.initialize(activity) { initialized = true; initializing = false } } }
    fun loadRewarded() {
        if (!initialized || !permitted() || !policy.mayLoadRewarded() || loading || showing || ad != null) return
        loading = true; val token = epoch
        RewardedAd.load(activity, "ca-app-pub-3940256099942544/5224354917", AdRequest.Builder().build(), object: RewardedAdLoadCallback() {
            override fun onAdLoaded(value: RewardedAd) { if (token != epoch) return; loading = false; if (permitted() && policy.mayLoadRewarded()) { ad = value; loadedAt = SystemClock.elapsedRealtime() } }
            override fun onAdFailedToLoad(error: LoadAdError) { if (token == epoch) { loading = false; event("rewarded", "load_failed") } }
        })
    }
    fun showRewarded(explicitUserAction: Boolean) {
        val value = ad ?: return
        if (!permitted() || SystemClock.elapsedRealtime()-loadedAt >= 55*60_000L) { ad = null; return }
        if (!policy.beginRewarded(explicitUserAction)) return
        ad = null; showing = true; removeBanner(); var earned = false; var finished = false
        fun finish() { if (!finished) { finished = true; showing = false; policy.finishRewarded() } }
        value.setOnPaidEventListener { p -> event("test_paid", "${p.currencyCode}:${p.valueMicros}:${p.precisionType}") }
        value.fullScreenContentCallback = object: FullScreenContentCallback() {
            override fun onAdImpression() { event("test_rewarded", "impression") }
            override fun onAdDismissedFullScreenContent() = finish()
            override fun onAdFailedToShowFullScreenContent(error: AdError) = finish()
        }
        try { value.show(activity) { if (!earned) { earned = true; event("test_rewarded", "earned_preview_only") } } } catch (_: RuntimeException) { finish() }
    }
    // Host owns a dedicated unobstructed menu container; no overlap with game controls.
    fun createBanner(widthDp: Int): AdView? {
        if (!initialized || !permitted() || !policy.bannerAllowed() || widthDp < 1 || showing) return null
        removeBanner()
        return AdView(activity).apply {
            adUnitId = "ca-app-pub-3940256099942544/9214589741"
            setAdSize(AdSize.getLargeAnchoredAdaptiveBannerAdSize(activity,widthDp))
            setOnPaidEventListener { p -> event("test_paid", "${p.currencyCode}:${p.valueMicros}:${p.precisionType}") }
            adListener = object: AdListener() { override fun onAdImpression() { event("test_banner", "impression") } }
            banner = this
        }
    }
    fun loadAttachedBanner(view: AdView) {
        if (view === banner && view.isShown && view.isAttachedToWindow && permitted() && policy.bannerAllowed()) view.loadAd(AdRequest.Builder().build())
    }
    fun removeBanner() { banner?.let { (it.parent as? android.view.ViewGroup)?.removeView(it); it.destroy() }; banner = null }
    fun onHostVisibilityChanged() { if (!foreground() || !policy.bannerAllowed()) removeBanner(); if (!foreground() || !policy.mayLoadRewarded()) { epoch++; ad = null; loading = false; consenting = false } }
    fun invalidate() { epoch++; loading = false; consenting = false; ad = null; removeBanner() }
}
