package com.diegoluan.stackfactory.game

/** Keeps input and the reference movement loop gated by the same modal state. */
internal object GameInteractionPolicy {
    fun canPlay(finished: Boolean, paused: Boolean, skill: Boolean, leaving: Boolean): Boolean =
        !finished && !paused && !skill && !leaving

    fun canTogglePause(finished: Boolean, skill: Boolean, leaving: Boolean): Boolean =
        !finished && !skill && !leaving
}

/** Stable accessibility IDs; no account data or debug-only state mutations. */
internal object GameUiTags {
    const val PAUSE = "sf_game_pause"
    const val HUD_RESUME = "sf_game_hud_resume"
    const val RESUME = "sf_game_resume"
    const val PAUSED_TITLE = "sf_game_paused_title"
    const val PAUSE_MENU = "sf_game_pause_menu"
    const val RESTART = "sf_game_restart"
    const val BOARD = "sf_game_board"
}
