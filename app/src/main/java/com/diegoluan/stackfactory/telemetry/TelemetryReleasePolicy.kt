package com.diegoluan.stackfactory.telemetry

/** Optional collection requires both the reviewed release and a fresh user opt-in. */
internal object TelemetryReleasePolicy {
    fun canCollect(approved: Boolean, freshOptIn: Boolean): Boolean = approved && freshOptIn
}
