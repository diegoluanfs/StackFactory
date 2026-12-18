package com.diegoluan.stackfactory.game

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Optional technique guide using the real scoring and overlap rules; no tracking. */
@Composable
fun StackTechniqueButton() {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = Modifier.testTag("sf_technique_open")) {
        Text("Técnica de jogo", color = Color(0xFFB7EDFF))
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Técnica de empilhamento", modifier = Modifier.testTag("sf_technique_title")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Tempo de reação", fontWeight = FontWeight.Bold)
                Text("Observe a trajetória horizontal e toque quando o bloco estiver alinhado com a torre.")
                Text("Precisão do encaixe", fontWeight = FontWeight.Bold)
                Text("Normalmente, apenas a área sobreposta permanece e define a largura do próximo bloco. Algumas habilidades recuperam ou protegem essa largura.")
                Text("Estratégia de habilidades", fontWeight = FontWeight.Bold)
                Text("Encaixes válidos aumentam a pontuação e a experiência. Encaixes de alta precisão dão experiência adicional. Ao subir de nível, escolha uma das habilidades disponíveis para a partida.")
                Text("Recordes", fontWeight = FontWeight.Bold)
                Text("Priorize encaixes consistentes e adapte as escolhas ao estado da torre. Os cosméticos não aumentam a pontuação.")
            }
        },
        confirmButton = {
            TextButton(onClick = { open = false }, modifier = Modifier.testTag("sf_technique_close")) {
                Text("Fechar")
            }
        }
    )
}
