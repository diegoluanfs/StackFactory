package com.diegoluan.stackfactory.game

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.Log
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.viewinterop.AndroidView
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil

/** A published bitmap pair is read-only for its entire lifetime, including HWUI upload. */
internal class BoardPicture(private val background: Bitmap, private val moving: Bitmap?) {
    fun draw(canvas: Canvas, scene: BoardScene, x: Float, width: Int, height: Int,
             paint: Paint, dst: RectF) {
        val sx=width.toFloat()/scene.width; val sy=height.toFloat()/scene.height
        dst.set(0f,0f,width.toFloat(),height.toFloat())
        canvas.drawBitmap(background,null,dst,paint)
        if (moving != null && scene.movingWidth>0f && scene.blockHeight>0f) {
            val y=scene.movingY
            dst.set(x*sx,y*sy,(x+scene.movingWidth)*sx,(y+scene.blockHeight)*sy)
            canvas.drawBitmap(moving,null,dst,paint)
        }
    }
}

/** Bounded software rasterization. Shared pictures are immutable by ownership, not copied per frame.
 * The worker prepares the geometry; the ordinary View draws two cached bitmap blits.
 */
internal class BoardRaster(private val width: Int, private val height: Int, private val shared: Boolean = false) : AutoCloseable {
    private val towerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()
    private var picture: BoardPicture? = null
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
        // Geometry-only changes can reuse the previous tower. Published bitmaps must never be
        // mutated or recycled: HWUI may still retain them after onDraw returns.
        if (old == null || old.width != scene.width || old.height != scene.height ||
            old.camera != scene.camera || old.density != scene.density ||
            old.blockHeight != scene.blockHeight || old.tower != scene.tower) {
            val bg = (if (shared) null else staticBitmap)
                ?: Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888).also { staticBitmap=it }
            val c = Canvas(bg)
            c.drawColor(0xFF142238.toInt()); c.save(); c.scale(sx,sy)
            for (i in visibleTowerIndices(scene.tower.size,scene.height.toFloat(),scene.blockHeight,scene.camera)) {
                val b=scene.tower[i]; val y=scene.height-scene.blockHeight-i*scene.blockHeight+scene.camera
                if (y+scene.blockHeight<0f || y>scene.height) continue
                block(c,scene.width/2f+b.x-b.width/2f,y,b.width,scene.blockHeight,colors[i%colors.size],scene.density,false)
            }
            c.restore()
        }
        // Exact logical width is used for the destination even when the source rounds up.
        if (old == null || old.width != scene.width || old.height != scene.height || old.density != scene.density ||
            old.movingWidth != scene.movingWidth || old.blockHeight != scene.blockHeight ||
            old.tower.size%colors.size != scene.tower.size%colors.size) {
            if (!shared) sprite?.recycle(); sprite=null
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
        picture=BoardPicture(checkNotNull(staticBitmap),sprite)
    }

    fun snapshot(): BoardPicture {
        check(shared) { "Only read-only shared raster pictures may cross threads" }
        return checkNotNull(picture)
    }

    fun draw(canvas: Canvas, scene: BoardScene, x: Float) {
        checkNotNull(picture).draw(canvas,scene,x,canvas.width,canvas.height,bitmapPaint,dst)
    }

    override fun close() {
        if (!shared) { staticBitmap?.recycle(); sprite?.recycle() }
        staticBitmap=null; sprite=null; picture=null; previous=null
    }
}

/**
 * No SurfaceView and no manual buffer acquisition. Android owns the window's render lifecycle.
 * Each attachment owns an independent generation and a latest-only mailbox. The worker never
 * touches the View, its Canvas or a platform Surface. Detach and fallback never join a worker.
 */
