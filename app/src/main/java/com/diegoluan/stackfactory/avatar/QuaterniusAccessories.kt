package com.diegoluan.stackfactory.avatar

/** Original StackFactory accessory geometry, not part of the Quaternius archive.
 * Conservative bounding-box attachment to the posed head/torso. Visual fit is approximate. */
internal object QuaterniusAccessories {
    private data class Bounds(val x: Float,val y: Float,val front: Float,val back: Float,val width: Float,val height: Float)
    private fun bounds(part: QuaterniusPart, chestY: Float?=null): Bounds {
        val v=part.xyz;require(v.isNotEmpty() && v.size%3==0)
        var lowY=Float.POSITIVE_INFINITY;var highY=Float.NEGATIVE_INFINITY
        for(i in 1 until v.size step 3){lowY=minOf(lowY,v[i]);highY=maxOf(highY,v[i])}
        val midY=chestY ?: (lowY+(highY-lowY)*.70f)
        var minX=Float.POSITIVE_INFINITY;var maxX=Float.NEGATIVE_INFINITY;var minZ=Float.POSITIVE_INFINITY;var maxZ=Float.NEGATIVE_INFINITY
        // Keep the torso anchor on the central chest, not the extended arm during Wave.
        for(i in v.indices step 3) if(chestY==null || (v[i+1] in (midY-.22f)..(midY+.22f) && kotlin.math.abs(v[i])<.23f)) {
            minX=minOf(minX,v[i]);maxX=maxOf(maxX,v[i]);minZ=minOf(minZ,v[i+2]);maxZ=maxOf(maxZ,v[i+2])
        }
        if(!minX.isFinite()) return bounds(part)
        return Bounds((minX+maxX)/2,if(chestY!=null)midY else lowY+(highY-lowY)*.47f,maxZ,minZ,maxX-minX,highY-lowY)
    }
    fun attach(parts: List<QuaterniusPart>, item: AvatarItem): List<QuaterniusPart> {
        require(parts.size==4)
        val accessory=AvatarCatalog.find(item.id)?.takeIf { it.slot==AvatarSlot.ACCESSORY } ?: AvatarCatalog.default(AvatarSlot.ACCESSORY)
        if(accessory.variant==0)return parts
        val xyz=ArrayList<Float>(); val colors=ArrayList<Int>()
        fun box(x:Float,y:Float,z:Float,w:Float,h:Float,d:Float,color:Int) {
            val p=arrayOf(floatArrayOf(x-w/2,y-h/2,z-d/2),floatArrayOf(x+w/2,y-h/2,z-d/2),floatArrayOf(x+w/2,y+h/2,z-d/2),floatArrayOf(x-w/2,y+h/2,z-d/2),floatArrayOf(x-w/2,y-h/2,z+d/2),floatArrayOf(x+w/2,y-h/2,z+d/2),floatArrayOf(x+w/2,y+h/2,z+d/2),floatArrayOf(x-w/2,y+h/2,z+d/2))
            for(face in arrayOf(intArrayOf(0,1,2,3),intArrayOf(4,5,6,7),intArrayOf(0,4,7,3),intArrayOf(1,5,6,2),intArrayOf(0,1,5,4),intArrayOf(3,2,6,7))) {
                for(k in intArrayOf(0,1,2,0,2,3))p[face[k]].forEach{xyz.add(it)}
                repeat(2){colors.add(color)}
            }
        }
        val c=accessory.color.toInt();val dark=0xff223047.toInt()
        val head=bounds(parts[0]);val chest=bounds(parts[1],head.y-head.height*.47f-.26f)
        when(accessory.variant) {
            1 -> { val x=chest.x-.10f;val z=chest.front+.025f;box(x,chest.y,z,.12f,.16f,.035f,dark);box(x,chest.y+.01f,z+.025f,.095f,.115f,.018f,c);box(x,chest.y-.015f,z+.039f,.06f,.012f,.008f,0xffe7f1fd.toInt()) }
            2 -> { val z=chest.back-.13f;box(chest.x,chest.y-.12f,z,.37f,.46f,.24f,c);box(chest.x,chest.y-.22f,z-.13f,.29f,.17f,.04f,dark);box(chest.x,chest.y+.14f,z,.16f,.07f,.10f,dark) }
            3 -> { val z=head.front+.025f; val w=(head.width*.28f).coerceIn(.085f,.15f);for(sign in listOf(-1,1)){val x=head.x+sign*w*.57f;box(x,head.y,z,w,.09f,.04f,dark);box(x,head.y,z+.025f,w*.85f,.064f,.018f,c)};box(head.x,head.y,z,.045f,.025f,.04f,dark) }
            4 -> {val z=chest.front+.045f;box(chest.x,chest.y,z,.21f,.21f,.08f,dark);box(chest.x,chest.y,z+.05f,.16f,.16f,.035f,c);box(chest.x,chest.y,z+.075f,.08f,.08f,.022f,0xffe8fbff.toInt())}
        }
        return parts+QuaterniusPart(xyz.toFloatArray(),colors.toIntArray())
    }
}
