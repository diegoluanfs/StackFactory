package com.diegoluan.stackfactory.game

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun PreloadScreen(stage: Int) {
    val green = Color(0xFF22F5A1)
    Box(Modifier.fillMaxSize().background(Color(0xFF080C20)), contentAlignment=Alignment.Center) {
        Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            for (index in 3 downTo 0) {
                Box(Modifier.width((100+index*24).dp).height(22.dp)
                    .background(neonTowerColors[index], RoundedCornerShape(5.dp)))
            }
            Spacer(Modifier.height(20.dp))
            Text("STACK FACTORY",color=Color.White,fontSize=28.sp,fontWeight=FontWeight.Bold)
            Text("ADAPTIVE ENGINE",color=green,fontSize=12.sp,letterSpacing=2.sp)
            Spacer(Modifier.height(20.dp))
            LinearProgressIndicator(progress={stage.coerceIn(0,3)/3f},modifier=Modifier.fillMaxWidth(),color=green)
            Text(when(stage) {0 -> "Inicializando..."; 1 -> "Preparando gráficos..."; 2 -> "Preparando áudio e controles..."; else -> "Pronto"},color=Color.White)
        }
    }
}
