package com.diegoluan.stackfactory.game
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class VisibleTowerIndicesTest {
    @Test fun exactVisibleIndicesMatchOriginalScan() {
        val rng = Random(812)
        repeat(4000) {
            val n = rng.nextInt(0, 2000)
            val h = rng.nextFloat() * 3000f
            val b = 0.25f + rng.nextFloat() * 200f
            val c = (rng.nextFloat() - 0.5f) * 100000f
            val expected = (0 until n).filter { val y = h - b - it * b + c; !(y+b < 0f || y>h) }
            assertEquals(expected, visibleTowerIndices(n,h,b,c).toList())
        }
    }
    @Test fun preservesBoundaryAndFallback() {
        assertEquals(listOf(0,1,2,3), visibleTowerIndices(10,30f,10f,0f).toList())
        assertEquals((0 until 5).toList(), visibleTowerIndices(5,Float.NaN,10f,0f).toList())
        assertEquals(emptyList<Int>(),visibleTowerIndices(0,100f,10f,0f).toList())
    }
}
