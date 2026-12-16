package com.diegoluan.stackfactory.game

/** Allocation-free equivalent of the original movement and boundary clamp. */
internal fun advanceMovingBlockX(x: Float, step: Float, direction: Float, maxX: Float): Float {
    val next = x + step * direction
    return when {
        next <= 0f -> 0f
        next >= maxX -> maxX
        else -> next
    }
}

/** Right boundary wins when both boundaries coincide, as in the original loop. */
internal fun movingBlockDirectionAt(x: Float, maxX: Float, direction: Float): Float = when {
    x >= maxX -> -1f
    x <= 0f -> 1f
    else -> direction
}
