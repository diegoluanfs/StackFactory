package com.diegoluan.stackfactory.avatar

import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.os.Debug
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuaterniusAssetTest {
    @get:Rule val compose = createComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val assets = inst.targetContext.assets
    private fun defaults() = AvatarSlot.entries.associateWith(AvatarCatalog::default)
    private fun waitImage(yaw: Int) {
        compose.waitUntil(15_000) {
            compose.onAllNodesWithContentDescription("Quaternius 3D, rotação $yaw graus").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("avatar_quaternius_error").assertDoesNotExist()
    }
    @Test fun packagedAssetsRenderBothBodiesAndScenes() {
        val files = assets.list("quaternius")!!.filter { it.endsWith(".sfq") }
        assertEquals(40,files.size)
        val parts=files.associate { "quaternius/$it" to QuaterniusMesh.read(assets.open("quaternius/$it")) }
        val start=SystemClock.elapsedRealtime()
        var renders=0
        for (body in AvatarCatalog.items.filter { it.slot==AvatarSlot.BODY }) {
            for (variant in 0..4) {
                val outfit=defaults()+(AvatarSlot.BODY to body)+QuaterniusMesh.slots.associateWith { slot -> AvatarCatalog.items.first { it.slot==slot && it.variant==variant } }
                val selected=QuaterniusMesh.assetPaths(outfit).map { parts.getValue(it) }
                val first=QuaterniusMesh.render(selected,25f,0xff22364cL)
                val next=QuaterniusMesh.render(selected,115f,0xff22364cL)
                assertTrue(first.toSet().size>20);assertFalse(first.contentEquals(next));renders+=2
            }
        }
        for (scene in listOf("scene_forest","scene_desert")) {
            val path=QuaterniusMesh.scenePath(AvatarCatalog.find(scene)!!)!!
            val bitmap=assets.open(path).use { BitmapFactory.decodeStream(it) }!!
            try { assertEquals(320,bitmap.width);assertEquals(320,bitmap.height) } finally { bitmap.recycle() }
        }
        val elapsed=SystemClock.elapsedRealtime()-start
        inst.sendStatus(2,Bundle().apply { putString("stream","\nSF_QUATERNIUS renders=$renders elapsedMs=$elapsed parts=${files.size}\n") })
    }
    @Test fun optInRotationSceneAndFallback() {
        val state=mutableStateOf(defaults())
        compose.setContent { Column(Modifier.verticalScroll(rememberScrollState())) { AvatarMeshPreview(state.value) } }
        compose.onNodeWithTag("avatar_mesh").assertExists()
        compose.onNodeWithTag("avatar_toggle_quaternius").performScrollTo().performClick()
        waitImage(25)
        compose.onNodeWithTag("avatar_rotate_right").performScrollTo().performClick()
        waitImage(70)
        compose.runOnIdle { state.value=state.value+(AvatarSlot.SCENE to AvatarCatalog.find("scene_forest")!!)+(AvatarSlot.BODY to AvatarCatalog.find("body_b")!!) }
        waitImage(70)
        compose.onNodeWithTag("avatar_toggle_quaternius").performScrollTo().performClick()
        compose.onNodeWithTag("avatar_mesh").assertExists()
        compose.onNodeWithTag("avatar_toggle_renderer").performScrollTo().performClick()
        compose.onNodeWithTag("avatar_vector").assertExists()
    }
    @Test fun packagedMotionAndAccessoriesRender() {
        val pssBefore=Debug.getPss();val start=SystemClock.elapsedRealtime();var rendered=0;var accessoryViews=0
        assertEquals(80,assets.list("quaternius")!!.count{it.endsWith(".sfa")})
        for(body in AvatarCatalog.items.filter { it.slot==AvatarSlot.BODY }) {
            for(variant in 0..4) {
                val outfit=defaults()+(AvatarSlot.BODY to body)+QuaterniusMesh.slots.associateWith { slot -> AvatarCatalog.items.first { it.slot==slot && it.variant==variant } }
                val paths=QuaterniusMesh.assetPaths(outfit);val base=paths.map{QuaterniusMesh.read(assets.open(it))}
                for(clip in QuaterniusClip.entries) {
                    val motions=paths.mapIndexed { i,path -> QuaterniusMotion.read(assets.open(QuaterniusMotion.path(path,clip)),base[i],clip) }
                    assertTrue(QuaterniusMotion.synchronized(motions))
                    val first=QuaterniusMesh.render(motions.mapIndexed{i,m->m.frame(base[i],0)},25f,0xff22364cL)
                    val mid=QuaterniusMesh.render(motions.mapIndexed{i,m->m.frame(base[i],m.frameCount/2)},25f,0xff22364cL)
                    assertFalse(first.contentEquals(mid));rendered+=2
                }
                for(acc in AvatarCatalog.items.filter { it.slot==AvatarSlot.ACCESSORY && it.variant!=0 }) {
                    val parts=QuaterniusAccessories.attach(base,acc);assertEquals(5,parts.size)
                    val angle=if(acc.variant==2)180f else 0f
                    val image=QuaterniusMesh.render(parts,angle,0xff22364cL)
                    assertFalse(image.contentEquals(QuaterniusMesh.render(base,angle,0xff22364cL)));accessoryViews++
                }
            }
        }
        inst.sendStatus(2,Bundle().apply { putString("stream","\nSF_MOTION renders=$rendered accessories=$accessoryViews elapsedMs=${SystemClock.elapsedRealtime()-start} pssBeforeKiB=$pssBefore pssAfterKiB=${Debug.getPss()}\n") })
    }
    @Test fun playWaveThenReturnToStaticAndFallback() {
        compose.setContent { Column(Modifier.verticalScroll(rememberScrollState())) { AvatarMeshPreview(defaults()) } }
        compose.onNodeWithTag("avatar_toggle_quaternius").performScrollTo().performClick()
        waitImage(25)
        compose.onNodeWithTag("quaternius_wave").performScrollTo().assertIsEnabled().performClick()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("quaternius_motion_done").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("quaternius_motion_error").assertDoesNotExist()
        compose.onNodeWithTag("quaternius_playing").assertDoesNotExist()
        compose.onNodeWithTag("quaternius_idle").performScrollTo().performClick()
        // Switching the renderer disposes the preview and its animation effect.
        compose.onNodeWithTag("avatar_toggle_quaternius").performScrollTo().performClick()
        compose.onNodeWithTag("avatar_mesh").assertExists()
        compose.onNodeWithTag("quaternius_playing").assertDoesNotExist()
    }
    @Test fun animationControlsRequireResumedLifecycle() {
        val owner=object:LifecycleOwner {
            override val lifecycle=LifecycleRegistry(this)
        }
        inst.runOnMainSync { owner.lifecycle.currentState=Lifecycle.State.RESUMED }
        try {
            compose.setContent {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    Column(Modifier.verticalScroll(rememberScrollState())) { AvatarMeshPreview(defaults()) }
                }
            }
            compose.onNodeWithTag("avatar_toggle_quaternius").performScrollTo().performClick()
            waitImage(25)
            compose.onNodeWithTag("quaternius_idle").performScrollTo().assertIsEnabled()
            compose.runOnIdle { owner.lifecycle.currentState=Lifecycle.State.STARTED }
            compose.onNodeWithTag("quaternius_idle").assertIsNotEnabled()
            compose.onNodeWithTag("quaternius_wave").assertIsNotEnabled()
            compose.runOnIdle { owner.lifecycle.currentState=Lifecycle.State.RESUMED }
            compose.onNodeWithTag("quaternius_wave").assertIsEnabled()
        } finally { inst.runOnMainSync { owner.lifecycle.currentState=Lifecycle.State.DESTROYED } }
    }
    @Test fun zoomAndHorizontalGestureKeepPreviewAvailable() {
        compose.setContent { Column(Modifier.verticalScroll(rememberScrollState())) { AvatarMeshPreview(defaults()) } }
        compose.onNodeWithTag("avatar_toggle_quaternius").performScrollTo().performClick()
        waitImage(25)
        compose.onNodeWithTag("quaternius_zoom").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(1.35f) }
        compose.waitUntil(15_000) {
            compose.onAllNodesWithTag("avatar_quaternius_image").fetchSemanticsNodes().any {
                it.config.getOrElse(SemanticsProperties.StateDescription) { "" } == "Zoom 135%"
            }
        }
        compose.onNodeWithTag("quaternius_zoom_reset").performScrollTo().performClick()
        compose.waitUntil(15_000) {
            compose.onAllNodesWithTag("avatar_quaternius_image").fetchSemanticsNodes().any {
                it.config.getOrElse(SemanticsProperties.StateDescription) { "" } == "Zoom 100%"
            }
        }
        compose.onNodeWithTag("avatar_quaternius").performScrollTo().performTouchInput { swipeLeft() }
        compose.waitUntil(15_000) {
            compose.onAllNodesWithTag("avatar_quaternius_image").fetchSemanticsNodes().any {
                it.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList<String>() }.any { desc -> desc.startsWith("Quaternius 3D, rotação ") && desc != "Quaternius 3D, rotação 25 graus" }
            }
        }
        compose.onNodeWithTag("avatar_rotate_reset").performScrollTo().performClick()
        waitImage(25)
        compose.onNodeWithTag("avatar_quaternius_error").assertDoesNotExist()
    }
    @Test fun catalogThumbnailsCoverBothBodiesAndLoadInCompose() {
        val bodies=AvatarCatalog.items.filter{it.slot==AvatarSlot.BODY}
        val names=assets.list("quaternius")!!.filter{it.startsWith("thumb_")&&it.endsWith(".png")}.toSet()
        val expected=bodies.flatMap { body -> AvatarCatalog.items.map { item -> QuaterniusMesh.thumbnailPath(body,item).substringAfterLast('/') } }.toSet()
        assertEquals(64,expected.size);assertEquals(expected,names)
        for(name in names) {
            val bitmap=assets.open("quaternius/$name").use { BitmapFactory.decodeStream(it) }!!
            try { assertEquals(128,bitmap.width);assertEquals(128,bitmap.height) } finally { bitmap.recycle() }
        }
        val body=mutableStateOf(bodies.first())
        val helmet=AvatarCatalog.find("head_helmet")!!
        compose.setContent { QuaterniusThumbnail(body.value,helmet) }
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("avatar_thumbnail_body_a_head_helmet").fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle { body.value=bodies.last() }
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("avatar_thumbnail_body_b_head_helmet").fetchSemanticsNodes().isNotEmpty() }
    }
    @Test fun renderBudgetBenchmarkUsesSameAnimatedFramesAtBothResolutions() {
        val paths=QuaterniusMesh.assetPaths(defaults());val base=paths.map{QuaterniusMesh.read(assets.open(it))}
        val clip=QuaterniusClip.WAVE
        val motions=paths.mapIndexed{i,path->QuaterniusMotion.read(assets.open(QuaterniusMotion.path(path,clip)),base[i],clip)}
        assertTrue(QuaterniusMotion.synchronized(motions))
        val frames=List(12){i->motions.mapIndexed{j,m->m.frame(base[j],i%m.frameCount)}}
        val durations=mutableMapOf(320 to mutableListOf<Long>(),256 to mutableListOf<Long>())
        // Warm both paths, alternate order to reduce warmup bias. Timing excludes pose extraction and bitmap upload.
        for(size in durations.keys) repeat(3){QuaterniusMesh.render(frames[it],25f,0xff22364cL,size=size)}
        for(i in frames.indices)for(size in if(i%2==0)listOf(320,256)else listOf(256,320)) {
            val start=SystemClock.elapsedRealtimeNanos()
            val pixels=QuaterniusMesh.render(frames[i],25f,0xff22364cL,size=size)
            durations.getValue(size).add((SystemClock.elapsedRealtimeNanos()-start)/1000)
            assertEquals(size*size,pixels.size);assertTrue(pixels.toSet().size>20)
        }
        fun percentile(size:Int,p:Double):Long {val values=durations.getValue(size).sorted();return values[(kotlin.math.ceil(values.size*p).toInt()-1).coerceIn(values.indices)]}
        inst.sendStatus(2,Bundle().apply{putString("stream","\nSF_REFINEMENT samples=12 p50_320Us=${percentile(320,.5)} p95_320Us=${percentile(320,.95)} p50_256Us=${percentile(256,.5)} p95_256Us=${percentile(256,.95)}\n")})
    }

}
