package com.diegoluan.stackfactory.game

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.Trace
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

internal enum class SapeMode(val synchronized: Boolean, val measured: Boolean) {
    OFF(false,false), BASELINE(false,true), CANDIDATE(true,true), ADAPTIVE(true,true),
    PRODUCTION(true,false), PERFORMANCE(true,true), REFERENCE942(true,false), REFERENCE95(true,false);
    val productionGraphics: Boolean get() = this == PRODUCTION || this == PERFORMANCE || this == REFERENCE942 || this == REFERENCE95
    val monitorsQuality: Boolean get() = productionGraphics || this == ADAPTIVE
    val monitorsFrames: Boolean get() = measured || monitorsQuality
    companion object {
        fun read(context: Context): SapeMode {
            if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return PRODUCTION
            return runCatching {
                val file = File(context.filesDir,"sape-mode.txt")
                if (!file.isFile || file.length() > 32) PRODUCTION else when(val requested = file.readText().trim()) {
                    "baseline" -> BASELINE; "candidate" -> CANDIDATE; "adaptive" -> ADAPTIVE;
                    "performance" -> PERFORMANCE; else -> when {
                        requested.matches(Regex("reference942:[a-f0-9]{12}")) -> REFERENCE942
                        requested.matches(Regex("reference95:[a-f0-9]{12}")) -> REFERENCE95
                        else -> PRODUCTION
                    }
                }
            }.getOrDefault(PRODUCTION)
        }
    }
}
private fun Context.sapeActivity(): Activity? {
    var c = this
    repeat(12) {
        if (c is Activity) return c as Activity
        val next = (c as? ContextWrapper)?.baseContext ?: return null
        if (next === c) return null
        c = next
    }
    return null
}
@Composable
internal fun rememberSapeForeground(context: Context): Boolean {
    val activity = remember(context) { context.sapeActivity() }
    val lifecycle = (activity as? LifecycleOwner)?.lifecycle
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    return foreground
}
internal inline fun <T> sapeTrace(mode: SapeMode, name: String, action: () -> T): T {
    if (!mode.measured) return action()
    Trace.beginSection(name)
    return try { action() } finally { Trace.endSection() }
}
internal fun sapeClockReport(mode: SapeMode, clock: SapeFixedClock) {
    if (mode.measured && clock.frames > 0 && clock.droppedNanos > 0)
        Log.i("SF_SAPE", "CLOCK mode=$mode frames=${clock.frames} ticks=${clock.totalTicks} droppedNs=${clock.droppedNanos}")
}

/** Active-game Window metrics. Production uses local quality control only; logging is debug opt-in. */
@Composable
internal fun SapeMonitor(context: Context, mode: SapeMode, active: Boolean, onQuality: (SapeQuality) -> Unit) {
    if (!mode.monitorsFrames) return
    val latestCallback by rememberUpdatedState(onQuality)
    val activity = remember(context) { context.sapeActivity() }
    val gate = remember(activity,mode) { AtomicBoolean(false) }
    val generation = remember(activity,mode) { AtomicInteger(0) }
    SideEffect { if (gate.getAndSet(active) != active) generation.incrementAndGet() }
    DisposableEffect(activity,mode) {
        if (activity == null) {
            Log.w("SF_SAPE", "MONITOR_UNAVAILABLE noActivity")
            onDispose { }
        } else {
            val alive = AtomicBoolean(true)
            val worker = HandlerThread("StackFactory-SAPE").apply { start() }
            val handler = Handler(worker.looper)
            val main = Handler(Looper.getMainLooper())
            val window = activity.window
            val power = activity.getSystemService(Context.POWER_SERVICE) as? PowerManager
            @Suppress("DEPRECATION")
            val rate = activity.windowManager.defaultDisplay.refreshRate.toDouble().let { if (it.isFinite() && it in 20.0..300.0) it else 60.0 }
            val fallbackDeadline = (1_000_000_000.0 / rate).toLong()
            val accumulator = SapeFrameWindow()
            val controller = SapeQualityController()
            val governor = PerformanceGovernor(initialPerformanceQuality(context))
            var seenGeneration = -1
            var lastQuality = if (mode.productionGraphics) governor.quality else SapeQuality.FULL
            val listener = Window.OnFrameMetricsAvailableListener { _, frame, lost ->
                if (!alive.get()) return@OnFrameMetricsAvailableListener
                val currentGeneration = generation.get()
                if (seenGeneration != currentGeneration) { accumulator.reset(); controller.resetEvidence(); governor.resetEvidence(); seenGeneration=currentGeneration }
                if (!gate.get() || frame.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return@OnFrameMetricsAvailableListener
                val now = System.nanoTime()
                val actual = if (Build.VERSION.SDK_INT >= 31) frame.getMetric(FrameMetrics.DEADLINE) else -1L
                val w = accumulator.add(now,frame.getMetric(FrameMetrics.TOTAL_DURATION),
                    if (actual > 0) actual else fallbackDeadline,actual > 0,lost) ?: return@OnFrameMetricsAvailableListener
                val thermal = if (Build.VERSION.SDK_INT >= 29) runCatching { power?.currentThermalStatus ?: -1 }.getOrDefault(-1) else -1
                if (mode.measured) Log.i("SF_SAPE", "WINDOW mode=$mode count=${w.count} p50Ns=${w.p50} p95Ns=${w.p95} late=${w.late} deadlineNs=${w.deadline} actualDeadlines=${w.actualDeadlineCount} droppedCallbacks=${w.lost} elapsedNs=${w.elapsed} thermal=$thermal quality=$lastQuality")
                if (mode.monitorsQuality) {
                    val next = if (mode.productionGraphics) governor.update(now,w,thermal) else controller.update(now,w,thermal)
                    if (next != lastQuality) {
                        lastQuality=next
                        if (mode.measured) Log.i("SF_SAPE", "QUALITY mode=$mode value=$next")
                    }
                    // Repost even after an interrupted transition; stale results cannot affect a new phase.
                    main.post { if (alive.get() && gate.get() && generation.get()==currentGeneration) latestCallback(next) }
                }
            }
            var installed = false
            try {
                window.addOnFrameMetricsAvailableListener(listener,handler)
                installed=true
                if (mode.measured) Log.i("SF_SAPE", "START mode=$mode nominalHz=$rate")
            } catch (e: RuntimeException) { Log.w("SF_SAPE", "MONITOR_UNAVAILABLE ${e.javaClass.simpleName}") }
            onDispose {
                alive.set(false); gate.set(false)
                if (installed) runCatching { window.removeOnFrameMetricsAvailableListener(listener) }
                worker.quitSafely()
                if (mode.measured) Log.i("SF_SAPE", "STOP mode=$mode")
            }
        }
    }
}

internal fun initialPerformanceQuality(context: Context): SapeQuality {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
    return if (manager?.isLowRamDevice == true) SapeQuality.ESSENTIAL else SapeQuality.BALANCED
}
