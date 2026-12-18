package com.diegoluan.lumis

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Uses the existing authenticated UID and the authoritative server catalog, never a cached grant. */
@Composable
internal fun LumisStoreCard(onProfileRefresh: () -> Unit) {
    val activity = LocalActivity.current ?: return
    if (!BillingReleasePolicy.approved(activity)) return
    val auth = remember { runCatching { FirebaseAuth.getInstance() }.getOrNull() } ?: return
    var uid by remember(auth) { mutableStateOf(auth.currentUser?.takeUnless { it.isAnonymous }?.uid) }
    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { uid = it.currentUser?.takeUnless { person -> person.isAnonymous }?.uid }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }
    val owner = uid ?: return
    val client = remember(auth, owner) { runCatching { LumisClient(auth, "stackfactory") }.getOrNull() } ?: return
    val scope = rememberCoroutineScope()
    var view by remember(owner) { mutableStateOf<Map<String, Any?>>(emptyMap()) }
    var busy by remember(owner) { mutableStateOf(false) }
    var message by remember(owner) { mutableStateOf("") }
    var opened by remember(owner) { mutableStateOf(false) }

    fun execute(action: suspend () -> Map<String, Any?>) {
        if (busy || client.uid != owner) return
        busy = true
        message = ""
        scope.launch {
            try {
                val next = action()
                if (client.uid == owner) {
                    view = next
                    onProfileRefresh()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (client.uid == owner) message = "Operação não concluída. Se houve pagamento, use Restaurar compras."
            } finally {
                if (client.uid == owner) busy = false
            }
        }
    }

    Column {
        TextButton(onClick = {
            opened = !opened
            if (opened) execute { client.join(owner) }
        }, enabled = !busy) { Text("Loja de cosméticos globais") }
        if (opened) {
            val catalog = runCatching { PurchasePolicy.catalog(view["products"]) }.getOrDefault(emptyMap())
            val owned = (view["items"] as? List<*>)?.filterIsInstance<String>().orEmpty()
            if (catalog.isEmpty() && !busy) Text("Catálogo indisponível ou vazio. Atualize para tentar novamente.")
            for ((sku, item) in catalog) {
                if (item in owned) Text("$item • adquirido")
                else Button(onClick = { execute { LumisBilling(activity, client).buy(sku) } },
                    enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Ver preço no Google Play: $item") }
            }
            TextButton(onClick = { execute { LumisBilling(activity, client).restore() } }, enabled = !busy) {
                Text("Restaurar compras")
            }
            TextButton(onClick = { execute { client.join(owner) } }, enabled = !busy) { Text("Atualizar catálogo") }
            if (busy) Text("Aguarde…")
            if (message.isNotBlank()) Text(message)
        }
    }
}
