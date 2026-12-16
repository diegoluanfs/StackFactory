package com.diegoluan.stackfactory.game.simulation

import com.diegoluan.stackfactory.game.advanceMovingBlockX
import com.diegoluan.stackfactory.game.movingBlockDirectionAt
import com.diegoluan.stackfactory.game.skills.SkillType
import kotlin.random.Random

/** Headless experimental engine. No Android, persistence, ads, rewards or global state. */
internal data class SimulationState(
    val boardWidth: Float, val originalWidth: Float, val density: Float,
    val topX: Float = 0f, val topWidth: Float = originalWidth,
    val movingX: Float = 0f, val direction: Float = 1f,
    val score: Int = 0, val lives: Int = 3, val shield: Int = 0,
    val xp: Int = 0, val level: Int = 1, val xpBonus: Int = 0,
    val slowBlocks: Int = 0, val insurance: Int = 0,
    val choices: List<SkillType> = emptyList()
) {
    val gameOver get() = lives <= 0
    val maxX get() = (boardWidth - topWidth).coerceAtLeast(0f)
    val previousLeft get() = boardWidth / 2f + topX - topWidth / 2f
    val previousRight get() = boardWidth / 2f + topX + topWidth / 2f
    val step get() = (2.2f + score.coerceAtMost(60) * 0.06f) * density * (if (slowBlocks > 0) 0.60f else 1f)
    val xpGoal get() = 80 + (level - 1) * 35
}

internal enum class Placement { BLOCKED, HIT, MISS }

/** Mirrors GameScreen placement, skills and the discrete 16ms movement step.
 * Card draws are seeded (same six cards, not the same random sequence as UI).
 * Manual pause, camera, revive ads and side effects are deliberately excluded.
 */
internal class SimulationEngine(boardDp: Float, density: Float, seed: Int) {
    init {
        require(boardDp.isFinite() && boardDp in 180f..2048f)
        require(density.isFinite() && density in 0.5f..5f)
    }
    private val random = Random(seed)
    var state = SimulationState(boardDp * density, 180f * density, density)
        private set
    fun tick(): Boolean {
        val s = state
        if (s.gameOver || s.choices.isNotEmpty()) return false
        val x = advanceMovingBlockX(s.movingX.coerceIn(0f, s.maxX), s.step, s.direction, s.maxX)
        state = s.copy(movingX = x, direction = movingBlockDirectionAt(x, s.maxX, s.direction))
        return true
    }
    fun place(): Placement {
        val s = state
        if (s.gameOver || s.choices.isNotEmpty()) return Placement.BLOCKED
        val left = maxOf(s.movingX, s.previousLeft)
        val right = minOf(s.movingX + s.topWidth, s.previousRight)
        val overlap = right - left
        if (overlap <= 0f) {
            val lives = s.lives - if (s.shield > 0) 0 else 1
            state = s.copy(lives = lives, shield = (s.shield - 1).coerceAtLeast(0),
                movingX = if (lives > 0) 0f else s.movingX, direction = if (lives > 0) 1f else s.direction)
            return Placement.MISS
        }
        val insured = s.insurance > 0 && overlap < s.topWidth * 0.70f
        val width = if (insured) s.topWidth.coerceAtMost(s.originalWidth) else overlap
        val xp = s.xp + 10 + s.xpBonus + if (overlap >= s.topWidth * 0.97f) 5 else 0
        val levelUp = xp >= s.xpGoal
        state = s.copy(topX = (left + right) / 2f - s.boardWidth / 2f, topWidth = width,
            movingX = 0f, direction = -s.direction, score = s.score + 1,
            slowBlocks = (s.slowBlocks - 1).coerceAtLeast(0), insurance = s.insurance - if (insured) 1 else 0,
            xp = if (levelUp) xp - s.xpGoal else xp, level = s.level + if (levelUp) 1 else 0,
            choices = if (levelUp) SkillType.entries.shuffled(random).take(3) else emptyList())
        return Placement.HIT
    }
    fun chooseSkill(skill: SkillType): Boolean {
        val s = state
        if (s.gameOver || skill !in s.choices) return false
        state = when (skill) {
            SkillType.RESTORE_WIDTH -> s.copy(topWidth = s.originalWidth, movingX = s.movingX.coerceIn(0f, s.boardWidth - s.originalWidth))
            SkillType.EXTRA_LIFE -> s.copy(lives = (s.lives + 1).coerceAtMost(5))
            SkillType.SHIELD -> s.copy(shield = s.shield + 1)
            SkillType.SLOW_TIME -> s.copy(slowBlocks = s.slowBlocks + 5)
            SkillType.XP_BOOST -> s.copy(xpBonus = s.xpBonus + 3)
            SkillType.WIDTH_INSURANCE -> s.copy(insurance = s.insurance + 1)
        }.copy(choices = emptyList())
        return true
    }
}
