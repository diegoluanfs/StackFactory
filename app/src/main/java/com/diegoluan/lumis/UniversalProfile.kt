package com.diegoluan.lumis

import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.diegoluan.stackfactory.R
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val pictures = mapOf("classic" to R.drawable.lumis_classic,"sage" to R.drawable.lumis_sage,"blue" to R.drawable.lumis_blue,"golden_crown" to R.drawable.lumis_golden_crown,"paw_ears" to R.drawable.lumis_paw_ears)
/** Mount in the existing avatar position, not a second auth controller. */
@Composable
fun UniversalAvatar(auth: FirebaseAuth, onExistingLogin: () -> Unit, modifier: Modifier = Modifier) {
    var uid by remember(auth) { mutableStateOf(auth.currentUser?.takeUnless { it.isAnonymous }?.uid) }
    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { uid = it.currentUser?.takeUnless { u -> u.isAnonymous }?.uid }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }
    val activity = LocalActivity.current
    var refreshTick by remember { mutableIntStateOf(0) }
    DisposableEffect(activity) {
        val owner=activity as? LifecycleOwner
        val listener=LifecycleEventObserver { _, event -> if(event==Lifecycle.Event.ON_RESUME) refreshTick++ }
        owner?.lifecycle?.addObserver(listener)
        onDispose { owner?.lifecycle?.removeObserver(listener) }
    }
    val client = remember(auth) { LumisClient(auth,"stackfactory") }
    var view by remember(uid) { mutableStateOf<Map<String,Any?>>(emptyMap()) }
    var show by remember(uid) { mutableStateOf(false) }
    var busy by remember(uid) { mutableStateOf(false) }
    var message by remember(uid) { mutableStateOf("") }
    var deletion by remember(uid) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val activeUid = uid
    fun perform(action: suspend () -> Map<String,Any?>, deletionRequest: Boolean = false) {
        if (busy || activeUid == null) return
        busy = true; message = ""
        scope.launch {
            try {
                val next = action()
                if (client.uid == activeUid) { if (deletionRequest) message = "Solicitação registrada; exclusão pendente." else view = next }
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { if (client.uid == activeUid) message = "Não foi possível sincronizar. Tente novamente." }
            finally { if (client.uid == activeUid) busy = false }
        }
    }
    LaunchedEffect(uid,refreshTick) {
        if (uid != null && !busy) {
            busy = true
            try { val next = client.join(); if (client.uid == activeUid) view = next }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "Perfil universal indisponível." }
            finally { busy = false }
        }
    }
    val avatar = view["avatarId"] as? String ?: "classic"
    Image(painterResource(pictures[avatar] ?: R.drawable.lumis_classic),"Perfil universal",modifier.size(48.dp).clickable { if (uid == null) onExistingLogin() else { show = true; perform({client.join()}) } })
    if (show) {
        var name by remember(view["revision"]) { mutableStateOf(view["displayName"] as? String ?: "") }
        val items = (view["items"] as? List<*>)?.filterIsInstance<String>().orEmpty()
        val revision = (view["revision"] as? Number)?.toLong()
        AlertDialog(onDismissRequest={show=false}, title={Text("Meu perfil Lumis")}, text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Image(painterResource(pictures[avatar] ?: R.drawable.lumis_classic),null,Modifier.size(100.dp).align(Alignment.CenterHorizontally))
                Text((view["memberships"] as? Map<*,*>)?.keys?.joinToString(", ") ?: "Sincronize para consultar seus aplicativos.")
                OutlinedTextField(name,{if(it.length<=32)name=it},label={Text("Nome")},singleLine=true,enabled=!busy)
                Button(onClick={revision?.let{r->perform({client.equip(r,avatar,name)})}},enabled=!busy&&revision!=null){Text("Salvar nome")}
                pictures.forEach{(id,res)->
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Image(painterResource(res),null,Modifier.size(52.dp))
                        Button(onClick={revision?.let{r->perform({client.equip(r,id,view["displayName"] as? String ?: "Player")})}},enabled=!busy&&revision!=null&&id in items){Text(id + if(id==avatar) " ✓" else if(id !in items) " · bloqueado" else "")}
                    }
                }
                if(activity!=null && BillingReleasePolicy.approved(activity)) {
                    val products = (view["products"] as? List<*>)?.mapNotNull { it as? Map<*,*> }.orEmpty()
                    products.forEach { p ->
                        val sku=p["sku"] as? String; val item=p["item"] as? String
                        if(sku!=null && item!=null && item !in items) Button(onClick={perform({LumisBilling(activity,client).buy(sku)})},enabled=!busy){Text("Ver preço no Google Play: $item")}
                    }
                    if(products.isNotEmpty()) TextButton(onClick={perform({LumisBilling(activity,client).restore()})},enabled=!busy){Text("Restaurar compras")}
                }
                TextButton(onClick={perform({client.join()})},enabled=!busy){Text("Atualizar perfil")}
                TextButton(onClick={deletion=true},enabled=!busy){Text("Solicitar exclusão de dados")}
                if(message.isNotEmpty()) Text(message)
                if(busy) CircularProgressIndicator(Modifier.size(28.dp))
            }
        },confirmButton={TextButton(onClick={show=false}){Text("Fechar")}})
    }
    if(deletion) AlertDialog(onDismissRequest={deletion=false},title={Text("Excluir dados do StackFactory?")},text={Text("A solicitação não apaga automaticamente a conta compartilhada nem os dados dos outros jogos.")},confirmButton={TextButton(onClick={deletion=false;perform({client.requestDeletion("game")},true)}){Text("Solicitar")}},dismissButton={TextButton(onClick={deletion=false}){Text("Cancelar")}})
}
/** Call only once, after the existing Firebase initialization, before network operations. */
fun initializeLumisAppCheck(context: Context) {
    check(com.google.firebase.FirebaseApp.getApps(context).isNotEmpty())
    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(PlayIntegrityAppCheckProviderFactory.getInstance())
}
