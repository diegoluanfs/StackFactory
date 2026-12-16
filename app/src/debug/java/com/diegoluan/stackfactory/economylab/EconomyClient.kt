package com.diegoluan.stackfactory.economylab

import java.io.IOException
import java.util.UUID

internal data class LabSession(val uid: String, val token: String) {
    init {
        require(uid.matches(Regex("[A-Za-z0-9_-]{1,128}")) && !uid.matches(Regex("__.*__")))
        require(token.matches(Regex("[A-Za-z0-9._~-]{1,8192}")))
    }
    override fun toString() = "LabSession(redacted)"
}
internal interface EconomyTokenProvider {
    fun current(): LabSession?
    fun refresh(expectedUid: String): LabSession?
}
internal data class AccountSnapshot(val balanceUnits: Long, val revision: Long,
    val purchasedIds: Set<String>, val equippedIds: Map<String,String>)
internal data class Quote(val kind: String,val id: String,val version: String,val costUnits: Long,val revision: Long,val ownerUid: String? = null)
internal data class Receipt(val status: String,val balanceUnits: Long,val revision: Long,val acquiredIds: Set<String>,val replayed: Boolean)
internal data class PendingCommand(val uid: String,val requestId: String,val body: String)
internal class HttpFailure(val status: Int): IOException("HTTP $status")
internal class IdentityChanged: IllegalStateException("LAB_IDENTITY_CHANGED")
internal class PendingExists: IllegalStateException("PENDING_COMMAND_EXISTS")
internal interface EconomyWire {
    fun account(token: String): AccountSnapshot
    fun quote(token: String,kind: String,id: String): Quote
    fun execute(token: String,body: String): Receipt
}
internal interface RequestJournal {
    fun read(uid: String): PendingCommand?
    fun save(command: PendingCommand)
    fun clear(command: PendingCommand)
}
internal fun productId(id: String): String { require(id.matches(Regex("[a-z][a-z0-9_]{0,63}"))); return id }
internal fun amount(value: Long): Long { require(value in 0..100_000_000L); return value }
internal fun revision(value: Long): Long { require(value in 0..9_007_199_254_740_990L); return value }

/** Debug lab only. Blocking operations: call on a background thread. One instance per journal. */
internal class EconomyApiClient(private val wire: EconomyWire,private val tokens: EconomyTokenProvider,
    private val journal: RequestJournal,private val uuid: () -> String = { UUID.randomUUID().toString() }) {
    private var cached: Pair<String,AccountSnapshot>? = null
    private fun session() = tokens.current() ?: throw IdentityChanged()
    private fun same(uid: String) { if (tokens.current()?.uid != uid) throw IdentityChanged() }
    private fun <T> call(uid: String, operation: (String)->T): T {
        val original = session(); if(original.uid!=uid) throw IdentityChanged()
        val result = try { operation(original.token) } catch(e: HttpFailure) {
            if(e.status!=401) throw e
            same(uid)
            val refreshed = tokens.refresh(uid) ?: throw IdentityChanged()
            if(refreshed.uid!=uid) throw IdentityChanged()
            same(uid); operation(refreshed.token)
        }
        same(uid); return result
    }
    @Synchronized fun cachedAccount(): AccountSnapshot? = cached?.takeIf { it.first==tokens.current()?.uid }?.second
    @Synchronized fun snapshot(): AccountSnapshot {
        val uid=session().uid; val next=call(uid,wire::account)
        val previous=cachedAccount()
        check(previous==null || next.revision>=previous.revision) { "STALE_SNAPSHOT" }
        cached=uid to next; return next
    }
    @Synchronized fun quote(kind: String,id: String): Quote {
        require(kind=="item" || kind=="collection"); productId(id)
        val uid=session().uid
        return call(uid){wire.quote(it,kind,id)}.also {check(it.kind==kind && it.id==id)}.copy(ownerUid=uid)
    }
    private fun newId(): String = uuid().also { require(it.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"))) }
    @Synchronized fun purchase(quote: Quote): Receipt {
        val uid=session().uid; if(quote.ownerUid!=uid) throw IdentityChanged(); productId(quote.id); require(quote.kind in setOf("item","collection")); amount(quote.costUnits)
        require(quote.version.matches(Regex("[A-Za-z0-9._-]{1,32}")))
        val id=newId(); val action=if(quote.kind=="item") "purchaseItem" else "purchaseCollection"
        return start(uid,id,"""{"action":"$action","requestId":"$id","id":"${quote.id}","expectedCatalogVersion":"${quote.version}","expectedCostUnits":${quote.costUnits}}""")
    }
    @Synchronized fun equip(kind: String,id: String,expectedRevision: Long): Receipt {
        require(kind in setOf("item","collection")); productId(id); revision(expectedRevision)
        val uid=session().uid; val requestId=newId(); val action=if(kind=="item") "equipItem" else "equipCollection"
        return start(uid,requestId,"""{"action":"$action","requestId":"$requestId","id":"$id","expectedRevision":$expectedRevision}""")
    }
    private fun start(uid: String,id: String,body: String): Receipt {
        same(uid); if(journal.read(uid)!=null) throw PendingExists()
        val pending=PendingCommand(uid,id,body); journal.save(pending)
        return deliver(pending)
    }
    @Synchronized fun pending(): PendingCommand? = journal.read(session().uid)
    @Synchronized fun retry(): Receipt? = journal.read(session().uid)?.let(::deliver)
    private fun deliver(pending: PendingCommand): Receipt {
        same(pending.uid)
        // Retain pending on ambiguous failures, including HTTP 409. Never generate a replacement UUID automatically.
        val receipt=call(pending.uid){wire.execute(it,pending.body)}
        journal.clear(pending)
        // Receipt can be historical on replay. Never treat it as a current wallet snapshot.
        cached=null
        return receipt
    }
}
