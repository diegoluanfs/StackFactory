package com.diegoluan.stackfactory.game

import org.junit.Assert.*
import org.junit.Test

class GameInteractionPolicyTest {
    @Test fun allModalCombinationsBlockPlacementAndMovement() {
        for (mask in 0..15) {
            val finished = mask and 1 != 0
            val paused = mask and 2 != 0
            val skill = mask and 4 != 0
            val leaving = mask and 8 != 0
            assertEquals("mask=$mask", mask == 0, GameInteractionPolicy.canPlay(finished, paused, skill, leaving))
            assertEquals("mask=$mask", mask == 0 || mask == 2, GameInteractionPolicy.canTogglePause(finished, skill, leaving))
        }
    }
    @Test fun tagsAreUniqueAndStable() {
        val tags = listOf(GameUiTags.PAUSE, GameUiTags.HUD_RESUME, GameUiTags.RESUME, GameUiTags.PAUSED_TITLE,
            GameUiTags.PAUSE_MENU, GameUiTags.RESTART, GameUiTags.BOARD)
        assertEquals(7, tags.toSet().size)
        assertTrue(tags.all { it.matches(Regex("sf_game_[a-z_]+")) })
    }
}
