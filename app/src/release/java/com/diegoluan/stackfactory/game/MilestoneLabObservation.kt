package com.diegoluan.stackfactory.game

import androidx.compose.runtime.Composable

/** No observation or test controls in the release build. */
internal object MilestoneLabObservation {
    const val enabled = false
    @Suppress("UNUSED_PARAMETER")
    @Composable fun Observe(frame: () -> MilestoneFrame) = Unit
}
