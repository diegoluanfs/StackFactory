package com.diegoluan.stackfactory.avatar

import kotlin.math.*

/** Small original low-poly mesh, in avatar coordinates (Y up, Z forward). No Android dependencies. */
internal data class Vertex(val x: Float, val y: Float, val z: Float) {
    operator fun minus(o: Vertex) = Vertex(x-o.x,y-o.y,z-o.z)
    fun cross(o: Vertex) = Vertex(y*o.z-z*o.y,z*o.x-x*o.z,x*o.y-y*o.x)
}
internal data class Face(val vertices: List<Vertex>, val color: Long)
internal data class ProjectedFace(val vertices: List<Vertex>, val color: Long, val depth: Float, val light: Float)
internal object AvatarMesh {
    fun build(outfit: Map<AvatarSlot, AvatarItem>): List<Face> {
        fun item(slot: AvatarSlot) = outfit[slot]?.takeIf { it.slot == slot } ?: AvatarCatalog.default(slot)
        fun color(slot: AvatarSlot) = item(slot).color
        val faces = mutableListOf<Face>()
        // Closed tapered rectangular prism, with outward-facing winding.
        fun prism(x: Float, y: Float, z: Float, w: Float, h: Float, d: Float, c: Long, taper: Float=1f) {
            val b=w/2; val t=b*taper; val e=d/2
            val v=listOf(Vertex(x-b,y,z-e),Vertex(x+b,y,z-e),Vertex(x+b,y,z+e),Vertex(x-b,y,z+e),Vertex(x-t,y+h,z-e*taper),Vertex(x+t,y+h,z-e*taper),Vertex(x+t,y+h,z+e*taper),Vertex(x-t,y+h,z+e*taper))
            for (indices in listOf(listOf(0,1,2,3),listOf(4,7,6,5),listOf(0,4,5,1),listOf(3,2,6,7),listOf(0,3,7,4),listOf(1,5,6,2))) faces.add(Face(indices.map { v[it] },c))
        }
        val skin=color(AvatarSlot.BODY); val top=color(AvatarSlot.TOP); val legs=color(AvatarSlot.LEGS); val boot=color(AvatarSlot.BOOTS)
        val width=if(item(AvatarSlot.BODY).variant==1) .78f else .9f
        val dark=0xFF192638L; val light=0xFFEDF4FBL; val neon=0xFF54E4D1L
        for (sign in listOf(-1f,1f)) {
            val x=sign*.23f
            prism(x,.22f,0f,.39f,.8f,.43f,legs,.95f)
            if(item(AvatarSlot.LEGS).variant!=0) prism(x,.55f,.24f,.25f,.23f,.10f,if(item(AvatarSlot.LEGS).variant==3)neon else legs)
            prism(x,.04f,.09f,.44f,.24f,.62f,boot,.94f)
            prism(x,0f,.09f,.46f,.055f,.64f,dark)
            if(item(AvatarSlot.BOOTS).variant!=0) prism(x,.13f,.406f,.27f,.05f,.02f,neon)
            val armX=sign*(width/2+.16f)
            prism(armX,1.04f,0f,.29f,.80f,.34f,top,1.04f)
            prism(armX,.85f,0f,.25f,.19f,.29f,skin)
        }
        prism(0f,1.02f,0f,width,.83f,.54f,top,1.06f)
        prism(0f,1.0f,0f,width+.02f,.11f,.56f,dark)
        prism(0f,1.02f,.30f,.17f,.075f,.045f,light)
        when(item(AvatarSlot.TOP).variant) {
            1 -> for (y in listOf(1.28f,1.53f)) prism(0f,y,.288f,width*.9f,.07f,.035f,light)
            2 -> for (x in listOf(-.20f,.20f)) prism(x,1.38f,.30f,.24f,.22f,.08f,0xFFB1CBA3L)
            3 -> for (x in listOf(-.23f,.23f)) prism(x,1.22f,.30f,.065f,.49f,.055f,neon)
            4 -> { prism(0f,1.22f,.30f,width*.78f,.52f,.13f,0xFFFFDA79L,.83f); prism(0f,1.43f,.39f,.16f,.16f,.05f,neon) }
            else -> prism(-.20f,1.51f,.30f,.17f,.05f,.03f,light)
        }
        prism(0f,1.85f,0f,.28f,.18f,.28f,skin)
        prism(0f,2.0f,0f,.66f,.65f,.59f,skin,.91f)
        for(x in listOf(-.15f,.15f)) prism(x,2.31f,.286f,.078f,.063f,.033f,dark)
        prism(0f,2.12f,.296f,.13f,.035f,.025f,0xFF744733L)
        val head=color(AvatarSlot.HEAD)
        when(item(AvatarSlot.HEAD).variant) {
            0 -> { prism(0f,2.52f,0f,.68f,.16f,.62f,head,.92f); prism(0f,2.30f,-.27f,.65f,.23f,.12f,head) }
            1 -> { prism(0f,2.54f,0f,.8f,.24f,.73f,head,.69f); prism(0f,2.51f,.07f,.87f,.065f,.87f,head); prism(0f,2.76f,0f,.12f,.045f,.44f,light) }
            2 -> { prism(0f,2.52f,0f,.72f,.19f,.65f,head,.85f); prism(0f,2.51f,.33f,.66f,.06f,.47f,head) }
            3 -> { prism(0f,2.24f,.28f,.73f,.20f,.16f,dark); prism(0f,2.28f,.37f,.63f,.11f,.04f,head) }
            4 -> { prism(0f,1.96f,0f,.84f,.79f,.81f,head,.94f); prism(0f,2.16f,.42f,.70f,.42f,.09f,dark); prism(0f,2.48f,.48f,.58f,.06f,.025f,neon) }
        }
        val acc=item(AvatarSlot.ACCESSORY)
        when(acc.variant) {
            1 -> prism(.22f,1.49f,.325f,.13f,.17f,.055f,acc.color)
            2 -> { prism(0f,1.13f,-.43f,.63f,.66f,.36f,acc.color,.94f); for(x in listOf(-.27f,.27f)) prism(x,1.20f,.31f,.09f,.60f,.07f,acc.color) }
            3 -> for(x in listOf(-.16f,.16f)) prism(x,2.28f,.42f,.25f,.11f,.05f,acc.color)
            4 -> { prism(0f,1.32f,.43f,.27f,.27f,.12f,dark); prism(0f,1.37f,.50f,.17f,.17f,.04f,acc.color) }
        }
        return faces.toList()
    }
    fun angle(value: Float): Float = if(value.isFinite()) ((value%360f)+360f)%360f else 0f
    fun project(mesh: List<Face>, yaw: Float): List<ProjectedFace> {
        val a=angle(yaw)*PI/180.0; val c=cos(a).toFloat(); val s=sin(a).toFloat()
        val pitch=.15; val cp=cos(pitch).toFloat(); val sp=sin(pitch).toFloat()
        fun rotate(v: Vertex): Vertex {
            val z=-s*v.x+c*v.z
            return Vertex(c*v.x+s*v.z,v.y*cp-z*sp,v.y*sp+z*cp)
        }
        return mesh.mapNotNull { f ->
            val v=f.vertices.map(::rotate)
            val n=(v[1]-v[0]).cross(v[2]-v[0]); val len=sqrt(n.x*n.x+n.y*n.y+n.z*n.z)
            if(len<=0f || n.z<=0.000001f) null else {
                val light=(.68f+.32f*((-.35f*n.x+.65f*n.y+.65f*n.z)/len)).coerceIn(.42f,1f)
                ProjectedFace(v,f.color,v.sumOf { it.z.toDouble() }.toFloat()/v.size,light)
            }
        }.sortedBy { it.depth }
    }
}
