package com.diegoluan.stackfactory.avatar

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class QuaterniusMeshTest {
    private fun part(color: Int, depth: Float): QuaterniusPart = QuaterniusPart(floatArrayOf(-.8f,.5f,depth,.8f,.5f,depth,0f,2f,depth),intArrayOf(color))
    private fun encoded(x: Float = 0f, trailing: Boolean = false): ByteArray = ByteArrayOutputStream().also { stream ->
        DataOutputStream(stream).use { out ->
            out.writeInt(0x53465131);out.writeInt(1);out.writeInt(0xff112233.toInt());repeat(9){out.writeFloat(x)}
            if(trailing)out.writeByte(0)
        }
    }.toByteArray()
    @Test fun strictBinaryValidation() {
        assertEquals(1,QuaterniusMesh.read(ByteArrayInputStream(encoded())).colors.size)
        listOf(encoded(Float.NaN),encoded(7f),encoded(trailing=true),encoded().copyOf(10),byteArrayOf(0,1,2,3,0,0,0,1)).forEach {
            assertTrue(runCatching { QuaterniusMesh.read(ByteArrayInputStream(it)) }.isFailure)
        }
    }
    @Test fun stablePathsAndScenes() {
        val base=AvatarSlot.entries.associateWith(AvatarCatalog::default)
        assertEquals(listOf("quaternius/a_head_0.sfq","quaternius/a_top_0.sfq","quaternius/a_legs_0.sfq","quaternius/a_boots_0.sfq"),QuaterniusMesh.assetPaths(base))
        assertTrue(QuaterniusMesh.assetPaths(base+(AvatarSlot.BODY to AvatarCatalog.find("body_b")!!)).all { it.startsWith("quaternius/b_") })
        assertEquals("quaternius/scene_forest.png",QuaterniusMesh.scenePath(AvatarCatalog.find("scene_forest")!!))
        assertNull(QuaterniusMesh.scenePath(base.getValue(AvatarSlot.SCENE)))
    }
    @Test fun rasterDepthIndependentOfPartOrder() {
        val red=part(0xffff0000.toInt(),.2f);val blue=part(0xff0000ff.toInt(),-.2f)
        val empty=QuaterniusPart(FloatArray(0),IntArray(0));val bg=IntArray(320*320){0xff112233.toInt()}
        val a=QuaterniusMesh.render(listOf(red,blue,empty,empty),0f,0L,bg)
        val b=QuaterniusMesh.render(listOf(blue,red,empty,empty),0f,0L,bg)
        assertArrayEquals(a,b);assertTrue(a.any{ (it and 0x00ff0000) > 0 && (it and 255)==0 });assertEquals(0xff112233.toInt(),a[0]);assertEquals(0xff112233.toInt(),bg[160*320+160])
        assertArrayEquals(a,QuaterniusMesh.render(listOf(red,blue,empty,empty),360f,0L,bg))
    }
    @Test fun cancellationIsPropagated() {
        val p=part(0xff112233.toInt(),0f)
        assertTrue(runCatching { QuaterniusMesh.render(List(4){p},0f,0L,checkCancelled={error("stop")}) }.isFailure)
    }
}
