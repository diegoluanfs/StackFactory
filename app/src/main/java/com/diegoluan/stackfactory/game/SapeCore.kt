package com.diegoluan.stackfactory.game

import kotlin.math.ceil

/** 16 ms legacy quantum; at most 3 steps per presentation. Excess time is measured, not replayed. */
internal class SapeFixedClock {
    private var previous: Long? = null
    private var remainder = 0L
    var droppedNanos = 0L; private set
    var totalTicks = 0L; private set
    var frames = 0L; private set
    fun advance(now: Long): Int {
        require(now >= 0L)
        val last = previous
        if (last == null) { previous = now; return 0 }
        if (now <= last) return 0
        previous = now
        frames++
        val elapsed = now - last
        // Cap before addition to avoid overflow and multi-frame catch-up spirals.
        val accepted = elapsed.coerceAtMost(QUANTUM * MAX_TICKS)
        droppedNanos += elapsed - accepted
        val available = remainder + accepted
        val ticks = (available / QUANTUM).toInt().coerceAtMost(MAX_TICKS)
        remainder = available - ticks * QUANTUM
        totalTicks += ticks
        return ticks
    }
    companion object { const val QUANTUM = 16_000_000L; const val MAX_TICKS = 3 }
}
internal enum class SapeQuality { ESSENTIAL, BALANCED, FULL }
internal data class SapeWindow(val count: Int, val p50: Long, val p95: Long, val late: Int, val deadline: Long,
    val lost: Int, val elapsed: Long, val actualDeadlineCount: Int)

/** Fixed memory; no per-frame allocation. A window ends after 2s or at capacity. */
internal class SapeFrameWindow(private val capacity: Int = 512) {
    init { require(capacity >= 30) }
    private val durations = LongArray(capacity)
    private val deadlines = LongArray(capacity)
    private var n = 0
    private var late = 0
    private var lost = 0
    private var actual = 0
    private var start: Long? = null
    fun reset() { n=0; late=0; lost=0; actual=0; start=null }
    fun add(now: Long, duration: Long, deadline: Long, realDeadline: Boolean, dropped: Int): SapeWindow? {
        if (duration < 0 || deadline <= 0 || dropped < 0) return null
        if (start == null) start = now
        durations[n] = duration; deadlines[n] = deadline; n++
        if (duration >= deadline) late++
        if (realDeadline) actual++
        lost += dropped
        val elapsed = (now - start!!).coerceAtLeast(0)
        if (n < capacity && elapsed < 2_000_000_000L) return null
        durations.sort(0,n); deadlines.sort(0,n)
        val result = SapeWindow(n, durations[ceil(n*.5).toInt()-1], durations[ceil(n*.95).toInt()-1], late,
            deadlines[ceil(n*.5).toInt()-1], lost, elapsed, actual)
        reset(); return result
    }
}

/** Pure hysteresis controller. Only visual quality may change. Incomplete windows cannot promote. */
internal class SapeQualityController {
    var quality = SapeQuality.FULL; private set
    private var bad = 0
    private var good = 0
    private var lastChange: Long? = null
    fun resetEvidence() { bad=0; good=0 }
    fun update(now: Long, w: SapeWindow, thermal: Int): SapeQuality {
        if (thermal >= 4) { // CRITICAL or above: immediately choose essential rendering.
            if (quality != SapeQuality.ESSENTIAL) lastChange=now
            quality=SapeQuality.ESSENTIAL; resetEvidence(); return quality
        }
        if (w.count < 8 || w.elapsed < 1_500_000_000L || w.lost > 0 || w.deadline <= 0) {
            resetEvidence(); return quality
        }
        val stressed = w.p95 > w.deadline * 1.8 || w.late.toDouble()/w.count > .20 || thermal >= 3
        val comfortable = w.count >= 30 && w.p95 <= w.deadline * .90 && w.late.toDouble()/w.count < .05 && thermal in 0..1
        bad = if (stressed) bad+1 else 0
        good = if (comfortable) good+1 else 0
        if (lastChange?.let { now-it < 10_000_000_000L } == true) return quality
        val next = when {
            bad >= 2 -> SapeQuality.entries[(quality.ordinal-1).coerceAtLeast(0)]
            good >= 8 -> SapeQuality.entries[(quality.ordinal+1).coerceAtMost(SapeQuality.entries.lastIndex)]
            else -> quality
        }
        if (next != quality) { quality=next; lastChange=now; resetEvidence() }
        return quality
    }
}
