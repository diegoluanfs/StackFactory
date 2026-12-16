package com.diegoluan.stackfactory.avatar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegoluan.stackfactory.lumis.LumisRepository
import com.diegoluan.stackfactory.lumis.LumisRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun lm(n: Long) = "${LumisRules.formatUnits(n)} LM"

@Composable
internal fun AvatarCollectionsScreen(repository: LumisRepository, dayKey: () -> String, onClose: () -> Unit) {
    var inventory by remember(repository) { mutableStateOf<AvatarInventory?>(null) }
    var selected by remember { mutableStateOf(AvatarCollections.all.first()) }
    var pending by remember { mutableStateOf<Pair<String, Long>?>(null) }
    var busy by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val ink = Color(0xFF090F1D); val accent = Color(0xFF54E4D1); val muted = Color(0xFFBAC8DB)
    BackHandler { if (!busy) { if (pending != null) pending = null else onClose() } }
    LaunchedEffect(repository, attempt) {
        busy = true
        try { inventory = withContext(Dispatchers.IO) { repository.avatarInventory() }; message = "" }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { inventory = null; message = "Não foi possível carregar as coleções." }
        finally { busy = false }
    }
    fun execute(id: String, price: Long?) {
        if (busy) return
        busy = true; pending = null
        scope.launch {
            try {
                val day = if (price != null) dayKey() else ""
                val result = withContext(Dispatchers.IO) {
                    val feedback = if (price != null) when (repository.purchaseCollection(id, price, day)) {
                        CollectionPurchaseResult.PURCHASED -> "Coleção adquirida."
                        CollectionPurchaseResult.ALREADY_OWNED -> "Você já possui todas as peças."
                        CollectionPurchaseResult.INSUFFICIENT_FUNDS -> "Saldo insuficiente."
                        CollectionPurchaseResult.PRICE_CHANGED -> "Preço atualizado. Confirme novamente."
                        CollectionPurchaseResult.UNKNOWN_COLLECTION -> "Coleção indisponível."
                    } else if (repository.equipCollection(id)) "Coleção equipada." else "Adquira todas as peças antes de equipar."
                    repository.avatarInventory() to feedback
                }
                inventory = result.first; message = result.second
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { inventory = null; message = "Não foi possível concluir. Atualize o inventário." }
            finally { busy = false }
        }
    }
    Column(Modifier.fillMaxSize().background(ink).safeDrawingPadding().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onClose, enabled = !busy, modifier = Modifier.testTag("collections_close")) { Text("VOLTAR", color = accent) }
            Text(inventory?.let { lm(it.balanceUnits) } ?: "— LM", color = Color(0xFFFFCA69), modifier = Modifier.testTag("collections_balance"))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).testTag("collections_scroll"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("COLEÇÕES", color = Color.White, fontSize = 24.sp)
            Text("Experimente conjuntos completos. Pague apenas pelas peças que faltam, com desconto de 20%.", color = muted)
            val current = inventory
            if (current == null) {
                if (busy) CircularProgressIndicator(color = accent)
                OutlinedButton(onClick = { attempt++ }, enabled = !busy) { Text("Atualizar", color = accent) }
            } else {
                for (collection in AvatarCollections.all) {
                    val quote = AvatarCollections.quote(collection, current.purchasedIds)
                    FilterChip(selected = selected.id == collection.id, enabled = !busy, onClick = { selected = collection },
                        label = { Text("${collection.title} • ${if (quote.complete) "Completa" else lm(quote.costUnits)}") },
                        modifier = Modifier.fillMaxWidth().testTag("collection_select_${collection.id}"))
                }
                val quote = AvatarCollections.quote(selected, current.purchasedIds)
                Text(selected.title, color = Color.White, fontSize = 20.sp)
                AvatarMeshPreview(AvatarCollections.preview(selected, current), Modifier.fillMaxWidth())
                Text("Prévia — não altera a roupa equipada.", color = muted, fontSize = 12.sp)
                AvatarCollections.pieces(selected).forEach { item ->
                    Text("${item.title} • ${if (current.owns(item)) "Adquirido" else lm(AvatarCollections.discountedUnits(item))}", color = muted)
                }
                Text("${selected.itemIds.size - quote.missing.size}/${selected.itemIds.size} peças adquiridas", color = accent)
                if (!quote.complete) {
                    Text("Preço avulso: ${lm(quote.regularUnits)} • Economia: ${lm(quote.savingsUnits)}", color = muted)
                    Button(onClick = { pending = selected.id to quote.costUnits },
                        enabled = !busy && current.balanceUnits >= quote.costUnits,
                        modifier = Modifier.fillMaxWidth().testTag("collection_buy")) {
                        Text(if (current.balanceUnits >= quote.costUnits) "COMPRAR POR ${lm(quote.costUnits)}" else "SALDO INSUFICIENTE")
                    }
                } else Button(onClick = { execute(selected.id, null) }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().testTag("collection_equip")) { Text("EQUIPAR COLEÇÃO") }
                Text("Itens cosméticos permanentes, sem vantagens competitivas. Saldo e inventário locais.", color = muted, fontSize = 12.sp)
            }
            Text(message, color = accent, modifier = Modifier.testTag("collections_message"))
        }
    }
    val confirmation = pending
    if (confirmation != null) AlertDialog(
        onDismissRequest = { pending = null }, title = { Text("Confirmar coleção") },
        text = { Text("Comprar as peças que faltam de ${AvatarCollections.find(confirmation.first)?.title} por ${lm(confirmation.second)}? O débito é definitivo.") },
        confirmButton = { TextButton(onClick = { execute(confirmation.first, confirmation.second) }, modifier = Modifier.testTag("collection_confirm")) { Text("COMPRAR") } },
        dismissButton = { TextButton(onClick = { pending = null }, modifier = Modifier.testTag("collection_cancel")) { Text("CANCELAR") } }
    )
}
