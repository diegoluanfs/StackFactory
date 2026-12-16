package com.diegoluan.stackfactory.game

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.util.Log
import android.os.Build
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.ceil

/** Software rasterization at bounded resolution, independent SurfaceFlinger layer.
 * Only two cached bitmap blits are issued per moving frame. No Compose draw invalidation.
 */
internal class BoardRaster(private val width: Int, private val height: Int, private val hardware: Boolean = false) : AutoCloseable {
    private val towerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()
    private var staticBitmap: Bitmap? = null
    private var sprite: Bitmap? = null
    private var previous: BoardScene? = null
    private val colors = intArrayOf(0xFF22F5A1.toInt(),0xFF1DDCFF.toInt(),0xFFFFC12B.toInt(),0xFFFF44D4.toInt())
    private fun blend(a: Int, b: Int, fraction: Float): Int = Color.rgb(
        (Color.red(a)+(Color.red(b)-Color.red(a))*fraction).toInt(),
        (Color.green(a)+(Color.green(b)-Color.green(a))*fraction).toInt(),
        (Color.blue(a)+(Color.blue(b)-Color.blue(a))*fraction).toInt())
    private fun block(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, accent: Int, density: Float, moving: Boolean) {
        if (w <= 0f || h <= 0f) return
        val p = towerPaint
        p.style = Paint.Style.FILL
        p.shader = null; p.color = accent
        if (w < 4f*density) { canvas.drawRect(x,y,x+w,y+h,p); return }
        val radius = minOf(10f*density,w*.18f,h*.22f)
        p.shader = LinearGradient(0f,y,0f,y+h,intArrayOf(blend(accent,Color.WHITE,.60f),
            blend(accent,Color.WHITE,.27f),accent,blend(accent,0xFF10233C.toInt(),.28f),
            blend(accent,0xFF10233C.toInt(),.62f)),floatArrayOf(0f,.14f,.20f,.76f,1f),Shader.TileMode.CLAMP)
        canvas.drawRoundRect(x,y,x+w,y+h,radius,radius,p)
        p.shader = null; p.style = Paint.Style.STROKE
        val stroke = minOf(1.25f*density,w*.10f,h*.08f)
        p.strokeWidth = stroke; p.color = blend(accent,Color.WHITE,if (moving) .44f else .18f)
        val r = (radius-stroke/2f).coerceAtLeast(0f)
        canvas.drawRoundRect(x+stroke/2f,y+stroke/2f,x+w-stroke/2f,y+h-stroke/2f,r,r,p)
        p.style = Paint.Style.FILL
    }
    fun prepare(scene: BoardScene) {
        val old = previous
        // Epoch alone (a missed tap/restart with same geometry) does not invalidate bitmaps.
        if (old === scene) return
        if (old != null && old.copy(epoch=scene.epoch,step=scene.step) == scene) { previous=scene; return }
        val sx = width.toFloat()/scene.width; val sy = height.toFloat()/scene.height
        // Reuse board storage across score changes, clear it once per changed scene.
        // Hardware draw commands may retain a bitmap reference after submit. Never mutate or
        // manually recycle a previously submitted bitmap on that path.
        val bg = (if (hardware) null else staticBitmap) ?: Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888).also { staticBitmap=it }
        val c = Canvas(bg)
        c.drawColor(0xFF142238.toInt()); c.save(); c.scale(sx,sy)
        for (i in visibleTowerIndices(scene.tower.size,scene.height.toFloat(),scene.blockHeight,scene.camera)) {
            val b=scene.tower[i]; val y=scene.height-scene.blockHeight-i*scene.blockHeight+scene.camera
            if (y+scene.blockHeight<0f || y>scene.height) continue
            block(c,scene.width/2f+b.x-b.width/2f,y,b.width,scene.blockHeight,colors[i%colors.size],scene.density,false)
        }
        c.restore()
        // Exact logical width is used for the destination even when the source rounds up.
        if (old == null || old.width != scene.width || old.height != scene.height || old.density != scene.density ||
            old.movingWidth != scene.movingWidth || old.blockHeight != scene.blockHeight ||
            old.tower.size%colors.size != scene.tower.size%colors.size) {
            if (!hardware) sprite?.recycle(); sprite=null
            val sw=ceil(scene.movingWidth*sx).toInt().coerceIn(1,width)
            val sh=ceil(scene.blockHeight*sy).toInt().coerceIn(1,height)
            val b=Bitmap.createBitmap(sw,sh,Bitmap.Config.ARGB_8888); sprite=b
            val sc=Canvas(b)
            if (scene.movingWidth>0f && scene.blockHeight>0f) {
                sc.scale(sw/scene.movingWidth,sh/scene.blockHeight)
                block(sc,0f,0f,scene.movingWidth,scene.blockHeight,colors[scene.tower.size%colors.size],scene.density,true)
            }
        }
        previous=scene
    }
    fun draw(canvas: Canvas, scene: BoardScene, x: Float) {
        val sx=canvas.width.toFloat()/scene.width; val sy=canvas.height.toFloat()/scene.height
        val background=checkNotNull(staticBitmap)
        // Full opaque clear via the cached board. Never depend on previous buffer contents.
        dst.set(0f,0f,canvas.width.toFloat(),canvas.height.toFloat())
        canvas.drawBitmap(background,null,dst,bitmapPaint)
        val moving=sprite
        if (moving != null && scene.movingWidth>0f && scene.blockHeight>0f) {
            val y=scene.movingY
            dst.set(x*sx,y*sy,(x+scene.movingWidth)*sx,(y+scene.blockHeight)*sy)
            canvas.drawBitmap(moving,null,dst,bitmapPaint)
        }
    }
    override fun close() { if (!hardware) { staticBitmap?.recycle(); sprite?.recycle() }; staticBitmap=null; sprite=null }
}

