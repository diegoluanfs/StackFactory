package com.diegoluan.stackfactory

/** Pure state machine for the offline UI test. Does not change game state. */
internal object QualityPausePolicy {
    enum class Screen { PLAYING, PAUSED, FINISHED, SKILL, MENU, UNKNOWN }
    enum class Phase { IDLE, AWAIT_PAUSED, AWAIT_BOARD }
    enum class Action { WAIT, REQUEST, RESUME, CONFIRM, RETRY_FINISHED_BEFORE_ACK, RETRY_SKILL_BEFORE_ACK, INTERRUPTED, UNEXPECTED_MENU }

    // Keep this evidence policy in sync with tools/qualitylab/validate.py.
    // A verified modal before acknowledgement is an interruption, NOT a success.
    const val MAX_CONSECUTIVE_INTERRUPTED = 3
    const val INPUT_QUIET_MS = 1_500L
    const val OBSERVATION_GAP_MS = 350L

    fun minimumCompleted(seconds: Int): Int =
        if (seconds < 120) 1 else maxOf(2, seconds / 120 - 1)

    fun maximumInterrupted(completed: Int): Int = maxOf(3, completed / 2)

    class Coverage {
        var completed = 0
            private set
        var interrupted = 0
            private set
        var consecutiveInterrupted = 0
            private set
        private var consecutiveLimitExceeded = false

        fun recordCompleted() {
            completed++
            consecutiveInterrupted = 0
        }

        // Count and log even the fourth consecutive interruption before failing.
        fun recordInterruption(): Boolean {
            interrupted++
            consecutiveInterrupted++
            if (consecutiveInterrupted > MAX_CONSECUTIVE_INTERRUPTED) consecutiveLimitExceeded = true
            return !consecutiveLimitExceeded
        }

        fun sufficient(seconds: Int): Boolean =
            completed >= minimumCompleted(seconds) &&
                interrupted <= maximumInterrupted(completed) &&
                !consecutiveLimitExceeded
    }

    fun classify(menu: Boolean, finished: Boolean, skill: Boolean, paused: Boolean, board: Boolean): Screen {
        if (menu) return Screen.MENU
        if (listOf(finished, skill, paused).count { it } > 1) return Screen.UNKNOWN
        return when {
            finished -> Screen.FINISHED
            skill -> Screen.SKILL
            paused -> Screen.PAUSED
            board -> Screen.PLAYING
            else -> Screen.UNKNOWN
        }
    }

    // Secure two complete round trips early in the short regression, without
    // repeatedly pausing after the coverage target has been satisfied.
    fun pauseDue(elapsed: Long, seconds: Int, completed: Int, scheduled: Boolean, pendingSkill: Boolean): Boolean =
        !pendingSkill && scheduled && elapsed < seconds * 1000L - 15_000L &&
            (seconds > 120 || completed < (if (seconds >= 120) 2 else 1))

    fun nextDelay(completed: Int): Long = if (completed < 2) 20_000L else 60_000L

    fun decide(phase: Phase, screen: Screen, due: Boolean, pauseControl: Boolean): Action {
        if (screen == Screen.MENU) return Action.UNEXPECTED_MENU
        return when (phase) {
            Phase.IDLE -> if (screen == Screen.PLAYING && due && pauseControl) Action.REQUEST else Action.WAIT
            Phase.AWAIT_PAUSED -> when (screen) {
                Screen.PAUSED -> Action.RESUME
                Screen.FINISHED -> Action.RETRY_FINISHED_BEFORE_ACK
                Screen.SKILL -> Action.RETRY_SKILL_BEFORE_ACK
                else -> Action.WAIT
            }
            Phase.AWAIT_BOARD -> when (screen) {
                Screen.PLAYING -> Action.CONFIRM
                Screen.FINISHED, Screen.SKILL -> Action.INTERRUPTED
                else -> Action.WAIT
            }
        }
    }
}
