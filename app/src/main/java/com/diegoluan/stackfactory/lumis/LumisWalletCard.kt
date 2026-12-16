package com.diegoluan.stackfactory.lumis

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Gold = Color(0xFFFBBF24)
private val Navy = Color(0xFF101B2D)
private val Muted = Color(0xFFB7C7DD)

/** Carteira de recompensas locais; não representa o saldo de uma conta global. */
@Composable
fun LumisWalletCard(snapshot: LumisSnapshot, accountScoped: Boolean = false) {
    var detailsOpen by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Navy)
        .border(1.dp, Color(0xFF40516A), shape).clickable { detailsOpen = true }
        .padding(16.dp).testTag("sf_wallet_card"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Box(
                Modifier.size(44.dp).clip(CircleShape).background(Gold.copy(alpha = .12f)),
                contentAlignment = Alignment.Center) { Text("✦", color = Gold, fontSize = 26.sp) }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text("CARTEIRA LUMIS · LOCAL", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("${LumisRules.formatUnits(snapshot.balanceUnits)} LM", color = Color.White,
                    fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.testTag("sf_wallet_balance"))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Hoje +${LumisRules.formatUnits(snapshot.earnedTodayUnits)} LM", color = Gold,
                fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text("Extrato ›", color = Color(0xFF75E9FF), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
    if (detailsOpen) {
        AlertDialog(onDismissRequest = { detailsOpen = false },
            containerColor = Navy, titleContentColor = Color.White, textContentColor = Muted,
            title = { Text("Carteira Lumis", fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (accountScoped) "SALDO LOCAL DESTA CONTA" else "SALDO LOCAL DO VISITANTE", color = Muted, fontSize = 11.sp)
                    Text("${LumisRules.formatUnits(snapshot.balanceUnits)} LM", color = Color.White,
                        fontWeight = FontWeight.ExtraBold, fontSize = 28.sp, modifier = Modifier.testTag("sf_wallet_detail_balance"))
                    Text("Recebido hoje: +${LumisRules.formatUnits(snapshot.earnedTodayUnits)} LM", color = Gold, fontSize = 13.sp)
                    Text("ÚLTIMAS MOVIMENTAÇÕES", color = Color(0xFF75E9FF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    if (snapshot.recentEvents.isEmpty()) Text("Nenhuma movimentação registrada.", modifier = Modifier.testTag("sf_wallet_empty"))
                    snapshot.recentEvents.forEachIndexed { index, event ->
                        val credit = event.deltaUnits > 0
                        Row(Modifier.fillMaxWidth().background(Color(0xFF19283E), RoundedCornerShape(12.dp))
                            .padding(10.dp).testTag("sf_wallet_event_$index"), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(event.label, color = Color.White, fontSize = 13.sp)
                                Text("${event.dayKey} · ${if (credit) "Crédito" else "Débito"}", color = Muted, fontSize = 11.sp)
                            }
                            Text("${if (credit) "+" else ""}${LumisRules.formatUnits(event.deltaUnits)} LM",
                                fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                color = if (credit) Color(0xFF85E4AF) else Color(0xFFFFC5A3))
                        }
                    }
                    Text("COMO GANHAR", color = Color(0xFF75E9FF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text("Bronze (40 pontos): +0,10 LM\nPrata (75 pontos): +0,20 LM\nOuro (100 pontos): +0,30 LM\nA cada 7 dias consecutivos: +0,50 LM", fontSize = 12.sp)
                    Text("Vale somente o melhor selo do dia. Ao melhorar de selo, você recebe a diferença.", fontSize = 12.sp)
                    Text("Lumis são recompensas gratuitas locais, sem valor em dinheiro. A carteira anterior permanece no modo offline; não há transferência automática entre contas ou para o Core. Personalizações locais não são restauradas pelo backup de recordes.", fontSize = 12.sp)
                }
            }, confirmButton = { TextButton(onClick = { detailsOpen = false }, modifier = Modifier.testTag("sf_wallet_close")) {
                Text("Fechar", color = Color(0xFF75E9FF))
            } })
    }
}
