package com.diegoluan.stackfactory.game

import org.junit.Assert.*
import org.junit.Test

class SapeCoreTest {
    @Test fun cadenceIndependentOfRefreshRate() {
        for (hz in listOf(30,60,90,120,144)) {
            val c=SapeFixedClock();c.advance(0)
            for(i in 1..hz*60)c.advance(i*1_000_000_000L/hz)
            assertEquals(3750L,c.totalTicks);assertEquals(0L,c.droppedNanos)
        }
    }
    @Test fun longStallCannotReplayUnboundedTicks() {
        val c=SapeFixedClock();c.advance(0);assertEquals(3,c.advance(1_600_000_000L));assertEquals(1_552_000_000L,c.droppedNanos)
        assertEquals(1,c.advance(1_616_000_000L))
    }
    @Test fun firstAndDuplicateTimestampsDoNotMove() {
        val c=SapeFixedClock();assertEquals(0,c.advance(100));assertEquals(0,c.advance(100));assertEquals(0,c.advance(99));assertEquals(1,c.advance(16_000_100))
    }
    @Test fun realDeadlineEqualityCountsAsLate() {
        val a=SapeFrameWindow(30);var w:SapeWindow?=null
        repeat(30){w=a.add(it.toLong(),10,10,true,0)?:w};assertEquals(30,w!!.late);assertEquals(30,w!!.actualDeadlineCount)
    }
    @Test fun incompleteEvidenceNeverPromotes() {
        val c=SapeQualityController();val w=SapeWindow(120,5,5,0,16,0,2_000_000_000,120)
        assertEquals(SapeQuality.ESSENTIAL,c.update(0,w,4));repeat(20){c.update((it+1)*2_000_000_000L,w.copy(lost=1),0)}
        assertEquals(SapeQuality.ESSENTIAL,c.quality)
    }
    @Test fun hysteresisRequiresConsecutiveBadWindows() {
        val c=SapeQualityController();val w=SapeWindow(120,20,50,60,16,0,2_000_000_000,120)
        assertEquals(SapeQuality.FULL,c.update(0,w,0));assertEquals(SapeQuality.BALANCED,c.update(2_000_000_000,w,0))
    }
}
