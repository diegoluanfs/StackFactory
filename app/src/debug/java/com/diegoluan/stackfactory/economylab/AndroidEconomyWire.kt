package com.diegoluan.stackfactory.economylab

import org.json.JSONObject
import org.json.JSONArray
import java.util.UUID

private fun JSONObject.strictString(key: String): String = get(key) as? String ?: error("INVALID_STRING")
private fun JSONObject.strictLong(key: String): Long = when(val n=get(key)) { is Int -> n.toLong(); is Long -> n; else -> error("INVALID_INTEGER") }
private fun JSONArray.ids(): Set<String> = (0 until length()).map { productId(get(it) as? String ?: error("INVALID_ID")) }.let { check(it.size<=32 && it.distinct().size==it.size);it.toSet() }
private fun JSONObject.keysAre(vararg keys: String) { check(this.keys().asSequence().toSet()==keys.toSet()) }
internal class AndroidEconomyWire: EconomyWire {
    override fun account(token: String): AccountSnapshot = parseAccount(JSONObject(LabHttp.request("/v1/account",token)))
    internal fun parseAccount(j: JSONObject): AccountSnapshot = j.let { j ->
        j.keysAre("schema","balanceUnits","revision","purchasedIds","equippedIds");check(j.strictLong("schema")==1L)
        val e=j.getJSONObject("equippedIds");e.keysAre("BODY","HEAD","TOP","LEGS","BOOTS","ACCESSORY","SCENE")
        AccountSnapshot(amount(j.strictLong("balanceUnits")),revision(j.strictLong("revision")),j.getJSONArray("purchasedIds").ids(),e.keys().asSequence().associateWith { productId(e.strictString(it)) })
    }
    override fun quote(token: String,kind: String,id: String): Quote {
        val j=JSONObject(LabHttp.request("/v1/quote",token,JSONObject().put("kind",kind).put("id",id).toString()))
        j.keysAre("catalogVersion","kind","id","revision","missing","regularUnits","costUnits","savingsUnits")
        val cost=amount(j.strictLong("costUnits"));val regular=amount(j.strictLong("regularUnits"));check(regular-cost==amount(j.strictLong("savingsUnits")))
        val missing=j.getJSONArray("missing");check(missing.length()<=32);var sum=0L;var full=0L;val ids=mutableSetOf<String>()
        for(i in 0 until missing.length()){val item=missing.getJSONObject(i);item.keysAre("id","priceUnits","costUnits");check(ids.add(productId(item.strictString("id"))));sum+=amount(item.strictLong("costUnits"));full+=amount(item.strictLong("priceUnits"))}
        check(sum==cost && full==regular)
        return Quote(j.strictString("kind"),productId(j.strictString("id")),j.strictString("catalogVersion"),cost,revision(j.strictLong("revision")))
    }
    override fun execute(token: String,body: String): Receipt {
        val j=JSONObject(LabHttp.request("/v1/commands",token,body));j.keysAre("status","balanceUnits","revision","acquiredIds","replayed")
        val status=j.strictString("status");check(status in setOf("UNKNOWN_PRODUCT","CATALOG_CHANGED","ALREADY_OWNED","PRICE_CHANGED","INSUFFICIENT_FUNDS","PURCHASED","REVISION_CHANGED","NOT_OWNED","ALREADY_EQUIPPED","EQUIPPED"))
        val ids=j.getJSONArray("acquiredIds").ids();check((status=="PURCHASED")==ids.isNotEmpty())
        return Receipt(status,amount(j.strictLong("balanceUnits")),revision(j.strictLong("revision")),ids,j.get("replayed") as? Boolean ?: error("INVALID_BOOLEAN"))
    }
}
/** Synthetic accounts only, independent of the app's default FirebaseAuth. Credentials never persisted. */
internal class DemoTokenProvider: EconomyTokenProvider {
    private val email="${UUID.randomUUID()}@example.test"
    private val password=UUID.randomUUID().toString()
    private var active: LabSession?=null
    fun signUp(): LabSession { check(active==null);return authenticate("signUp").also{active=it} }
    override fun current()=active
    override fun refresh(expectedUid: String): LabSession? {
        if(active?.uid!=expectedUid)return null
        val next=authenticate("signInWithPassword");check(next.uid==expectedUid);active=next;return next
    }
    private fun authenticate(action: String): LabSession {
        val j=JSONObject(LabHttp.request("/identitytoolkit.googleapis.com/v1/accounts:$action?key=demo-api-key",body=JSONObject().put("email",email).put("password",password).put("returnSecureToken",true).toString()))
        return LabSession(j.strictString("localId"),j.strictString("idToken"))
    }
}
