package com.diegoluan.stackfactory.game

import org.junit.Assert.*
import org.junit.Test

class PresentationPacerTest {
    @Test fun pressureCoalescesWithoutChangingClockAtCommonRefreshRates() {
        for (hz in listOf(30, 60, 90, 120, 144)) {
            val p = PresentationPacer(); val clock = SapeFixedClock()
            var presented = 0; var last = 0L
            for (i in 0..hz * 10) {
                val now = i * 1_000_000_000L / hz
                if (p.shouldPresent(now, true)) {
                    clock.advance(now); presented++; last = now
                }
            }
            assertTrue("hz=$hz presented=$presented", presented in 280..315)
            assertEquals(last / SapeFixedClock.QUANTUM, clock.totalTicks)
            assertEquals(0L, clock.droppedNanos)
        }
    }
    @Test fun alreadySlowDeviceDoesNotSkipCallbacks() {
        val p = PresentationPacer()
        repeat(120) { assertTrue(p.shouldPresent(it * 75_000_000L, true)) }
    }
    @Test fun normalModeDoesNotCoalesce() {
        val p = PresentationPacer()
        repeat(120) { assertTrue(p.shouldPresent(it * 8_333_333L, false)) }
    }
    @Test fun switchingTierAndDuplicateTimestamps() {
        val p = PresentationPacer()
        assertTrue(p.shouldPresent(0, false))
        assertFalse(p.shouldPresent(16_666_666, true))
        assertTrue(p.shouldPresent(33_333_333, true))
        assertFalse(p.shouldPresent(33_333_333, false))
        assertTrue(p.shouldPresent(50_000_000, false))
    }
    @Test fun longStallStillUsesExistingBoundedClock() {
        val p = PresentationPacer(); val c = SapeFixedClock()
        assertTrue(p.shouldPresent(0, true)); c.advance(0)
        assertTrue(p.shouldPresent(900_000_000, true))
        assertEquals(3, c.advance(900_000_000))
        assertEquals(852_000_000L, c.droppedNanos)
    }
    @Test fun newMovementEpochResetsCadence() {
        val p = PresentationPacer(); p.shouldPresent(10_000_000_000, true)
        assertFalse(p.shouldPresent(10_001_000_000, true))
        assertTrue(PresentationPacer().shouldPresent(10_001_000_000, true))
    }
}
