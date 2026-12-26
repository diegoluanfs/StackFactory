package com.diegoluan.stackfactory.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MilestoneTapPolicyTest {
    // Geometry recorded by the failed instrumentation at score 7.
    private val sample = MilestoneFrame(
        score = 7, epoch = 7, lives = 3, shield = 0, finished = false,
        skill = false, active = true, dedicated = true,
        left = 13.755001f, width = 465.8028f, targetLeft = 262.60498f,
        targetWidth = 465.8028f, boardWidth = 996f, step = 6.8775005f
    )

    @Test fun exactPlacementRemainsPreferred() {
        val aligned = sample.copy(left = sample.targetLeft + sample.step * 0.5f)
        assertTrue(MilestoneTapPolicy.accepts(aligned, 0))
        assertFalse(MilestoneTapPolicy.accepts(sample, 0))
    }

    @Test fun skippedSubmittedFramesHaveAnAdaptiveWindow() {
        // Synthetic four-tick gap around target; neither actual position is
        // accepted by the original half-step window. No interpolated pose.
        val left = sample.copy(left = sample.step * 36f)
        val right = sample.copy(left = sample.step * 40f)
        assertFalse(MilestoneTapPolicy.accepts(left, 0))
        assertFalse(MilestoneTapPolicy.accepts(right, 0))
        assertTrue(MilestoneTapPolicy.accepts(right, 4_500))
        assertTrue(MilestoneTapPolicy.accepts(left, 7_500))
    }

    @Test fun toleranceIsBoundedWhenTheTowerGetsNarrow() {
        val narrow = sample.copy(left = 110f, width = 40f, targetLeft = 100f, targetWidth = 40f)
        assertEquals(4f, MilestoneTapPolicy.tolerance(narrow, 20_000), 0.001f)
        assertFalse(MilestoneTapPolicy.accepts(narrow, 20_000))
        assertTrue(MilestoneTapPolicy.accepts(narrow.copy(left = 103f), 20_000))
    }

    @Test fun noClickWhenUnavailableOrMissingOverlap() {
        assertFalse(MilestoneTapPolicy.accepts(sample.copy(left = sample.targetLeft, active = false), 20_000))
        assertFalse(MilestoneTapPolicy.accepts(sample.copy(width = 0f), 20_000))
        assertFalse(MilestoneTapPolicy.accepts(sample.copy(width = 10f, targetWidth = 10f, left = 0f), 20_000))
    }

    @Test fun choosesOnlyReachablePositionsAndRequiresRealOverlap() {
        // A target slightly outside the board can be approached at the real edge.
        val atEdge = sample.copy(left = 0f, targetLeft = -2f)
        assertEquals(0f, MilestoneTapPolicy.distance(atEdge), 0.001f)
        assertTrue(MilestoneTapPolicy.accepts(atEdge, 0))
        // Clamping a target far outside the board must not accept a zero-overlap placement.
        assertFalse(MilestoneTapPolicy.accepts(atEdge.copy(targetLeft = -sample.width), 20_000))
    }
}
