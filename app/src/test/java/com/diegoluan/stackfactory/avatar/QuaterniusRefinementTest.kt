package com.diegoluan.stackfactory.avatar

import org.junit.Assert.*
import org.junit.Test

class QuaterniusRefinementTest {
    private val model=List(4){QuaterniusPart(floatArrayOf(-.8f,.5f,.2f,.8f,.5f,.2f,0f,2f,.2f),intArrayOf(0xffaabbcc.toInt()))}
    @Test fun adaptiveResolutionPreservesBackgroundAndDepth() {
        val bg=IntArray(320*320){0xff112233.toInt()};val copy=bg.copyOf()
        for(size in listOf(320,256)) {
            val pixels=QuaterniusMesh.render(model,0f,0L,bg,size=size)
            assertEquals(size*size,pixels.size);assertEquals(bg[0],pixels[0]);assertTrue(pixels.any{it!=bg[0]});assertArrayEquals(copy,bg)
            assertArrayEquals(pixels,QuaterniusMesh.render(model,360f,0L,bg,size=size))
        }
    }
    @Test fun zoomAndCancellationAreBounded() {
        val first=QuaterniusMesh.render(model,25f,0L)
        assertFalse(first.contentEquals(QuaterniusMesh.render(model,25f,0L,zoom=1.35f)))
        for(z in listOf(Float.NaN,.99f,1.36f))assertTrue(runCatching{QuaterniusMesh.render(model,0f,0L,zoom=z)}.isFailure)
        assertTrue(runCatching{QuaterniusMesh.render(model,0f,0L,size=321)}.isFailure)
        assertTrue(runCatching{QuaterniusMesh.render(model,0f,0L,size=256,checkCancelled={error("cancel")})}.isFailure)
    }
    @Test fun thumbnailPathsAreUniqueForExistingCatalog() {
        val paths=AvatarCatalog.items.filter{it.slot==AvatarSlot.BODY}.flatMap{body->AvatarCatalog.items.map{QuaterniusMesh.thumbnailPath(body,it)}}
        assertEquals(64,paths.size);assertEquals(64,paths.toSet().size)
        assertTrue(paths.all{it.matches(Regex("quaternius/thumb_[ab]_[a-z_]+\\.png"))})
    }
}
