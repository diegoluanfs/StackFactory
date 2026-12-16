package com.diegoluan.lumis

import android.app.Activity
import com.android.billingclient.api.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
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
    private fun allowed(view: Map<String,Any?>): Map<String,String> = (view["products"] as? List<*>)?.mapNotNull {
        val row=it as? Map<*,*> ?: return@mapNotNull null
        val sku=row["sku"] as? String ?: return@mapNotNull null
        val item=row["item"] as? String ?: return@mapNotNull null
        sku to item
    }?.toMap().orEmpty()
    suspend fun buy(sku: String): Map<String,Any?> {
        val uid=requireNotNull(account.uid)
        val view=account.join(); val item=requireNotNull(allowed(view)[sku]) { "Product not available" }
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
            val offer=requireNotNull(detail.oneTimePurchaseOfferDetailsList?.singleOrNull()) { "Configure one purchase offer" }
            check(account.uid==uid)
            val offerToken = requireNotNull(offer.offerToken?.takeIf { it.isNotBlank() }) {
                "Purchase offer token unavailable"
            }
            val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(detail).setOfferToken(offerToken).build()
            checkOk(client.launchBillingFlow(activity,BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(productParams)).setObfuscatedAccountId(account.obfuscatedAccountId()).build()))
            val (r,purchases)=withTimeout(300_000){callback.await()};checkOk(r)
            check(account.uid==uid)
            val purchase=requireNotNull(purchases?.singleOrNull { sku in it.products }) { "No matching purchase" }
            check(purchase.purchaseState==Purchase.PurchaseState.PURCHASED) { "Purchase pending; restore later" }
            return account.verifyPurchase(sku,purchase.purchaseToken)
        } finally {client.endConnection()}
    }
    suspend fun restore(): Map<String,Any?> {
        val uid=requireNotNull(account.uid);var view=account.join();val products=allowed(view)
        if(products.isEmpty())return view
        val client=create(PurchasesUpdatedListener { _,_ -> })
        try {
            connect(client)
            val purchases=withTimeout(20_000){suspendCancellableCoroutine<List<Purchase>>{c->
                client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()){r,p->
                    if(c.isActive){if(r.responseCode==BillingClient.BillingResponseCode.OK)c.resume(p) else c.resumeWithException(IllegalStateException("Restore unavailable"))}
                }
            }}
            for(p in purchases){
                check(account.uid==uid)
                if(p.purchaseState!=Purchase.PurchaseState.PURCHASED||p.accountIdentifiers?.obfuscatedAccountId!=account.obfuscatedAccountId())continue
                for(sku in p.products.filter{it in products})view=account.verifyPurchase(sku,p.purchaseToken)
            }
            return view
        }finally{client.endConnection()}
    }
}
