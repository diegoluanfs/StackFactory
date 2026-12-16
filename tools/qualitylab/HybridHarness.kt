package com.diegoluan.stackfactory.game

import kotlin.random.Random

fun main() {
    val base=CoreHarness.run()
    var checks=0
    fun verify(ok:Boolean) { check(ok) { "HYBRID check ${checks+1} failed" }; checks++ }
    verify(HybridProfile.initial(true,false,false)==HybridProfile.HARDWARE)
    verify(HybridProfile.initial(false,false,false)==HybridProfile.SOFTWARE)
    verify(HybridProfile.initial(true,true,false)==HybridProfile.ECONOMY)
    verify(HybridProfile.initial(true,true,true)==HybridProfile.LEGACY_LOW)
    verify(HybridProfile.initial(true,false,true)==HybridProfile.LEGACY)
    for (lowRam in listOf(false,true)) for (reference in listOf(false,true)) {
        var safe:HybridProfile?=HybridProfile.releaseInitial(lowRam,reference)
        verify(safe == if(reference) { if(lowRam) HybridProfile.LEGACY_LOW else HybridProfile.LEGACY }
            else if(lowRam) HybridProfile.MINIMUM else HybridProfile.ECONOMY)
        val chain=mutableSetOf<HybridProfile>()
        while(safe!=null) { val current=safe; verify(!current.hardware); verify(chain.add(current)); safe=current.lower() }
    }
    var stage:HybridProfile?=HybridProfile.HARDWARE; val seen=mutableSetOf<HybridProfile>()
    while(stage!=null) { verify(seen.add(stage)); val next=stage.lower(); if(next!=null) verify(next.pixels<=stage.pixels); stage=next }
    verify(seen.size==4)
    val random=Random(97)
    repeat(10000) {
        val p=HybridProfile.entries[random.nextInt(HybridProfile.entries.size)]
        val w=random.nextInt(1,5000);val h=random.nextInt(1,8000)
        val size=RasterSize.fit(w,h,p.pixels)
        verify(size.pixels<=p.pixels && size.width in 1..w && size.height in 1..h)
        if(w.toLong()*h<=p.pixels) verify(size==RasterSize(w,h))
    }
    // Slow intervals require 64 samples; inactive period never triggers adaptation.
    val press=HybridPressure();var now=0L;verify(!press.observe(true,now))
    repeat(63){now+=50_000_000;verify(!press.observe(true,now))}; now+=50_000_000;verify(press.observe(true,now))
    verify(!press.observe(false,now));now+=10_000_000_000L;verify(!press.observe(true,now))
    repeat(128){now+=16_000_000;verify(!press.observe(true,now))}
    // A healthy window resets one preceding slow window.
    val intermittent=HybridPressure();now=0;intermittent.observe(true,now)
    repeat(32){now+=45_000_000;verify(!intermittent.observe(true,now))}
    repeat(32){now+=16_000_000;verify(!intermittent.observe(true,now))}
    repeat(63){now+=45_000_000;verify(!intermittent.observe(true,now))}
    now+=45_000_000;verify(intermittent.observe(true,now))
    val s=BoardScene(1,400,600,emptyList(),0f,50f,100f,200f,24f,12f,1f,4f)
    val e=RenderExchange();val t=e.beginSurface(1);e.update(s,40f,1f,true,1)
    val first=e.poll(t,-1,1)!!;verify(e.posted(first,1));val pending=e.poll(t,first.revision,16_000_001)!!;verify(pending.x==44f)
    e.endSurface(t);val n=e.beginSurface(17_000_000);val resumed=e.poll(n,-1,17_000_000)!!;verify(resumed.x==40f);verify(!e.posted(pending,17_000_000));verify(e.posted(resumed,17_000_000));verify(e.consume(1,100f,400f)?.x==40f)
    e.endSurface(n);val next=e.beginSurface(18_000_000);verify(e.poll(next,-1,18_000_000)==null);verify(e.consume(1,100f,400f)==null)
    e.update(s.copy(epoch=2),0f,1f,true,18_000_001);val fresh=e.poll(next,-1,18_000_001)!!;verify(fresh.x==0f);verify(e.posted(fresh,18_000_001));verify(e.consume(2,100f,400f)!=null)
    println("HYBRID_CORE_OK checks=$checks combined=${base+checks}")
}
