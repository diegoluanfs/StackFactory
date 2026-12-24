package com.diegoluan.stackfactory.game

/** Read-only frame of the real game, used in an instrumented debug lab. */
internal data class MilestoneFrame(
    val score: Int, val epoch: Int, val lives: Int, val shield: Int,
    val finished: Boolean, val skill: Boolean, val active: Boolean, val dedicated: Boolean,
    val left: Float, val width: Float, val targetLeft: Float, val targetWidth: Float,
    val boardWidth: Float, val step: Float
) {
    val targetRight get() = targetLeft + targetWidth
    val right get() = left + width
    val overlap get() = minOf(right, targetRight) - maxOf(left, targetLeft)
}

