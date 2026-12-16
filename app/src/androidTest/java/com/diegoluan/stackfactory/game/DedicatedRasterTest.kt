package com.diegoluan.stackfactory.game
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DedicatedRasterTest {
    @Test fun cachedFramePreservesGeometryAndMetalAcrossMoves() {
        val scene=BoardScene(1,400,600,listOf(RasterBlock(0f,120f)),0f,50f,120f,200f,24f,12f,1f,4f)
        val raster=BoardRaster(200,300)
        val bitmap=Bitmap.createBitmap(200,300,Bitmap.Config.ARGB_8888)
        try {
            val canvas=Canvas(bitmap); raster.prepare(scene); raster.draw(canvas,scene,0f)
            val background=0xFF142238.toInt()
            assertEquals(background,bitmap.getPixel(190,100))
            val block=bitmap.getPixel(30,112); assertNotEquals(background,block); assertTrue(Color.blue(block)>Color.red(block))
            val tower=bitmap.getPixel(100,286); assertNotEquals(background,tower)
            raster.draw(canvas,scene,280f)
            assertEquals(background,bitmap.getPixel(30,112)); assertEquals(block,bitmap.getPixel(170,112)); assertEquals(tower,bitmap.getPixel(100,286))
            // Verify relief still visible on low-res raster, rather than a flat fill.
            assertNotEquals(bitmap.getPixel(170,103),bitmap.getPixel(170,122))
        } finally { raster.close(); bitmap.recycle() }
    }
}
