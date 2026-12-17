package com.diegoluan.stackfactory.ads

import org.junit.Assert.assertEquals
import org.junit.Test

class AdReleasePolicyTest {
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
