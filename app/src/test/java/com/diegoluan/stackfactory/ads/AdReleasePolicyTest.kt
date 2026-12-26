package com.diegoluan.stackfactory.ads

import org.junit.Assert.assertEquals
import org.junit.Test

class AdReleasePolicyTest {
    @Test fun debugNeverUsesProductionUnits() {
        val demo = AdReleasePolicy.Mode.DEMO
        val off = AdReleasePolicy.Mode.OFF
        val prod = AdReleasePolicy.Mode.PRODUCTION
        for (approved in listOf(false, true)) {
            assertEquals(demo, AdReleasePolicy.mode(true, true, approved, false))
            assertEquals(off, AdReleasePolicy.mode(true, false, approved, true))
            for (requested in listOf(false, true)) {
                for (adult in listOf(false, true)) {
                    assertEquals(if (approved && adult) prod else off, AdReleasePolicy.mode(false, requested, approved, adult))
                }
            }
        }
        for (format in AdConfig.Format.entries) {
            org.junit.Assert.assertNull(AdConfig.unit(off, format))
            org.junit.Assert.assertTrue(AdConfig.unit(demo, format)!!.startsWith("ca-app-pub-3940256099942544/"))
            org.junit.Assert.assertFalse(AdConfig.unit(prod, format)!!.startsWith("ca-app-pub-3940256099942544/"))
        }
    }

    @Test fun advertisingIdRequiresProductionAdultAndBothConsentChecks() {
        for (mode in AdReleasePolicy.Mode.entries) {
            for (adult in listOf(false, true)) {
                for (consent in listOf(false, true)) {
                    for (sdk in listOf(false, true)) {
                        assertEquals(mode == AdReleasePolicy.Mode.PRODUCTION && adult && consent && sdk,
                            AdReleasePolicy.advertisingIdAllowed(mode, adult, consent, sdk))
                    }
                }
            }
        }
    }

    @Test fun everyConditionMustBeTrue() {
        for (approved in listOf(false, true)) {
            for (consent in listOf(false, true)) {
                for (sdk in listOf(false, true)) {
                    assertEquals(approved && consent && sdk,
                        AdReleasePolicy.canLoad(approved, consent, sdk))
                }
            }
        }
    }
}
