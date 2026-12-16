package com.diegoluan.stackfactory.game.simulation

import com.diegoluan.stackfactory.game.advanceMovingBlockX
import com.diegoluan.stackfactory.game.skills.SkillType
import kotlin.math.abs
import kotlin.random.Random

/** Experimental profiles, not calibrated worker products or neural models. */
internal enum class AgentProfile(val noiseDp: Float, val mistakePercent: Int) {
    APPRENTICE(30f, 15), BRONZE(10f, 5), SILVER(5f, 2), GOLD(2f, 0), REFERENCE(0f, 0)
}
internal enum class StopReason { LOST, SCORE_LIMIT, TICK_LIMIT, ATTEMPT_LIMIT }
internal data class SimulationResult(val score: Int, val ticks: Int, val attempts: Int, val misses: Int,
    val skills: Int, val reason: StopReason)

internal object SimulationAgents {
    fun play(profile: AgentProfile, seed: Int, boardDp: Float = 360f, density: Float = 1.6875f,
             scoreLimit: Int = 150, tickLimit: Int = 100_000, attemptLimit: Int = 1_000): SimulationResult {
        require(scoreLimit in 1..1000 && tickLimit in 1..1_000_000 && attemptLimit in 1..10_000)
        val engine = SimulationEngine(boardDp, density, seed)
        val rng = Random(seed xor 0x1f78a31)
        var ticks = 0; var attempts = 0; var misses = 0; var skills = 0
        var target: Float? = null
        while (!engine.state.gameOver && engine.state.score < scoreLimit && ticks < tickLimit && attempts < attemptLimit) {
            val s = engine.state
            if (s.choices.isNotEmpty()) {
                val preferred = listOfNotNull(
                    SkillType.RESTORE_WIDTH.takeIf { s.topWidth < s.originalWidth * .85f },
                    SkillType.EXTRA_LIFE.takeIf { s.lives < 3 },
                    SkillType.WIDTH_INSURANCE, SkillType.SHIELD, SkillType.SLOW_TIME,
                    SkillType.RESTORE_WIDTH, SkillType.EXTRA_LIFE, SkillType.XP_BOOST)
                check(engine.chooseSkill(preferred.first { it in s.choices }))
                skills++; target = null; continue
            }
            // Observe logical geometry. Select once per attempt; no score injection.
            val t = target ?: (if (rng.nextInt(100) < profile.mistakePercent) {
                rng.nextFloat() * s.maxX
            } else {
                s.previousLeft + (rng.nextFloat() * 2f - 1f) * profile.noiseDp * density
            }).coerceIn(0f, s.maxX).also { target = it }
            val next = advanceMovingBlockX(s.movingX, s.step, s.direction, s.maxX)
            // Only place near the chosen position; at the left boundary the direction may
            // initially be negative after a hit, so don't treat every moving-away frame as a hit.
            val near = abs(s.movingX - t) <= s.step / 2f ||
                (abs(s.movingX - t) <= s.step && abs(next - t) >= abs(s.movingX - t))
            if (near) {
                when (engine.place()) {
                    Placement.HIT -> Unit
                    Placement.MISS -> misses++
                    Placement.BLOCKED -> error("Agent attempted blocked placement")
                }
                attempts++; target = null
            } else {
                check(engine.tick()); ticks++
            }
        }
        val reason = when {
            engine.state.gameOver -> StopReason.LOST
            engine.state.score >= scoreLimit -> StopReason.SCORE_LIMIT
            ticks >= tickLimit -> StopReason.TICK_LIMIT
            else -> StopReason.ATTEMPT_LIMIT
        }
        return SimulationResult(engine.state.score, ticks, attempts, misses, skills, reason)
    }
}
