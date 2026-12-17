package com.diegoluan.lumis

import android.app.Activity
import com.android.billingclient.api.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** Permanent, non-consumable global cosmetics only. Play presents the actual price. */
class LumisBilling(private val activity: Activity, private val account: LumisClient) {
    private fun checkOk(r: BillingResult) { check(r.responseCode == BillingClient.BillingResponseCode.OK) { "Play Billing unavailable" } }
    private suspend fun connect(client: BillingClient) = withTimeout(20_000) {
        suspendCancellableCoroutine<Unit> { c ->
            client.startConnection(object: BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) { if(c.isActive) { if(result.responseCode==BillingClient.BillingResponseCode.OK)c.resume(Unit) else c.resumeWithException(IllegalStateException("Billing unavailable")) } }
                override fun onBillingServiceDisconnected() { if(c.isActive)c.resumeWithException(IllegalStateException("Billing disconnected")) }
            })
        }
    }
    private fun create(listener: PurchasesUpdatedListener) = BillingClient.newBuilder(activity)
        .setListener(listener).enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build()).build()
    private fun allowed(view: Map<String, Any?>): Map<String, String> = PurchasePolicy.catalog(view["products"])

    private fun Purchase.proof() = PurchaseProof(
        products.toList(), purchaseToken, purchaseState == Purchase.PurchaseState.PURCHASED,
        accountIdentifiers?.obfuscatedAccountId, quantity
    )

    private suspend fun <T> exclusive(block: suspend () -> T): T {
        check(BillingReleasePolicy.approved(activity)) { "Purchases unavailable" }
        check(operationLock.tryLock()) { "Purchase operation already running" }
        try { return block() } finally { operationLock.unlock() }
    }

    private companion object {
        val operationLock = Mutex()
    }

    suspend fun buy(sku: String): Map<String,Any?> = exclusive {
        val uid=requireNotNull(account.uid)
        val owner=account.obfuscatedAccountId(uid)
        val view=account.join(uid); val item=requireNotNull(allowed(view)[sku]) { "Product not available" }
        check(item !in (view["items"] as? List<*>).orEmpty()) { "Already owned" }
        val callback=CompletableDeferred<Pair<BillingResult,List<Purchase>?>>()
        val client=create(PurchasesUpdatedListener { r,p -> callback.complete(r to p) })
        try {
            connect(client)
            val product=QueryProductDetailsParams.Product.newBuilder().setProductId(sku).setProductType(BillingClient.ProductType.INAPP).build()
            val detail=withTimeout(20_000) { suspendCancellableCoroutine<ProductDetails> { c ->
                client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()) { r,products ->
                    if(c.isActive) { val p=products.productDetailsList.singleOrNull(); if(r.responseCode==BillingClient.BillingResponseCode.OK&&p!=null)c.resume(p) else c.resumeWithException(IllegalStateException("Product unavailable")) }
                }
            } }
            // Only single permanent purchase offers are supported. Do not choose a rental or offer silently.
            check(detail.productId == sku && detail.productType == BillingClient.ProductType.INAPP)
            val offer=requireNotNull(detail.oneTimePurchaseOfferDetailsList?.singleOrNull()) { "Configure one purchase offer" }
            check(offer.rentalDetails == null) { "Rental offers are not supported" }
            check(account.uid==uid)
            val offerToken = requireNotNull(offer.offerToken?.takeIf { it.isNotBlank() }) {
                "Purchase offer token unavailable"
            }
            val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(detail).setOfferToken(offerToken).build()
            checkOk(client.launchBillingFlow(activity,BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(productParams)).setObfuscatedAccountId(owner).build()))
            val (r,purchases)=withTimeout(300_000){callback.await()};checkOk(r)
            check(account.uid==uid)
            val proof=requireNotNull(PurchasePolicy.restorable(purchases.orEmpty().map { it.proof() }, owner, setOf(sku)).singleOrNull()) {
                "Purchase pending or account/product mismatch; contact support if charged"
            }
            // No local grant, consume or acknowledgement. Backend owns verification and entitlement.
            account.verifyPurchase(sku,proof.token,uid)
        } finally {client.endConnection()}
    }
    suspend fun restore(): Map<String,Any?> = exclusive {
        val uid=requireNotNull(account.uid)
        val owner=account.obfuscatedAccountId(uid)
        var view=account.join(uid);val products=allowed(view)
        if(products.isEmpty())return@exclusive view
        val client=create(PurchasesUpdatedListener { _,_ -> })
        try {
            connect(client)
            val purchases=withTimeout(20_000){suspendCancellableCoroutine<List<Purchase>>{c->
                client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()){r,p->
                    if(c.isActive){if(r.responseCode==BillingClient.BillingResponseCode.OK)c.resume(p) else c.resumeWithException(IllegalStateException("Restore unavailable"))}
                }
            }}
            for(proof in PurchasePolicy.restorable(purchases.map { it.proof() }, owner, products.keys)){
                check(account.uid==uid)
                view=account.verifyPurchase(proof.products.single(),proof.token,uid)
            }
            check(account.uid==uid)
            view
        }finally{client.endConnection()}
    }
}
