package com.diegoluan.stackfactory.telemetry

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/** Recommended first-run choice, never implicit remote collection. */
@Composable
internal fun StatisticsConsentDialog(onChoice: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = { onChoice(false) },
        title = { Text("Ativar estatísticas?") },
        text = { Text("Recomendamos ativar estatísticas de uso e relatórios de falhas para melhorar o jogo. São opcionais e não personalizam anúncios. Você pode desativá-las em Minha conta a qualquer momento.") },
        confirmButton = {
            TextButton(onClick = { onChoice(true) }, modifier = Modifier.testTag("sf_stats_accept")) { Text("Ativar estatísticas") }
        },
        dismissButton = {
            TextButton(onClick = { onChoice(false) }, modifier = Modifier.testTag("sf_stats_decline")) { Text("Agora não") }
        }
    )
}
