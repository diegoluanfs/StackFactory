package com.diegoluan.stackfactory.game

import kotlin.math.floor
import kotlin.math.sqrt

/** Render resolution does not participate in collision geometry. No model/GPU allowlist. */
internal data class RasterSize(val width: Int, val height: Int) {
    val pixels: Long get() = width.toLong() * height
    companion object {
        const val NORMAL_PIXELS = 320_000
        const val LOW_RAM_PIXELS = 180_000
        fun fit(width: Int, height: Int, budget: Int = NORMAL_PIXELS): RasterSize {
            require(width > 0 && height > 0 && budget > 0)
            val ratio = sqrt(budget.toDouble() / (width.toDouble() * height)).coerceAtMost(1.0)
            val w = floor(width * ratio).toInt().coerceIn(1, minOf(width, budget))
            val h = floor(height * ratio).toInt().coerceIn(1, minOf(height, budget / w))
            return RasterSize(w, h)
        }
    }
}

internal data class RasterBlock(val x: Float, val width: Float)
internal data class BoardScene(
    val epoch: Int, val width: Int, val height: Int, val tower: List<RasterBlock>,
    val camera: Float, val blockHeight: Float, val movingWidth: Float,
    val preferredY: Float, val towerGap: Float, val topMargin: Float, val density: Float,
    val step: Float
) {
    val maxX: Float get() = (width - movingWidth).coerceAtLeast(0f)
    fun clamp(x: Float): Float = if (x.isFinite()) x.coerceIn(0f, maxX) else 0f
    val movingY: Float get() = minOf(preferredY,
        height - tower.size * blockHeight + camera - blockHeight - towerGap).coerceAtLeast(topMargin)
}

/** One latest-state slot, no frame queue. All cross-thread state is plain immutable data.
 * The worker never accesses Compose snapshots. A tap consumes only a successfully posted
 * position from the current geometry and surface. Posted is not a hardware present fence.
 */
internal class RenderExchange {
    internal data class Request(val surface: Long, val revision: Long, val sceneVersion: Long,
                                val scene: BoardScene, val x: Float, val direction: Float, val active: Boolean)
    internal data class Pose(val x: Float, val direction: Float)
    private val lock = java.lang.Object()
    private var surface = 0L
    private var ready = false
    private var revision = 0L
    private var sceneVersion = 0L
    private var scene: BoardScene? = null
    private var x = 0f
    private var direction = 1f
    private var clock = SapeFixedClock()
    private var nextDue = 0L
    private fun resetClock(now: Long) { clock = SapeFixedClock(); clock.advance(now); nextDue = now + SapeFixedClock.QUANTUM }
    private var active = false
    private var frozen = false
    private var submitted: Request? = null
    private var pendingSince: Long? = null

