package com.diegoluan.stackfactory.game

/** Keeps input and the reference movement loop gated by the same modal state. */
internal object GameInteractionPolicy {
    fun canPlay(finished: Boolean, paused: Boolean, skill: Boolean, leaving: Boolean): Boolean =
        !finished && !paused && !skill && !leaving

    fun canTogglePause(finished: Boolean, skill: Boolean, leaving: Boolean): Boolean =
        !finished && !skill && !leaving
}

/** Dialog origin is kept separately from the paused engine state. */
internal enum class ExitConfirmation {
    CLOSED, FROM_PLAYING, FROM_PAUSE;

    val visible: Boolean get() = this != CLOSED
    val restorePaused: Boolean get() = this == FROM_PAUSE

    companion object {
        fun request(finished: Boolean, paused: Boolean, leaving: Boolean): ExitConfirmation = when {
            finished || leaving -> CLOSED
            paused -> FROM_PAUSE
            else -> FROM_PLAYING
        }
    }
}

/** Stable accessibility IDs; no account data or debug-only state mutations. */
internal object GameUiTags {
    const val PAUSE = "sf_game_pause"
    const val HUD_RESUME = "sf_game_hud_resume"
    const val RESUME = "sf_game_resume"
    const val PAUSED_TITLE = "sf_game_paused_title"
    const val PAUSE_MENU = "sf_game_pause_menu"
    const val HUD_MENU = "sf_game_hud_menu"
    const val SKILL_MENU = "sf_game_skill_menu"
    const val EXIT_TITLE = "sf_game_exit_title"
    const val EXIT_CANCEL = "sf_game_exit_cancel"
    const val EXIT_CONFIRM = "sf_game_exit_confirm"
    const val FINISHED_TITLE = "sf_game_finished_title"
    const val FINISHED_MENU = "sf_game_finished_menu"
    const val FINISHED_RETRY = "sf_game_finished_retry"
    const val RESTART = "sf_game_restart"
    const val BOARD = "sf_game_board"
    const val SCORE = "sf_game_score"
}
