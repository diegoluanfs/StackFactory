package com.diegoluan.stackfactory.game

import kotlin.math.abs

/**
 * Precision strategy for the instrumented player only (no release implementation).
 * The gameplay clock and geometry are never changed. A slow emulator can submit
 * every second, third or fourth logical position, so a half-step window may
 * contain no observable frame for an entire session.
 */
internal object MilestoneTapPolicy {
    const val ALIGN_TIMEOUT_MS = 24_000L

    fun distance(frame: MilestoneFrame): Float {
        val maxX = (frame.boardWidth - frame.width).coerceAtLeast(0f)
        return abs(frame.left - frame.targetLeft.coerceIn(0f, maxX))
    }

    fun tolerance(frame: MilestoneFrame, elapsedMs: Long): Float {
        val steps = when {
            elapsedMs < 2_000 -> 0.60f
            elapsedMs < 4_500 -> 1.20f
            elapsedMs < 7_500 -> 1.90f
            elapsedMs < 12_000 -> 2.60f
            else -> 3.50f
        }
        // Prefer exact placements; even after repeated missed opportunities
        // never intentionally shave more than 10% of the narrower block.
        val widthLimit = minOf(frame.width, frame.targetWidth) * 0.10f
        return minOf(frame.step * steps + 0.75f, widthLimit)
    }

    fun accepts(frame: MilestoneFrame, elapsedMs: Long): Boolean =
        frame.active && frame.width > 0f && frame.targetWidth > 0f &&
            frame.step > 0f && frame.overlap > 0f &&
            distance(frame) <= tolerance(frame, elapsedMs) &&
            frame.overlap >= minOf(frame.width, frame.targetWidth) * 0.90f
}
