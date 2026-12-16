package com.diegoluan.stackfactory.game

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.ceil

@RunWith(AndroidJUnit4::class)
class PreloadRasterTest {
    @Test fun rasterUsesPreparedAtlasAndFallsBackForNarrowOrTrimmed() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val d = context.resources.displayMetrics.density
        val w = 180f*d; val h = 50f*d
        try {
            SpritePreloader.warm(context)
            val b=Bitmap.createBitmap(ceil(w).toInt()+4,ceil(h).toInt()+4,Bitmap.Config.ARGB_8888)
            CanvasDrawScope().draw(Density(d),LayoutDirection.Ltr,Canvas(b.asImageBitmap()),Size(b.width.toFloat(),b.height.toFloat())) {
                assertTrue(SpritePreloader.draw(this,1f,1f,w,h,neonTowerColors[0],true))
                assertTrue(SpritePreloader.draw(this,1f,1f,90f*d,h,neonTowerColors[1],false))
                assertFalse(SpritePreloader.draw(this,1f,1f,2f*d,h,neonTowerColors[0],true))
                SpritePreloader.trim()
                assertFalse(SpritePreloader.draw(this,1f,1f,w,h,neonTowerColors[0],true))
            }
            assertTrue(android.graphics.Color.alpha(b.getPixel((45*d).toInt(),(25*d).toInt()))>0)
        } finally { SpritePreloader.trim() }
    }
}
