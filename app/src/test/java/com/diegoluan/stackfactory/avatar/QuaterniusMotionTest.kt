package com.diegoluan.stackfactory.avatar

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.GZIPOutputStream

class QuaterniusMotionTest {
    private val base=QuaterniusPart(FloatArray(9),intArrayOf(0xff112233.toInt()))
    private fun encoded(index:Int=0,coordinate:Int=0,count:Int=2,duration:Int=200,trailing:Boolean=false): ByteArray {
        val bytes=ByteArrayOutputStream()
        DataOutputStream(GZIPOutputStream(bytes)).use { out ->
            out.writeInt(0x53464131);out.writeInt(1);out.writeInt(1);out.writeInt(count);out.writeInt(duration)
            repeat(3){out.writeShort(index)};repeat(3){out.writeShort(coordinate)};repeat(3){out.writeShort(4096)}
            if(trailing)out.writeByte(0)
        }
        return bytes.toByteArray()
    }
    @Test fun decodeAndFrameSelection() {
        val motion=QuaterniusMotion.read(encoded().inputStream(),base,QuaterniusClip.IDLE)
        assertEquals(2,motion.frameCount);assertEquals(200,motion.durationMs)
        assertArrayEquals(base.xyz,motion.frame(base,0).xyz,0f)
        assertArrayEquals(FloatArray(9){1f},motion.frame(base,1).xyz,0f)
        assertArrayEquals(base.colors,motion.frame(base,1).colors)
        assertTrue(runCatching { motion.frame(base,2) }.isFailure)
    }
    @Test fun rejectsMalformedAndMismatchedClips() {
        val bad=listOf(encoded(index=1),encoded(coordinate=32767),encoded(coordinate=256),encoded(count=100),encoded(duration=0),encoded(trailing=true),encoded().copyOf(12))
        bad.forEach { assertTrue(runCatching { QuaterniusMotion.read(it.inputStream(),base,QuaterniusClip.IDLE) }.isFailure) }
    }
    @Test fun synchronizedSlotsAndPaths() {
        val motion=QuaterniusMotion.read(encoded().inputStream(),base,QuaterniusClip.IDLE)
        val other=QuaterniusMotion.read(encoded(duration=300).inputStream(),base,QuaterniusClip.IDLE)
        assertTrue(QuaterniusMotion.synchronized(List(4){motion}))
        assertFalse(QuaterniusMotion.synchronized(listOf(motion,motion,motion,other)))
        assertFalse(QuaterniusMotion.synchronized(emptyList()))
        assertEquals("quaternius/a_head_0_wave.sfa",QuaterniusMotion.path("quaternius/a_head_0.sfq",QuaterniusClip.WAVE))
    }
    @Test fun accessoryGeometryPreservesBase() {
        val p=QuaterniusPart(floatArrayOf(-.2f,1f,-.1f,.2f,2f,.1f,0f,1.8f,.2f),intArrayOf(0xff112233.toInt()))
        val original=List(4){p}
        assertSame(original,QuaterniusAccessories.attach(original,AvatarCatalog.default(AvatarSlot.ACCESSORY)))
        AvatarCatalog.items.filter{it.slot==AvatarSlot.ACCESSORY && it.variant!=0}.forEach { item ->
            val parts=QuaterniusAccessories.attach(original,item)
            assertEquals(5,parts.size);assertEquals(original,parts.take(4));assertTrue(parts.last().xyz.all{it.isFinite()});assertTrue(parts.last().colors.isNotEmpty())
        }
    }
}