    private fun changed(now: Long) {
        revision++
        if (pendingSince == null) pendingSince = now
        lock.notifyAll()
    }
    fun beginSurface(now: Long): Long = synchronized(lock) {
        submitted?.let { x = it.x; direction = it.direction }
        surface++; ready = true; submitted = null; pendingSince = null
        resetClock(now); changed(now); surface
    }
    fun endSurface(token: Long) = synchronized(lock) {
        if (surface == token) {
            submitted?.let { x = it.x; direction = it.direction }
            ready = false; submitted = null; pendingSince = null
            lock.notifyAll()
        }
    }
    fun update(next: BoardScene, initialX: Float, initialDirection: Float, playing: Boolean, now: Long) = synchronized(lock) {
        val geometryChanged = scene != next
        if (!geometryChanged && active == playing) return@synchronized
        // Preserve last submitted coordinate when merely pausing/resuming, not after a placement.
        val sameEpoch = scene?.epoch == next.epoch
        val samePose = sameEpoch && scene?.movingWidth == next.movingWidth
        x = next.clamp(if (samePose) submitted?.x ?: x else initialX)
        direction = if (samePose) submitted?.direction ?: direction else if(initialDirection < 0f) -1f else 1f
        scene = next; active = playing; frozen = false; sceneVersion++; submitted = null
        resetClock(now); pendingSince = null; changed(now)
    }
    // Pure simulation step used by the timed worker. The caller owns the mailbox lock.
    private fun advance(now: Long) {
        val s = scene ?: return
        if (!active || frozen || s.maxX <= 0f || s.step <= 0f || now < nextDue) return
        val ticks = clock.advance(now)
        nextDue = now + SapeFixedClock.QUANTUM
        if (ticks == 0) return
        repeat(ticks) {
            x = advanceMovingBlockX(x, s.step, direction, s.maxX)
            direction = movingBlockDirectionAt(x, s.maxX, direction)
        }
        changed(now)
    }
    private fun request(token: Long): Request? = scene?.let {
        Request(token, revision, sceneVersion, it, x, direction, active)
    }
    // Nonblocking deterministic entry point for simulation/replay tests.
    fun poll(token: Long, previousRevision: Long, now: Long): Request? = synchronized(lock) {
        if (!ready || surface != token || frozen) return@synchronized null
        if (revision == previousRevision) advance(now)
        if (revision != previousRevision) request(token) else null
    }
    /** One worker drives time and drawing. No main-thread animation callbacks or queued frames. */
    @Throws(InterruptedException::class)
    fun next(token: Long, previousRevision: Long): Request? = synchronized(lock) {
        while (ready && surface == token) {
            val now = System.nanoTime()
            val r = poll(token, previousRevision, now)
            if (r != null) return@synchronized r
            val s = scene
            if (active && !frozen && s != null && s.maxX > 0f && s.step > 0f) {
                val delay = (nextDue - now).coerceAtLeast(1L)
                lock.wait(delay / 1_000_000L, (delay % 1_000_000L).toInt())
            } else lock.wait()
        }
        null
    }
    fun isCurrent(r: Request): Boolean = synchronized(lock) {
        ready && !frozen && surface == r.surface && sceneVersion == r.sceneVersion
    }
    fun posted(r: Request, now: Long): Boolean = synchronized(lock) {
        if (!ready || frozen || surface != r.surface || sceneVersion != r.sceneVersion) return@synchronized false
        submitted = r
        pendingSince = if (revision == r.revision) null else now
        true
    }
    /** Reject a second tap before the next scene has actually been submitted. */
    fun consume(epoch: Int, width: Float, boardWidth: Float): Pose? = synchronized(lock) {
        val s = scene ?: return@synchronized null
        val p = submitted ?: return@synchronized null
        if (!ready || !active || frozen || s.epoch != epoch || s.movingWidth != width ||
            s.width.toFloat() != boardWidth || p.sceneVersion != sceneVersion) return@synchronized null
        frozen = true; pendingSince = null
        Pose(p.x,p.direction)
    }
    fun lastPosition(epoch: Int): Pose? = synchronized(lock) { submitted?.takeIf { it.scene.epoch == epoch }?.let { Pose(it.x,it.direction) } }
    /** Acknowledge only a successfully submitted frame of the current scene and play state.
     * A non-null lastPosition alone cannot acknowledge an asynchronous pause/resume.
     * This is a buffer submission acknowledgement, not a display-present fence.
     */
    fun confirmedPosition(epoch: Int, playing: Boolean): Pose? = synchronized(lock) {
        val p = submitted ?: return@synchronized null
        if (!ready || frozen || active != playing || p.active != playing ||
            p.surface != surface || p.sceneVersion != sceneVersion || p.scene.epoch != epoch) {
            return@synchronized null
        }
        Pose(p.x, p.direction)
    }
    fun stalled(now: Long, threshold: Long): Boolean = synchronized(lock) {
        active && !frozen && pendingSince?.let { now - it >= threshold } == true
    }
}
