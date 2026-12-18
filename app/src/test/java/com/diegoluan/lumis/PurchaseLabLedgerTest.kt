package com.diegoluan.lumis

import org.junit.Assert.*
import org.junit.Test

class PurchaseLabLedgerTest {
    private val owner = "a"
    private val proof = PurchaseProof(listOf("sku"), "token", true, owner, 1)
    private fun ledger() = PurchaseLabLedger(mapOf("sku" to "item"))

    @Test fun purchasesAndRestoresAreIdempotent() {
        val lab = ledger()
        assertEquals(PurchaseLabLedger.Outcome.GRANTED, lab.apply(proof, owner))
        assertEquals(PurchaseLabLedger.Outcome.ALREADY_GRANTED, lab.apply(proof, owner))
        assertEquals(listOf(PurchaseLabLedger.Outcome.ALREADY_GRANTED), lab.restore(listOf(proof, proof), owner))
        assertEquals(setOf("item"), lab.owned(owner))
    }

    @Test fun pendingAndWrongOwnerAreRejected() {
        val lab = ledger()
        assertEquals(PurchaseLabLedger.Outcome.REJECTED, lab.apply(proof.copy(purchased = false), owner))
        assertEquals(PurchaseLabLedger.Outcome.REJECTED, lab.apply(proof, "b"))
        assertTrue(lab.owned(owner).isEmpty())
        assertTrue(lab.owned("b").isEmpty())
    }

    @Test fun conflictsAndReplayedTokenCannotGrantToAnotherAccount() {
        val lab = ledger()
        assertTrue(lab.restore(listOf(proof, proof.copy(quantity = 2)), owner).isEmpty())
        assertEquals(PurchaseLabLedger.Outcome.GRANTED, lab.apply(proof, owner))
        assertEquals(PurchaseLabLedger.Outcome.REJECTED, lab.apply(proof.copy(accountId = "b"), "b"))
        assertTrue(lab.owned("b").isEmpty())
    }
}
