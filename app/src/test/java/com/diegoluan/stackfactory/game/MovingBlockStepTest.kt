package com.diegoluan.stackfactory.game

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

class MovingBlockStepTest {
    private fun legacy(x: Float, step: Float, direction: Float, maxX: Float): Pair<Float, Float> {
        var next = x
        var dir = direction
        next += step * dir
        if (next <= 0f) {
            next = 0f
            dir = 1f
        }
        if (next >= maxX) {
            next = maxX
            dir = -1f
        }
        return next to dir
    }

    private fun compare(x: Float, step: Float, direction: Float, maxX: Float) {
        val expected = legacy(x, step, direction, maxX)
        val actualX = advanceMovingBlockX(x, step, direction, maxX)
        val actualDirection = movingBlockDirectionAt(actualX, maxX, direction)
        assertEquals(expected.first.toRawBits(), actualX.toRawBits())
        assertEquals(expected.second.toRawBits(), actualDirection.toRawBits())
    }

    @Test fun edgesAndZeroWidthMatchOriginal() {
        for (maxX in listOf(0f, 1f, 100f, 1000.25f)) {
            for (x in listOf(0f, maxX / 2f, maxX)) {
                for (step in listOf(0f, 0.25f, 6f, 10000f)) {
                    for (dir in listOf(-1f, 1f)) compare(x, step, dir, maxX)
                }
            }
        }
    }

    @Test fun speedsAndLongTrajectoriesMatchOriginal() {
        for (score in 0..100) {
            for (density in listOf(1f, 1.5f, 2.625f, 3f)) {
                for (slow in listOf(false, true)) {
                    val step = (2.2f + score.coerceAtMost(60) * 0.06f) * density *
                        (if (slow) 0.60f else 1f)
                    val maxX = 220.5f * density
                    var x = 0f
                    var dir = 1f
                    repeat(128) {
                        compare(x, step, dir, maxX)
                        x = advanceMovingBlockX(x, step, dir, maxX)
                        dir = movingBlockDirectionAt(x, maxX, dir)
                    }
                }
            }
        }
    }

    @Test fun randomizedPositionsMatchOriginal() {
        val rng = Random(182)
        repeat(100_000) {
            val maxX = rng.nextFloat() * 2000f
            compare(rng.nextFloat() * maxX, rng.nextFloat() * 30f,
                if (rng.nextBoolean()) 1f else -1f, maxX)
        }
    }
}
