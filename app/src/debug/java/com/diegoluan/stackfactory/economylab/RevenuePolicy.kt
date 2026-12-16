package com.diegoluan.stackfactory.economylab

/** Pure Kotlin, conservative defaults. No SDK, no worker dependency. Main thread only. */
data class RevenueConfig(val enabled: Boolean = false, val rewarded: Boolean = false, val banner: Boolean = false,
    val cooldownMs: Long = 120_000, val maxPerSession: Int = 3) {
    init { require(cooldownMs in 120_000..3_600_000 && maxPerSession in 0..3) }
}
class RevenuePolicy(private val now: () -> Long, var config: RevenueConfig = RevenueConfig()) {
    var consent = false
    var resumed = false
    var focused = false
    var unlocked = false
    var menuVisible = false
    var covered = true
    private var inFlight = false
    private var lastAttempt: Long? = null
    private var attempts = 0
    private fun visible() = config.enabled && consent && resumed && focused && unlocked && menuVisible && !covered
    fun bannerAllowed() = visible() && config.banner && !inFlight
    fun mayLoadRewarded() = visible() && config.rewarded && !inFlight && attempts < config.maxPerSession
    fun beginRewarded(explicitUserAction: Boolean): Boolean {
        val time = now(); val last = lastAttempt
        if (!explicitUserAction || !mayLoadRewarded() || time < 0 || (last != null && (time < last || time-last < config.cooldownMs))) return false
        inFlight = true; attempts++; lastAttempt = time; return true
    }
    fun finishRewarded() { inFlight = false }
}