private class DedicatedBoardView(context: Context, private val exchange: RenderExchange,
                                 private val profile: HybridProfile,
                                 private val failure: () -> Unit) : SurfaceView(context), SurfaceHolder.Callback {
    private val surfaceGate = Any()
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    private var target: RasterSize? = null
    var publishScene: (Int,Int) -> Unit = { _,_ -> }
    @Volatile private var closed = false
    @Volatile private var session: Session? = null
    private inner class Session(val token: Long, val rasterWidth: Int, val rasterHeight: Int) {
        @Volatile var running = true
        val thread = Thread({ render(this) },"StackFactory-Board")
    }
    init {
        isClickable=false; isFocusable=false; importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        holder.setFormat(PixelFormat.OPAQUE)
        holder.addCallback(this)
    }
    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        if (w<=0 || h<=0 || closed) return
        val size=RasterSize.fit(w,h,profile.pixels)
        if (target != size) { target=size; holder.setFixedSize(size.width,size.height) }
        publishScene(w,h)
    }
    override fun surfaceCreated(holder: SurfaceHolder) = Unit // Wait for actual buffer dimensions.
    override fun surfaceChanged(holder: SurfaceHolder,format: Int,width: Int,height: Int) {
        if (closed || width<=0 || height<=0) return
        // A first callback may report the window size before setFixedSize completes.
        if (target?.let { it.width != width || it.height != height } != false) return
        val old=session
        if (old!=null && old.running && old.rasterWidth==width && old.rasterHeight==height) return
        stopSession()
        val s=Session(exchange.beginSurface(System.nanoTime()),width,height)
        session=s
        if(debug) Log.i("SF_ENGINE","SURFACE token=${s.token} width=$width height=$height pixels=${width.toLong()*height} profile=$profile")
        s.thread.start()
    }
    override fun surfaceDestroyed(holder: SurfaceHolder) { stopSession() }
    private fun stopSession() {
        // Only lifecycle transitions wait on an in-flight buffer; regular input/scene updates never do.
        // No old worker can access this holder after the gate has been acquired and session cleared.
        val old = synchronized(surfaceGate) {
            val s=session ?: return
            s.running=false; session=null; exchange.endSurface(s.token); s
        }
        old.thread.interrupt() // wake a mailbox wait; raster resources are owned/released by the worker
    }
    fun release() { closed=true; holder.removeCallback(this); stopSession() }
    private fun fail(s: Session, message: String) {
        if(debug) Log.w("SF_ENGINE","FAIL token=${s.token} $message")
        // Real buffer failures retain the last submitted pose for the fallback.
        mainHandler.post { if(!closed && session===s) failure() }
    }
    private fun render(s: Session) {
        val raster=BoardRaster(s.rasterWidth,s.rasterHeight,profile.hardware)
        var revision=-1L; var consecutiveFailures=0; var posted=0L; var rejected=0L
        var since=System.nanoTime(); var sumNs=0L; var maxNs=0L
        try {
            while(s.running) {
                val request=exchange.next(s.token,revision) ?: break
                val started=System.nanoTime()
                raster.prepare(request.scene) // no SurfaceHolder lock during expensive raster generation
                val ok=synchronized(surfaceGate) {
                    if(!s.running || session!==s || !exchange.isCurrent(request)) false
                    else {
                        // One fixed producer and pixel budget per board lifetime.
                        // No pressure-driven SurfaceView replacement during play.
                        val canvas=if (profile.hardware && Build.VERSION.SDK_INT >= 26)
                            holder.lockHardwareCanvas() else holder.lockCanvas()
                        if(canvas==null) false else {
                            try { raster.draw(canvas,request.scene,request.x) }
                            finally { holder.unlockCanvasAndPost(canvas) }
                            true
                        }
                    }
                }
                if(ok) {
                    revision=request.revision; consecutiveFailures=0
                    val now=System.nanoTime(); val took=now-started
                    if(exchange.posted(request,now)) {
                        posted++; sumNs+=took; maxNs=maxOf(maxNs,took)
                    } else rejected++
                    if(debug && now-since>=2_000_000_000L) {
                        Log.i("SF_ENGINE","SUBMIT token=${s.token} frames=$posted rejected=$rejected spanNs=${now-since} avgNs=${if(posted>0)sumNs/posted else 0} maxNs=$maxNs")
                        posted=0; rejected=0; sumNs=0; maxNs=0; since=now
                    }
                } else if(s.running && exchange.isCurrent(request)) {
                    if(++consecutiveFailures>=3) { fail(s,"buffer_unavailable"); break }
                    Thread.sleep(30) // no hot spin on failed acquisition
                } else { revision=request.revision }
            }
        } catch (_: InterruptedException) { if(s.running) fail(s,"unexpected_interrupt") }
        catch(e: RuntimeException) { if(s.running) fail(s,e.javaClass.simpleName) }
        catch(_: OutOfMemoryError) { if(s.running) fail(s,"raster_allocation") }
        finally { raster.close() }
    }
}

