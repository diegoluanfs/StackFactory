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
    @Test fun activeExitConfirmationRestoresPreviousPauseState() {
        val active = ExitConfirmation.request(finished = false, paused = false, leaving = false)
        val paused = ExitConfirmation.request(finished = false, paused = true, leaving = false)
        assertTrue(active.visible)
        assertFalse(active.restorePaused)
        assertTrue(paused.visible)
        assertTrue(paused.restorePaused)
        assertFalse(GameInteractionPolicy.canPlay(false, true, false, false))
    }

    @Test fun finishedOrLeavingCannotRequestAnotherConfirmation() {
        for (paused in listOf(false, true)) {
            assertEquals(ExitConfirmation.CLOSED, ExitConfirmation.request(true, paused, false))
            assertEquals(ExitConfirmation.CLOSED, ExitConfirmation.request(false, paused, true))
        }
    }

    @Test fun tagsAreUniqueAndStable() {
        val tags = listOf(GameUiTags.PAUSE, GameUiTags.HUD_RESUME, GameUiTags.RESUME, GameUiTags.PAUSED_TITLE,
            GameUiTags.PAUSE_MENU, GameUiTags.RESTART, GameUiTags.BOARD,
            GameUiTags.HUD_MENU, GameUiTags.SKILL_MENU, GameUiTags.EXIT_TITLE, GameUiTags.EXIT_CANCEL, GameUiTags.EXIT_CONFIRM)
        assertEquals(12, tags.toSet().size)
        assertTrue(tags.all { it.matches(Regex("sf_game_[a-z_]+")) })
    }
}
