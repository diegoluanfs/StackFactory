package com.diegoluan.stackfactory.game

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.ceil

/** Debug only. Immutable published bitmaps; no allocation of sprites during gameplay. */
internal object SpritePreloader {
    private const val TAG = "SF_SAPE"
    private data class Key(val color: Color, val moving: Boolean)
    private data class Atlas(val density: Float, val width: Float, val height: Float,
        val cap: Int, val images: Map<Key, Bitmap>)
    @Volatile private var atlas: Atlas? = null
    private val firstDraw = AtomicBoolean(false)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun enabled(context: Context): Boolean {
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return false
        return runCatching {
            val flag = File(context.filesDir, "sape-preload.txt")
            flag.isFile && flag.length() <= 16 && flag.readText().trim() == "on"
        }.getOrDefault(false)
    }

    suspend fun warm(context: Context) {
        val density = context.resources.displayMetrics.density
        val fontScale = context.resources.configuration.fontScale
        val started = SystemClock.elapsedRealtime()
        if (!density.isFinite() || density <= 0f) return
        val width = 180f * density
        val height = 50f * density
        val w = ceil(width).toInt(); val h = ceil(height).toInt()
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        manager?.getMemoryInfo(info)
        val budget = minOf(PreloadGeometry.MAX_BYTES, (manager?.memoryClass ?: 64).toLong() * 1024 * 1024 / 16)
        if (manager == null || info.lowMemory || PreloadGeometry.byteCount(w,h,8) > budget) {
            atlas = null; Log.i(TAG,"PRELOAD FALLBACK reason=budget"); return
        }
        try {
            val built = withContext(Dispatchers.Default) {
                val images = LinkedHashMap<Key,Bitmap>()
                for (color in neonTowerColors) for (moving in listOf(false,true)) {
                    ensureActive()
                    val bitmap = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
                    CanvasDrawScope().draw(Density(density,fontScale), LayoutDirection.Ltr,
                        Canvas(bitmap.asImageBitmap()), Size(w.toFloat(),h.toFloat())) {
                        // Original vector renderer, normalized to exact raster extent.
                        drawNeonStackBlock(0f,0f,w.toFloat(),h.toFloat(),color,moving)
                    }
                    bitmap.prepareToDraw()
                    images[Key(color,moving)] = bitmap
                }
                Atlas(density,width,height,ceil(18f*density).toInt(),images.toMap())
            }
            firstDraw.set(false)
            atlas = built
            Log.i(TAG,"PRELOAD READY sprites=${built.images.size} bytes=${built.images.values.sumOf { it.allocationByteCount.toLong() }} elapsedMs=${SystemClock.elapsedRealtime()-started}")
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { atlas = null; Log.w(TAG,"PRELOAD FALLBACK reason=${error.javaClass.simpleName}") }
        catch (error: OutOfMemoryError) { atlas = null; Log.w(TAG,"PRELOAD FALLBACK reason=memory") }
    }

    // Drop references, not recycle: a display list may still be using a bitmap.
    fun trim() { atlas = null }

    fun draw(scope: DrawScope,x: Float,y: Float,width: Float,height: Float,color: Color,moving: Boolean): Boolean {
        val a = atlas ?: return false
        if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f ||
            abs(scope.density-a.density)>0.001f || abs(height-a.height)>0.01f) return false
        val bitmap = a.images[Key(color,moving)] ?: return false
        if (abs(width-a.width)<0.01f) {
            scope.drawIntoCanvas { it.nativeCanvas.drawBitmap(bitmap,null,RectF(x,y,x+width,y+height),paint) }
            reportDraw()
            return true
        }
        // Keep narrow widths on original vectors: their bevel/radius rules differ.
        if (width < 72f*a.density || width > a.width) return false
        val pieces=PreloadGeometry.slices(bitmap.width,width,a.cap)
        if (pieces.isEmpty()) return false
        scope.drawIntoCanvas { canvas ->
            for (piece in pieces) canvas.nativeCanvas.drawBitmap(bitmap,
                Rect(piece.sourceLeft,0,piece.sourceRight,bitmap.height),
                RectF(x+piece.destLeft,y,x+piece.destRight,y+height),paint)
        }
        reportDraw()
        return true
    }
    private fun reportDraw() {
        if (firstDraw.compareAndSet(false,true)) Log.i(TAG,"PRELOAD DRAW sprite=true")
    }
}

internal fun DrawScope.drawPreloadedOrVector(enabled: Boolean,x: Float,y: Float,width: Float,height: Float,accent: Color,isMoving: Boolean) {
    if (enabled && SpritePreloader.draw(this,x,y,width,height,accent,isMoving)) return
    drawNeonStackBlock(x,y,width,height,accent,isMoving)
}
