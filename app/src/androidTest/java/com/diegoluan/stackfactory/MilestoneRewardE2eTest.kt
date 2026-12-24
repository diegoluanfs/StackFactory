package com.diegoluan.stackfactory

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.diegoluan.lumis.LumisIsolation
import com.diegoluan.stackfactory.ads.AdConfig
import com.diegoluan.stackfactory.ads.AdReleasePolicy
import com.diegoluan.stackfactory.integration.DebugIntegrationMode
import com.diegoluan.stackfactory.checkin.FiveDayCheckInRepository
import com.diegoluan.stackfactory.checkin.MedalTier
import com.diegoluan.stackfactory.game.GameUiTags
import com.diegoluan.stackfactory.game.MilestoneFrame
import com.diegoluan.stackfactory.game.MilestoneLabObservation
import com.diegoluan.stackfactory.game.MilestoneTapPolicy
import com.diegoluan.stackfactory.lumis.LumisRepository
import com.diegoluan.stackfactory.lumis.LumisSnapshot
import com.diegoluan.stackfactory.telemetry.StackTelemetry
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.MobileAds
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Opt-in, fresh disposable AVD only. Plays through actual board semantics and
 * production collision code (debug lab, official demo ads only); observation is read-only. No direct score setters,
 * test wallet credits, mocked callbacks, live ad clicks or Firebase login.
 */
