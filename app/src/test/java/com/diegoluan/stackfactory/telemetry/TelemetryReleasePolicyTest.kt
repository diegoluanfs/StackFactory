package com.diegoluan.stackfactory.telemetry

import org.junit.Assert.*
import org.junit.Test

class TelemetryReleasePolicyTest {
    @Test fun heldReleaseRejectsEvenPreviouslyGrantedConsent() {
        assertFalse(TelemetryReleasePolicy.canCollect(false, false))
        assertFalse(TelemetryReleasePolicy.canCollect(false, true))
    }
    @Test fun reviewedReleaseStillRequiresOptIn() {
        assertFalse(TelemetryReleasePolicy.canCollect(true, false))
        assertTrue(TelemetryReleasePolicy.canCollect(true, true))
    }
}
