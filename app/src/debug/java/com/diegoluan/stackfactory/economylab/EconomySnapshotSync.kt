package com.diegoluan.stackfactory.economylab

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.Collections

internal enum class SnapshotSource { SERVER, CACHE }
internal data class WalletView(val account: AccountSnapshot, val source: SnapshotSource, val pendingCommand: Boolean) {
    // A pending command may already have committed on the server. Cache is never authoritative.
    val stale: Boolean get() = source == SnapshotSource.CACHE || pendingCommand
}
internal interface SnapshotStore {
    fun read(uid: String): AccountSnapshot?
    fun write(uid: String, snapshot: AccountSnapshot)
}
internal fun snapshotUid(uid: String): String {
    require(uid.matches(Regex("[A-Za-z0-9_-]{1,128}")) && !uid.matches(Regex("__.*__")))
    return uid
}
internal fun checkedSnapshot(a: AccountSnapshot): AccountSnapshot {
    amount(a.balanceUnits); revision(a.revision)
    val owned = a.purchasedIds.toSet(); val equipped = a.equippedIds.toMap()
    check(owned.size <= SnapshotCatalog.items.size && owned.all { SnapshotCatalog.items[it]?.second == true }) { "INVALID_SNAPSHOT_OWNERSHIP" }
    check(equipped.keys == SnapshotCatalog.slots && equipped.all { (slot,id) ->
        val item=SnapshotCatalog.items[id]; item != null && item.first == slot && (!item.second || id in owned)
    }) { "INVALID_SNAPSHOT_EQUIPMENT" }
    return AccountSnapshot(a.balanceUnits,a.revision,Collections.unmodifiableSet(owned),Collections.unmodifiableMap(equipped))
}
/** Bounded, versioned serialization. No tokens, timestamps or credentials. Not a trusted wallet. */
internal object SnapshotCodec {
    const val maxBytes=8192
    fun encode(uid: String, snapshot: AccountSnapshot): ByteArray {
        snapshotUid(uid); val a=checkedSnapshot(snapshot);val bytes=ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(0x53465331); out.writeUTF(SnapshotCatalog.version);out.writeUTF(uid)
            out.writeLong(a.balanceUnits);out.writeLong(a.revision)
            out.writeInt(a.purchasedIds.size);a.purchasedIds.sorted().forEach(out::writeUTF)
            out.writeInt(a.equippedIds.size);a.equippedIds.toSortedMap().forEach { (slot,id)->out.writeUTF(slot);out.writeUTF(id) }
        }
        return bytes.toByteArray().also { check(it.size<=maxBytes) }
    }
    fun decode(uid: String, bytes: ByteArray): AccountSnapshot {
        snapshotUid(uid);check(bytes.size in 1..maxBytes)
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            check(input.readInt()==0x53465331 && input.readUTF()==SnapshotCatalog.version && input.readUTF()==uid) { "INVALID_CACHE_HEADER" }
            val balance=input.readLong();val rev=input.readLong()
            val n=input.readInt();check(n in 0..SnapshotCatalog.items.size)
            val owned=mutableSetOf<String>();repeat(n){check(owned.add(input.readUTF()))}
            val m=input.readInt();check(m==SnapshotCatalog.slots.size)
            val equipped=mutableMapOf<String,String>();repeat(m){check(equipped.put(input.readUTF(),input.readUTF())==null)}
            check(input.read()==-1) { "INVALID_CACHE_TRAILING_DATA" }
            return checkedSnapshot(AccountSnapshot(balance,rev,owned,equipped))
        }
    }
}
/** Read-only lab repository. One instance per namespace/process. Call on a background thread.
 * Refresh failures propagate; caller may explicitly request a stale cache view. No background sync.
 */
internal class EconomySnapshotSync(private val client: EconomyApiClient, private val tokens: EconomyTokenProvider,
    private val journal: RequestJournal, private val store: SnapshotStore) {
    private fun currentUid() = tokens.current()?.uid ?: throw IdentityChanged()
    private fun same(uid: String) { if(tokens.current()?.uid!=uid)throw IdentityChanged() }
    @Synchronized fun cached(): WalletView? {
        val uid=tokens.current()?.uid ?: return null
        val saved=store.read(uid)?.let(::checkedSnapshot);same(uid)
        val pending=journal.read(uid)!=null;same(uid)
        return saved?.let { WalletView(it,SnapshotSource.CACHE,pending) }
    }
    @Synchronized fun refresh(): WalletView {
        val uid=currentUid();val previous=store.read(uid)?.let(::checkedSnapshot);same(uid)
        val next=checkedSnapshot(client.snapshot());same(uid)
        if(previous!=null){
            check(next.revision>=previous.revision) { "STALE_PERSISTED_SNAPSHOT" }
            check(next.revision!=previous.revision || next==previous) { "CONFLICTING_SNAPSHOT_REVISION" }
        }
        // Never combine local state, receipts, or balances. Only complete server snapshots.
        store.write(uid,next);same(uid)
        val pending=journal.read(uid)!=null;same(uid)
        return WalletView(next,SnapshotSource.SERVER,pending)
    }
}
