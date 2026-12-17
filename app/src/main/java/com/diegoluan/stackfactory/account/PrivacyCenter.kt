package com.diegoluan.stackfactory.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

internal object PrivacyLinks {
    const val POLICY = "https://github.com/diegoluanfs/Politicas-de-Privacidade/blob/main/Pol%C3%ADtica%20de%20Privacidade%20%E2%80%94%20StackFactory.md"
    const val DELETION = "https://forms.gle/V2kZ2H2GVbAQAjdr6"
    const val SUPPORT = "dlfs.suporte@gmail.com"
}

/** Always available, independent of authentication, telemetry, advertising and UMP. */
@Composable
fun PrivacyCenterButton() {
    var open by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    TextButton(onClick = { open = true }, modifier = Modifier.testTag("sf_privacy_center")) {
        Text("Privacidade e dados", color = Color(0xFFB7EDFF))
    }
    if (open) PrivacyCenterDialog(onDismiss = { open = false }, onOpenLink = { uriHandler.openUri(it) })
}

@Composable
internal fun PrivacyCenterDialog(onDismiss: () -> Unit, onOpenLink: (String) -> Unit) {
    var failedLink by remember { mutableStateOf<String?>(null) }
    fun open(url: String) {
        failedLink = null
        if (runCatching { onOpenLink(url) }.isFailure) failedLink = url
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Privacidade e dados") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Consulte a política e solicite a exclusão de conta e dados mesmo sem iniciar sessão.")
                TextButton(onClick = { open(PrivacyLinks.POLICY) },
                    modifier = Modifier.fillMaxWidth().testTag("sf_privacy_policy")) { Text("Política de Privacidade") }
                TextButton(onClick = { open(PrivacyLinks.DELETION) },
                    modifier = Modifier.fillMaxWidth().testTag("sf_privacy_delete_web")) { Text("Solicitar exclusão de conta e dados") }
                SelectionContainer { Text("Contato: " + PrivacyLinks.SUPPORT) }
                failedLink?.let { url ->
                    Text("Não foi possível abrir o navegador. Copie o endereço abaixo e tente novamente:")
                    SelectionContainer { Text(url, modifier = Modifier.testTag("sf_privacy_link_fallback")) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } }
    )
}