internal class DedicatedBoardView(
    context: Context, private val exchange: RenderExchange, private val profile: HybridProfile,
    private val rasterFactory: (RasterSize) -> BoardRaster = { BoardRaster(it.width,it.height,shared=true) },
    private val failure: () -> Unit
) : View(context) {
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()
    var publishScene: (Int,Int) -> Unit = { _,_ -> }
    // Lifecycle, displayed frame and counters are exclusively owned by the UI thread.
    private var closed = false
    private var session: Session? = null

    private data class Frame(val request: RenderExchange.Request, val picture: BoardPicture, val preparedAt: Long)
    private inner class Session(val token: Long, val size: RasterSize) {
        @Volatile var running = true
        val pending = AtomicReference<Frame?>(null)
        val redrawQueued = AtomicBoolean(false)
        var displayed: Frame? = null
        var posted=0L; var rejected=0L
        var since=System.nanoTime(); var sumNs=0L; var maxNs=0L
        val thread = Thread({ render(this) },"StackFactory-Board")
    }

    init {
        isClickable=false; isFocusable=false
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refresh(width,height)
    }

    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        refresh(w,h)
    }

    private fun refresh(w: Int,h: Int) {
        if (closed || !isAttachedToWindow || w<=0 || h<=0) {
            stopSession()
            return
        }
        // Publish logical geometry first; the worker must not use the previous view size.
        val size=RasterSize.fit(w,h,profile.pixels)
        val old=session
        if (old!=null && old.running && old.size==size) {
            publishScene(w,h)
            return
        }
        stopSession()
        publishScene(w,h)
        val s=Session(exchange.beginSurface(System.nanoTime()),size)
        session=s
        if(debug) Log.i("SF_ENGINE","SURFACE token=${s.token} width=${size.width} height=${size.height} pixels=${size.pixels} profile=$profile backend=VIEW")
        s.thread.start()
    }

    override fun onDetachedFromWindow() {
        stopSession()
        super.onDetachedFromWindow()
    }

    private fun stopSession() {
        val s=session ?: return
        session=null
        s.running=false
        s.pending.set(null)
        s.displayed=null
        exchange.endSurface(s.token) // only the exchange's short, pure state lock
        s.thread.interrupt() // never wait on the UI thread, even if raster preparation is stalled
    }

    fun release() {
        closed=true
        publishScene={ _,_ -> }
        stopSession()
    }

    private fun fail(s: Session, message: String) {
        if(debug) Log.w("SF_ENGINE","FAIL token=${s.token} $message")
        mainHandler.post { if(!closed && session===s) failure() }
    }

    private fun requestDraw(s: Session) {
        if (!s.redrawQueued.compareAndSet(false,true)) return
        mainHandler.post {
            if (!closed && session===s && s.running && isAttachedToWindow) postInvalidateOnAnimation()
            else s.redrawQueued.set(false)
        }
    }

    private fun render(s: Session) {
        var raster: BoardRaster? = null
        var revision=-1L
        try {
            if (!s.running) return
            val owned=rasterFactory(s.size)
            raster=owned
            while(s.running) {
                val request=exchange.next(s.token,revision) ?: break
                val started=System.nanoTime()
                owned.prepare(request.scene)
                revision=request.revision
                if (!s.running || !exchange.isCurrent(request)) continue
                // One frame slot per generation. A slow display coalesces rather than queues.
                s.pending.set(Frame(request,owned.snapshot(),started))
                if(s.running) requestDraw(s)
            }
        } catch (_: InterruptedException) { if(s.running) fail(s,"unexpected_interrupt") }
        catch(e: RuntimeException) { if(s.running) fail(s,e.javaClass.simpleName) }
        catch(_: OutOfMemoryError) { if(s.running) fail(s,"raster_allocation") }
        finally {
            s.pending.set(null)
            raster?.close()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s=session ?: return
        // Clear before draining so a concurrently published frame always gets an invalidation.
        s.redrawQueued.set(false)
        val pending=s.pending.getAndSet(null)
        val current=pending?.takeIf { exchange.isCurrent(it.request) }
        val frame=current ?: s.displayed ?: return
        try {
            frame.picture.draw(canvas,frame.request.scene,frame.request.x,width,height,bitmapPaint,dst)
            // Acknowledge only a current frame drawn into the View's Canvas, not a worker-produced
            // frame. This remains a submission/recording acknowledgement, not a present fence.
            if (current!=null) {
                s.displayed=current
                val now=System.nanoTime()
                val took=now-current.preparedAt
                if(exchange.posted(current.request,now)) {
                    s.posted++; s.sumNs+=took; s.maxNs=maxOf(s.maxNs,took)
                } else s.rejected++
                if(debug && now-s.since>=2_000_000_000L) {
                    Log.i("SF_ENGINE","SUBMIT token=${s.token} frames=${s.posted} rejected=${s.rejected} spanNs=${now-s.since} avgNs=${if(s.posted>0)s.sumNs/s.posted else 0} maxNs=${s.maxNs}")
                    s.posted=0; s.rejected=0; s.sumNs=0; s.maxNs=0; s.since=now
                }
            }
        } catch(e: RuntimeException) { fail(s,e.javaClass.simpleName) }
        catch(_: OutOfMemoryError) { fail(s,"view_draw_allocation") }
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
    // Preserve the profile's raster pixel budget; the View uses Android's normal window Canvas.
    // No pressure-driven replacement during play.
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
