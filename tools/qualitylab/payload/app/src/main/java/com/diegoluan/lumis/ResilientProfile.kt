package com.diegoluan.lumis

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.AtomicFile
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlin.random.Random

/** Minimal account-keyed snapshot, excluded from Android Auto Backup. No tokens or money. */
internal class AndroidProfileCache(context: Context) : ProfileCache {
    private val dir = File(context.applicationContext.noBackupFilesDir, "lumis_profiles_v1")
    private fun file(uid: String) = AtomicFile(File(dir, LumisIsolation.uidKey(uid) + ".json"))
    override suspend fun read(uid: String): ConfirmedProfile? = withContext(Dispatchers.IO) {
        val f = file(uid)
        if (!f.baseFile.exists()) return@withContext null
        val bytes = f.readFully()
        require(bytes.size <= 160_000)
        val obj = JSONObject(bytes.toString(Charsets.UTF_8))
        val items = obj.getJSONArray("items")
        require(items.length() <= 1000)
        ConfirmedProfile.decode(mapOf("revision" to obj.getLong("revision"), "avatarId" to obj.getString("avatarId"),
            "displayName" to obj.getString("displayName"), "items" to List(items.length()) { items.getString(it) }))
    }
    override suspend fun write(uid: String, profile: ConfirmedProfile): Unit = withContext(Dispatchers.IO) {
        dir.mkdirs()
        check(dir.isDirectory)
        val f = file(uid)
        val bytes = JSONObject().put("revision", profile.revision).put("avatarId", profile.avatarId)
            .put("displayName", profile.displayName).put("items", JSONArray(profile.items)).toString().toByteArray(Charsets.UTF_8)
        val out = f.startWrite()
        try { out.write(bytes); f.finishWrite(out) } catch (e: Exception) { f.failWrite(out); throw e }
    }
}

@Composable
fun rememberCoreProfile(uid: String?, app: String): Pair<CoreView, () -> Unit> {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    val cache = remember(context) { AndroidProfileCache(context) }
    val retry = remember(uid, app) { Channel<Unit>(Channel.CONFLATED) }
    var state by remember(uid, app) { mutableStateOf(CoreView(when { uid == null -> CoreStatus.VISITOR; debug -> CoreStatus.TEST_MODE; else -> CoreStatus.SYNCING })) }
    DisposableEffect(retry) { onDispose { retry.cancel() } }
    LaunchedEffect(uid, app, lifecycle, debug) {
        // Never connect the instrumented/debug APK to production Lumis Core.
        if (uid == null || debug) return@LaunchedEffect
        val auth = try { FirebaseAuth.getInstance() } catch (_: Exception) { state = CoreView(CoreStatus.BLOCKED); return@LaunchedEffect }
        val client = try { LumisClient(auth, app) } catch (_: Exception) { state = CoreView(CoreStatus.BLOCKED); return@LaunchedEffect }
        val session = ProfileSession(uid, cache, { client.uid }, {
            try { client.join() }
            catch (e: FirebaseFunctionsException) { throw CoreFailure(e.code.name) }
            catch (_: IOException) { throw CoreFailure("IO") }
        })
        var nextAttemptAt = 0L
        var blocked = false
        try {
            state = session.restore()
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (client.uid == uid) {
                    val wait = nextAttemptAt - SystemClock.elapsedRealtime()
                    if (wait > 0) delay(wait)
                    if (blocked) retry.receive()
                    // If a foreground coroutine is cancelled mid-flight, do not immediately
                    // start another request on resume. Firebase Tasks are not cancellable here.
                    nextAttemptAt = SystemClock.elapsedRealtime() + 30_000L
                    state = session.refresh { state = it }
                    blocked = state.status == CoreStatus.BLOCKED
                    when (state.status) {
                        CoreStatus.RETRY_WAIT -> nextAttemptAt = SystemClock.elapsedRealtime() + state.retrySeconds * 1000 + Random.nextLong(0, 1000)
                        CoreStatus.CONNECTED -> {
                            // Refresh on a deliberate click or after five minutes. Avoid rapid repeated joins.
                            nextAttemptAt = SystemClock.elapsedRealtime() + 10_000L
                            withTimeoutOrNull(300_000) { retry.receive() }
                        }
                        CoreStatus.BLOCKED -> nextAttemptAt = SystemClock.elapsedRealtime() + 10_000L
                        else -> break
                    }
                }
            }
        } finally { session.invalidate() }
    }
    return state to { retry.trySend(Unit); Unit }
}

/** Read-only profile. Cached inventory does not grant purchases, spending or global equipment. */
@Composable
fun CoreProfileCard(view: CoreView, onRetry: () -> Unit) {
    var inventoryOpen by remember(view.profile) { mutableStateOf(false) }
    val statusText = when (view.status) {
        CoreStatus.VISITOR -> "Visitante · perfil universal desconectado"
        CoreStatus.TEST_MODE -> "Ambiente de teste · Core de produção desativado"
        CoreStatus.SYNCING -> "Sincronizando perfil Lumis…"
        CoreStatus.CONNECTED -> "Conectado ao Lumis Core"
        CoreStatus.RETRY_WAIT -> "Core indisponível · nova tentativa automática"
        CoreStatus.BLOCKED -> "Core não confirmado · verifique a conta ou o serviço"
    }
    val accent = when (view.status) {
        CoreStatus.CONNECTED -> Color(0xFF85E4AF)
        CoreStatus.RETRY_WAIT, CoreStatus.BLOCKED -> Color(0xFFFBBF24)
        else -> Color(0xFF75E9FF)
    }
    Column(Modifier.fillMaxWidth().background(Color(0xFF101B2D), RoundedCornerShape(16.dp)).padding(12.dp).testTag("sf_core_profile"),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("PERFIL UNIVERSAL", color = Color(0xFFB7C7DD), fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text(statusText, color = accent, fontSize = 13.sp, modifier = Modifier.testTag("sf_core_status"))
        view.profile?.let { profile ->
            Text(if (view.status == CoreStatus.CONNECTED) "${profile.displayName} · ${profile.avatarId}" else "Último perfil confirmado: ${profile.displayName} · ${profile.avatarId}", color = Color.White, fontSize = 13.sp)
            Text("${profile.items.size} itens globais confirmados · consulta", color = Color(0xFFB7C7DD), fontSize = 11.sp)
            TextButton(onClick = { inventoryOpen = true }, modifier = Modifier.testTag("sf_core_inventory")) { Text("Ver inventário", color = accent) }
        }
        Text("A carteira do StackFactory é independente. Compras globais não estão habilitadas nesta integração.", color = Color(0xFFB7C7DD), fontSize = 11.sp)
        if (view.status == CoreStatus.CONNECTED || view.status == CoreStatus.BLOCKED) {
            Row { TextButton(onClick = onRetry, modifier = Modifier.testTag("sf_core_retry")) { Text("Atualizar perfil", color = accent) } }
        }
    }
    if (inventoryOpen && view.profile != null) {
        val inventory = view.profile.items
        AlertDialog(onDismissRequest = { inventoryOpen = false },
            title = { Text("Inventário global · consulta") },
            text = { LazyColumn(Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (inventory.isEmpty()) item { Text("Nenhum item confirmado.") }
                items(inventory) { id -> Text(id) }
            } }, confirmButton = { TextButton(onClick = { inventoryOpen = false }) { Text("Fechar") } })
    }

}
