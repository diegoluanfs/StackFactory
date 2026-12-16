package com.diegoluan.stackfactory.avatar

import java.io.DataInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.math.abs

internal enum class QuaterniusClip(val suffix: String) { IDLE("idle"), WAVE("wave") }

/** Offline skinning baked at 8 samples/s, with shared vertex trajectories. No runtime GL context. */
internal class QuaterniusMotion private constructor(
    private val indices: IntArray, private val frames: Array<ShortArray>, val durationMs: Int
) {
    val frameCount: Int get() = frames.size
    fun frame(base: QuaterniusPart, index: Int): QuaterniusPart {
        require(base.colors.size * 3 == indices.size && index in frames.indices)
        val vertices=frames[index]; val xyz=FloatArray(indices.size*3)
        for(i in indices.indices) {
            val v=indices[i]*3
            repeat(3) { k -> xyz[i*3+k]=vertices[v+k]/4096f }
        }
        return QuaterniusPart(xyz,base.colors)
    }
    companion object {
        fun path(staticPath: String, clip: QuaterniusClip): String {
            require(staticPath.endsWith(".sfq"))
            return staticPath.removeSuffix(".sfq")+"_${clip.suffix}.sfa"
        }
        fun read(stream: InputStream, base: QuaterniusPart, clip: QuaterniusClip): QuaterniusMotion = stream.use { source ->
            DataInputStream(GZIPInputStream(source).buffered()).use { input ->
                require(input.readInt()==0x53464131) { "Invalid SFA magic" }
                val triangles=input.readInt(); val vertices=input.readInt(); val count=input.readInt(); val duration=input.readInt()
                require(triangles in 1..QuaterniusMesh.MAX_TRIANGLES && triangles==base.colors.size)
                require(vertices in 1..minOf(triangles*3,60_000) && count in 2..32 && duration in 100..4_000)
                require(vertices.toLong()*count*3<=3_000_000L) { "Motion allocation limit" }
                val indices=IntArray(triangles*3) { input.readUnsignedShort().also { require(it<vertices) } }
                val frames=Array(count) { ShortArray(vertices*3) { input.readShort().also { require(abs(it.toInt())<=24576) } } }
                require(input.read()==-1) { "Trailing SFA data" }
                val result=QuaterniusMotion(indices,frames,duration)
                if(clip==QuaterniusClip.IDLE) {
                    val initial=result.frame(base,0).xyz
                    require(initial.indices.all { abs(initial[it]-base.xyz[it])<.001f }) { "Idle mesh mismatch" }
                }
                result
            }
        }
        fun synchronized(motions: List<QuaterniusMotion>): Boolean = motions.size==4 && motions.all { it.frameCount==motions.first().frameCount && it.durationMs==motions.first().durationMs }
    }
}
