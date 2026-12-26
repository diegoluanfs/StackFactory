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
import com.diegoluan.stackfactory.game.MilestoneFrame
import com.diegoluan.stackfactory.game.MilestoneLabObservation
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

/** Real-time, UI-only workload. Never included in the production APK. */
@RunWith(AndroidJUnit4::class)
class QualityGameplayTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val automation get() = inst.uiAutomation
    private val pkg = "com.diegoluan.stackfactory"
    private data class Node(val text: String, val bounds: Rect, val clickable: Boolean, val enabled: Boolean, val tag: String?)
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
            "Escolha uma habilidade gratuita", "Sair da partida?", "Sair para o menu", "Cancelar", "Ⅱ", "▶", "↻")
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
    // Compose exposes either a merged clickable card or a nonclickable title
    // inside its clickable parent. Never confuse the skill menu exit with a card.
    private fun List<Node>.skillCard(name: String): Node? {
        if (name !in cards || !skillDialog() || tagged(GameUiTags.SKILL_MENU) == null) return null
        val merged = filter { it.enabled && it.clickable && it.tag == null &&
            (it.text == name || it.text.startsWith("$name,") || it.text.startsWith("$name\n")) }
        if (merged.isNotEmpty()) return merged.singleOrNull()
        val title = filter { it.enabled && it.text == name }.singleOrNull() ?: return null
        return filter { it.enabled && it.clickable && it.tag == null && it.text.isBlank() &&
            it.bounds.contains(title.bounds) }.singleOrNull()
    }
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
    // Independent semantic route. Never used as a fallback for failed physical input.
    @Suppress("DEPRECATION")
    private fun semanticClick(tag: String) {
        requireOffline()
        val root = automation.rootInActiveWindow ?: error("No active window")
        val matches = mutableListOf<AccessibilityNodeInfo>()
        var visited = 0
        fun visit(n: AccessibilityNodeInfo, depth: Int) {
            try {
                check(depth <= 40 && ++visited <= 1500) { "Accessibility tree exceeds safety limit" }
                if (n.packageName?.toString() == pkg && n.isVisibleToUser && n.isEnabled && n.isClickable && gameTag(n.viewIdResourceName) == tag) {
                    matches.add(AccessibilityNodeInfo.obtain(n))
                }
                for (i in 0 until n.childCount) n.getChild(i)?.let { visit(it, depth + 1) }
            } finally { n.recycle() }
        }
        try {
            if (root.packageName?.toString() != pkg) { root.recycle(); error("Unexpected foreground") }
            visit(root, 0)
            val target = matches.singleOrNull() ?: error("Unique actionable tag unavailable: $tag")
            check(target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "Semantic click rejected: $tag" }
        } finally { matches.forEach { it.recycle() } }
    }
    private fun awaitScreen(expected: QualityPausePolicy.Screen, reason: String) {
        val deadline = now() + 12_000L
        while (now() < deadline) {
            requireOffline()
            val actual = nodes().screen()
            if (actual == expected) return
            check(actual != QualityPausePolicy.Screen.MENU && actual != QualityPausePolicy.Screen.FINISHED && actual != QualityPausePolicy.Screen.SKILL) {
                "Unexpected $actual while awaiting $expected ($reason)"
            }
            SystemClock.sleep(250)
        }
        describeScreen(reason)
        error("Expected $expected not observed within 12s ($reason)")
    }
    private fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
        .bufferedReader().use { it.readText() }
    private fun tap(node: Node, rng: Random, board: Boolean = false, quick: Boolean = false) {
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
        try { SystemClock.sleep(if (quick) 18L else rng.nextLong(45, 105)) } finally { event(MotionEvent.ACTION_UP) }
    }
    private fun waitMenu(rng: Random) {
        val deadline = now() + 30_000
        while (now() < deadline) {
            requireOffline()
            val ns = nodes()
            ns.exact("JOGAR")?.let { return }

            SystemClock.sleep(350)
        }
        describeScreen("menu_not_found")
        error("Main menu unavailable. Use the isolated debug gameplay activity and resolve notification dialogs.")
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
    private fun verifyPauseRoundTrip(semantic: Boolean) {
        val rng = Random(42)
        requireOffline()
        check(shell("getprop ro.kernel.qemu").trim() == "1") { "Only a dedicated emulator is allowed." }
        configureViewIds()
        val via = if (semantic) "semantic" else "touch"
        ActivityScenario.launch(GameplayLabActivity::class.java).use {
            waitMenu(rng)
            tap(nodes().exact("JOGAR") ?: error("JOGAR not visible"), rng)
            // Menu may still be present immediately after start; allow only this initial transition.
            val deadline = now() + 25_000L
            while (now() < deadline && nodes().screen() != QualityPausePolicy.Screen.PLAYING) {
                requireOffline(); SystemClock.sleep(250)
            }
            awaitScreen(QualityPausePolicy.Screen.PLAYING, "initial_board_$via")
            repeat(2) { index ->
                val control = nodes().pauseControl() ?: error("Pause control missing")
                status("PAUSE_INPUT via=$via cycle=${index + 1} bounds=${control.bounds.toShortString()}")
                if (semantic) semanticClick(GameUiTags.PAUSE) else tap(control, rng)
                awaitScreen(QualityPausePolicy.Screen.PAUSED, "pause_$via")
                SystemClock.sleep(600)
                check(nodes().screen() == QualityPausePolicy.Screen.PAUSED) { "Pause did not persist" }
                val resume = nodes().resumeControl() ?: error("Resume control missing")
                if (semantic) semanticClick(GameUiTags.RESUME) else tap(resume, rng)
                awaitScreen(QualityPausePolicy.Screen.PLAYING, "resume_$via")
                status("ROUND_TRIP_CONFIRMED via=$via cycle=${index + 1}")
            }
            status("PAUSE_TEST_DONE via=$via")
        }
    }
    @Test fun pauseRoundTripTouch() = verifyPauseRoundTrip(false)
    @Test fun pauseRoundTripSemantic() = verifyPauseRoundTrip(true)

    // Use the actual menu actions, not pause/resume as an indirect exit route.
    // Accessibility may report an old pause tag around a recomposition (or omit the
    // pause overlay), but the enabled HUD menu action remains unambiguous.
    private fun returnToMainMenu(rng: Random): String {
        val deadline = now() + 20_000L
        fun awaitNodes(reason: String, predicate: (List<Node>) -> Boolean): List<Node> {
            while (now() < deadline) {
                requireOffline()
                val ns = nodes()
                if (predicate(ns)) return ns
                SystemClock.sleep(250)
            }
            describeScreen(reason)
            error("Return to main menu failed ($reason)")
        }
        fun route(ns: List<Node>): Pair<String, Node>? {
            // Do not tap through an unrequested modal or accept an unexplained navigation.
            if (ns.hasTag(GameUiTags.EXIT_TITLE) || ns.has("Sair da partida?") || ns.has("JOGAR")) return null
            if (ns.has("Fim de jogo") || ns.hasTag(GameUiTags.FINISHED_TITLE)) {
                // The title and the two distinct actionable IDs must describe the same overlay.
                // A stale finished tree may coexist briefly with a just-restarted active board.
                val menu = ns.tagged(GameUiTags.FINISHED_MENU)
                return if (ns.hasTag(GameUiTags.FINISHED_TITLE) &&
                    ns.tagged(GameUiTags.FINISHED_RETRY) != null &&
                    ns.tagged(GameUiTags.HUD_MENU) == null && ns.pauseControl() == null && menu != null
                ) "finished" to menu else null
            }
            if (ns.skillDialog()) return ns.tagged(GameUiTags.SKILL_MENU)?.let { "skill" to it }
            return ns.tagged(GameUiTags.PAUSE_MENU)?.let { "pause" to it }
                ?: ns.tagged(GameUiTags.HUD_MENU)?.let { "hud" to it }
        }

        // Leave the previous physical input (including restart) time to settle.
        // Then require two consistent, separated observations of the exact actionable control.
        // Never retry after sending the exit tap: a wrong navigation must remain a failure.
        SystemClock.sleep(1_500)
        var candidate: Pair<String, Node>? = null
        var observedAt = 0L
        val initial = awaitNodes("exit_control_missing") { ns ->
            val current = route(ns)
            if (current != null && candidate == current && now() - observedAt >= 350L) true
            else {
                if (current != candidate) {
                    candidate = current
                    observedAt = now()
                }
                false
            }
        }
        val (origin, control) = checkNotNull(route(initial))
        status("EXIT_TARGET route=$origin tag=${control.tag} bounds=${control.bounds.toShortString()}")
        status("EXIT_REQUEST route=$origin")
        tap(control, rng)
        if (origin != "finished") {
            // Only the explicitly requested exit confirmation may receive a touch.
            // No retry of the HUD control: repeated toggles can undo a valid transition.
            val dialog = awaitNodes("exit_confirmation_missing") { ns ->
                // The dialog is a separate Android window. Prove all three
                // resource IDs are exported, not merely the label or position.
                ns.hasTag(GameUiTags.EXIT_TITLE) &&
                    ns.tagged(GameUiTags.EXIT_CANCEL) != null &&
                    ns.tagged(GameUiTags.EXIT_CONFIRM) != null
            }
            status("EXIT_DIALOG_VISIBLE route=$origin")
            tap(checkNotNull(dialog.tagged(GameUiTags.EXIT_CONFIRM)), rng)
            status("EXIT_CONFIRM_TAPPED route=$origin")
        }
        awaitNodes("return_menu_failed") { ns ->
            ns.exact("JOGAR") != null && !ns.hasTag(GameUiTags.BOARD) &&
                !ns.hasTag(GameUiTags.EXIT_TITLE)
        }
        status("RETURN_MENU_CONFIRMED route=$origin")
        return origin
    }

    // Deterministic policy regression: no fake input or modification of game state.
    // The real UI exercise below remains mandatory in addition to these checks.
    private fun verifyPauseCoveragePolicy() {
        val mixed = QualityPausePolicy.Coverage()
        repeat(14) { index ->
            if (index in setOf(1, 3, 6, 11)) check(mixed.recordInterruption())
            mixed.recordCompleted()
        }
        check(mixed.completed == 14 && mixed.interrupted == 4 && mixed.sufficient(1800))
        val repeated = QualityPausePolicy.Coverage()
        repeat(3) { check(repeated.recordInterruption()) }
        check(!repeated.recordInterruption())
        repeat(14) { repeated.recordCompleted() }
        check(!repeated.sufficient(1800))
        val sparse = QualityPausePolicy.Coverage()
        repeat(2) { sparse.recordCompleted() }
        check(sparse.sufficient(120) && !sparse.sufficient(600) && !sparse.sufficient(1800))
        val excessive = QualityPausePolicy.Coverage()
        repeat(14) { index ->
            if (index < 8) check(excessive.recordInterruption())
            excessive.recordCompleted()
        }
        check(!excessive.sufficient(1800))
        status("PAUSE_POLICY_SMOKE_OK")
    }

    private fun observedFrame(): MilestoneFrame? {
        var result: MilestoneFrame? = null
        inst.runOnMainSync { result = MilestoneLabObservation.read() }
        return result
    }

    private fun defeatWindow(f: MilestoneFrame): Boolean {
        if (!f.active || f.finished || f.skill || f.width <= 0f || f.step <= 0f) return false
        val atEdge = f.left <= f.step * 2f || f.boardWidth - f.right <= f.step * 2f
        // A wide tower can initially make a clean miss impossible; trim it
        // with an off-centre placement instead. Prefer a clear miss margin.
        return f.overlap <= -f.step * 2f || (atEdge && f.overlap < f.width * 0.80f)
    }

    private fun verifyDefeatPolicy() {
        val title = Node("Câmera lenta", Rect(139, 1473, 403, 1536), false, true, null)
        val parent = Node("", Rect(100, 1434, 980, 1638), true, true, null)
        val exit = Node("", Rect(357, 1671, 723, 1797), true, true, GameUiTags.SKILL_MENU)
        val heading = Node("Escolha uma habilidade gratuita", Rect(100, 810, 980, 900), false, true, null)
        val modal = listOf(heading, parent, title, exit)
        check(modal.skillCard("Câmera lenta") == parent)
        check(modal.skillCard("Escudo protetor") == null)
        check(modal.filter { it != exit }.skillCard("Câmera lenta") == null)
        check(modal.filter { it != parent }.skillCard("Câmera lenta") == null)
        check((modal + parent.copy(bounds = Rect(90, 1430, 990, 1640))).skillCard("Câmera lenta") == null)
        val merged = title.copy(clickable = true, bounds = parent.bounds, text = "Câmera lenta, descrição")
        check(listOf(heading, merged, exit).skillCard("Câmera lenta") == merged)
        val frame = MilestoneFrame(0, 0, 3, 0, false, false, true, true,
            0f, 180f, 310f, 180f, 800f, 6f)
        check(defeatWindow(frame))
        check(defeatWindow(frame.copy(width = 400f, targetLeft = 200f, targetWidth = 400f)))
        check(!defeatWindow(frame.copy(left = 310f)))
        check(!defeatWindow(frame.copy(skill = true)))
        status("EXIT_DEFEAT_POLICY_OK")
    }

    /** Reach an actual game-over through physical taps and normal skill choices.
     * Read-only geometry is used only to aim; no input bypass or state mutation. */
    private fun playToNaturalGameOver(origin: String, phase: String, rng: Random) {
        val deadline = now() + 90_000L
        val preference = listOf("Câmera lenta", "Estudante", "Seguro de precisão",
            "Barra reforçada", "Escudo protetor", "Vida extra")
        var taps = 0
        var lifeLosses = 0
        var shieldLosses = 0
        var skills = 0
        var unacknowledged = 0
        var nextReport = now()
        while (now() < deadline) {
            requireOffline()
            val ns = nodes()
            val frame = observedFrame()
            if (now() >= nextReport) {
                val remaining = ((deadline - now()).coerceAtLeast(0L) + 999L) / 1000L
                status("EXIT_DEFEAT_WAIT origin=$origin remaining=${remaining}s taps=$taps")
                nextReport = now() + 5_000L
            }
            if (frame == null) { SystemClock.sleep(100); continue }
            if (frame.finished) {
                if (ns.hasTag(GameUiTags.FINISHED_TITLE) &&
                    ns.tagged(GameUiTags.FINISHED_MENU) != null &&
                    ns.tagged(GameUiTags.FINISHED_RETRY) != null) {
                    check(frame.lives == 0 && lifeLosses > 0 && taps >= lifeLosses) {
                        "Game-over without observed natural life loss: $frame"
                    }
                    status("${phase}_REACHED taps=$taps lifeLosses=$lifeLosses lives=0 skills=$skills")
                    return
                }
                SystemClock.sleep(100)
                continue
            }
            if (frame.skill || ns.skillDialog()) {
                val card = if (frame.skill) preference.firstNotNullOfOrNull { name ->
                    ns.skillCard(name)?.let { name to it }
                } else null
                if (card != null) {
                    tap(card.second, rng)
                    val selectionDeadline = minOf(deadline, now() + 8_000L)
                    var confirmed = false
                    while (now() < selectionDeadline) {
                        requireOffline()
                        if (observedFrame()?.skill == false && !nodes().skillDialog()) {
                            confirmed = true
                            break
                        }
                        SystemClock.sleep(150)
                    }
                    if (!confirmed) {
                        describeScreen("exit_skill_not_dismissed")
                        error("Skill card did not return to gameplay")
                    }
                    skills++
                    status("EXIT_DEFEAT_SKILL origin=$origin count=$skills")
                } else SystemClock.sleep(150)
                continue
            }
            val board = ns.board()
            if (board == null || !frame.active) { SystemClock.sleep(100); continue }
            val aimDeadline = minOf(deadline, now() + 8_000L)
            var before: MilestoneFrame? = null
            while (now() < aimDeadline) {
                val candidate = observedFrame() ?: break
                if (!candidate.active || candidate.finished || candidate.skill) break
                if (defeatWindow(candidate)) { before = candidate; break }
                SystemClock.sleep(20)
            }
            val aimed = before ?: continue
            // Keep the physical gesture short to reduce geometry-to-input drift.
            tap(board, rng, board = true, quick = true)
            taps++
            val ackDeadline = minOf(deadline, now() + 3_000L)
            var accepted: MilestoneFrame? = null
            while (now() < ackDeadline) {
                val candidate = observedFrame()
                if (candidate != null && (candidate.score != aimed.score ||
                    candidate.lives != aimed.lives || candidate.shield != aimed.shield)) {
                    accepted = candidate
                    break
                }
                SystemClock.sleep(40)
            }
            val after = accepted
            if (after == null) {
                unacknowledged++
                status("EXIT_DEFEAT_UNACKNOWLEDGED origin=$origin taps=$taps consecutive=$unacknowledged")
                if (unacknowledged >= 3) {
                    describeScreen("exit_defeat_input_unacknowledged")
                    error("Three physical placements without game acknowledgement")
                }
                continue
            }
            unacknowledged = 0
            lifeLosses += (aimed.lives - after.lives).coerceAtLeast(0)
            shieldLosses += (aimed.shield - after.shield).coerceAtLeast(0)
            status("EXIT_DEFEAT_PLACEMENT origin=$origin taps=$taps score=${after.score} lives=${after.lives} lifeLosses=$lifeLosses shieldLosses=$shieldLosses")
            SystemClock.sleep(150)
        }
        describeScreen("exit_finished_not_reached")
        error("Natural game over not observed after $taps board touches; lifeLosses=$lifeLosses skills=$skills")
    }

    /** Short, real UI regression before any soak: active, paused, naturally finished and immediately after a real restart. */
    @Test fun returnMenuFromAllExitScenarios() {
        verifyPauseCoveragePolicy()
        verifyDefeatPolicy()
        val rng = Random(42)
        requireOffline()
        check(shell("getprop ro.kernel.qemu").trim() == "1")
        configureViewIds()
        inst.runOnMainSync { MilestoneLabObservation.enabled = true }
        try {
            ActivityScenario.launch(GameplayLabActivity::class.java).use {
                for (origin in listOf("playing", "paused", "finished", "restarted")) {
                    waitMenu(rng)
                    tap(checkNotNull(nodes().exact("JOGAR")), rng)
                    val deadline = now() + 25_000L
                    while (now() < deadline && nodes().screen() != QualityPausePolicy.Screen.PLAYING) {
                        requireOffline(); SystemClock.sleep(250)
                    }
                    awaitScreen(QualityPausePolicy.Screen.PLAYING, "exit_initial_board_$origin")
                    if (origin == "paused") {
                        tap(checkNotNull(nodes().pauseControl()), rng)
                        awaitScreen(QualityPausePolicy.Screen.PAUSED, "exit_pause")
                    } else if (origin == "finished" || origin == "restarted") {
                        // Reach game over through normal touch input; no score/life/state mutation.
                        val phase = if (origin == "finished") "EXIT_FINISHED" else "EXIT_RESTART"
                        status("${phase}_PLAYING")
                        playToNaturalGameOver(origin, phase, rng)
                        if (origin == "restarted") {
                            // Reproduce the boundary of a soak ending just after a retry tap.
                            // Do not wait for a fresh active board here: the shared exit routine
                            // must settle the previous input and reject a stale finished route.
                            val retry = checkNotNull(nodes().tagged(GameUiTags.FINISHED_RETRY))
                            tap(retry, rng)
                            status("EXIT_RESTART_TAPPED")
                        }
                    }
                    val route = returnToMainMenu(rng)
                    check(when (origin) {
                        "paused" -> route == "pause" || route == "hud"
                        "finished" -> route == "finished"
                        else -> route == "hud"
                    }) { "Unexpected exit route $route for $origin" }
                    status("EXIT_ROUND_TRIP_CONFIRMED origin=$origin route=$route")
                }
            }
        } finally {
            inst.runOnMainSync { MilestoneLabObservation.enabled = false }
        }
    }

    /** Real offline UI captures: evidence for human review, never store-ready release images. */
    @Test fun captureStoreReview() {
        val requested = InstrumentationRegistry.getArguments().getString("sfCaptureRun")
        org.junit.Assume.assumeTrue("Explicit capture run required", requested != null)
        val run = requireNotNull(requested)
        require(run.matches(Regex("[a-f0-9]{16}")))
        requireOffline()
        check(shell("getprop ro.kernel.qemu").trim() == "1")
        configureViewIds()
        val folder = java.io.File(inst.targetContext.filesDir, "qualitylab-store/$run")
        check(folder.mkdirs()) { "Capture directory already exists or cannot be created" }
        fun capture(name: String) {
            requireOffline()
            check(nodes().isNotEmpty()) { "StackFactory is not the foreground window" }
            val bitmap = automation.takeScreenshot() ?: error("Screenshot unavailable")
            try {
                val file = java.io.File(folder, "$name.png")
                check(file.createNewFile())
                file.outputStream().use { check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
            } finally { bitmap.recycle() }
            status("STORE_CAPTURED $name")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            val deadline = now() + 30_000L
            while (now() < deadline && !nodes().has("Sua conta, seu progresso")) {
                requireOffline(); SystemClock.sleep(250)
            }
            check(nodes().has("Sua conta, seu progresso")) { "Unauthenticated login screen unavailable" }
            capture("01-login")
        }
        val rng = Random(42)
        ActivityScenario.launch(GameplayLabActivity::class.java).use {
            waitMenu(rng)
            capture("02-menu")
            tap(nodes().exact("JOGAR") ?: error("JOGAR unavailable"), rng)
            val deadline = now() + 25_000L
            while (now() < deadline && nodes().screen() != QualityPausePolicy.Screen.PLAYING) {
                requireOffline(); SystemClock.sleep(250)
            }
            awaitScreen(QualityPausePolicy.Screen.PLAYING, "capture_board")
            capture("03-gameplay")
            semanticClick(GameUiTags.PAUSE)
            awaitScreen(QualityPausePolicy.Screen.PAUSED, "capture_pause")
            capture("04-pause")
        }
    }

    /** Prove the diagnostic can save the actual main-thread stack before a soak. */
    @Test fun responsivenessProbeSmoke() {
        requireOffline()
        check(shell("getprop ro.kernel.qemu").trim() == "1")
        val requested = InstrumentationRegistry.getArguments().getString("sfAnrRun")
        org.junit.Assume.assumeTrue("Explicit probe run required", requested != null)
        val run = requireNotNull(requested)
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        UiResponsivenessProbe(inst.targetContext, run, thresholdMs = 300, intervalMs = 75).use { probe ->
            check(handler.post {
                entered.countDown()
                release.await(3, java.util.concurrent.TimeUnit.SECONDS)
            })
            try {
                check(entered.await(2, java.util.concurrent.TimeUnit.SECONDS)) { "Probe smoke main callback unavailable" }
                val evidence = probe.evidenceFile("first")
                val deadline = now() + 2_500L
                while (!evidence.isFile && now() < deadline) SystemClock.sleep(50)
                check(evidence.isFile) { "Probe smoke did not persist a main-thread stack" }
                val content = evidence.readText()
                check(content.contains("thread=main state=") && content.contains("CountDownLatch") &&
                    content.contains("SF_ANR_PROBE_END")) { "Probe smoke did not observe the controlled main-thread wait" }
                status("ANR_PROBE_SMOKE_OK run=$run")
            } finally {
                release.countDown()
            }
        }
    }

    @Test fun automatedHumanLikePlay() {
        verifyPauseCoveragePolicy()
        val args = InstrumentationRegistry.getArguments()
        val seconds = (args.getString("seconds") ?: "120").toInt().also { require(it in 30..1800) }
        val seed = (args.getString("seed") ?: "42").toInt()
        val rng = Random(seed)
        requireOffline()
        check(shell("getprop ro.kernel.qemu").trim() == "1") { "Only a dedicated emulator is allowed." }
        configureViewIds()
        status("START seconds=$seconds seed=$seed")
        val probeRun = args.getString("sfAnrRun")
        val probe = probeRun?.let { UiResponsivenessProbe(inst.targetContext, it) }
        try {
            if (probeRun != null) status("ANR_PROBE_READY run=$probeRun")
            playTimed(seconds, rng)
        } finally {
            probe?.close()
        }
    }

    private fun playTimed(seconds: Int, rng: Random) {
        ActivityScenario.launch(GameplayLabActivity::class.java).use {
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
            status("TIMED_BEGIN seconds=$seconds")
            var nextTouch = begin + 500
            var lastAction = begin
            var lastNetworkCheck = begin
            var lastProgress = begin
            var lastMemory = begin
            var taps = 0
            var restarts = 0
            var skills = 0
            val pauseCoverage = QualityPausePolicy.Coverage()
            var pauseRequests = 0
            var pausePhase = QualityPausePolicy.Phase.IDLE
            var pendingSkill = false
            var nextPause = begin + 15_000L
            var nodeReads = 0
            var nodeMillis = 0L
            var nodeMaxMillis = 0L
            try {
                while (now() - begin < seconds * 1000L) {
                    val t = now()
                    if (t - lastNetworkCheck >= 1000) { requireOffline(); lastNetworkCheck = t }
                    if (t - lastProgress >= 15_000) {
                        status("PROGRESS elapsed=${(t-begin)/1000}s taps=$taps restarts=$restarts skills=$skills")
                        lastProgress = t
                    }
                    if (t - lastMemory >= 30_000) {
                        val memory = shell("dumpsys meminfo $pkg").lineSequence().firstOrNull { it.contains("TOTAL PSS:") }?.trim() ?: "unavailable"
                        status("MEMORY elapsedMs=${t-begin} $memory")
                        lastMemory=now()
                    }
                    if (t < nextTouch) { SystemClock.sleep(minOf(80L, nextTouch-t)); continue }
                    val nodeStart = now()
                    val ns = nodes()
                    val nodeDuration = now() - nodeStart
                    nodeReads++
                    nodeMillis += nodeDuration
                    nodeMaxMillis = maxOf(nodeMaxMillis, nodeDuration)
                    val retry = ns.tagged(GameUiTags.FINISHED_RETRY)
                    val resume = ns.resumeControl()
                    val skillDialog = ns.skillDialog()
                    val available = if (skillDialog) cards.mapNotNull { name -> ns.skillCard(name) } else emptyList()
                    val board = ns.board()
                    if (pendingSkill && !skillDialog && board != null) { skills++; pendingSkill = false }
                    val screen = ns.screen()
                    val due = QualityPausePolicy.pauseDue(t - begin, seconds, pauseCoverage.completed, t >= nextPause, pendingSkill)
                    if (pausePhase != QualityPausePolicy.Phase.IDLE && now() - lastAction >= 12_000L) {
                        describeScreen("pause_deadline_exceeded phase=$pausePhase screen=$screen")
                        error("Pause/resume acknowledgement deadline exceeded: $pausePhase")
                    }
                    val decision = QualityPausePolicy.decide(pausePhase, screen, due, ns.pauseControl() != null)
                    when {
                        decision == QualityPausePolicy.Action.UNEXPECTED_MENU -> {
                            describeScreen("unexpected_menu_during_gameplay")
                            error("Unexpected main menu during gameplay: phase=$pausePhase; no automatic restart")
                        }
                        decision == QualityPausePolicy.Action.RETRY_FINISHED_BEFORE_ACK ||
                            decision == QualityPausePolicy.Action.RETRY_SKILL_BEFORE_ACK -> {
                            // Only a recognized blocking overlay before acknowledgement can cancel a request.
                            // Neither case is a completed pause. Skill selection uses the normal UI branch below.
                            check(pausePhase == QualityPausePolicy.Phase.AWAIT_PAUSED &&
                                ns.pauseControl() == null && !pendingSkill) { "Unverified pre-ack interruption" }
                            val reason = if (decision == QualityPausePolicy.Action.RETRY_FINISHED_BEFORE_ACK) {
                                check(retry != null && ns.hasTag(GameUiTags.FINISHED_TITLE) &&
                                    ns.tagged(GameUiTags.FINISHED_MENU) != null &&
                                    ns.tagged(GameUiTags.HUD_MENU) == null) { "Unverified finished screen" }
                                "FINISHED_BEFORE_ACK"
                            } else {
                                check(skillDialog && available.isNotEmpty() &&
                                    ns.tagged(GameUiTags.SKILL_MENU) != null) { "Unverified skill screen" }
                                "SKILL_BEFORE_ACK"
                            }
                            check(now()-lastAction < 12_000L) { "Pause exceeded acknowledgement deadline" }
                            val acceptable = pauseCoverage.recordInterruption()
                            status("PAUSE_INTERRUPTED reason=$reason count=${pauseCoverage.interrupted} attempt=$pauseRequests")
                            if (!acceptable) {
                                describeScreen("pause_consecutive_interruptions")
                                error("Too many consecutive interrupted pause requests")
                            }
                            pausePhase=QualityPausePolicy.Phase.IDLE
                            nextPause=now(); nextTouch=now()+250; lastAction=now()
                        }
                        decision == QualityPausePolicy.Action.INTERRUPTED -> {
                            describeScreen("pause_transition_interrupted")
                            error("Pause transition interrupted by $screen: phase=$pausePhase")
                        }
                        decision == QualityPausePolicy.Action.CONFIRM -> {
                            pauseCoverage.recordCompleted(); pausePhase=QualityPausePolicy.Phase.IDLE
                            status("RESUME_CONFIRMED count=${pauseCoverage.completed}")
                            nextPause=now()+QualityPausePolicy.nextDelay(pauseCoverage.completed)
                            nextTouch=now()+500; lastAction=now()
                        }
                        decision == QualityPausePolicy.Action.RESUME && resume != null -> {
                            // Recheck immediately before touch; never use a stale dialog action.
                            val fresh=nodes()
                            val button=fresh.resumeControl()
                            if(fresh.screen()==QualityPausePolicy.Screen.PAUSED && button!=null){
                                status("PAUSE_VISIBLE count=$pauseRequests")
                                tap(button,rng); pausePhase=QualityPausePolicy.Phase.AWAIT_BOARD
                                nextTouch=now()+500; lastAction=now()
                            } else { nextTouch=now()+250 }
                        }
                        decision == QualityPausePolicy.Action.REQUEST -> {
                            // Previous placement/retry can still be completing when accessibility
                            // first reports the board. Stop new board touches and observe twice.
                            if (now() - lastAction < QualityPausePolicy.INPUT_QUIET_MS) {
                                nextTouch=now()+250
                            } else {
                                val fresh=nodes()
                                val control=fresh.pauseControl()
                                if (fresh.screen()==QualityPausePolicy.Screen.PLAYING && control!=null) {
                                    SystemClock.sleep(QualityPausePolicy.OBSERVATION_GAP_MS)
                                    val settled=nodes()
                                    val target=settled.pauseControl()
                                    val score=fresh.filter { it.tag==GameUiTags.SCORE }
                                    val settledScore=settled.filter { it.tag==GameUiTags.SCORE }
                                    if (settled.screen()==QualityPausePolicy.Screen.PLAYING && target!=null &&
                                        target==control && score.size==1 && settledScore==score &&
                                        QualityPausePolicy.pauseDue(now()-begin, seconds, pauseCoverage.completed,
                                            now()>=nextPause, pendingSkill)) {
                                        tap(target,rng); pauseRequests++; pausePhase=QualityPausePolicy.Phase.AWAIT_PAUSED
                                        status("PAUSE_REQUEST count=$pauseRequests via=visible_control tag=${target.tag} bounds=${target.bounds.toShortString()}")
                                        nextTouch=now()+500; lastAction=now()
                                    } else { nextTouch=now()+250 }
                                } else { nextTouch=now()+250 }
                            }
                            if (pausePhase == QualityPausePolicy.Phase.IDLE && now()-lastAction>=12_000) {
                                describeScreen("pause_target_not_stable")
                                error("Pause target did not stabilize within 12s")
                            }
                        }
                        pausePhase == QualityPausePolicy.Phase.IDLE && retry != null && screen == QualityPausePolicy.Screen.FINISHED -> {
                            tap(retry,rng); restarts++; nextTouch=now()+rng.nextLong(900,1500); lastAction=now()
                        }
                        pausePhase == QualityPausePolicy.Phase.IDLE && screen == QualityPausePolicy.Screen.SKILL && !pendingSkill && available.isNotEmpty() -> {
                            tap(available.random(rng),rng); pendingSkill=true; nextTouch=now()+rng.nextLong(600,1100); lastAction=now()
                        }
                        pausePhase == QualityPausePolicy.Phase.IDLE && screen == QualityPausePolicy.Screen.PLAYING && board != null -> {
                            // If pause is due but the known icon is missing, wait for a verified control.
                            if(due){nextTouch=now()+250; if(now()-lastAction>=12_000){describeScreen("pause_control_missing");error("Visible pause control unavailable")}}
                            else {tap(board,rng,true); taps++; nextTouch=now()+rng.nextLong(420,1150); lastAction=now()}
                        }
                        else -> {
                            nextTouch=now()+250
                            if (now()-lastAction >= 12_000) {
                                val reason = when (pausePhase) {
                                    QualityPausePolicy.Phase.AWAIT_PAUSED -> "pause_not_confirmed"
                                    QualityPausePolicy.Phase.AWAIT_BOARD -> "resume_not_confirmed"
                                    else -> "blocked_during_gameplay"
                                }
                                describeScreen("$reason phase=$pausePhase screen=$screen")
                                error("Unknown or blocked screen for 12s. phase=$pausePhase screen=$screen. No ad or unknown dialog clicked.")
                            }
                        }
                    }
                }
                check(taps >= 5) { "Insufficient gameplay input: $taps" }
                check(!pendingSkill) { "Skill selection did not return to the board" }
                check(pausePhase == QualityPausePolicy.Phase.IDLE &&
                    pauseCoverage.completed + pauseCoverage.interrupted == pauseRequests) { "Pause/resume cycle was not completed" }
                check(pauseCoverage.sufficient(seconds)) {
                    "Insufficient pause coverage: completed=${pauseCoverage.completed} interrupted=${pauseCoverage.interrupted} " +
                        "required=${QualityPausePolicy.minimumCompleted(seconds)} maxInterrupted=${QualityPausePolicy.maximumInterrupted(pauseCoverage.completed)}"
                }
            } finally {
                val elapsed = now()-begin
                snapshot("GAME_END")
                status("COUNTS elapsedMs=$elapsed taps=$taps restarts=$restarts skills=$skills resumes=${pauseCoverage.completed}")
                status("COVERAGE pauseRequests=$pauseRequests resumes=${pauseCoverage.completed} skills=$skills pauseInterrupted=${pauseCoverage.interrupted}")
                status("HARNESS nodeReads=$nodeReads nodeTotalMs=$nodeMillis nodeMaxMs=$nodeMaxMillis")
                // Keep the most recent raw frame samples; this is a bounded tail, not all frames.
                try {
                    val raw = shell("dumpsys gfxinfo $pkg framestats")
                    val rows = raw.lineSequence().map { it.trim() }.filter {
                        (it.startsWith("Flags,") && it.split(',').containsAll(listOf("IntendedVsync", "FrameCompleted"))) || it.matches(Regex("[0-9]+,(?:-?[0-9]+,)+-?[0-9]*"))
                    }.take(600).toList()
                    status("FRAMESTATS_BEGIN\n${rows.joinToString("\n")}\nSF_AUTO FRAMESTATS_END")
                } catch (e: Exception) {
                    status("FRAMESTATS_UNAVAILABLE ${e.javaClass.simpleName}")
                }
            }
            returnToMainMenu(rng)
            shell("dumpsys gfxinfo $pkg reset")
            SystemClock.sleep(5_000)
            snapshot("RETURN_IDLE_5S")
            status("DONE")
        }
    }
}
