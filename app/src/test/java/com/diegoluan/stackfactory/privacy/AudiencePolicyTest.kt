package com.diegoluan.stackfactory.privacy

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class AudiencePolicyTest {
    private val today = LocalDate.of(2026, 12, 18)
    @Test fun boundaryDatesDoNotGrantEarlyAdultTreatment() {
        assertEquals(AudienceBand.ADULT, AudiencePolicy.classify("18", "12", "2008", today))
        assertEquals(AudienceBand.TEEN, AudiencePolicy.classify("19", "12", "2008", today))
        assertEquals(AudienceBand.TEEN, AudiencePolicy.classify("18", "12", "2013", today))
        assertEquals(AudienceBand.CHILD, AudiencePolicy.classify("19", "12", "2013", today))
    }
    @Test fun invalidOrFutureBirthDatesAreRejected() {
        assertNull(AudiencePolicy.classify("", "", "", today))
        assertNull(AudiencePolicy.classify("30", "2", "2000", today))
        assertNull(AudiencePolicy.classify("19", "12", "2026", today))
        assertNull(AudiencePolicy.classify("1", "1", "1800", today))
    }
    @Test fun optionalRemoteServicesAreAdultOnly() {
        for (band in AudienceBand.entries) {
            assertEquals(band == AudienceBand.ADULT, AudiencePolicy.optionalRemoteAllowed(band))
        }
    }
}
