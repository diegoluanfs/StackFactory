package com.diegoluan.stackfactory.integration

import org.junit.Assert.assertEquals
import org.junit.Test

class DebugIntegrationModeTest {
    @Test fun onlyExplicitDebugOptInIsAccepted() {
        for (debug in listOf(false, true)) for (requested in listOf(false, true)) {
            assertEquals(debug && requested, DebugIntegrationMode.allowed(debug, requested))
        }
    }
}
