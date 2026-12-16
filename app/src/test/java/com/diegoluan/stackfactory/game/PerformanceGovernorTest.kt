package com.diegoluan.stackfactory.game

import org.junit.Assert.assertEquals
import org.junit.Test

class PerformanceGovernorTest {
    private val good = SapeWindow(120, 4, 8, 0, 16, 0, 2_000_000_000L, 120)
    @Test fun slowDeviceReducesImmediately() {
        val g = PerformanceGovernor()
        assertEquals(SapeQuality.ESSENTIAL, g.update(0,good.copy(count=4,p95=100,late=4),0))
    }
    @Test fun thermalEmergencyOverridesInvalidSample() {
        val g = PerformanceGovernor(SapeQuality.FULL)
        assertEquals(SapeQuality.ESSENTIAL,g.update(0,good.copy(lost=9),3))
    }
    @Test fun noPromotionFromLostFrames() {
        val g = PerformanceGovernor(SapeQuality.ESSENTIAL)
        repeat(20) { g.update(it*2_000_000_000L,good.copy(lost=1),0) }
        assertEquals(SapeQuality.ESSENTIAL,g.quality)
    }
    @Test fun sustainedHeadroomPromotesOneLevel() {
        val g = PerformanceGovernor(SapeQuality.ESSENTIAL)
        repeat(5) { g.update(it*2_000_000_000L,good,0) }
        assertEquals(SapeQuality.ESSENTIAL,g.quality)
        assertEquals(SapeQuality.BALANCED,g.update(10_000_000_000L,good,0))
        repeat(6) { g.update(12_000_000_000L+it*2_000_000_000L,good,0) }
        assertEquals(SapeQuality.BALANCED,g.quality)
        assertEquals(SapeQuality.FULL,g.update(26_000_000_000L,good,0))
    }
    @Test fun modestPressureNeedsTwoWindows() {
        val g = PerformanceGovernor(SapeQuality.FULL)
        val bad=good.copy(p95=20,late=25)
        assertEquals(SapeQuality.FULL,g.update(0,bad,0))
        assertEquals(SapeQuality.BALANCED,g.update(2_000_000_000L,bad,0))
    }
    @Test fun restartKeepsQualityButClearsEvidence() {
        val g=PerformanceGovernor(SapeQuality.ESSENTIAL)
        repeat(5) { g.update(it*2_000_000_000L,good,0) }
        g.resetEvidence()
        assertEquals(SapeQuality.ESSENTIAL,g.update(10_000_000_000L,good,0))
    }
    @Test fun thermalRecoveryRequiresCooldown() {
        val g=PerformanceGovernor(SapeQuality.FULL)
        g.update(0,good,3)
        repeat(7) { g.update((it+1)*2_000_000_000L,good,0) }
        assertEquals(SapeQuality.ESSENTIAL,g.quality)
        assertEquals(SapeQuality.BALANCED,g.update(16_000_000_000L,good,0))
    }
}
