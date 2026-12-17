package com.diegoluan.lumis

/** Local preflight only. The server must independently verify and grant each entitlement. */
internal data class PurchaseProof(
    val products: List<String>,
    val token: String,
    val purchased: Boolean,
    val accountId: String?,
    val quantity: Int
)

internal object PurchasePolicy {
    fun catalog(rows: Any?): Map<String, String> {
        if (rows == null) return emptyMap()
        require(rows is List<*>) { "Invalid product catalog" }
        val result = linkedMapOf<String, String>()
        for (entry in rows) {
            require(entry is Map<*, *>) { "Invalid product catalog entry" }
            val sku = entry["sku"] as? String ?: error("Missing product identifier")
            val item = entry["item"] as? String ?: error("Missing entitlement identifier")
            require(sku.isNotBlank() && item.isNotBlank() && sku == sku.trim() && item == item.trim())
            require(sku !in result && item !in result.values) { "Ambiguous product catalog" }
            result[sku] = item
        }
        return result
    }

    fun eligible(proof: PurchaseProof, expectedAccount: String, allowedSkus: Set<String>): Boolean =
        expectedAccount.isNotBlank() && proof.accountId == expectedAccount &&
            proof.purchased && proof.quantity == 1 && proof.token.isNotBlank() &&
            proof.products.size == 1 && proof.products.single() in allowedSkus

    /** Collapse identical callbacks; reject conflicting records for the same token. */
    fun restorable(proofs: List<PurchaseProof>, expectedAccount: String, allowedSkus: Set<String>): List<PurchaseProof> =
        proofs.groupBy { it.token }.values.mapNotNull { group ->
            group.distinct().singleOrNull()?.takeIf { eligible(it, expectedAccount, allowedSkus) }
        }
}
