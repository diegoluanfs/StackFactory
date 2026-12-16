package com.diegoluan.stackfactory.game

/** Coalesces fast frame callbacks under sustained graphics pressure. No model/GPU allowlist.
 * This does not change display refresh rate, fake deadlines or guarantee 30 presented FPS.
 * A fresh instance per movement effect prevents pause/restart time from leaking into play.
 */
internal class PresentationPacer {
    private var last: Long? = null
    fun shouldPresent(now: Long, essential: Boolean): Boolean {
        require(now >= 0L)
        val previous = last
        if (previous != null) {
            if (now <= previous) return false
            // At 60 Hz this permits every second callback; at 120 Hz every fourth.
            // If the renderer is already slower than this, do not skip more callbacks.
            if (essential && now - previous < MIN_ESSENTIAL_INTERVAL_NS) return false
        }
        last = now
        return true
    }
    companion object { const val MIN_ESSENTIAL_INTERVAL_NS = 32_000_000L }
}
