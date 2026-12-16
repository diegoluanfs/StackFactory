package com.diegoluan.stackfactory.game

/** Same Float arithmetic and inclusive boundaries as the original renderer. */
internal fun visibleTowerIndices(count: Int, height: Float, blockHeight: Float, cameraOffset: Float): IntRange {
    if (count <= 0) return IntRange.EMPTY
    // Unexpected geometry: preserve the original scan and let its checks decide.
    if (!height.isFinite() || !blockHeight.isFinite() || !cameraOffset.isFinite() || blockHeight <= 0f || height < 0f) return 0 until count
    fun y(index: Int): Float = height - blockHeight - (index * blockHeight) + cameraOffset
    fun firstTrue(predicate: (Int) -> Boolean): Int {
        var lo = 0
        var hi = count
        while (lo < hi) {
            val mid = lo + (hi - lo) / 2
            if (predicate(mid)) hi = mid else lo = mid + 1
        }
        return lo
    }
    val first = firstTrue { y(it) <= height }
    val endExclusive = firstTrue { y(it) + blockHeight < 0f }
    return first until endExclusive
}
