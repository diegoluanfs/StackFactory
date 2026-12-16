package com.diegoluan.stackfactory.game

/** Local, device-independent visual governor. No gameplay, network or persistence dependencies. */
internal class PerformanceGovernor(initial: SapeQuality = SapeQuality.BALANCED) {
    var quality = initial; private set
    private var bad = 0
    private var good = 0
    private var lastChange: Long? = null
    fun resetEvidence() { bad = 0; good = 0 }
    fun update(now: Long, w: SapeWindow, thermal: Int): SapeQuality {
        if (thermal >= 3) return change(now, SapeQuality.ESSENTIAL)
        // Even very slow devices can reduce effects with a short valid sample.
        // Lost or partial evidence can never increase quality.
        if (w.count < 3 || w.elapsed < 1_000_000_000L || w.deadline <= 0L || w.lost != 0 ||
            w.p95 < 0L || w.late !in 0..w.count) {
            resetEvidence(); return quality
        }
        val late = w.late.toDouble() / w.count
        val ratio = w.p95.toDouble() / w.deadline
        if (ratio >= 2.0 || late >= .60) return change(now, SapeQuality.ESSENTIAL)
        bad = if (ratio >= 1.15 || late >= .20) bad + 1 else 0
        good = if (w.count >= 30 && ratio <= .80 && late <= .03 && thermal <= 1) good + 1 else 0
        if (bad >= 2) return change(now, SapeQuality.entries[(quality.ordinal - 1).coerceAtLeast(0)])
        // Never oscillate rapidly after a thermal or frame-time downgrade.
        if (good >= 6 && (lastChange?.let { now - it >= 15_000_000_000L } ?: true)) {
            return change(now, SapeQuality.entries[(quality.ordinal + 1).coerceAtMost(SapeQuality.entries.lastIndex)])
        }
        return quality
    }
    private fun change(now: Long, next: SapeQuality): SapeQuality {
        if (quality != next) { quality = next; lastChange = now }
        resetEvidence(); return quality
    }
}