@RunWith(AndroidJUnit4::class)
class MilestoneRewardE2eTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context get() = inst.targetContext
    private val args get() = InstrumentationRegistry.getArguments()
    private val walletName get() = LumisIsolation.localWallet(null)
    private val checkIn get() = FiveDayCheckInRepository(context)
    private val cards = listOf("Barra reforçada", "Seguro de precisão", "Câmera lenta", "Vida extra", "Escudo protetor", "Estudante")
    private val milestones = listOf(39, 40, 74, 75, 99, 100)
    private lateinit var day: String
    private var onlineAds = false
    private var taps = 0
    private var skills = 0
    private var adMarker = ""

    private fun now() = SystemClock.elapsedRealtime()
    private fun status(s: String) {
        Log.i("SF_MILESTONE", s)
        inst.sendStatus(2, Bundle().apply { putString("stream", "\nSF_MILESTONE $s\n") })
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }

    private fun <T> main(action: () -> T): T {
        var result: Result<T>? = null
        inst.runOnMainSync { result = runCatching(action) }
        return checkNotNull(result).getOrThrow()
    }

    private fun frame(): MilestoneFrame? = main { MilestoneLabObservation.read() }

    @Suppress("DEPRECATION")
    private fun networkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true }
    }
    private fun guard() {
        check(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) { "Debug build required" }
        check(shell("getprop ro.kernel.qemu").trim() == "1") { "Dedicated Android emulator required" }
        check(!StackTelemetry.isEnabled(context)) { "Use a clean emulator with optional telemetry disabled" }
        check(FirebaseApp.getApps(context).isEmpty() || FirebaseAuth.getInstance().currentUser == null) {
            "Firebase account active; use a disposable guest/offline installation"
        }
        check(!DebugIntegrationMode.firebase(context) && !DebugIntegrationMode.telemetry(context))
        check(AdReleasePolicy.mode(context) == if (onlineAds) AdReleasePolicy.Mode.DEMO else AdReleasePolicy.Mode.OFF) {
            "Unexpected ad mode: production is prohibited in debug"
        }
        if (onlineAds) {
            check(AdRequest.Builder().build().isTestDevice(context)) { "AdMob test device not confirmed by SDK" }
        } else {
            check(!networkAvailable()) { "Disable all network interfaces for offline mode" }
        }
    }

    private fun preflight(requireEmptyWallet: Boolean = true) {
        onlineAds = args.getString("adMobTestMode") == "true"
        check(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        check(shell("getprop ro.kernel.qemu").trim() == "1") { "Never run on a physical phone" }
        // Debug policy deliberately never serves production units. Check the configured
        // release IDs without making any live request, and exercise the SDK with demo units.
        assertEquals("ca-app-pub-9294489692358309/1370783722", AdConfig.unit(AdReleasePolicy.Mode.PRODUCTION, AdConfig.Format.BANNER))
        assertEquals("ca-app-pub-9294489692358309/6431538717", AdConfig.unit(AdReleasePolicy.Mode.PRODUCTION, AdConfig.Format.INTERSTITIAL))
        assertEquals("ca-app-pub-9294489692358309/6331035166", AdConfig.unit(AdReleasePolicy.Mode.PRODUCTION, AdConfig.Format.REWARDED))
        DebugIntegrationMode.configure(context, ads = onlineAds, telemetry = false, firebase = false)
        if (onlineAds) {
            assertEquals("ca-app-pub-3940256099942544/5224354917", AdConfig.unit(context, AdConfig.Format.REWARDED))
            check(networkAvailable()) { "Online test mode requires network access" }
            main {
                val config = MobileAds.getRequestConfiguration().toBuilder()
                    .setTestDeviceIds(listOf(AdRequest.DEVICE_ID_EMULATOR)).build()
                MobileAds.setRequestConfiguration(config)
            }
        }
        guard()
        check(!File(context.filesDir, "sape-mode.txt").exists()) { "Remove renderer override; use the normal production engine" }
        val initial = checkIn.current()
        day = initial.dayKey
        if (requireEmptyWallet) {
            check(initial.bestScoreToday == 0 && initial.consecutiveDays == 0 && initial.todayMedal == MedalTier.NONE) {
                "Use a clean disposable AVD; the test does not erase existing progress"
            }
            val wallet = walletSnapshot()
            check(wallet.balanceUnits == 0L && wallet.earnedTodayUnits == 0L && wallet.recentEvents.isEmpty()) {
                "The local wallet must be empty before the test"
            }
        } else {
            check(onlineAds) { "Ads-only mode requires official demo ads" }
        }
        adMarker = "AD_SESSION_" + now()
        Log.i("SF_MILESTONE", adMarker)
        status("START local wallet; normal renderer; productionIdsConfigured=true demoAds=$onlineAds")
    }

    // External SDK/logcat events use elapsed real time, independent of the Compose clock.
    private fun waitForExternal(description: String, timeoutMs: Long = 30_000, predicate: () -> Boolean) {
        val deadline = now() + timeoutMs
        while (now() < deadline) {
            if (predicate()) return
            SystemClock.sleep(80)
        }
        error("Timed out: $description; frame=" + frame())
    }

    // Raw sleeps do not advance the Compose test clock. In particular, after
    // JOGAR they can leave the menu's recomposition and GameScreen effects pending.
    private fun waitForUi(description: String, timeoutMs: Long = 30_000, predicate: () -> Boolean) {
        try {
            compose.waitUntil(timeoutMillis = timeoutMs) { predicate() }
        } catch (failure: Throwable) {
            val last = runCatching { frame() }.getOrNull()
            val foreground = runCatching {
                shell("dumpsys activity activities").lineSequence()
                    .firstOrNull { it.contains("topResumedActivity") || it.contains("mResumedActivity") }
                    ?.trim()
            }.getOrNull()
            status("UI_WAIT_FAILED stage=$description frame=$last foreground=$foreground")
            throw IllegalStateException("UI wait failed: $description; frame=$last", failure)
        }
    }

    private fun present(matcher: SemanticsMatcher): Boolean =
        compose.onAllNodes(matcher).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

    private fun menu() {
        status("WAIT_MENU: debug lab only, no account or remote telemetry")
        waitForUi("isolated gameplay menu", 120_000) {
            present(hasText("JOGAR") and hasClickAction())
        }
        guard()
    }

    private fun play() {
        compose.onNode(hasText("JOGAR") and hasClickAction()).performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick) { click -> check(click()) { "JOGAR click rejected" } }
        status("PLAY_CLICKED")
        waitForUi("GameScreen composed", 45_000) { frame() != null }
        status("BOARD_COMPOSED")
        waitForUi("board ready (grant notification permission on AVD if requested)", 90_000) {
            frame()?.let { it.active && it.score == 0 } == true
        }
        compose.onNodeWithTag(GameUiTags.BOARD).assertExists()
        compose.onNodeWithTag(GameUiTags.SCORE).assertTextEquals("0")
        status("BOARD_READY score=0 dedicated=" + checkNotNull(frame()).dedicated)
    }

    private fun selectSkill(preferPrecision: Boolean) {
        val ordered = if (preferPrecision) cards else cards.reversed()
        waitForUi("free skill card") {
            val selected = ordered.firstOrNull { present(hasText(it) and hasClickAction()) }
            if (selected == null) false else {
                compose.onNode(hasText(selected) and hasClickAction()).performClick()
                skills++
                true
            }
        }
        waitForUi("close skill dialog") { frame()?.skill == false }
    }

    /**
     * Wait for a geometry observed in an actual submitted frame, then invoke
     * the Board's real Compose accessibility click on the main thread.
     * The renderer and placeBlock recheck readiness themselves.
     */
    private fun tapWhen(
        before: MilestoneFrame, purpose: String, timeoutMs: Long = 12_000,
        condition: (MilestoneFrame, Long) -> Boolean
    ) {
        val action = checkNotNull(compose.onNodeWithTag(GameUiTags.BOARD)
            .fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        val started = now()
        val deadline = started + timeoutMs
        var acted = false
        var samples = 0
        var distinctPositions = 0
        var rejectedClicks = 0
        var closest = Float.POSITIVE_INFINITY
        var minLeft = Float.POSITIVE_INFINITY
        var maxLeft = Float.NEGATIVE_INFINITY
        var previousLeft: Float? = null
        var latestDedicated = before.dedicated
        var selected: MilestoneFrame? = null
        var selectedAt = 0L
        while (!acted && now() < deadline) {
            acted = main {
                val f = MilestoneLabObservation.read()
                if (f != null) latestDedicated = f.dedicated
                if (f != null && f.active && f.epoch == before.epoch) {
                    samples++
                    if (previousLeft != f.left) {
                        distinctPositions++
                        previousLeft = f.left
                    }
                    minLeft = minOf(minLeft, f.left)
                    maxLeft = maxOf(maxLeft, f.left)
                    closest = minOf(closest, MilestoneTapPolicy.distance(f))
                    val elapsed = now() - started
                    if (condition(f, elapsed)) {
                        check(action()) { "Board click rejected" }
                        // A semantic click can be acknowledged even when the
                        // renderer rejects a stale surface/scene. The epoch
                        // must advance synchronously inside this placement
                        // action before we count the tap. A renderer fallback
                        // outside this action is diagnosed separately.
                        val after = checkNotNull(MilestoneLabObservation.read())
                        if (after.epoch != before.epoch) {
                            selected = f
                            selectedAt = elapsed
                            true
                        } else {
                            rejectedClicks++
                            false
                        }
                    } else false
                } else {
                    check(f == null || f.epoch == before.epoch) {
                        "Board epoch changed outside the placement action (possible renderer fallback): previous=$before current=$f"
                    }
                    false
                }
            }
            if (!acted) {
                // The dedicated renderer submits real-time frames itself. A Compose
                // fallback instead needs the normal instrumented Compose frame clock.
                if (!latestDedicated) compose.mainClock.advanceTimeByFrame()
                SystemClock.sleep(4)
            }
        }
        if (!acted) {
            status("TAP_TIMEOUT purpose=$purpose score=${before.score} samples=$samples distinctPositions=$distinctPositions " +
                "closestPx=$closest minLeft=$minLeft maxLeft=$maxLeft rejectedClicks=$rejectedClicks elapsedMs=${now() - started}")
            error("Could not select submitted block; purpose=$purpose previous=$before current=" + frame())
        }
        taps++
        val observed = checkNotNull(selected)
        if (purpose == "align" && !MilestoneTapPolicy.accepts(observed, 0L)) {
            status("ALIGNMENT_RELAXED score=${before.score} elapsedMs=$selectedAt " +
                "distancePx=${MilestoneTapPolicy.distance(observed)} tolerancePx=${MilestoneTapPolicy.tolerance(observed, selectedAt)} " +
                "overlapPx=${observed.overlap} widthPx=${observed.width} samples=$samples distinctPositions=$distinctPositions")
        }
        if (rejectedClicks > 0) status("TAP_RETRIED purpose=$purpose score=${before.score} rejectedClicks=$rejectedClicks")
        waitForUi("real collision processed", 8_000) { frame()?.epoch?.let { it != before.epoch } == true }
    }

    private fun advanceTo(target: Int) {
        val deadline = now() + 360_000
        while (now() < deadline) {
            val f = frame() ?: error("Game observation lost")
            if (f.score == target) {
                compose.onNodeWithTag(GameUiTags.SCORE).assertTextEquals(target.toString())
                return
            }
            check(!f.finished && f.score < target) { "Game over or unexpected score: $f" }
            if (f.skill) {
                selectSkill(true)
            } else if (f.active) {
                // Prefer precise real placements. If render submissions skip
                // the ideal position, progressively accept nearby actual frames.
                tapWhen(f, "align", MilestoneTapPolicy.ALIGN_TIMEOUT_MS, MilestoneTapPolicy::accepts)
            } else {
                waitForUi("game active or skill") { frame()?.let { it.active || it.skill || it.finished } == true }
            }
        }
        error("Target $target not reached in time; frame=" + frame())
    }

    private fun verifyProgress(score: Int, replay: Boolean = false) {
        guard()
        val best = if (replay) maxOf(100, score) else score
        val expectedTier = when {
            best >= 100 -> MedalTier.GOLD
            best >= 75 -> MedalTier.SILVER
            best >= 40 -> MedalTier.BRONZE
            else -> MedalTier.NONE
        }
        val expected = when (expectedTier) {
            MedalTier.NONE -> 0L
            MedalTier.BRONZE -> 10L
            MedalTier.SILVER -> 20L
            MedalTier.GOLD -> 30L
        }
        val current = checkIn.current()
        assertEquals("Test crossed midnight", day, current.dayKey)
        assertEquals("Daily best", best, current.bestScoreToday)
        assertEquals("Daily medal", expectedTier, current.todayMedal)
        assertEquals("Check-in count", if (expected > 0) 1 else 0, current.consecutiveDays)
        LumisRepository(context, walletName).use { repo ->
            val wallet = repo.snapshot(day)
            assertEquals("Balance at score $score", expected, wallet.balanceUnits)
            assertEquals("Earned today at score $score", expected, wallet.earnedTodayUnits)
            val expectedIds = listOf("bronze", "silver", "gold").take((expected / 10L).toInt())
                .map { "daily:$day:$it" }.toSet()
            assertEquals("Ledger IDs", expectedIds, wallet.recentEvents.map { it.id }.toSet())
            assertEquals("No duplicate or extra ledger rows", expectedIds.size, wallet.recentEvents.size)
            assertTrue("Each upgrade adds exactly 10 centilumis", wallet.recentEvents.all { it.deltaUnits == 10L && it.dayKey == day })
            status("CHECK replay=$replay score=$score tier=$expectedTier balanceUnits=$expected ledgerEntries=" + wallet.recentEvents.size)
        }
    }

    private fun exitToMenu() {
        if (frame()?.skill == true) selectSkill(true)
        compose.onNodeWithTag(GameUiTags.HUD_MENU).performClick()
        compose.onNodeWithTag(GameUiTags.EXIT_TITLE).assertIsDisplayed()
        compose.onNodeWithTag(GameUiTags.EXIT_CONFIRM).performClick()
        menu()
    }

    private fun assertWalletUi() {
        compose.onNodeWithTag("sf_wallet_card").performScrollTo()
        compose.onNodeWithTag("sf_wallet_balance", useUnmergedTree = true).assertTextEquals("0,30 LM")
        compose.onNodeWithTag("sf_wallet_card").performClick()
        compose.onNodeWithTag("sf_wallet_detail_balance").assertTextEquals("0,30 LM")
        for (i in 0..2) {
            compose.onNodeWithTag("sf_wallet_event_$i").performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithTag("sf_wallet_event_3").assertDoesNotExist()
        compose.onNodeWithTag("sf_wallet_close").performClick()
    }

    private fun walletSnapshot(): LumisSnapshot =
        LumisRepository(context, walletName).use { it.snapshot(day) }

    private fun adLogs(): String {
        val raw = shell("logcat -d -v brief --pid=" + android.os.Process.myPid() + " -s SF_MILESTONE:I StackFactoryAds:D *:S")
        check(raw.contains(adMarker)) { "Missing current ad session log marker" }
        return raw.substringAfter(adMarker)
    }

    /** Miss intentionally through the ordinary game rules, only in the lab. */
    private fun loseNaturally(maxScoreExclusive: Int? = null) {
        val deadline = now() + 120_000
        while (now() < deadline) {
            val f = frame() ?: error("Board disappeared")
            check(maxScoreExclusive == null || f.score < maxScoreExclusive) { "Ads-only game exceeded safe score: ${f.score}" }
            if (f.finished) return
            if (f.skill) { selectSkill(false); continue }
            if (!f.active) {
                waitForUi("game active, skill or game over") {
                    frame()?.let { it.active || it.skill || it.finished } == true
                }
                continue
            }
            // Seek non-overlap; if the tower is too wide, place off-centre
            // at a board edge to narrow it before trying another miss.
            tapWhen(f, "intentional_miss") { it, _ ->
                val atEdge = it.left <= it.step * 1.5f ||
                    it.boardWidth - it.right <= it.step * 1.5f
                it.overlap <= -it.step * 2f ||
                    (atEdge && it.overlap < it.width * 0.80f)
            }
        }
        error("Did not reach game-over through real misses")
    }

    private fun logAdDiagnostics(activity: MilestoneLabActivity, stage: String) {
        val state = runCatching { main { activity.demoAdSnapshot() } }.getOrNull()
        status("AD_DIAGNOSTIC stage=$stage state=$state")
        runCatching { adLogs() }.getOrNull()?.lineSequence()
            ?.filter { it.contains("rewarded | ") }?.toList()?.takeLast(16)
            ?.forEach { status("AD_LOG " + it.trim()) }
    }

    // SDK initialization starts from a Compose effect. Pump its test clock
    // until this exact Activity's real SDK manager reports a loaded demo ad.
    private fun waitForDemoRewarded(activity: MilestoneLabActivity) {
        guard()
        status("AD_LOAD_WAIT: official demo unit only")
        var last: DemoAdStartupSnapshot? = null
        var nextPoll = 0L
        try {
            waitForUi("AdMob SDK and demo rewarded load", 180_000) {
                if (now() < nextPoll) false else {
                    nextPoll = now() + 400
                    val state = main { activity.demoAdSnapshot() }
                    if (state != last) {
                        status("AD_STATE $state")
                        last = state
                    }
                    check(state.startupFailure == null) {
                        "Ad SDK startup failed at ${state.startupStage}: ${state.startupFailure}"
                    }
                    if ((state.rewarded?.requests ?: 0) > 0 || state.adsReady) {
                        check(state.sdkInitialized && state.publisherIdDisabled) {
                            "Ads requested before SDK initialization and privacy configuration"
                        }
                    }
                    state.sdkInitialized && state.publisherIdDisabled && state.adsReady && state.rewarded?.ready == true
                }
            }
        } catch (failure: Throwable) {
            logAdDiagnostics(activity, "load")
            throw failure
        }
        status("AD_REWARDED_LOADED sdkInitialized=true publisherIdDisabled=true")
    }

    private fun rewardedRevive(
        activity: MilestoneLabActivity, maxScoreExclusive: Int? = null
    ) {
        waitForDemoRewarded(activity)
        loseNaturally(maxScoreExclusive)
        val lostScore = checkNotNull(frame()).score
        val walletBefore = walletSnapshot()
        val progressBefore = checkIn.current()
        val before = checkNotNull(main { activity.demoAdSnapshot().rewarded })
        check(before.ready) { "Demo creative no longer loaded: $before" }
        status("AD_GAME_OVER score=$lostScore balanceUnits=${walletBefore.balanceUnits}")
        guard()
        try {
            compose.onNode(hasText("REVIVER COM ANÚNCIO") and hasClickAction())
                .performSemanticsAction(SemanticsActions.OnClick) { click -> check(click()) }
            waitForExternal("real rewarded test ad shown", 45_000) {
                main { activity.demoAdSnapshot().rewarded?.shown } == before.shown + 1
            }
            status("TEST_AD_SHOWN: never click the creative; close only when the test creative indicates reward completion")
            waitForExternal("SDK onUserEarnedReward callback", 150_000) {
                main { activity.demoAdSnapshot().rewarded?.earnedCallbacks } == before.earnedCallbacks + 1
            }
            status("TEST_AD_EARNED: close the completed test creative manually if necessary")
            waitForUi("return to actual gameplay after rewarded ad dismissal", 120_000) {
                val ad = main { activity.demoAdSnapshot().rewarded }
                ad?.dismissed == before.dismissed + 1 &&
                    frame()?.let { !it.finished && it.active && it.lives == 1 && it.score == lostScore } == true
            }
            val after = checkNotNull(main { activity.demoAdSnapshot().rewarded })
            assertEquals("Exactly one shown callback", before.shown + 1, after.shown)
            assertEquals("Exactly one demo impression callback", before.impressions + 1, after.impressions)
            assertEquals("Exactly one earned callback", before.earnedCallbacks + 1, after.earnedCallbacks)
            assertEquals("Exactly one dismissed callback", before.dismissed + 1, after.dismissed)
            assertEquals("Wallet unchanged by revive", walletBefore, walletSnapshot())
            val progressAfter = checkIn.current()
            assertEquals("Same test day", day, progressAfter.dayKey)
            assertEquals("Daily best unchanged by revive", progressBefore.bestScoreToday, progressAfter.bestScoreToday)
            assertEquals("Daily medal unchanged by revive", progressBefore.todayMedal, progressAfter.todayMedal)
            assertEquals("Check-ins unchanged by revive", progressBefore.consecutiveDays, progressAfter.consecutiveDays)
            guard()
            status("REVIVE_OK scorePreserved=$lostScore lives=1 demoImpressions=1 earnedCallbacks=1 walletUnchanged=true")
        } catch (failure: Throwable) {
            logAdDiagnostics(activity, "show_or_revive")
            throw failure
        }
    }

    @Test fun rewardedAdOnly() {
        assumeTrue("Opt-in lab: -e milestoneLab true", args.getString("milestoneLab") == "true")
        preflight(requireEmptyWallet = false)
        val initialWallet = walletSnapshot()
        status("AD_ONLY_START balanceUnits=${initialWallet.balanceUnits} ledgerEntries=${initialWallet.recentEvents.size}")
        main { MilestoneLabObservation.enabled = true }
        try {
            ActivityScenario.launch(MilestoneLabActivity::class.java).use { scenario ->
                menu()
                lateinit var activity: MilestoneLabActivity
                scenario.onActivity { activity = it }
                // Diagnose initialization/fill without playing any blocks.
                waitForDemoRewarded(activity)
                play()
                rewardedRevive(activity, maxScoreExclusive = 40)
                assertEquals("Ads-only must not credit Lumis", initialWallet, walletSnapshot())
                exitToMenu()
                assertEquals("Wallet persisted unchanged", initialWallet, walletSnapshot())
                status("ADS_ONLY_PASS balanceUnits=${initialWallet.balanceUnits} ledgerEntries=${initialWallet.recentEvents.size}")
            }
        } finally {
            main { MilestoneLabObservation.enabled = false }
        }
    }

    @Test fun opensBoard() {
        assumeTrue("Opt-in lab: -e milestoneLab true", args.getString("milestoneLab") == "true")
        preflight()
        main { MilestoneLabObservation.enabled = true }
        try {
            ActivityScenario.launch(MilestoneLabActivity::class.java).use {
                menu()
                play()
                verifyProgress(0)
                status("SMOKE_PASS score=0 balanceUnits=0 ledgerEntries=0")
            }
        } finally {
            main { MilestoneLabObservation.enabled = false }
        }
    }

    @Test fun playFortySeventyFiveAndOneHundred() {
        assumeTrue("Opt-in lab: -e milestoneLab true", args.getString("milestoneLab") == "true")
        preflight()
        main { MilestoneLabObservation.enabled = true }
        try {
            ActivityScenario.launch(MilestoneLabActivity::class.java).use { scenario ->
                menu()
                play()
                for (target in milestones) {
                    advanceTo(target)
                    verifyProgress(target)
                }
                exitToMenu()
                assertWalletUi()
                adMarker = "AD_SESSION_" + now()
                Log.i("SF_MILESTONE", adMarker)
                scenario.recreate()
                menu()
                assertWalletUi()
                verifyProgress(100, replay = true)

                play()
                for (target in listOf(40, 75, 100)) {
                    advanceTo(target)
                    verifyProgress(target, replay = true)
                }
                status("ECONOMY_PASS balanceUnits=30 ledgerEntries=3")
                if (onlineAds) {
                    lateinit var activity: MilestoneLabActivity
                    scenario.onActivity { activity = it }
                    rewardedRevive(activity)
                }
                exitToMenu()
                assertWalletUi()
                verifyProgress(checkIn.current().bestScoreToday, replay = true)
                status("PASS taps=$taps skills=$skills adsTestMode=$onlineAds balanceUnits=30 ledgerEntries=3")
            }
        } finally {
            main { MilestoneLabObservation.enabled = false }
        }
    }
}

