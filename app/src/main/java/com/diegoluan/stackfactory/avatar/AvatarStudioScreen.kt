package com.diegoluan.stackfactory.avatar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegoluan.stackfactory.lumis.LumisRepository
import com.diegoluan.stackfactory.lumis.LumisRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Ink = Color(0xFF090F1D)
private val Panel = Color(0xFF182438)
private val Accent = Color(0xFF54E4D1)
private val Muted = Color(0xFFBAC8DB)
private val Gold = Color(0xFFFFCA69)
private fun money(units: Long) = "${LumisRules.formatUnits(units)} LM"
private fun rarityColor(rarity: AvatarRarity) = when (rarity) {
    AvatarRarity.COMMON -> Muted
    AvatarRarity.UNCOMMON -> Accent
    AvatarRarity.RARE -> Color(0xFF84B9FF)
    AvatarRarity.EPIC -> Color(0xFFC3A5FF)
    AvatarRarity.LEGENDARY -> Gold
}

@Composable
fun AvatarStudioScreen(repository: LumisRepository, dayKey: () -> String, onClose: () -> Unit) {
    var inventory by remember(repository) { mutableStateOf<AvatarInventory?>(null) }
    var category by remember { mutableStateOf(AvatarSlot.TOP) }
    var previewId by remember { mutableStateOf<String?>(null) }
    var confirmId by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var loadAttempt by remember { mutableIntStateOf(0) }
    var ownedOnly by remember { mutableStateOf(false) }
    var showCollections by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    BackHandler(enabled = !showCollections) { if (!busy) { if(confirmId != null) confirmId = null else onClose() } }
    LaunchedEffect(repository, loadAttempt) {
        busy = true
        try { inventory = withContext(Dispatchers.IO) { repository.avatarInventory() }; message = null }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { message = "Não foi possível carregar o inventário. Tente novamente." }
        finally { busy = false }
    }
    fun perform(item: AvatarItem, purchase: Boolean) {
        if(busy) return
        busy = true
        confirmId = null
        scope.launch {
            try {
                val purchaseDay = if (purchase) dayKey() else ""
                val result = withContext(Dispatchers.IO) {
                    val feedback = if (purchase) when (repository.purchaseAvatarItem(item.id, purchaseDay)) {
                        AvatarPurchaseResult.PURCHASED -> "Compra concluída. O item está no seu inventário."
                        AvatarPurchaseResult.ALREADY_OWNED -> "Você já possui esse item."
                        AvatarPurchaseResult.INSUFFICIENT_FUNDS -> "Saldo insuficiente. Jogue para conquistar mais Lumis."
                        AvatarPurchaseResult.UNKNOWN_ITEM -> "Item indisponível."
                    } else if(repository.equipAvatarItem(item.id)) "Personalização salva." else "Adquira o item antes de equipá-lo."
                    repository.avatarInventory() to feedback
                }
                inventory = result.first
                message = result.second
                if(!purchase) previewId = null
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = "Não foi possível concluir. Atualize o inventário antes de tentar novamente."; inventory = null }
            finally { busy = false }
        }
    }
    if (showCollections) {
        AvatarCollectionsScreen(repository, dayKey) {
            inventory = null
            busy = true
            showCollections = false
            previewId = null
            loadAttempt++
        }
        return
    }
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding().padding(horizontal=16.dp, vertical=12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton(onClick=onClose, enabled=!busy, modifier=Modifier.testTag("avatar_close")) { Text("VOLTAR", color=Accent) }
            Text(inventory?.let { money(it.balanceUnits) } ?: "— LM", modifier=Modifier.testTag("avatar_balance"), color=Gold, fontWeight=FontWeight.Bold, fontSize=17.sp)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).testTag("avatar_scroll"), verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("AVATAR STUDIO", color=Color.White, fontSize=25.sp, fontWeight=FontWeight.Black)
            Text("Vista seu operador. Crie sua identidade.", color=Muted, fontSize=13.sp)
            val current = inventory
            if (current == null) {
                if(busy) CircularProgressIndicator(color=Accent)
                message?.let { Text(it, color=Muted) }
                OutlinedButton(onClick={loadAttempt++},enabled=!busy) { Text("Atualizar inventário", color=Accent) }
            } else {
                val preview = previewId?.let(AvatarCatalog::find)
                val outfit = AvatarSlot.entries.associateWith { slot -> preview?.takeIf { it.slot == slot } ?: current.equipped(slot) }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel)) {
                    AvatarMeshPreview(outfit, Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(preview?.title ?: "Meu operador",color=Color.White,fontWeight=FontWeight.Bold)
                            Text(if(preview != null) "Prévia • não altera o equipamento" else "Personalização equipada",color=Muted,fontSize=11.sp)
                        }
                        if(preview != null) TextButton(onClick={previewId=null},enabled=!busy,modifier=Modifier.testTag("avatar_clear_preview")) { Text("Limpar",color=Accent) }
                    }
                }
                OutlinedButton(onClick = { showCollections = true }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().testTag("avatar_collections")) { Text("COLEÇÕES", color = Accent) }
                Text("${AvatarCatalog.items.count { current.owns(it) }} / ${AvatarCatalog.items.size} itens disponíveis", color=Muted, fontSize=12.sp)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.horizontalScroll(rememberScrollState())) {
                    AvatarSlot.entries.forEach { slot ->
                        FilterChip(modifier=Modifier.testTag("avatar_slot_${slot.name}"),selected=slot==category,onClick={category=slot;previewId=null},label={Text(slot.title)},enabled=!busy)
                    }
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Somente meu inventário", color=Muted, modifier=Modifier.weight(1f))
                    Switch(modifier=Modifier.testTag("avatar_owned_only"),checked=ownedOnly,onCheckedChange={ownedOnly=it;previewId=null},enabled=!busy)
                }
                message?.let { Text(it, color=Accent, fontSize=13.sp) }
                AvatarCatalog.items.filter { it.slot == category && (!ownedOnly || current.owns(it)) }.forEach { item ->
                    val owned=current.owns(item)
                    val equipped=current.equipped(item.slot).id==item.id
                    val selected=previewId==item.id
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Panel).border(if(selected) 2.dp else 1.dp,if(selected) Accent else Color(0xFF344359),RoundedCornerShape(12.dp)).padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            QuaterniusThumbnail(outfit.getValue(AvatarSlot.BODY), item)
                            Column(Modifier.weight(1f)) {
                                Text(item.title,color=Color.White,fontWeight=FontWeight.SemiBold)
                                Text(item.rarity.title,color=rarityColor(item.rarity),fontSize=12.sp)
                            }
                            Text(if(equipped) "Equipado" else if(owned) "Adquirido" else money(item.priceUnits.toLong()),color=if(owned) Accent else Gold,fontSize=12.sp)
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick={previewId=item.id},modifier=Modifier.weight(1f).testTag("avatar_preview_${item.id}"),enabled=!busy) { Text("Prévia",color=Accent) }
                            if(!equipped) Button(onClick={ if(owned) perform(item,false) else confirmId=item.id },modifier=Modifier.weight(1f).testTag("avatar_action_${item.id}"),enabled=!busy && (owned || current.balanceUnits>=item.priceUnits),colors=ButtonDefaults.buttonColors(containerColor=Accent,contentColor=Ink)) {
                                Text(if(owned) "Equipar" else if(current.balanceUnits>=item.priceUnits) "Comprar" else "Sem saldo",fontSize=12.sp)
                            }
                        }
                    }
                }
                Text("Itens cosméticos, sem efeito no recorde ou nas regras do jogo. Inventário e saldo locais deste dispositivo; ainda não há restauração na nuvem.",color=Muted,fontSize=11.sp)
                Spacer(Modifier.height(12.dp))
            }
        }
    }
    val confirmItem = confirmId?.let(AvatarCatalog::find)
    if(confirmItem != null) AlertDialog(
        onDismissRequest={confirmId=null},title={Text("Confirmar compra")},
        text={Text("Adquirir ${confirmItem.title} por ${money(confirmItem.priceUnits.toLong())}? O débito é definitivo e o item ficará no inventário local.")},
        confirmButton={TextButton(onClick={perform(confirmItem,true)},enabled=!busy,modifier=Modifier.testTag("avatar_confirm_purchase")){Text("COMPRAR")}},
        dismissButton={TextButton(onClick={confirmId=null},modifier=Modifier.testTag("avatar_cancel_purchase")){Text("CANCELAR")}}
    )
}
