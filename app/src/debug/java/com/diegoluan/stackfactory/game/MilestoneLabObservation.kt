package com.diegoluan.stackfactory.game

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect

/** Main-thread only. Never changes physics, score, reward, clock or persistence. */
internal object MilestoneLabObservation {
    var enabled = false
    private var reader: (() -> MilestoneFrame)? = null
    fun read(): MilestoneFrame? = if (enabled) reader?.invoke() else null

    @Composable
    fun Observe(frame: () -> MilestoneFrame) {
        SideEffect { reader = frame }
        DisposableEffect(Unit) { onDispose { reader = null } }
    }
}
