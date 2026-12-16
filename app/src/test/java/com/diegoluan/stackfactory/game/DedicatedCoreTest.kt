package com.diegoluan.stackfactory.game
import org.junit.Assert.*
import org.junit.Test

class DedicatedCoreTest {
    private fun scene(epoch:Int=1, width:Int=1000)=BoardScene(epoch,width,1400,listOf(RasterBlock(0f,180f)),0f,50f,180f,250f,24f,12f,1f,4f)
    @Test fun pixelBudgetNeverChangesLogicalGeometry() {
        for(w in listOf(1,180,720,1080,1440,2160,5000)) for(h in listOf(1,500,1400,3000,8000)) {
            val r=RasterSize.fit(w,h); assertTrue(r.pixels<=320000); assertTrue(r.width<=w && r.height<=h)
        }
        assertEquals(820f,scene().maxX,0f)
    }
    @Test fun collisionUsesLastPostedPoseAndRejectsDuplicate() {
        val e=RenderExchange(); val t=e.beginSurface(1); e.update(scene(),0f,1f,true,1)
        val a=e.poll(t,-1,1)!!; assertTrue(e.posted(a,1)); val b=e.poll(t,a.revision,16_000_001)!!
        assertEquals(4f,b.x,0f); assertEquals(0f,e.consume(1,180f,1000f)!!.x,0f)
        assertNull(e.consume(1,180f,1000f)); assertFalse(e.posted(b,16_000_001))
        e.update(scene(2),0f,1f,true,16_000_001); assertNull(e.consume(2,180f,1000f))
    }
    @Test fun surfaceAndGeometryGenerationsInvalidateOldFrame() {
        val e=RenderExchange(); val t=e.beginSurface(1); e.update(scene(),0f,1f,true,1); val a=e.poll(t,-1,1)!!
        e.endSurface(t); val n=e.beginSurface(2); assertFalse(e.posted(a,2)); assertNull(e.poll(t,-1,2))
        val b=e.poll(n,-1,2)!!; e.update(scene(width=900),0f,1f,true,2); assertFalse(e.posted(b,2))
    }
    @Test fun pauseDoesNotReplayTimeAndStallIsBounded() {
        val e=RenderExchange(); val t=e.beginSurface(1); val s=scene(); e.update(s,0f,1f,true,1)
        val a=e.poll(t,-1,1)!!; e.posted(a,1); e.update(s,0f,1f,false,2); val p=e.poll(t,a.revision,2)!!; e.posted(p,2)
        assertNull(e.poll(t,p.revision,1_000_000_002)); e.update(s,0f,1f,true,1_000_000_002)
        val r=e.poll(t,p.revision,1_000_000_002)!!; e.posted(r,1_000_000_002)
        assertEquals(0f,r.x,0f); val after=e.poll(t,r.revision,2_000_000_002)!!; assertEquals(12f,after.x,0f)
    }
}