@Composable
internal fun DedicatedBoard(exchange: RenderExchange, epoch: Int, tower: List<TowerBlock>,
    camera: Float, blockHeight: Float, movingWidth: Float, movingX: () -> Float, movingDirection: () -> Float, step: Float,
    preferredY: Float, towerGap: Float, topMargin: Float, density: Float, active: Boolean,
    onWidthChanged: (Float) -> Unit, onFailure: () -> Unit, modifier: Modifier = Modifier,
    reference95: Boolean = false) {
    // Snapshot observation is intentionally disabled for the initial X read in update.
    // Subsequent motion arrives through the mailbox; it does not rerun AndroidView.update.
    val latestFailure = androidx.compose.runtime.rememberUpdatedState(onFailure)
    val context = LocalContext.current
    val lowRam = remember(context) { (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true }
    // RC stability: choose a bounded CPU buffer once, before creating the board.
    // Submission pressure must not destroy or replace a healthy surface mid-game.
    val selected = remember(exchange, reference95, lowRam) {
        HybridProfile.releaseInitial(lowRam, reference95)
    }
    key(selected) {
    AndroidView(factory={ ctx -> DedicatedBoardView(ctx,exchange,selected) { latestFailure.value() } },
        modifier=modifier.onSizeChanged { if(it.width>0) onWidthChanged(it.width.toFloat()) },
        onReset=null, onRelease={ view -> view.release() },
        update={ view ->
            // Layout may not yet have run on first update. onSizeChanged also notifies parent;
            // use a size-change callback to publish when the measured dimensions are valid.
            view.publishScene = { w,h ->
                if(w>0 && h>0) exchange.update(BoardScene(epoch,w,h,tower.map { RasterBlock(it.x,it.width) },
                    camera,blockHeight,movingWidth,preferredY,towerGap,topMargin,density,step),
                    Snapshot.withoutReadObservation { movingX() },
                    Snapshot.withoutReadObservation { movingDirection() },active,System.nanoTime())
            }
            view.publishScene(view.width,view.height)
        })
    }
}
