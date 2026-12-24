package com.diegoluan.stackfactory.game

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import android.os.SystemClock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class DedicatedSurfaceTest {
    @get:Rule val rule=createComposeRule()
    private fun colorSamples(predicate: (Int,Int,Int) -> Boolean): Int {
        val screenshot = checkNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        try {
            var count=0
            for(y in 0 until screenshot.height step 8) for(x in 0 until screenshot.width step 8) {
                val c=screenshot.getPixel(x,y)
                if(predicate(android.graphics.Color.red(c),android.graphics.Color.green(c),android.graphics.Color.blue(c))) count++
            }
            return count
        } finally { screenshot.recycle() }
    }
    @Test fun detachNeverWaitsForRasterWorker() {
        val exchange=RenderExchange()
        val mounted=mutableStateOf(true)
        val entered=CountDownLatch(1)
        val allowWorkerExit=CountDownLatch(1)
        val workerExited=CountDownLatch(1)
        val released=AtomicBoolean(false)
        val failed=AtomicBoolean(false)
        val failureBeforeWorkerExit=AtomicBoolean(false)
        rule.setContent {
            Box(Modifier.size(240.dp,260.dp)) {
                if (mounted.value) AndroidView(
                    factory={ context ->
                        DedicatedBoardView(context,exchange,HybridProfile.ECONOMY,rasterFactory={ size ->
                            entered.countDown()
                            // Model a driver/worker call that does not honor Thread.interrupt().
                            // Always bound the test fault so a regression cannot hang forever.
                            val deadline=SystemClock.elapsedRealtime()+12_000L
                            try {
                                while(allowWorkerExit.count>0L) {
                                    val remaining=deadline-SystemClock.elapsedRealtime()
                                    if(remaining<=0L) break
                                    try { allowWorkerExit.await(remaining,TimeUnit.MILLISECONDS) }
                                    catch (_: InterruptedException) { /* deliberately non-cooperative */ }
                                }
                                BoardRaster(size.width,size.height,shared=true)
                            } finally { workerExited.countDown() }
                        }) { failed.set(true) }.apply {
                            publishScene={ w,h ->
                                exchange.update(BoardScene(1,w,h,listOf(RasterBlock(0f,80f)),
                                    0f,40f,80f,120f,20f,10f,1f,4f),0f,1f,true,System.nanoTime())
                            }
                        }
                    },
                    modifier=Modifier.fillMaxSize(),
                    onReset=null,
                    onRelease={ view ->
                        view.release()
                        failureBeforeWorkerExit.set(workerExited.count==0L)
                        released.set(true)
                    },
                    update={}
                ) else Box(Modifier.fillMaxSize().background(Color.Magenta).testTag("replacement"))
            }
        }
        try {
            assertTrue("Raster worker must be inside the controlled wait",entered.await(5,TimeUnit.SECONDS))
            rule.runOnIdle { mounted.value=false }
            rule.waitUntil(timeoutMillis=5000) { released.get() }
            rule.onNodeWithTag("replacement").assertIsDisplayed()
            assertFalse("UI release must not wait for a blocked worker",failureBeforeWorkerExit.get())
            assertEquals("Worker must remain blocked until explicitly released",1L,workerExited.count)
            assertFalse(failed.get())
            assertNull(exchange.lastPosition(1))
        } finally {
            allowWorkerExit.countDown()
        }
        assertTrue("Worker exits its fault injection",workerExited.await(5,TimeUnit.SECONDS))
        assertNull("Retired worker must not post an obsolete frame",exchange.lastPosition(1))
    }

    @Test fun repeatedDetachAndRemountRejectsRetiredFrames() {
        val ex=RenderExchange()
        val mounted=mutableStateOf(true)
        val epoch=mutableStateOf(1)
        val failed=AtomicBoolean(false)
        rule.setContent {
            Box(Modifier.size(240.dp,260.dp)) {
                if(mounted.value) DedicatedBoard(ex,epoch.value,listOf(TowerBlock(0f,80f)),
                    0f,40f,80f,{0f},{1f},4f,120f,20f,10f,1f,true,{}, {failed.set(true)},
                    Modifier.fillMaxSize())
                else Box(Modifier.fillMaxSize().background(Color.Magenta).testTag("replacement"))
            }
        }
        for(i in 1..12) {
            rule.waitUntil(timeoutMillis=5000) { ex.confirmedPosition(i,true)!=null || failed.get() }
            assertFalse(failed.get())
            rule.runOnIdle { mounted.value=false }
            rule.onNodeWithTag("replacement").assertIsDisplayed()
            assertNull("Old generation must be retired",ex.lastPosition(i))
            rule.runOnIdle { epoch.value=i+1; mounted.value=true }
        }
        rule.waitUntil(timeoutMillis=5000) { ex.confirmedPosition(13,true)!=null || failed.get() }
        assertFalse(failed.get())
    }

    @Test fun actualSurfaceMovesPausesAndReceivesPhysicalTap() = verifySurface(true)
    @Test fun hybridSurfaceMovesPausesAndReceivesPhysicalTap() = verifySurface(false)
    private fun verifySurface(reference95: Boolean) {
        val ex=RenderExchange(); val active=mutableStateOf(true); val epoch=mutableStateOf(1)
        val failed=AtomicBoolean(false); val w=AtomicReference(0f); val consumed=AtomicBoolean(false)
        rule.setContent {
            Box(Modifier.size(240.dp,260.dp).testTag("dedicated-test-board").clickable {
                if(ex.consume(epoch.value,80f,w.get())!=null) { consumed.set(true); epoch.value++ }
            }) {
                DedicatedBoard(ex,epoch.value,listOf(TowerBlock(0f,80f)),0f,40f,80f,{0f},{1f},4f,
                    120f,20f,10f,1f,active.value,{ w.set(it) },{failed.set(true)},Modifier.fillMaxSize(),reference95=reference95)
                if(!active.value) Box(Modifier.fillMaxSize().background(Color.Magenta))
            }
        }
        rule.waitUntil(timeoutMillis=8000) { ex.lastPosition(1)?.x?.let { it>0f }==true || failed.get() }
        assertFalse(failed.get()); assertTrue(w.get()>80f)
        Thread.sleep(250)
        assertTrue("Board pixels must be visible on screen", colorSamples { r,g,b -> r<100 && g>150 && b>100 }>4)
        rule.runOnIdle { active.value=false }
        // Compose idleness alone does not wait for the independent raster worker.
        // Require a newly submitted paused frame, not a stale moving frame.
        rule.waitUntil(timeoutMillis=8000) { ex.confirmedPosition(1, false)!=null || failed.get() }
        assertFalse(failed.get())
        val paused=checkNotNull(ex.confirmedPosition(1, false))
        repeat(10) {
            Thread.sleep(50)
            assertEquals("Position changed after pause acknowledgement",paused,ex.confirmedPosition(1, false))
            assertEquals(paused,ex.lastPosition(1))
        }
        assertTrue("Compose overlay must cover the board",colorSamples { r,g,b -> r>200 && g<50 && b>200 }>20)
        assertEquals(paused,ex.confirmedPosition(1, false))
        rule.runOnIdle { active.value=true }
        rule.waitUntil(timeoutMillis=8000) {
            val running=ex.confirmedPosition(1, true)
            (running!=null && running!=paused) || failed.get()
        }
        assertFalse(failed.get())
        rule.onNodeWithTag("dedicated-test-board").performTouchInput { click(center) }
        rule.waitUntil(timeoutMillis=5000) { consumed.get() && ex.lastPosition(2)!=null }
        assertFalse(failed.get())
    }
}
