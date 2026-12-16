package com.diegoluan.stackfactory.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Compares the retained layers against the original single-Canvas geometry. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 26)
class SapeVisualParityTest {
    @get:Rule val rule = createComposeRule()

    @Test fun sameGeometryAtEdgesSubpixelsAndCameraOffset() {
        val optimized = mutableStateOf(false)
        val compact = mutableStateOf(false)
        val position = mutableFloatStateOf(0f)
        val narrow = mutableStateOf(false)
        val scrolled = mutableStateOf(false)
        var densityPx = 1f
        rule.setContent {
            val density = LocalDensity.current
            densityPx = density.density
            val h = with(density) { 50.dp.toPx() }
            val width = with(density) { (if (narrow.value) 2.dp else 100.dp).toPx() }
            val tower = List(if (scrolled.value) 8 else 2) { i ->
                TowerBlock(x = i * 1.25f, width = with(density) { (120 - i * 4).dp.toPx() })
            }
            val camera = if (scrolled.value) 3 * h else 0f
            Box(Modifier.size(240.dp, 260.dp).testTag("render")
                .clip(RoundedCornerShape(24.dp)).background(Color(0xFF203040))) {
                if (optimized.value) {
                    StackBlockLayers(tower, camera, h, width, { position.floatValue },
                        250.dp, 24.dp, 12.dp, {}, cached = true, quality = SapeQuality.FULL, compact = compact.value)
                } else {
                    Canvas(Modifier.fillMaxSize()) {
                        val center = size.width / 2f
                        tower.forEachIndexed { i, block ->
                            val y = size.height - h - i * h + camera
                            if (y + h < 0f || y > size.height) return@forEachIndexed
                            drawNeonStackBlock(center + block.x - block.width / 2f, y,
                                block.width, h, neonTowerColors[i % neonTowerColors.size], false)
                        }
                        val towerTop = size.height - tower.size * h + camera
                        val y = min(250.dp.toPx(), towerTop - h - 24.dp.toPx())
                            .coerceAtLeast(12.dp.toPx())
                        drawNeonStackBlock(position.floatValue, y, width, h,
                            neonTowerColors[tower.size % neonTowerColors.size], true)
                    }
                }
            }
        }
        // Each capture uses the same composable bounds, density and parent clip.
        for (scenario in 0..3) {
            rule.runOnIdle {
                optimized.value = false
                narrow.value = scenario == 3
                scrolled.value = scenario >= 2
                position.floatValue = when (scenario) {
                    0 -> 0f
                    1 -> 40f * densityPx + 0.375f
                    2 -> 139f * densityPx
                    else -> 235f * densityPx
                }
            }
            val reference = rule.onNodeWithTag("render").captureToImage()
            rule.runOnIdle { optimized.value = true }
            val actual = rule.onNodeWithTag("render").captureToImage()
            compare(reference, actual, scenario)
            rule.runOnIdle { compact.value = true }
            compare(reference, rule.onNodeWithTag("render").captureToImage(), scenario)
            rule.runOnIdle { compact.value = false }
        }
    }

    @Test fun metallicFinishIsIdenticalAcrossQualityTiers() {
        val tier = mutableStateOf(SapeQuality.ESSENTIAL)
        val narrow = mutableStateOf(false)
        val position = mutableFloatStateOf(0f)
        rule.setContent {
            val density = LocalDensity.current
            val h = with(density) { 50.dp.toPx() }
            val width = with(density) { (if (narrow.value) 2.dp else 100.dp).toPx() }
            val tower = listOf(TowerBlock(0f, width), TowerBlock(0f, width))
            Box(Modifier.size(240.dp, 260.dp).testTag("metallic")
                .clip(RoundedCornerShape(24.dp)).background(Color(0xFF142238))) {
                StackBlockLayers(tower, 0f, h, width, { position.floatValue },
                    250.dp, 24.dp, 12.dp, {}, cached = true, quality = tier.value,
                    compact = true, stableStyle = true)
            }
        }
        for (scenario in 0..2) {
            rule.runOnIdle {
                tier.value = SapeQuality.ESSENTIAL
                narrow.value = scenario == 2
                position.floatValue = if (scenario == 0) 0f else 80.375f
            }
            val reference = rule.onNodeWithTag("metallic").captureToImage()
            val pixels = reference.toPixelMap()
            // Confirm the tower actually draws: compare central lower block and empty board.
            assertTrue(pixels[reference.width / 2, reference.height - reference.height / 10] !=
                pixels[reference.width / 8, reference.height - reference.height / 10])
            for (quality in listOf(SapeQuality.BALANCED, SapeQuality.FULL)) {
                rule.runOnIdle { tier.value = quality }
                compare(reference, rule.onNodeWithTag("metallic").captureToImage(), scenario)
            }
        }
    }

    private fun compare(reference: ImageBitmap, actual: ImageBitmap, scenario: Int) {
        assertEquals(reference.width, actual.width)
        assertEquals(reference.height, actual.height)
        val a = reference.toPixelMap()
        val b = actual.toPixelMap()
        var sum = 0.0
        var changed = 0
        val count = reference.width * reference.height
        for (y in 0 until reference.height) for (x in 0 until reference.width) {
            val p = a[x, y]
            val q = b[x, y]
            val error = max(max(abs(p.red - q.red), abs(p.green - q.green)),
                max(abs(p.blue - q.blue), abs(p.alpha - q.alpha)))
            sum += error.toDouble()
            if (error > 0.08f) changed++
        }
        // Small allowance for hardware subpixel rounding, not missing blocks/facets.
        assertTrue("Scenario $scenario: mean error ${sum / count}", sum / count <= 0.003)
        assertTrue("Scenario $scenario: $changed / $count pixels differ", changed.toDouble() / count <= 0.01)
    }
}
