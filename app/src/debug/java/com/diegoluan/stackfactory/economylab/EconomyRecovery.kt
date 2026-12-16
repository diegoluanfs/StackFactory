package com.diegoluan.stackfactory.economylab
import java.io.IOException
internal enum class RecoveryStatus { NO_PENDING, CONFIRMED, CONFLICT_REQUIRES_CONFIRMATION, REJECTED }
internal data class RecoveryOutcome(val status: RecoveryStatus,val receipt: Receipt?,val view: WalletView?,val refreshRequired: Boolean)
/** Explicit foreground recovery after authentication. No automatic purchase, credit or worker. */
internal class EconomyRecovery(private val client: EconomyApiClient,private val tokens: EconomyTokenProvider,private val sync: EconomySnapshotSync) {
    private fun same(uid:String) { if(tokens.current()?.uid!=uid)throw IdentityChanged() }
    @Synchronized fun recover(expectedUid:String): RecoveryOutcome {
        snapshotUid(expectedUid);same(expectedUid)
        val pending=client.pending();same(expectedUid)
        if(pending==null)return RecoveryOutcome(RecoveryStatus.NO_PENDING,null,null,true)
        check(pending.uid==expectedUid)
        val receipt=checkNotNull(client.retry());same(expectedUid)
        val status=when(receipt.status){
            "PURCHASED","EQUIPPED","ALREADY_OWNED","ALREADY_EQUIPPED"->RecoveryStatus.CONFIRMED
            "PRICE_CHANGED","CATALOG_CHANGED","REVISION_CHANGED"->RecoveryStatus.CONFLICT_REQUIRES_CONFIRMATION
            else->RecoveryStatus.REJECTED
        }
        val view=try{sync.refresh()}catch(_:IOException){null}
        same(expectedUid)
        return RecoveryOutcome(status,receipt,view,view==null || view.stale)
    }
}
