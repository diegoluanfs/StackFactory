package com.diegoluan.stackfactory.game
import org.junit.Assert.*
import org.junit.Test
class HybridPolicyTest {
    @Test fun profilesAreBounded() {
        assertEquals(HybridProfile.HARDWARE, HybridProfile.initial(true,false,false))
        assertEquals(HybridProfile.SOFTWARE, HybridProfile.initial(false,false,false))
        assertEquals(HybridProfile.ECONOMY, HybridProfile.initial(true,true,false))
        assertEquals(HybridProfile.LEGACY, HybridProfile.initial(true,false,true))
        assertNull(HybridProfile.MINIMUM.lower()); assertNull(HybridProfile.LEGACY.lower())
        assertEquals(HybridProfile.SOFTWARE, HybridProfile.HARDWARE.lower())
    }
    @Test fun releaseStartsWithBoundedCpuProfile() {
        for (lowRam in listOf(false, true)) for (reference in listOf(false, true)) {
            val initial = HybridProfile.releaseInitial(lowRam, reference)
            assertEquals(if (reference) { if (lowRam) HybridProfile.LEGACY_LOW else HybridProfile.LEGACY }
                else if (lowRam) HybridProfile.MINIMUM else HybridProfile.ECONOMY, initial)
            var profile: HybridProfile? = initial
            val seen = mutableSetOf<HybridProfile>()
            while (profile != null) {
                val current = profile
                assertFalse(current.hardware)
                assertTrue(seen.add(current))
                profile = current.lower()
            }
        }
    }
    @Test fun pressureRequiresTwoWindowsAndIgnoresPause() {
        val p=HybridPressure(); var now=0L; assertFalse(p.observe(true,now))
        repeat(63) { now+=50_000_000; assertFalse(p.observe(true,now)) }
        now+=50_000_000; assertTrue(p.observe(true,now))
        assertFalse(p.observe(false,now)); now+=10_000_000_000; assertFalse(p.observe(true,now))
        repeat(128) { now+=16_000_000; assertFalse(p.observe(true,now)) }
    }
    @Test fun resizeDoesNotReopenConsumedTap() {
        val e=RenderExchange(); val s=BoardScene(1,400,600,emptyList(),0f,50f,100f,200f,24f,12f,1f,4f)
        val t=e.beginSurface(1); e.update(s,40f,1f,true,1); val a=e.poll(t,-1,1)!!
        assertTrue(e.posted(a,1)); assertNotNull(e.consume(1,100f,400f)); e.endSurface(t)
        val n=e.beginSurface(2); assertNull(e.poll(n,-1,2)); assertNull(e.consume(1,100f,400f))
        e.update(s.copy(epoch=2),0f,1f,true,3); assertNotNull(e.poll(n,-1,3))
    }
}
