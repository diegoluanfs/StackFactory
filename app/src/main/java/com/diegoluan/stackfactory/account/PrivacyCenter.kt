package com.diegoluan.stackfactory.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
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
fun PrivacyCenterButton(accountUid: String? = null) {
    var open by remember(accountUid) { mutableStateOf(false) }
    var deletionOpen by remember(accountUid) { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    TextButton(onClick = { open = true }, modifier = Modifier.testTag("sf_privacy_center")) {
        Text("Privacidade e dados", color = Color(0xFFB7EDFF))
    }
    if (open) PrivacyCenterDialog(
        onDismiss = { open = false },
        onOpenLink = { uriHandler.openUri(it) },
        onRequestDeletion = if (accountUid != null) {
            { open = false; deletionOpen = true }
        } else null
    )
    if (deletionOpen && accountUid != null) {
        AccountDeletionDialog(uid = accountUid, onDismiss = { deletionOpen = false })
    }
}

@Composable
internal fun PrivacyCenterDialog(
    onDismiss: () -> Unit,
    onOpenLink: (String) -> Unit,
    onRequestDeletion: (() -> Unit)? = null
) {
    var failedLink by remember { mutableStateOf<String?>(null) }
    fun open(url: String) {
        failedLink = null
        if (runCatching { onOpenLink(url) }.isFailure) failedLink = url
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Privacidade e dados") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Consulte a política de privacidade e gerencie seus dados.")
                TextButton(onClick = { open(PrivacyLinks.POLICY) },
                    modifier = Modifier.fillMaxWidth().testTag("sf_privacy_policy")) { Text("Política de Privacidade") }
                SelectionContainer { Text("Contato: " + PrivacyLinks.SUPPORT) }
                androidx.compose.material3.HorizontalDivider()
                Text("Exclusão da conta", style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
                if (onRequestDeletion != null) {
                    Text("Revise as consequências antes de enviar uma solicitação.")
                    TextButton(onClick = onRequestDeletion,
                        modifier = Modifier.fillMaxWidth().testTag("sf_privacy_delete_account")) {
                        Text("Solicitar exclusão de conta e dados")
                    }
                } else {
                    Text("O formulário externo permite solicitar a exclusão sem iniciar sessão. Abrir o formulário não envia a solicitação.")
                    TextButton(onClick = { open(PrivacyLinks.DELETION) },
                        modifier = Modifier.fillMaxWidth().testTag("sf_privacy_delete_web")) {
                        Text("Abrir formulário de exclusão")
                    }
                }
                failedLink?.let { url ->
                    Text("Não foi possível abrir o navegador. Copie o endereço abaixo e tente novamente:")
                    SelectionContainer { Text(url, modifier = Modifier.testTag("sf_privacy_link_fallback")) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } }
    )
}
