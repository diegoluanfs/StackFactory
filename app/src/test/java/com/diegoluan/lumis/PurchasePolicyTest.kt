package com.diegoluan.lumis

import org.junit.Assert.*
import org.junit.Test

class PurchasePolicyTest {
    private val valid = PurchaseProof(listOf("sku"), "token", true, "account", 1)
    private fun eligible(proof: PurchaseProof) = PurchasePolicy.eligible(proof, "account", setOf("sku"))

    @Test fun onlyPurchasedMatchingSingleQuantityIsEligible() {
        assertTrue(eligible(valid))
        assertFalse(eligible(valid.copy(purchased = false)))
        assertFalse(eligible(valid.copy(accountId = "another")))
        assertFalse(eligible(valid.copy(accountId = null)))
        assertFalse(eligible(valid.copy(quantity = 2)))
        assertFalse(eligible(valid.copy(products = listOf("other"))))
        assertFalse(eligible(valid.copy(products = listOf("sku", "other"))))
        assertFalse(eligible(valid.copy(products = emptyList())))
        assertFalse(eligible(valid.copy(token = "")))
        assertFalse(PurchasePolicy.eligible(valid, "", setOf("sku")))
    }

    @Test fun identicalCallbacksCollapseAndConflictingTokensAreRejected() {
        assertEquals(listOf(valid), PurchasePolicy.restorable(listOf(valid, valid), "account", setOf("sku")))
        assertTrue(PurchasePolicy.restorable(listOf(valid, valid.copy(accountId = "another")), "account", setOf("sku")).isEmpty())
        assertEquals(listOf(valid), PurchasePolicy.restorable(listOf(valid, valid.copy(token = "second", purchased = false)), "account", setOf("sku")))
    }

    @Test fun catalogRejectsAmbiguousOrMalformedProducts() {
        val row = mapOf("sku" to "sku", "item" to "cosmetic")
        assertEquals(mapOf("sku" to "cosmetic"), PurchasePolicy.catalog(listOf(row)))
        assertEquals(emptyMap<String, String>(), PurchasePolicy.catalog(null))
        assertTrue(runCatching { PurchasePolicy.catalog(listOf(row, row)) }.isFailure)
        assertTrue(runCatching { PurchasePolicy.catalog(listOf(row, mapOf("sku" to "other", "item" to "cosmetic"))) }.isFailure)
        assertTrue(runCatching { PurchasePolicy.catalog(listOf(mapOf("sku" to "sku"))) }.isFailure)
        assertTrue(runCatching { PurchasePolicy.catalog(listOf(mapOf("sku" to " ", "item" to "cosmetic"))) }.isFailure)
    }
}
