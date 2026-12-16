package com.diegoluan.stackfactory

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.graphics.Rect
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.auth.FirebaseAuth
import com.diegoluan.stackfactory.game.GameUiTags
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

/** Hybrid ABBA: fixed-cadence UI workload and compositor evidence. Never included in the production APK. */
@RunWith(AndroidJUnit4::class)
class HybridAutoBenchmarkTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val automation get() = inst.uiAutomation
    private val pkg = "com.diegoluan.stackfactory"
    private data class Node(val text: String, val bounds: Rect, val clickable: Boolean, val enabled: Boolean, val tag: String?)
    private val cards = listOf("Barra reforçada", "Vida extra", "Escudo protetor", "Câmera lenta", "Estudante", "Seguro de precisão")
    private fun now() = SystemClock.elapsedRealtime()
    private fun status(message: String) {
        inst.sendStatus(2, Bundle().apply { putString("stream", "\n$movementPrefix$message\n") })
    }
    private val movementPrefix = "SF_HYBRID_AUTO "

    @Suppress("DEPRECATION")
    private fun requireOffline() {
        val cm = inst.targetContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        check(cm.allNetworks.none { cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true }) {
            "Network available. Disconnect Wi-Fi/mobile/Ethernet on the dedicated emulator before running."
        }
        val user = try { FirebaseAuth.getInstance().currentUser } catch (_: IllegalStateException) { null }
        check(user == null) { "A Firebase account is active. Use a disposable offline emulator without an account." }
    }

    private fun configureViewIds() {
        val info = automation.serviceInfo
        info.flags = info.flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        automation.serviceInfo = info
    }
    private fun gameTag(raw: String?): String? = raw?.removePrefix("$pkg:id/")?.takeIf { it.startsWith("sf_game_") }

    @Suppress("DEPRECATION")
    private fun nodes(): List<Node> {
        val root = automation.rootInActiveWindow ?: return emptyList()
        val result = mutableListOf<Node>()
        fun visit(n: AccessibilityNodeInfo, depth: Int) {
            try {
                if (depth > 40 || result.size >= 1500) return
                if (n.isVisibleToUser && n.packageName?.toString() == pkg) {
                    val rect = Rect().also { n.getBoundsInScreen(it) }
                    val text = listOfNotNull(n.text?.toString(), n.contentDescription?.toString()).joinToString(" ").trim()
                    if (!rect.isEmpty) result += Node(text, rect, n.isClickable, n.isEnabled, gameTag(n.viewIdResourceName))
                }
                for (i in 0 until n.childCount) n.getChild(i)?.let { visit(it, depth + 1) }
            } finally { n.recycle() }
        }
        try {
            if (root.packageName?.toString() != pkg) { root.recycle(); return emptyList() }
            visit(root, 0)
        } catch (_: IllegalStateException) { return emptyList() }
        return result
    }
    @Suppress("DEPRECATION")
    private fun describeScreen(reason: String) {
        val root = automation.rootInActiveWindow
        val foreground = try { root?.packageName?.toString() ?: "none" } finally { root?.recycle() }
        val visible = nodes()
        status("SCREEN_DIAGNOSTIC reason=$reason foreground=$foreground appNodes=${visible.size}")
        // Do not dump other apps, account details or screenshots. Only known game labels.
        val knownLabels = cards + listOf("JOGAR", "PONTOS", "RECORDE", "Toque na tela para posicionar o bloco",
            "Fim de jogo", "JOGAR NOVAMENTE", "VOLTAR AO MENU", "CONTINUAR", "JOGO PAUSADO",
            "Escolha uma habilidade gratuita", "Continuar offline, sem backup", "Ⅱ", "▶", "↻")
        visible.take(80).forEach { node ->
            val labels = knownLabels.filter { node.text.contains(it) }.joinToString("|")
            status("NODE tag=${node.tag ?: "none"} labels=$labels blank=${node.text.isBlank()} clickable=${node.clickable} enabled=${node.enabled} bounds=${node.bounds.toShortString()}")
        }
    }
    private fun List<Node>.exact(label: String) = firstOrNull { it.enabled && it.text == label }
    private fun List<Node>.has(label: String) = any { it.text == label }
    private fun List<Node>.tagged(tag: String): Node? = filter { it.tag == tag && it.enabled && it.clickable }.singleOrNull()
    private fun List<Node>.hasTag(tag: String) = any { it.tag == tag }
    private fun List<Node>.pauseControl() = tagged(GameUiTags.PAUSE)
    private fun List<Node>.resumeControl() = tagged(GameUiTags.RESUME)
    private fun List<Node>.skillDialog() = has("Escolha uma habilidade gratuita") ||
        any { it.text.startsWith("NÍVEL ") && it.text.endsWith(" ALCANÇADO!") }
    private fun List<Node>.screen() = QualityPausePolicy.classify(
        menu = has("JOGAR"), finished = has("Fim de jogo"), skill = skillDialog(),
        paused = resumeControl() != null && (hasTag(GameUiTags.PAUSED_TITLE) || hasTag(GameUiTags.HUD_RESUME)),
        board = board() != null
    )
    private fun List<Node>.board(): Node? {
        if (has("Fim de jogo") || has("JOGO PAUSADO") || has("VOLTAR AO MENU") || skillDialog() ||
            has("JOGAR NOVAMENTE") || hasTag(GameUiTags.HUD_RESUME) || hasTag(GameUiTags.PAUSED_TITLE) ||
            hasTag(GameUiTags.RESUME)) return null
        if (pauseControl() == null) return null
        return tagged(GameUiTags.BOARD)
    }
    private fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
        .bufferedReader().use { it.readText() }
    private fun tap(node: Node, rng: Random, board: Boolean = false) {
        requireOffline()
        // Slight jitter inside the verified bounds; never click on an unknown dialog.
        val r = node.bounds
        val x = if (board) r.left + r.width() * (0.30f + rng.nextFloat() * 0.40f) else r.exactCenterX()
        val y = if (board) r.top + r.height() * (0.35f + rng.nextFloat() * 0.30f) else r.exactCenterY()
        val down = SystemClock.uptimeMillis()
        fun event(action: Int) {
            val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            try { check(automation.injectInputEvent(e, true)) { "Touch injection failed" } } finally { e.recycle() }
        }
        event(MotionEvent.ACTION_DOWN)
        try { SystemClock.sleep(rng.nextLong(45, 105)) } finally { event(MotionEvent.ACTION_UP) }
    }
    private fun waitMenu(rng: Random) {
        val deadline = now() + 30_000
        while (now() < deadline) {
            requireOffline()
            val ns = nodes()
            ns.exact("JOGAR")?.let { return }
            ns.exact("Continuar offline, sem backup")?.let { tap(it, rng) }
            SystemClock.sleep(350)
        }
        describeScreen("menu_not_found")
        error("Main menu unavailable. Unknown startup UI; no arbitrary clicks or consent bypass.")
    }
    private data class Work(val elapsed: Long, val taps: Int, val restarts: Int, val skills: Int, val slots: Int, val missed: Int)

    // Fixed one-second action slots. No catch-up bursts. The same seed and
    // duration are used in all four sessions; outcomes may differ.
    private fun workload(seconds: Int, rng: Random): Work {
        val begin=now(); val end=begin+seconds*1000L
        var next=begin; var lastAction=begin; var lastProgress=begin
        var taps=0; var restarts=0; var skills=0; var slots=0; var missed=0
        var pendingSkill=false; var pendingRestart=false
        while(now()<end) {
            val t=now()
            if(t<next){SystemClock.sleep(minOf(80L,next-t));continue}
            val skipped=((t-next)/1000L).toInt(); missed+=skipped; next+=(skipped+1)*1000L; slots++
            requireOffline()
            val ns=nodes(); val screen=ns.screen(); val board=ns.board()
            if(screen==QualityPausePolicy.Screen.PLAYING) {
                if(pendingSkill){skills++;pendingSkill=false}
                if(pendingRestart){restarts++;pendingRestart=false}
            }
            val retry=ns.exact("JOGAR NOVAMENTE")
            val available=if(screen==QualityPausePolicy.Screen.SKILL) cards.mapNotNull { name ->
                ns.firstOrNull { it.enabled && (it.text==name || (it.clickable && (it.text.startsWith("$name,") || it.text.startsWith("$name\n")))) }
            } else emptyList()
            when {
                screen==QualityPausePolicy.Screen.MENU || screen==QualityPausePolicy.Screen.PAUSED -> {
                    describeScreen("unexpected_benchmark_screen"); error("Unexpected $screen")
                }
                screen==QualityPausePolicy.Screen.FINISHED && retry!=null && !pendingRestart -> {
                    check(!pendingSkill);tap(retry,rng);pendingRestart=true;lastAction=now()
                }
                screen==QualityPausePolicy.Screen.SKILL && !pendingSkill && available.isNotEmpty() -> {
                    tap(available.random(rng),rng);pendingSkill=true;lastAction=now()
                }
                screen==QualityPausePolicy.Screen.PLAYING && board!=null -> {tap(board,rng,true);taps++;lastAction=now()}
                else -> if(now()-lastAction>=12000){describeScreen("benchmark_blocked");error("Unknown or blocked UI")}
            }
            if(now()-lastProgress>=15000){status("PROGRESS elapsedMs=${now()-begin} taps=$taps restarts=$restarts skills=$skills");lastProgress=now()}
        }
        return Work(now()-begin,taps,restarts,skills,slots,missed)
    }
    private fun emit(name: String, value: String) {
        // Bounded, line-safe chunks: avoid oversized Binder status transactions.
        val data=value.toByteArray(Charsets.UTF_8)
        check(data.size in 1..65536){"Missing or excessive $name evidence"}
        val encoded=android.util.Base64.encodeToString(data,android.util.Base64.NO_WRAP)
        val chunks=encoded.chunked(3000)
        chunks.forEachIndexed { i, chunk -> status("EVIDENCE $name ${i+1}/${chunks.size} $chunk") }
    }
    private fun captureCommand(command: String): String {
        // UiAutomation executes argv, not shell quoting. On API 31+ pass the
        // fixed command to sh through its input pipe and verify the exit code.
        if(android.os.Build.VERSION.SDK_INT < 31) return shell(command)
        val pipes=automation.executeShellCommandRw("sh")
        try {
            ParcelFileDescriptor.AutoCloseOutputStream(pipes[1]).bufferedWriter().use {
                it.write("$command\necho SF_CAPTURE_EXIT=\$?\nexit\n")
            }
            val raw=ParcelFileDescriptor.AutoCloseInputStream(pipes[0]).bufferedReader().use { it.readText() }
            val suffix=Regex("(?m)^SF_CAPTURE_EXIT=(\\d+)\\s*$").findAll(raw).toList()
            check(suffix.size==1 && suffix.single().groupValues[1]=="0"){"SurfaceFlinger command failed"}
            return raw.substring(0,suffix.single().range.first)
        } finally {
            runCatching { pipes[0].close() }; runCatching { pipes[1].close() }
        }
    }
    private fun appLayers(raw: String): String {
        val matches=Regex("(?m)^\\s*layerName\\s*=\\s*(.+?)\\s*$").findAll(raw).toList()
        return matches.mapIndexedNotNull { i,m ->
            if(!m.groupValues[1].contains(pkg)) null else raw.substring(m.range.first,
                matches.getOrNull(i+1)?.range?.first ?: raw.length)
        }.joinToString("\n")
    }
    @Test fun compareRenderers() {
        val args=InstrumentationRegistry.getArguments()
        val seconds=requireNotNull(args.getString("seconds")).toInt().also{require(it in 60..1800)}
        val seed=requireNotNull(args.getString("seed")).toInt()
        val rid=requireNotNull(args.getString("sessionId")).also{require(it.matches(Regex("[0-9a-f]{12}")))}
        val mode=requireNotNull(args.getString("engineMode")).also{require(it in listOf("reference95","dedicated"))}
        configureViewIds();requireOffline();check(shell("getprop ro.kernel.qemu").trim()=="1")
        val pid=android.os.Process.myPid()
        val context=inst.targetContext
        val flag=java.io.File(context.filesDir,"sape-mode.txt")
        check(if(mode=="reference95") flag.isFile && flag.readText().trim()=="reference95:$rid" else !flag.exists())
        check(!java.io.File(context.filesDir,"sape-preload.txt").exists())
        val marker="HYBRID_SESSION_$rid"
        android.util.Log.i("SF_AUTO_RC",marker)
        fun engineLogs(): String {
            val all=shell("logcat -d -v brief --pid=$pid -s SF_ENGINE:I SF_AUTO_RC:I *:S")
            check(all.contains(marker)){"Missing session log marker"}
            return all.substringAfter(marker)
        }
        status("IDENTITY pid=$pid mode=$mode seed=$seed seconds=$seconds session=$rid")
        ActivityScenario.launch(MainActivity::class.java).use {
            val warmRng=Random(seed xor 0x51a7)
            waitMenu(warmRng);tap(nodes().exact("JOGAR") ?: error("JOGAR not visible"),warmRng)
            val deadline=now()+45000
            while(now()<deadline && (nodes().board()==null || !engineLogs().contains("SUBMIT token="))) SystemClock.sleep(500)
            check(nodes().board()!=null && engineLogs().contains("SUBMIT token=")){"Board/surface not ready"}
            status("WARMUP")
            workload(30,warmRng)
            // Finish warm-up on a recognized active board, not a paused/game-over screen.
            val readyDeadline=now()+15000
            while(nodes().board()==null && now()<readyDeadline) workload(2,warmRng)
            check(nodes().board()!=null){"No active board after warm-up"}
            requireOffline()
            val before=engineLogs()
            var capture=true // attempt cleanup even if the start command fails
            try {
                shell("dumpsys gfxinfo $pkg reset")
                captureCommand("dumpsys SurfaceFlinger --timestats -clear -enable")
                val reset=appLayers(captureCommand("dumpsys SurfaceFlinger --timestats -dump"))
                check(Regex("(?m)^\\s*totalFrames\\s*=\\s*(\\d+)\\s*$").findAll(reset).all { it.groupValues[1].toLong()<100L }) {"Stale compositor counters"}
                captureCommand("dumpsys SurfaceFlinger --timestats -clear -enable")
                status("MEASURE_START")
                val work=workload(seconds,Random(seed))
                val raw=captureCommand("dumpsys SurfaceFlinger --timestats -dump")
                captureCommand("dumpsys SurfaceFlinger --timestats -disable");capture=false
                val after=engineLogs();requireOffline()
                check(work.taps>=5){"Insufficient gameplay input"}
                status("COUNTS elapsedMs=${work.elapsed} taps=${work.taps} restarts=${work.restarts} skills=${work.skills} slots=${work.slots} missed=${work.missed}")
                emit("before",before);emit("after",after);emit("surface",appLayers(raw))
                emit("memory",shell("dumpsys meminfo $pkg"))
                status("DONE")
            } finally { if(capture) captureCommand("dumpsys SurfaceFlinger --timestats -disable") }
        }
    }
}
