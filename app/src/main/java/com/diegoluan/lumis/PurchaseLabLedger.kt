package com.diegoluan.lumis

/** Disposable, in-memory fake server for regression only. Never connected to real entitlements. */
internal class PurchaseLabLedger(private val catalog: Map<String, String>) {
    private val redeemed = mutableMapOf<String, PurchaseProof>()
    private val itemsByOwner = mutableMapOf<String, MutableSet<String>>()

    enum class Outcome { GRANTED, ALREADY_GRANTED, REJECTED }

    fun owned(owner: String): Set<String> = itemsByOwner[owner]?.toSet().orEmpty()

    fun apply(proof: PurchaseProof, owner: String): Outcome {
        if (!PurchasePolicy.eligible(proof, owner, catalog.keys)) return Outcome.REJECTED
        redeemed[proof.token]?.let {
            return if (it == proof) Outcome.ALREADY_GRANTED else Outcome.REJECTED
        }
        val item = catalog.getValue(proof.products.single())
        val items = itemsByOwner.getOrPut(owner) { mutableSetOf() }
        if (!items.add(item)) return Outcome.REJECTED
        redeemed[proof.token] = proof
        return Outcome.GRANTED
    }

    fun restore(proofs: List<PurchaseProof>, owner: String): List<Outcome> =
        PurchasePolicy.restorable(proofs, owner, catalog.keys).map { apply(it, owner) }
}
