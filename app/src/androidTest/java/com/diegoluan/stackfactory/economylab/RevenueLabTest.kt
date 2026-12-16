package com.diegoluan.stackfactory.economylab
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
@RunWith(AndroidJUnit4::class)
class RevenueLabTest {
    private fun policy(now:()->Long={0L})=RevenuePolicy(now,RevenueConfig(true,true,true)).apply{consent=true;resumed=true;focused=true;unlocked=true;menuVisible=true;covered=false}
    @Test fun blockedWhenNotVisible(){val p=policy();assertTrue(p.bannerAllowed());p.resumed=false;assertFalse(p.bannerAllowed());assertFalse(p.beginRewarded(true))}
    @Test fun blockedWhenCoveredLockedOrNotConsented(){val p=policy();p.covered=true;assertFalse(p.bannerAllowed());p.covered=false;p.unlocked=false;assertFalse(p.beginRewarded(true));p.unlocked=true;p.consent=false;assertFalse(p.mayLoadRewarded())}
    @Test fun voluntaryAndBounded(){var t=0L;val p=policy{t};assertFalse(p.beginRewarded(false));repeat(3){assertTrue(p.beginRewarded(true));assertFalse(p.bannerAllowed());assertFalse(p.beginRewarded(true));p.finishRewarded();assertFalse(p.beginRewarded(true));t+=120000};assertFalse(p.beginRewarded(true))}
    @Test fun configOffByDefault(){val p=policy();p.config=RevenueConfig();assertFalse(p.bannerAllowed());assertFalse(p.beginRewarded(true))}
}
