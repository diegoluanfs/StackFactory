package com.diegoluan.stackfactory.avatar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Static 3D projection: no GL context, background animation or frame loop. */
@Composable
internal fun AvatarMeshPreview(outfit: Map<AvatarSlot, AvatarItem>, modifier: Modifier = Modifier) {
    var threeD by rememberSaveable { mutableStateOf(true) }
    var quaternius by rememberSaveable { mutableStateOf(false) }
    var yaw by rememberSaveable { mutableFloatStateOf(25f) }
    Column(modifier) {
        if(threeD) {
            if (quaternius) QuaterniusPreview(outfit, yaw, onYawChange={yaw=it}) else {
            val mesh=remember(outfit) { AvatarMesh.build(outfit) }
            val projected=remember(mesh,yaw) { AvatarMesh.project(mesh,yaw) }
            val ambient=Color((outfit[AvatarSlot.SCENE] ?: AvatarCatalog.default(AvatarSlot.SCENE)).color)
            Canvas(Modifier.fillMaxWidth().height(240.dp).testTag("avatar_mesh").semantics { contentDescription="Avatar 3D, rotação ${yaw.toInt()} graus" }) {
                drawRect(Brush.verticalGradient(listOf(Color(0xFF111C30),ambient)))
                val scale=minOf(size.width/2.8f,size.height/3.35f)
                val cx=size.width/2; val floor=size.height*.91f
                drawOval(Color.Black.copy(alpha=.35f),Offset(cx-scale*.8f,floor-scale*.10f),Size(scale*1.6f,scale*.24f))
                for(face in projected) {
                    val path=Path().apply {
                        face.vertices.forEachIndexed { i,v -> if(i==0)moveTo(cx+v.x*scale,floor-v.y*scale) else lineTo(cx+v.x*scale,floor-v.y*scale) };close()
                    }
                    val c=Color(face.color)
                    drawPath(path,Color(c.red*face.light,c.green*face.light,c.blue*face.light,c.alpha))
                }
            }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal=8.dp), horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(onClick={yaw=AvatarMesh.angle(yaw-45f)},modifier=Modifier.testTag("avatar_rotate_left")){Text("Girar −45°")}
                TextButton(onClick={yaw=25f},modifier=Modifier.testTag("avatar_rotate_reset")){Text("Centralizar")}
                TextButton(onClick={yaw=AvatarMesh.angle(yaw+45f)},modifier=Modifier.testTag("avatar_rotate_right")){Text("+45°")}
            }
            Slider(value=yaw,onValueChange={yaw=it},valueRange=0f..360f,modifier=Modifier.padding(horizontal=12.dp).testTag("avatar_rotation"))
        } else AvatarPortrait(outfit,Modifier.fillMaxWidth().height(240.dp).testTag("avatar_vector"))
        if (threeD) TextButton(onClick={quaternius=!quaternius},modifier=Modifier.testTag("avatar_toggle_quaternius")) { Text(if(quaternius) "Usar modelo original" else "Experimentar Quaternius 3D") }
        TextButton(onClick={threeD=!threeD},modifier=Modifier.testTag("avatar_toggle_renderer")) { Text(if(threeD)"Usar prévia 2D" else "Usar prévia 3D") }
    }
}
