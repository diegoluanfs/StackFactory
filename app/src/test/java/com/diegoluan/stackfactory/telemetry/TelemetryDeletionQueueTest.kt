package com.diegoluan.stackfactory.telemetry

import org.junit.Assert.*
import org.junit.Test

class TelemetryDeletionQueueTest {
    @Test fun offlineOptOutDoesNotCreateRemoteOwner() {
        assertEquals(TelemetryDeletionQueue(), TelemetryDeletionQueue().request(null))
    }
    @Test fun knownLegacyOwnerIsPreserved() {
        assertTrue(TelemetryDeletionQueue().migrate(true, "old").pending("old"))
    }
    @Test fun unknownLegacyOwnerIsNotAssignedToNextAccount() {
        val queue = TelemetryDeletionQueue().migrate(true, null)
        assertTrue(queue.unresolvedLegacy)
        assertFalse(queue.pending("new"))
        assertTrue(queue.owners.isEmpty())
    }
    @Test fun completingOneRequestCannotClearAnother() {
        val queue = TelemetryDeletionQueue().request("a").request("b").complete("a")
        assertFalse(queue.pending("a"))
        assertTrue(queue.pending("b"))
    }
    @Test fun duplicateRequestsAreIdempotent() {
        assertEquals(setOf("a"), TelemetryDeletionQueue().request("a").request("a").owners)
    }
}
