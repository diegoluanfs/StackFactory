package com.diegoluan.stackfactory.avatar

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.*

/** Static Quaternius parts, with the first Idle keyframe baked by the offline asset converter. */
internal data class QuaterniusPart(val xyz: FloatArray, val colors: IntArray)
internal object QuaterniusMesh {
    const val SIZE = 320
    const val ANIMATED_SIZE = 256
    const val MAX_TRIANGLES = 20_000
    val slots = listOf(AvatarSlot.HEAD, AvatarSlot.TOP, AvatarSlot.LEGS, AvatarSlot.BOOTS)
    fun assetPaths(outfit: Map<AvatarSlot, AvatarItem>): List<String> {
        fun item(slot: AvatarSlot) = outfit[slot]?.let { AvatarCatalog.find(it.id) }?.takeIf { it.slot == slot } ?: AvatarCatalog.default(slot)
        val body = if (item(AvatarSlot.BODY).id == "body_b") "b" else "a"
        return slots.map { "quaternius/${body}_${it.name.lowercase(java.util.Locale.ROOT)}_${item(it).variant}.sfq" }
    }
    fun thumbnailPath(body: AvatarItem, item: AvatarItem): String {
        require(AvatarCatalog.find(item.id) == item)
        val base = if (body.id == "body_b") "b" else "a"
        return "quaternius/thumb_${base}_${item.id}.png"
    }
    fun scenePath(scene: AvatarItem): String? = when (scene.id) {
        "scene_forest" -> "quaternius/scene_forest.png"
        "scene_desert" -> "quaternius/scene_desert.png"
        else -> null
    }
    fun read(stream: InputStream): QuaterniusPart = DataInputStream(stream.buffered()).use { input ->
        require(input.readInt() == 0x53465131) { "Invalid SFQ magic" }
        val count = input.readInt()
        require(count in 1..MAX_TRIANGLES) { "Invalid SFQ triangle count" }
        val xyz = FloatArray(count * 9)
        val colors = IntArray(count)
        repeat(count) { i ->
            colors[i] = input.readInt()
            require(colors[i] ushr 24 == 255) { "Nonopaque SFQ material" }
            repeat(9) { j ->
                val v = input.readFloat()
                require(v.isFinite() && abs(v) <= 6f) { "Invalid SFQ coordinate" }
                xyz[i*9+j] = v
            }
        }
        require(input.read() == -1) { "Trailing SFQ bytes" }
        QuaterniusPart(xyz, colors)
    }
    /** CPU depth-buffer renderer. Only invoked on a preview change; never runs a game/background loop. */
    fun render(parts: List<QuaterniusPart>, yaw: Float, sceneColor: Long, background: IntArray? = null, size: Int = SIZE, zoom: Float = 1f, checkCancelled: () -> Unit = {}): IntArray {
        require(parts.size in slots.size..(slots.size+1) && parts.sumOf { it.colors.size } <= 60_000)
        require(size == SIZE || size == ANIMATED_SIZE)
        require(zoom.isFinite() && zoom in 1f..1.35f)
        val width = size
        require(background == null || background.size == SIZE*SIZE)
        val pixels = when {
            background == null -> IntArray(width*width)
            width == SIZE -> background.copyOf()
            else -> IntArray(width*width) { i -> background[(i/width*SIZE/width)*SIZE+(i%width*SIZE/width)] }
        }
        val depth = FloatArray(width*width) { Float.NEGATIVE_INFINITY }
        if (background == null) for (y in 0 until width) {
            val t = y.toFloat()/(width-1)
            val r = (17*(1-t)+((sceneColor shr 16) and 255).toInt()*t).toInt()
            val g = (28*(1-t)+((sceneColor shr 8) and 255).toInt()*t).toInt()
            val b = (48*(1-t)+(sceneColor and 255).toInt()*t).toInt()
            val c = 0xff000000.toInt() or (r shl 16) or (g shl 8) or b
            pixels.fill(c,y*width,(y+1)*width)
        }
        val a = AvatarMesh.angle(yaw)*PI/180.0
        val c = cos(a).toFloat(); val s = sin(a).toFloat()
        val pitch = .10f; val cp = cos(pitch); val sp = sin(pitch)
        val scale = width/3.15f*zoom; val baseY = width*.93f + width*.43f*(zoom-1f); val cx = width*.5f
        val x = FloatArray(3); val y = FloatArray(3); val z = FloatArray(3)
        val rx = FloatArray(3); val ry = FloatArray(3)
        fun edge(ax: Float, ay: Float, bx: Float, by: Float, px: Float, py: Float) = (bx-ax)*(py-ay)-(by-ay)*(px-ax)
        var triangles = 0
        for (part in parts) {
            require(part.xyz.size == part.colors.size * 9)
            for (i in part.colors.indices) {
                if ((triangles++ and 127) == 0) checkCancelled()
                repeat(3) { j ->
                    val k = i*9+j*3; val ox=part.xyz[k]; val oy=part.xyz[k+1]; val oz=part.xyz[k+2]
                    val rz=-s*ox+c*oz
                    rx[j]=c*ox+s*oz; ry[j]=oy*cp-rz*sp; z[j]=oy*sp+rz*cp
                    x[j]=cx+rx[j]*scale; y[j]=baseY-ry[j]*scale
                }
                val area=edge(x[0],y[0],x[1],y[1],x[2],y[2]); if(abs(area)<.0001f) continue
                val left=minOf(x[0],x[1],x[2]); val right=maxOf(x[0],x[1],x[2])
                val top=minOf(y[0],y[1],y[2]); val bottom=maxOf(y[0],y[1],y[2])
                if(right<.5f || bottom<.5f || left>width-.5f || top>width-.5f) continue
                val ux=rx[1]-rx[0]; val uy=ry[1]-ry[0]; val uz=z[1]-z[0]
                val vx=rx[2]-rx[0]; val vy=ry[2]-ry[0]; val vz=z[2]-z[0]
                val nx=uy*vz-uz*vy; val ny=uz*vx-ux*vz; val nz=ux*vy-uy*vx
                val length=sqrt(nx*nx+ny*ny+nz*nz); if(length<1e-9f) continue
                val sign=if(nz>=0) 1f else -1f
                val light=(.72f+.28f*sign*(-.35f*nx+.55f*ny+.72f*nz)/length).coerceIn(.42f,1f)
                val color=part.colors[i]
                val shade=0xff000000.toInt() or ((((color ushr 16) and 255)*light).toInt() shl 16) or ((((color ushr 8) and 255)*light).toInt() shl 8) or ((color and 255)*light).toInt()
                val minX=floor(left).toInt().coerceIn(0,width-1)
                val maxX=ceil(right).toInt().coerceIn(0,width-1)
                val minY=floor(top).toInt().coerceIn(0,width-1)
                val maxY=ceil(bottom).toInt().coerceIn(0,width-1)
                // Hoist triangle and scanline invariants; keep division/order for exact depth parity.
                val dx0=x[2]-x[1]; val dy0=y[2]-y[1]
                val dx1=x[0]-x[2]; val dy1=y[0]-y[2]
                for (py in minY..maxY) {
                    val yy=py+.5f; val row=py*width
                    val a0=dx0*(yy-y[1]); val a1=dx1*(yy-y[2])
                    for(px in minX..maxX) {
                        val xx=px+.5f
                        val w0=(a0-dy0*(xx-x[1]))/area
                        if(w0<-.00001f) continue
                        val w1=(a1-dy1*(xx-x[2]))/area
                        val w2=1-w0-w1
                        if(w0>=-.00001f && w1>=-.00001f && w2>=-.00001f) {
                            val d=w0*z[0]+w1*z[1]+w2*z[2]; val index=row+px
                            if(d>depth[index]) { depth[index]=d; pixels[index]=shade }
                        }
                    }
                }
            }
        }
        checkCancelled()
        return pixels
    }
}
