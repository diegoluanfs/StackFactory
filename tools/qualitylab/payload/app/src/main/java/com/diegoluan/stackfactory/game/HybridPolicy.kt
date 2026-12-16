package com.diegoluan.stackfactory.game

/** Pixel budgets and historical profile policy. Release fixes one CPU profile per board. */
internal enum class HybridProfile(val hardware: Boolean, val pixels: Int, val adaptive: Boolean = true) {
    LEGACY(false, 320_000, false), LEGACY_LOW(false, 180_000, false),
    HARDWARE(true, 240_000), SOFTWARE(false, 240_000), ECONOMY(false, 144_000), MINIMUM(false, 90_000);
    fun lower(): HybridProfile? = when (this) {
        HARDWARE -> SOFTWARE
        SOFTWARE -> ECONOMY
        ECONOMY -> MINIMUM
        else -> null
    }
    companion object {
        // RC safety: no EGL producer or pressure-driven surface replacement during play.
        // Start at the economy budget instead of starting high and recreating the view.
        fun releaseInitial(lowRam: Boolean, reference: Boolean): HybridProfile =
            if (reference) { if (lowRam) LEGACY_LOW else LEGACY }
            else if (lowRam) MINIMUM else ECONOMY

        fun initial(hardwareAvailable: Boolean, lowRam: Boolean, reference: Boolean): HybridProfile =
            if (reference) { if (lowRam) LEGACY_LOW else LEGACY }
            else if (lowRam) ECONOMY else if (hardwareAvailable) HARDWARE else SOFTWARE
    }
}

/** A submission-pressure proxy, not presented FPS or Android Vitals jank.
 * Two complete windows of 32 active intervals are required before a downgrade.
 * Idle time is excluded, and healthy windows clear the consecutive-pressure count.
 */
internal class HybridPressure {
    private var last: Long? = null
    private var samples = 0
    private var late = 0
    private var badWindows = 0
    fun observe(active: Boolean, now: Long): Boolean {
        if (!active) { last = null; samples = 0; late = 0; badWindows = 0; return false }
        val previous = last
        last = now
        if (previous == null || now <= previous) return false
        samples++
        if (now - previous > 34_000_000L) late++
        if (samples < 32) return false
        badWindows = if (late >= 16) badWindows + 1 else 0
        samples = 0; late = 0
        return badWindows >= 2
    }
}
