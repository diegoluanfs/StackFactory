package com.diegoluan.stackfactory

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Instrumentation-only watchdog. A single outstanding heartbeat cannot flood the
 * main queue. Capture Java stacks BEFORE Android terminates an unresponsive app.
 * No synthetic recovery, input, network, screenshots or release telemetry.
 */
internal class UiResponsivenessProbe(
    context: Context, private val run: String,
    private val thresholdMs: Long = 2_000, private val intervalMs: Long = 250
) : AutoCloseable {
    private val folder = File(context.filesDir, "qualitylab-anr/$run")
    private val handler = Handler(Looper.getMainLooper())
    private val main = Looper.getMainLooper().thread
    private val testThread = Thread.currentThread()
    private val active = AtomicBoolean(true)
    private val acknowledged = AtomicLong(0)
    private val heartbeat = Runnable { acknowledged.set(SystemClock.uptimeMillis()) }
    private val worker = Thread(::watch, "SF-ANR-Probe").apply { isDaemon = true }

    init {
        require(run.matches(Regex("[a-f0-9]{16}")))
        require(thresholdMs > intervalMs && intervalMs > 0)
        check(folder.mkdirs()) { "ANR probe directory already exists or cannot be created" }
        worker.start()
    }

    fun evidenceFile(name: String): File {
        require(name == "first" || name == "latest")
        return File(folder, "$name.txt")
    }

    private fun watch() {
        try {
            while (active.get()) {
                acknowledged.set(0)
                val sent = SystemClock.uptimeMillis()
                if (!handler.post(heartbeat)) return
                var first = true
                var previous = sent
                while (active.get() && acknowledged.get() == 0L) {
                    Thread.sleep(intervalMs)
                    val now = SystemClock.uptimeMillis()
                    if (acknowledged.get() == 0L && now-sent >= thresholdMs &&
                        (first || now-previous >= 2_000)) {
                        capture(sent, now-sent, if (first) "first" else "latest")
                        first = false
                        previous = now
                    }
                }
                Thread.sleep(intervalMs)
            }
        } catch (_: InterruptedException) {
            // Normal close on the instrumentation thread.
        } catch (e: Exception) {
            Log.e("SF_ANR_PROBE", "Probe failed: ${e.javaClass.simpleName}")
        }
    }

    private fun capture(sent: Long, age: Long, name: String) {
        val stacks = Thread.getAllStackTraces()
        val selected = (listOf(main, testThread) + stacks.keys
            .filter { it.name.startsWith("StackFactory-") || it.name == "RenderThread" }
            .sortedBy { it.name }).distinct().take(24)
        val text = buildString {
            appendLine("SF_ANR_PROBE run=$run pid=${Process.myPid()} uptimeMs=${SystemClock.uptimeMillis()} heartbeatUptimeMs=$sent stallMs=$age")
            for (thread in selected) {
                appendLine("thread=${thread.name} state=${thread.state}")
                (stacks[thread] ?: thread.stackTrace).take(64).forEach { appendLine("  at $it") }
            }
            appendLine("SF_ANR_PROBE_END")
        }
        // Atomically replace this slot. Retain the first sample of the newest stall
        // and the latest repeated sample; never grow unbounded through a long run.
        val destination = evidenceFile(name)
        val temporary = File(folder, "$name.tmp")
        temporary.writeText(text, Charsets.UTF_8)
        check(temporary.renameTo(destination)) { "Cannot persist ANR probe sample" }
        Log.w("SF_ANR_PROBE", "Saved $name run=$run stallMs=$age")
    }

    override fun close() {
        active.set(false)
        handler.removeCallbacks(heartbeat)
        worker.interrupt()
        worker.join(500) // only the instrumentation thread, never the main thread
    }
}
