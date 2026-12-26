package com.diegoluan.stackfactory.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source

/** A confirmation is intentional only when the player types the full word. */
internal fun deletionConfirmed(text: String): Boolean = text.trim().equals("EXCLUIR", ignoreCase = true)

/** Request only; administrative processing of associated data and Auth remains necessary. */
@Composable
fun AccountDeletionDialog(uid: String, onDismiss: () -> Unit) {
    androidx.compose.runtime.key(uid) {
        AccountDeletionConfirmation(onDismiss = onDismiss, onRequest = { complete ->
            requestAccountDeletion(uid, complete)
        })
    }
}

@Composable
internal fun AccountDeletionConfirmation(
    onDismiss: () -> Unit,
    onRequest: (complete: (Boolean, String) -> Unit) -> Unit
) {
    var confirmation by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var success by remember { mutableStateOf(false) }
    val canSend = deletionConfirmed(confirmation) && !sending && !success
    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        title = { Text(if (success) "Solicitação registrada" else "Solicitar exclusão da conta") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!success) {
                    Text("Esta ação solicita a exclusão da sua conta e dos dados associados ao StackFactory. Após o processamento, o acesso e os dados vinculados poderão ser perdidos.")
                    Text("Se a conta estiver vinculada ao Lumis Core ou a outros jogos, o atendimento verificará o alcance do pedido. Nada é excluído ao abrir esta tela.")
                    Text("Para confirmar o pedido, digite EXCLUIR. Se mudou de ideia, toque em Cancelar.")
                    OutlinedTextField(
                        value = confirmation,
                        onValueChange = { confirmation = it },
                        label = { Text("Digite EXCLUIR") },
                        modifier = Modifier.fillMaxWidth().testTag("sf_delete_confirmation"),
                        singleLine = true,
                        enabled = !sending
                    )
                }
                result?.let { Text(it, modifier = Modifier.testTag("sf_delete_result")) }
            }
        },
        confirmButton = {
            if (!success) TextButton(
                enabled = canSend,
                modifier = Modifier.testTag("sf_delete_submit"),
                onClick = {
                    if (!deletionConfirmed(confirmation) || sending || success) return@TextButton
                    sending = true
                    result = "Enviando solicitação…"
                    onRequest { accepted, message ->
                        sending = false
                        success = accepted
                        result = message
                        if (!accepted) confirmation = ""
                    }
                }
            ) {
                Text(if (sending) "Enviando…" else "Enviar solicitação",
                    color = if (canSend) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
            }
        },
        dismissButton = {
            TextButton(enabled = !sending, onClick = onDismiss, modifier = Modifier.testTag("sf_delete_cancel")) {
                Text(if (success) "Fechar" else "Cancelar")
            }
        }
    )
}

private fun requestAccountDeletion(uid: String, complete: (Boolean, String) -> Unit) {
    val invalidSession = "Sessão inválida. Entre novamente antes de solicitar a exclusão."
    val failed = "Não foi possível enviar ou verificar o pedido. Confira a conexão e tente novamente."
    try {
        val auth = FirebaseAuth.getInstance()
        fun ownsRequest(): Boolean = auth.currentUser?.let { it.uid == uid && !it.isAnonymous } == true
        if (!ownsRequest()) { complete(false, invalidSession); return }
        val ref = FirebaseFirestore.getInstance().collection("account_deletion_requests").document(uid)
        ref.get(Source.SERVER).addOnSuccessListener { snapshot ->
            if (!ownsRequest()) {
                complete(false, invalidSession)
            } else if (snapshot.exists()) {
                complete(true, "Já existe uma solicitação registrada. Consulte o suporte para acompanhar o pedido.")
            } else {
                ref.set(mapOf(
                    "uid" to uid,
                    "status" to "pending",
                    "requested_at" to FieldValue.serverTimestamp()
                )).addOnSuccessListener {
                    complete(true, "Solicitação recebida para processamento. A conta ainda não foi excluída.")
                }.addOnFailureListener { complete(false, failed) }
            }
        }.addOnFailureListener { complete(false, failed) }
    } catch (_: Exception) {
        complete(false, failed)
    }
}
