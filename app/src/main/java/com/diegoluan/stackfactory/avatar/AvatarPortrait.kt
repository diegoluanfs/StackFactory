package com.diegoluan.stackfactory.avatar

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** Original vector art, no third-party models, textures or GPU engine. */
@Composable
fun AvatarPortrait(outfit: Map<AvatarSlot, AvatarItem>, modifier: Modifier = Modifier) {
    Canvas(modifier.semantics { contentDescription = "Prévia do avatar: " + outfit.values.joinToString { it.title } }) {
        val s = minOf(size.width / 300f, size.height / 300f)
        val ox = (size.width - 300f * s) / 2f
        val oy = (size.height - 300f * s) / 2f
        fun p(x: Number, y: Number) = Offset(ox + x.toFloat()*s, oy + y.toFloat()*s)
        fun rect(c: Color,x: Number,y: Number,w: Number,h: Number,r: Float=0f) = drawRoundRect(c,p(x,y),Size(w.toFloat()*s,h.toFloat()*s),CornerRadius(r*s))
        fun poly(c: Color,vararg coords: Int) {
            val path = Path().apply { moveTo(p(coords[0],coords[1]).x,p(coords[0],coords[1]).y); for (i in 2 until coords.size step 2) lineTo(p(coords[i],coords[i+1]).x,p(coords[i],coords[i+1]).y); close() }
            drawPath(path,c)
        }
        fun circle(c: Color,x: Number,y: Number,r: Number) = drawCircle(c,r.toFloat()*s,p(x,y))
        fun selected(slot: AvatarSlot) = outfit[slot] ?: AvatarCatalog.default(slot)
        fun color(slot: AvatarSlot) = Color(selected(slot).color)
        val dark = Color(0xFF111C30)
        val light = Color(0xFFE7F1FD)
        val scene = selected(AvatarSlot.SCENE)
        val ambient = Color(scene.color)
        drawRect(Brush.verticalGradient(listOf(dark,ambient)))
        when(scene.variant) {
            1 -> { for (x in listOf(25,65,245,275)) { rect(Color(0xFF675344),x-4,118,8,110); poly(Color(0xFF3A805D),x,42,x-30,151,x+30,151); poly(Color(0xFF51976C),x,80,x-25,176,x+25,176) } }
            2 -> { circle(Color(0xFFF8D59A),235,53,25); poly(Color(0xFFB49161),0,176,80,110,164,196,230,128,300,179,300,253,0,253) }
            3 -> { for (i in 0..20) circle(light.copy(alpha=.45f),(i*47+8)%285,(i*31+4)%150,1.5f); circle(Color(0xFF877CBE),234,73,38); circle(dark,220,65,31); rect(Color(0xFF64748B),16,190,268,5,2f) }
            4 -> { for (i in 0..7) { val x=i*40; val h=65+(i*37)%90; rect(Color(0xFF252A48),x,214-h,34,h); for(j in 0..3) rect(Color(0xFFBF78EB).copy(alpha=.6f),x+6,220-h+j*15,8,3) } }
            else -> { for(x in listOf(20,65,235,280)) rect(Color(0xFF526477).copy(alpha=.6f),x-4,22,8,205); rect(Color(0xFF618299),0,170,300,5); for(x in 0..8) rect(Color(0xFFB4C6D8).copy(alpha=.18f),x*38,45,2,126) }
        }
        drawOval(Color.Black.copy(alpha=.38f),p(64,246),Size(172*s,28*s))
        drawOval(Color(0xFF85C5D7).copy(alpha=.25f),p(55,241),Size(190*s,33*s),style=androidx.compose.ui.graphics.drawscope.Stroke(width=1.5f*s))
        val skin = color(AvatarSlot.BODY)
        val top = color(AvatarSlot.TOP)
        val legs = color(AvatarSlot.LEGS)
        val boots = color(AvatarSlot.BOOTS)
        val accent = Color(0xFF55E6D5)
        val slim = selected(AvatarSlot.BODY).variant == 1
        val a = if(slim) 5 else 0
        if(selected(AvatarSlot.ACCESSORY).variant == 2) rect(color(AvatarSlot.ACCESSORY),100,105,100,75,13f)
        // Legs, boots and their geometric shading.
        poly(legs,112,170,148,170,142,235,109,235)
        poly(legs,152,170,188,170,191,235,158,235)
        poly(Color.Black.copy(alpha=.18f),136,177,148,177,142,235,130,235)
        poly(Color.Black.copy(alpha=.18f),176,177,188,177,191,235,179,235)
        if(selected(AvatarSlot.LEGS).variant != 0) {
            rect(legs.copy(alpha=1f),114,192,25,22,3f); rect(Color.White.copy(alpha=.25f),116,194,21,4,1f)
            rect(Color.White.copy(alpha=.23f),161,194,24,4,1f)
        }
        rect(boots,103,226,43,26,5f); rect(boots,154,226,43,26,5f)
        rect(Color(0xFF101826),101,246,47,7,2f); rect(Color(0xFF101826),152,246,47,7,2f)
        if(selected(AvatarSlot.BOOTS).variant != 0) { rect(accent.copy(alpha=.8f),109,239,30,3,1f); rect(accent.copy(alpha=.8f),160,239,30,3,1f) }
        // Torso and separate sleeves.
        poly(top,109+a,106,128,98,172,98,191-a,106,184-a,175,116+a,175)
        poly(Color.Black.copy(alpha=.22f),172,98,191-a,106,184-a,175,168,175)
        poly(top,109+a,106,89+a,120,85+a,165,104+a,171,119+a,126)
        poly(top,191-a,106,211-a,120,215-a,165,196-a,171,181-a,126)
        rect(skin,85+a,161,20,22,6f); rect(skin,195-a,161,20,22,6f)
        rect(Color(0xFF17263A),116+a,170,68-2*a,10,2f)
        rect(Color(0xFFB4C6D8),144,171,12,8,1f)
        poly(Color.White.copy(alpha=.25f),129,100,150,115,171,100,160,121,140,121)
        when(selected(AvatarSlot.TOP).variant) {
            1 -> { rect(light,118+a,128,64-2*a,5); rect(light,118+a,147,64-2*a,5) }
            2 -> { rect(Color(0xFFB1CBA3),124+a,127,20,18,2f); rect(Color(0xFFB1CBA3),156-a,127,20,18,2f) }
            3 -> { poly(accent,126,121,134,121,134,149,150,158,166,149,166,121,174,121,174,154,150,169,126,154) }
            4 -> { poly(Color(0xFFFFDA79),118+a,112,150,124,182-a,112,177,153,150,166,123,153); circle(Color(0xFF805927),150,139,10); circle(accent,150,139,5) }
            else -> rect(light.copy(alpha=.65f),126,130,15,3)
        }
        // Head and helmet geometry.
        rect(skin,140,89,20,17,3f)
        poly(skin,124,48,176,48,183,62,180,88,166,101,134,101,120,88,117,62)
        poly(Color.Black.copy(alpha=.13f),168,48,176,48,183,62,180,88,166,101,160,101,170,82)
        rect(dark,130,72,6,5,2f); rect(dark,164,72,6,5,2f)
        rect(Color(0xFF744733),145,88,10,3,1f)
        val head=color(AvatarSlot.HEAD)
        when(selected(AvatarSlot.HEAD).variant) {
            0 -> poly(head,116,65,118,48,130,39,167,39,180,49,184,65,170,58,153,51,130,60,124,70)
            1 -> { poly(head,114,61,121,42,135,33,165,33,179,42,186,61); rect(head,110,58,80,9,3f); rect(light.copy(alpha=.5f),145,34,10,22,2f) }
            2 -> { rect(head,119,41,62,23,9f); rect(head,113,60,80,7,3f) }
            3 -> { rect(dark,115,62,70,24,6f); rect(head,119,67,62,12,3f); rect(light.copy(alpha=.65f),127,69,24,3,1f) }
            4 -> { rect(head,110,35,80,69,18f); rect(dark,118,51,64,43,11f); rect(accent.copy(alpha=.75f),122,57,56,4,2f); rect(head,107,61,9,18,3f); rect(head,184,61,9,18,3f) }
        }
        val acc=selected(AvatarSlot.ACCESSORY)
        when(acc.variant) {
            1 -> { rect(Color(acc.color),158,122,13,17,2f); rect(light,160,125,9,3) }
            2 -> { rect(Color(acc.color),118+a,109,8,56,2f); rect(Color(acc.color),174-a,109,8,56,2f) }
            3 -> { rect(dark,123,72,24,12,4f); rect(dark,153,72,24,12,4f); rect(Color(acc.color),126,75,18,5,1f); rect(Color(acc.color),156,75,18,5,1f); rect(dark,147,75,6,3) }
            4 -> { circle(dark,150,139,14); circle(Color(acc.color),150,139,10); circle(light,150,139,4) }
        }
    }
}
