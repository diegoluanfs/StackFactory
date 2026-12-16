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

/** Preload A/B: real-time UI-only workload. Never included in the production APK. */
@RunWith(AndroidJUnit4::class)
class PreloadBenchmarkTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val automation get() = inst.uiAutomation
    private val pkg = "com.diegoluan.stackfactory"
    private data class Node(val text: String, val bounds: Rect, val clickable: Boolean, val enabled: Boolean, val tag: String?)
    private val cards = listOf("Barra reforçada", "Vida extra", "Escudo protetor", "Câmera lenta", "Estudante", "Seguro de precisão")
    private fun now() = SystemClock.elapsedRealtime()
    private fun status(message: String) {
        inst.sendStatus(2, Bundle().apply { putString("stream", "\n$movementPrefix$message\n") })
    }
    private val movementPrefix = "SF_PRELOAD_AUTO "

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
        error("Main menu unavailable. Open StackFactory once in offline mode and resolve notification/consent dialogs manually.")
    }
    private fun snapshot(name: String) {
        val graphics = shell("dumpsys gfxinfo $pkg")
        val lines = graphics.lineSequence().map { it.trim() }.filter {
            it.startsWith("Total frames rendered:") || it.startsWith("Janky frames:") ||
                it.matches(Regex("(50|90|95|99)th (gpu )?percentile:.*")) ||
                it.startsWith("Number ") || it.startsWith("Pipeline=")
        }.take(22).toList()
        val memory = shell("dumpsys meminfo $pkg").lineSequence().filter { it.contains("TOTAL PSS:") || it.contains("Activities:") }.joinToString("\n")
        status("$name\n${lines.joinToString("\n")}\n$memory")
    }
    @Test fun compareRenderers() {
        val args = InstrumentationRegistry.getArguments()
        val seconds = (args.getString("seconds") ?: "120").toInt().also { require(it in 60..1800) }
        val seed = (args.getString("seed") ?: "42").toInt()
        val rid = requireNotNull(args.getString("sessionId")).also { require(it.matches(Regex("[0-9a-f]{12}"))) }
        val mode = requireNotNull(args.getString("preloadMode")).also { require(it in listOf("baseline", "performance")) }
        val rng = Random(seed)
        configureViewIds()
        requireOffline()
        check(shell("getprop ro.kernel.qemu").trim() == "1")
        val pid = android.os.Process.myPid()
        fun marker(name: String) { android.util.Log.i("SF_SAPE", "SAPE_${name}_$rid") }
        val context = inst.targetContext
        check(java.io.File(context.filesDir,"sape-mode.txt").readText().trim() == mode)
        val flag = java.io.File(context.filesDir,"sape-preload.txt")
        check(!flag.exists())
        status("IDENTITY pid=$pid mode=$mode seed=$seed seconds=$seconds session=$rid")
        marker("SESSION")
        val launched=now()
        ActivityScenario.launch(MainActivity::class.java).use {
            waitMenu(rng)
            status("MENU_READY elapsedMs=${now()-launched}")
            tap(nodes().exact("JOGAR") ?: error("JOGAR not visible"),rng)
            // Require both active board and a recent monitor window in this process/session.
            val deadline=now()+45_000
            var ready=false
            while(now()<deadline){
                requireOffline()
                val log=shell("logcat -d -v brief --pid=$pid -s SF_SAPE:I '*:S'").substringAfter("SAPE_SESSION_$rid", "")
                val expectedMode = if (mode == "baseline") "BASELINE" else "PERFORMANCE"
                check(!log.contains("PRELOAD READY ") && !log.contains("PRELOAD DRAW sprite=true"))
                if(nodes().screen()==QualityPausePolicy.Screen.PLAYING && log.contains("START mode=$expectedMode ") && log.contains("WINDOW mode=$expectedMode ")){
                    ready=true; break
                }
                SystemClock.sleep(500)
            }
            if(!ready){describeScreen("benchmark_not_ready");error("Board/monitor readiness missing")}
            snapshot("BEFORE_MEASURE")
            requireOffline()
            check(nodes().screen()==QualityPausePolicy.Screen.PLAYING)
            shell("dumpsys gfxinfo $pkg reset")
            marker("MEASURE")
            val begin=now()
            var nextTouch=begin+500L; var lastAction=begin; var lastProgress=begin; var lastNetworkCheck=begin
            var taps=0;var restarts=0;var skills=0;var pendingSkill=false
            try {
                while(now()-begin < seconds*1000L){
                    val t=now()
                    if(t-lastNetworkCheck>=1000){requireOffline();lastNetworkCheck=t}
                    if(t-lastProgress>=15000){status("PROGRESS elapsedMs=${t-begin} taps=$taps restarts=$restarts skills=$skills");lastProgress=t}
                    if(t<nextTouch){SystemClock.sleep(minOf(80L,nextTouch-t));continue}
                    val ns=nodes();val screen=ns.screen();val board=ns.board()
                    if(pendingSkill && screen==QualityPausePolicy.Screen.PLAYING){skills++;pendingSkill=false}
                    val retry=ns.exact("JOGAR NOVAMENTE")
                    val available=if(screen==QualityPausePolicy.Screen.SKILL) cards.mapNotNull { name -> ns.firstOrNull { it.enabled && (it.text==name || (it.clickable && (it.text.startsWith("$name,") || it.text.startsWith("$name\n")))) } } else emptyList()
                    when {
                        screen==QualityPausePolicy.Screen.MENU || screen==QualityPausePolicy.Screen.PAUSED -> {describeScreen("unexpected_benchmark_screen");error("Unexpected $screen")}
                        screen==QualityPausePolicy.Screen.FINISHED && retry!=null -> {tap(retry,rng);restarts++;pendingSkill=false;nextTouch=now()+rng.nextLong(900,1500);lastAction=now()}
                        screen==QualityPausePolicy.Screen.SKILL && !pendingSkill && available.isNotEmpty() -> {tap(available.random(rng),rng);pendingSkill=true;nextTouch=now()+rng.nextLong(600,1100);lastAction=now()}
                        screen==QualityPausePolicy.Screen.PLAYING && board!=null -> {tap(board,rng,true);taps++;nextTouch=now()+rng.nextLong(420,1150);lastAction=now()}
                        else -> {nextTouch=now()+250;if(now()-lastAction>=12000){describeScreen("benchmark_blocked");error("Unknown or blocked UI")}}
                    }
                }
                check(taps>=5){"Insufficient gameplay input"}
                check(!pendingSkill){"Incomplete skill selection"}
            } finally {
                val elapsed=now()-begin
                marker("END")
                status("COUNTS elapsedMs=$elapsed taps=$taps restarts=$restarts skills=$skills")
                snapshot("GAME_END")
                val raw=shell("dumpsys gfxinfo $pkg framestats")
                val rows=raw.lineSequence().map{it.trim()}.filter{it.startsWith("Flags,") || it.matches(Regex("[0-9]+,(?:-?[0-9]+,)+-?[0-9]*"))}.take(160).toList()
                status("FRAMESTATS_BEGIN\n${rows.joinToString("\n")}\nSF_PRELOAD_AUTO FRAMESTATS_END")
            }
            status("DONE")
        }
    }
}
