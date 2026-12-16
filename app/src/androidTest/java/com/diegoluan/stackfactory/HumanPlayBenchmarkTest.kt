package com.diegoluan.stackfactory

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
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

/** Real-time, UI-only workload. Never included in the production APK. */
@RunWith(AndroidJUnit4::class)
class HumanPlayBenchmarkTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val automation get() = inst.uiAutomation
    private val pkg = "com.diegoluan.stackfactory"
    private data class Node(val text: String, val bounds: Rect, val clickable: Boolean, val enabled: Boolean)
    private val cards = listOf("Barra reforçada", "Vida extra", "Escudo protetor", "Câmera lenta", "Estudante", "Seguro de precisão")
    private fun now() = SystemClock.elapsedRealtime()
    private fun status(message: String) {
        inst.sendStatus(2, Bundle().apply { putString("stream", "\n$movementPrefix$message\n") })
    }
    private val movementPrefix = "SF_AUTO "

    @Suppress("DEPRECATION")
    private fun requireOffline() {
        val cm = inst.targetContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        check(cm.allNetworks.none { cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true }) {
            "Network available. Disconnect Wi-Fi/mobile/Ethernet on the dedicated emulator before running."
        }
        val user = try { FirebaseAuth.getInstance().currentUser } catch (_: IllegalStateException) { null }
        check(user == null) { "A Firebase account is active. Use a disposable offline emulator without an account." }
    }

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
                    if (!rect.isEmpty) result += Node(text, rect, n.isClickable, n.isEnabled)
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
            status("NODE labels=$labels blank=${node.text.isBlank()} clickable=${node.clickable} enabled=${node.enabled} bounds=${node.bounds.toShortString()}")
        }
    }
    private fun List<Node>.exact(label: String) = firstOrNull { it.enabled && it.text == label }
    private fun List<Node>.has(label: String) = any { it.text == label }
    private fun List<Node>.board(): Node? {
        if (has("Fim de jogo") || has("JOGO PAUSADO") || has("VOLTAR AO MENU") ||
            has("Escolha uma habilidade gratuita") || has("JOGAR NOVAMENTE")) return null
        val instruction = exact("Toque na tela para posicionar o bloco") ?: return null
        val hud = exact("PONTOS") ?: return null
        val record = exact("RECORDE") ?: return null
        // Derive dimensions from the actual accessibility bounds, not display metrics.
        val top = maxOf(hud.bounds.bottom, record.bounds.bottom)
        val bottom = instruction.bounds.top
        val available = bottom - top
        if (available <= 0) return null
        return filter { it.clickable && it.enabled && it.text.isBlank() &&
            it.bounds.width() >= instruction.bounds.width() * 0.7 &&
            it.bounds.height() >= available * 0.45 &&
            it.bounds.top >= top && it.bounds.bottom <= bottom }
            .maxByOrNull { it.bounds.width().toLong() * it.bounds.height() }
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
    @Test fun automatedHumanLikePlay() {
        val args = InstrumentationRegistry.getArguments()
        val seconds = (args.getString("seconds") ?: "120").toInt().also { require(it in 30..1800) }
        val seed = (args.getString("seed") ?: "42").toInt()
        val rng = Random(seed)
        requireOffline()
        check(shell("getprop ro.kernel.qemu").trim() == "1") { "Only a dedicated emulator is allowed." }
        status("START seconds=$seconds seed=$seed")
        ActivityScenario.launch(MainActivity::class.java).use {
            waitMenu(rng)
            shell("dumpsys gfxinfo $pkg reset")
            SystemClock.sleep(5_000)
            snapshot("MENU_IDLE_5S")
            val start = nodes().exact("JOGAR") ?: error("JOGAR not visible")
            tap(start, rng)
            val warmDeadline = now() + 25_000
            var ready = false
            while (now() < warmDeadline) {
                requireOffline()
                if (nodes().board() != null) { ready = true; break }
                SystemClock.sleep(250)
            }
            if (!ready) {
                describeScreen("board_not_found_after_play")
                error("Game board not visible; see SCREEN_DIAGNOSTIC. No blind touches were sent.")
            }
            requireOffline()
            shell("dumpsys gfxinfo $pkg reset")
            val begin = now()
            var nextTouch = begin + 500
            var lastAction = begin
            var lastNetworkCheck = begin
            var lastProgress = begin
            var taps = 0
            var restarts = 0
            var skills = 0
            var resumes = 0
            try {
                while (now() - begin < seconds * 1000L) {
                    val t = now()
                    if (t - lastNetworkCheck >= 1000) { requireOffline(); lastNetworkCheck = t }
                    if (t - lastProgress >= 15_000) {
                        status("PROGRESS elapsed=${(t-begin)/1000}s taps=$taps restarts=$restarts skills=$skills")
                        lastProgress = t
                    }
                    if (t < nextTouch) { SystemClock.sleep(minOf(80L, nextTouch-t)); continue }
                    val ns = nodes()
                    val retry = ns.exact("JOGAR NOVAMENTE")
                    val resume = ns.exact("CONTINUAR")
                    val skillDialog = ns.has("Escolha uma habilidade gratuita") || ns.any { it.text.startsWith("NÍVEL ") && it.text.endsWith(" ALCANÇADO!") }
                    val available = if (skillDialog) cards.mapNotNull { name -> ns.firstOrNull { it.enabled && (it.text == name || (it.clickable && it.text.startsWith("$name,")) || (it.clickable && it.text.startsWith("$name\n"))) } } else emptyList()
                    val board = ns.board()
                    when {
                        retry != null && ns.has("Fim de jogo") -> { tap(retry, rng); restarts++; nextTouch = now()+rng.nextLong(900,1500); lastAction=now() }
                        resume != null && ns.has("VOLTAR AO MENU") -> { tap(resume,rng); resumes++; nextTouch=now()+500; lastAction=now() }
                        skillDialog && available.isNotEmpty() -> { tap(available.random(rng),rng); skills++; nextTouch=now()+rng.nextLong(600,1100); lastAction=now() }
                        !skillDialog && !ns.has("Fim de jogo") && !ns.has("VOLTAR AO MENU") && board != null -> {
                            tap(board,rng,true); taps++; nextTouch=now()+rng.nextLong(420,1150); lastAction=now()
                        }
                        else -> {
                            nextTouch=now()+250
                            if (now()-lastAction >= 12_000) {
                                describeScreen("blocked_during_gameplay")
                                error("Unknown or blocked screen for 12s. No ad or unknown dialog clicked.")
                            }
                        }
                    }
                }
                check(taps >= 5) { "Insufficient gameplay input: $taps" }
            } finally {
                val elapsed = now()-begin
                snapshot("GAME_END")
                status("COUNTS elapsedMs=$elapsed taps=$taps restarts=$restarts skills=$skills resumes=$resumes")
            }
            // Avoid leaving a simulated game running. Navigate using only known UI.
            val endNodes = nodes()
            val back = endNodes.exact("VOLTAR AO MENU")
            if (back != null && (endNodes.has("Fim de jogo") || endNodes.has("CONTINUAR"))) {
                tap(back,rng)
            } else if (endNodes.board() != null && !endNodes.has("Escolha uma habilidade gratuita")) {
                endNodes.exact("Ⅱ")?.let { tap(it,rng); SystemClock.sleep(350); val paused=nodes(); if(paused.has("CONTINUAR")) paused.exact("VOLTAR AO MENU")?.let { btn -> tap(btn,rng) } }
            }
            SystemClock.sleep(500)
            if (nodes().has("JOGAR")) {
                shell("dumpsys gfxinfo $pkg reset")
                SystemClock.sleep(5_000)
                snapshot("RETURN_IDLE_5S")
            } else status("RETURN_IDLE_5S skipped: menu not reached")
            status("DONE")
        }
    }
}
