package com.diegoluan.stackfactory.game

import kotlin.random.Random
import kotlin.concurrent.thread
import java.util.concurrent.atomic.AtomicBoolean

internal object CoreHarness {
    private var checks=0
    private fun verify(ok:Boolean) { check(ok) { "check ${checks+1} failed" }; checks++ }
    private fun scene(epoch:Int=1, w:Int=1000, h:Int=1400, block:Float=180f, step:Float=4f)=
        BoardScene(epoch,w,h,listOf(RasterBlock(0f,180f)),0f,50f,block,250f,24f,12f,1f,step)
    fun run(): Int {
        val random=Random(95)
        repeat(10_000) {
            val w=random.nextInt(1,5000); val h=random.nextInt(1,8000)
            val budget=if(it%2==0) RasterSize.NORMAL_PIXELS else RasterSize.LOW_RAM_PIXELS
            val size=RasterSize.fit(w,h,budget)
            verify(size.width in 1..w && size.height in 1..h && size.pixels<=budget)
            if(w.toLong()*h<=budget) verify(size==RasterSize(w,h))
        }
        verify(RasterSize.fit(1000,1400).pixels<=320000)
        val ex=RenderExchange(); var time=1_000_000L; val ns=16_000_000L
        val token=ex.beginSurface(time); ex.update(scene(),0f,1f,true,time)
        var r=checkNotNull(ex.poll(token,-1,time)); verify(r.x==0f); verify(ex.posted(r,time)); verify(ex.poll(token,r.revision,time)==null)
        var x=0f; var dir=1f
        repeat(2000) {
            time+=ns; x=advanceMovingBlockX(x,4f,dir,820f); dir=movingBlockDirectionAt(x,820f,dir)
            r=checkNotNull(ex.poll(token,r.revision,time)); verify(r.x==x && r.direction==dir); verify(ex.posted(r,time))
        }
        // Consume a posted frame, not the simulation that is currently in flight.
        val old=r; time+=ns; r=checkNotNull(ex.poll(token,r.revision,time)); verify(r.x!=old.x)
        verify(ex.consume(0,180f,1000f)==null); verify(ex.consume(1,181f,1000f)==null)
        verify(ex.consume(1,180f,999f)==null); verify(ex.consume(1,180f,1000f)==RenderExchange.Pose(old.x,old.direction))
        verify(ex.consume(1,180f,1000f)==null); verify(!ex.posted(r,time)); verify(ex.poll(token,r.revision,time+10*ns)==null)
        ex.update(scene(2,block=80f),0f,-1f,true,time); val fresh=checkNotNull(ex.poll(token,r.revision,time)); verify(fresh.x==0f && fresh.direction==-1f)
        verify(ex.consume(2,80f,1000f)==null); verify(ex.posted(fresh,time)); verify(!ex.posted(r,time))
        time+=ns; r=checkNotNull(ex.poll(token,fresh.revision,time)); verify(ex.posted(r,time))
        val pose=RenderExchange.Pose(r.x,r.direction)
        ex.update(scene(2,block=80f),0f,-1f,false,time); r=checkNotNull(ex.poll(token,r.revision,time)); verify(r.x==pose.x); verify(ex.posted(r,time)); verify(ex.consume(2,80f,1000f)==null)
        time+=600*ns; verify(ex.poll(token,r.revision,time)==null)
        ex.update(scene(2,block=80f),0f,-1f,true,time); r=checkNotNull(ex.poll(token,r.revision,time)); verify(r.x==pose.x && r.direction==pose.direction)
        verify(ex.posted(r,time)); time+=ns; r=checkNotNull(ex.poll(token,r.revision,time)); verify(r.x==advanceMovingBlockX(pose.x,4f,pose.direction,920f))
        verify(ex.posted(r,time)); val before=r; time+=100*ns; r=checkNotNull(ex.poll(token,r.revision,time)); verify(kotlin.math.abs(r.x-before.x)<=12f)
        verify(ex.stalled(time+4_000_000_000L,4_000_000_000L)); ex.endSurface(token); verify(!ex.posted(r,time)); verify(ex.poll(token,-1,time)==null)
        val token2=ex.beginSurface(time); verify(token2!=token); verify(ex.poll(token,-1,time)==null); val again=checkNotNull(ex.poll(token2,-1,time)); verify(ex.posted(again,time)); verify(!ex.stalled(time+10_000_000_000L,4_000_000_000L))
        ex.update(scene(3,w=180,block=180f),0f,1f,true,time); r=checkNotNull(ex.poll(token2,-1,time)); verify(ex.posted(r,time)); verify(ex.poll(token2,r.revision,time+99*ns)==null)
        // A blocked inactive worker exits on destruction, not a busy spin.
        val done=AtomicBoolean(false); val t=thread(isDaemon=true){ ex.next(token2,r.revision); done.set(true) }
        Thread.sleep(20); verify(!done.get()); ex.endSurface(token2); t.join(1000); verify(done.get())
        // A moving frame is not a pause acknowledgement, even if it has been submitted.
        val p=RenderExchange(); val start=1_000_000L; val ps=scene()
        val pt=p.beginSurface(start); p.update(ps,40f,1f,true,start)
        val a=checkNotNull(p.poll(pt,-1,start)); verify(p.confirmedPosition(1,true)==null)
        verify(p.posted(a,start)); verify(p.confirmedPosition(1,true)==RenderExchange.Pose(40f,1f))
        verify(p.confirmedPosition(1,false)==null); verify(p.confirmedPosition(2,true)==null)
        val late=checkNotNull(p.poll(pt,a.revision,start+ns)); verify(late.x==44f)
        p.update(ps,0f,-1f,false,start+ns)
        verify(p.confirmedPosition(1,true)==null); verify(p.confirmedPosition(1,false)==null)
        verify(!p.posted(late,start+ns)); verify(p.confirmedPosition(1,false)==null)
        val still=checkNotNull(p.poll(pt,late.revision,start+ns)); verify(!still.active && still.x==40f)
        verify(p.posted(still,start+ns)); val stopped=RenderExchange.Pose(40f,1f)
        verify(p.confirmedPosition(1,false)==stopped); verify(p.confirmedPosition(1,true)==null)
        verify(p.consume(1,180f,1000f)==null)
        verify(p.poll(pt,still.revision,start+1000*ns)==null); verify(p.confirmedPosition(1,false)==stopped)
        p.endSurface(pt); verify(p.confirmedPosition(1,false)==null)
        val pt2=p.beginSurface(start+1000*ns); verify(p.confirmedPosition(1,false)==null)
        verify(!p.posted(still,start+1000*ns)); val still2=checkNotNull(p.poll(pt2,-1,start+1000*ns))
        verify(!still2.active && still2.x==40f); verify(p.posted(still2,start+1000*ns))
        verify(p.confirmedPosition(1,false)==stopped)
        p.update(ps,0f,1f,true,start+1000*ns); verify(p.confirmedPosition(1,false)==null)
        verify(p.confirmedPosition(1,true)==null); verify(!p.posted(still2,start+1000*ns))
        val restart=checkNotNull(p.poll(pt2,still2.revision,start+1000*ns)); verify(restart.active && restart.x==40f)
        verify(p.posted(restart,start+1000*ns)); verify(p.confirmedPosition(1,true)==stopped)
        val moved=checkNotNull(p.poll(pt2,restart.revision,start+1001*ns)); verify(moved.x==44f)
        verify(p.posted(moved,start+1001*ns)); verify(p.confirmedPosition(1,true)==RenderExchange.Pose(44f,1f))
        verify(p.consume(1,180f,1000f)!=null); verify(p.confirmedPosition(1,true)==null)
        println("DEDICATED_CORE_OK checks=$checks"); return checks
    }
}
fun main(){ CoreHarness.run() }
