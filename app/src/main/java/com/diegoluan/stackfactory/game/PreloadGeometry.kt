package com.diegoluan.stackfactory.game

internal data class SpriteSlice(val sourceLeft: Int, val sourceRight: Int, val destLeft: Float, val destRight: Float)
internal object PreloadGeometry {
    const val MAX_BYTES = 8L * 1024 * 1024
    fun byteCount(w: Int, h: Int, count: Int): Long {
        if (w !in 1..4096 || h !in 1..4096 || count !in 1..64) return Long.MAX_VALUE
        return w.toLong() * h * 4 * count
    }
    // Horizontal three-slice. Keep endpoints intact; narrow blocks use vector fallback.
    fun slices(sourceWidth: Int, targetWidth: Float, cap: Int): List<SpriteSlice> {
        if (!targetWidth.isFinite() || cap <= 0 || sourceWidth <= 2L * cap || targetWidth <= 2f * cap) return emptyList()
        return listOf(SpriteSlice(0,cap,0f,cap.toFloat()),
            SpriteSlice(cap,sourceWidth-cap,cap.toFloat(),targetWidth-cap),
            SpriteSlice(sourceWidth-cap,sourceWidth,targetWidth-cap,targetWidth))
    }
}
