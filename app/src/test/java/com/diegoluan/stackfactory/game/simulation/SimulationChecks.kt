package com.diegoluan.stackfactory.game.simulation

import com.diegoluan.stackfactory.game.skills.SkillType
import kotlin.math.abs

/** Shared by the Gradle JUnit suite and standalone Kotlin verification. */
internal object SimulationChecks {
    fun boundaries() {
        val engine = SimulationEngine(360f, 1f, 42)
        repeat(1000) {
            val s = engine.state
            check(engine.tick())
            val expected = (s.movingX + s.step * s.direction).coerceIn(0f, s.maxX)
            check(engine.state.movingX == expected)
            check(engine.state.direction == when { expected >= s.maxX -> -1f; expected <= 0f -> 1f; else -> s.direction })
        }
        val compact = SimulationEngine(180f, 1f, 1)
        repeat(10) { check(compact.tick()); check(compact.state.movingX == 0f && compact.state.direction == -1f) }
        check(runCatching { SimulationEngine(179f, 1f, 0) }.isFailure)
        check(runCatching { SimulationEngine(Float.NaN, 1f, 0) }.isFailure)
    }
    fun missesAndTerminal() {
        val engine = SimulationEngine(720f, 1f, 42)
        repeat(3) { i ->
            check(engine.place() == Placement.MISS)
            check(engine.state.lives == 2-i && engine.state.score == 0)
        }
        val end = engine.state
        check(end.gameOver && !engine.tick() && engine.place() == Placement.BLOCKED)
        check(!engine.chooseSkill(SkillType.SHIELD) && engine.state == end)
    }
    fun collisionAndXp() {
        var checks = 0
        for (board in listOf(180f, 240f, 328f, 360f, 720f)) for (density in listOf(1f, 1.6875f, 3f)) {
            for (ticks in 0..160) {
                val engine = SimulationEngine(board, density, ticks)
                repeat(ticks) { engine.tick() }
                val before = engine.state
                // Independent interval intersection in absolute coordinates.
                val low = maxOf(before.movingX, before.boardWidth / 2 + before.topX - before.topWidth / 2)
                val high = minOf(before.movingX + before.topWidth, before.boardWidth / 2 + before.topX + before.topWidth / 2)
                val width = high - low
                val outcome = engine.place(); val after = engine.state
                if (width > 0) {
                    check(outcome == Placement.HIT && after.score == 1 && after.lives == 3)
                    check(abs(after.topWidth - width) < .0001f)
                    check(abs(after.topX - ((low + high) / 2 - before.boardWidth / 2)) < .0001f)
                    check(after.xp == if (width >= before.topWidth * .97f) 15 else 10)
                    check(after.movingX == 0f && after.direction == -before.direction)
                } else check(outcome == Placement.MISS && after.score == 0 && after.lives == 2)
                checks++
            }
        }
        println("SF_CHECK collision_cases=$checks")
    }
    fun skills() {
        val observed = mutableSetOf<SkillType>()
        // A board exactly the initial block width allows deterministic perfect hits.
        for (seed in 0..63) {
            val e = SimulationEngine(180f, 1f, seed)
            repeat(6) { check(e.place() == Placement.HIT) }
            val before = e.state
            check(before.level == 2 && before.xp == 10 && before.choices.size == 3 && before.choices.distinct().size == 3)
            check(!e.tick() && e.place() == Placement.BLOCKED && e.state == before)
            val skill = before.choices.first()
            val invalid = SkillType.entries.first { it !in before.choices }
            check(!e.chooseSkill(invalid) && e.state == before)
            check(e.chooseSkill(skill) && !e.chooseSkill(skill))
            val after = e.state
            check(after.choices.isEmpty())
            when(skill) {
                SkillType.RESTORE_WIDTH -> check(after.topWidth == after.originalWidth)
                SkillType.EXTRA_LIFE -> check(after.lives == 4)
                SkillType.SHIELD -> check(after.shield == 1)
                SkillType.SLOW_TIME -> { check(after.slowBlocks == 5 && abs(after.step - before.step * .60f) < .0001f); e.place(); check(e.state.slowBlocks == 4) }
                SkillType.XP_BOOST -> { check(after.xpBonus == 3); e.place(); check(e.state.xp == after.xp + 18) }
                SkillType.WIDTH_INSURANCE -> check(after.insurance == 1)
            }
            observed += skill
        }
        check(observed == SkillType.entries.toSet())
    }
    fun capsAndReplay() {
        for (p in AgentProfile.entries) for (seed in 0..11) {
            val a = SimulationAgents.play(p, seed, scoreLimit=60)
            check(a == SimulationAgents.play(p, seed, scoreLimit=60))
            check(a.score in 0..60 && a.attempts == a.score + a.misses && a.ticks <= 100_000)
            check(a.reason != StopReason.TICK_LIMIT && a.reason != StopReason.ATTEMPT_LIMIT)
        }
        check(SimulationAgents.play(AgentProfile.REFERENCE, 0, scoreLimit=1).reason == StopReason.SCORE_LIMIT)
        check(SimulationAgents.play(AgentProfile.REFERENCE, 0, tickLimit=1).reason == StopReason.TICK_LIMIT)
        check(SimulationAgents.play(AgentProfile.REFERENCE, 0, attemptLimit=1).reason == StopReason.ATTEMPT_LIMIT)
    }
    fun benchmark() {
        // Fixed seed suite and device geometry; no elapsed-time performance claims.
        for (p in AgentProfile.entries) for (seed in 0..127) {
            val r = SimulationAgents.play(p, seed)
            check(r.reason == StopReason.LOST || r.reason == StopReason.SCORE_LIMIT)
            println("SF_AI_V1,${p.name},$seed,${r.score},${r.ticks},${r.attempts},${r.misses},${r.skills},${r.reason.name}")
        }
    }
}
