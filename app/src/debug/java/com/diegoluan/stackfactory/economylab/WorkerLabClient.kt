package com.diegoluan.stackfactory.economylab

import org.json.JSONObject
import java.util.UUID

internal data class WorkerOffer(val tier:String,val priceUnits:Long,val baseUnits:Long,val durationMs:Long)
internal data class WorkerView(val revision:Long,val contractId:String?,val tier:String?,val status:String?,val startMs:Long,val endMs:Long,val processed:Int,val slots:Int,val earnedUnits:Long,val baseUnits:Long)
internal data class WorkerReceipt(val status:String,val replayed:Boolean)
internal class WorkerLabClient(private val tokens:EconomyTokenProvider,private val journal:RequestJournal) {
    private fun same(uid:String){if(tokens.current()?.uid!=uid)throw IdentityChanged()}
    private fun uid()=tokens.current()?.uid?:throw IdentityChanged()
    private fun call(uid:String,path:String,body:String?=null):JSONObject {
        same(uid);val original=tokens.current()?:throw IdentityChanged()
        if(original.uid!=uid)throw IdentityChanged()
        val text=try{LabHttp.request(path,original.token,body)}catch(e:HttpFailure){
            if(e.status!=401)throw e
            same(uid);val next=tokens.refresh(uid)?:throw IdentityChanged()
            if(next.uid!=uid)throw IdentityChanged();same(uid);LabHttp.request(path,next.token,body)
        };same(uid);return JSONObject(text)
    }
    @Synchronized fun catalog():List<WorkerOffer>{
        val j=call(uid(),"/v1/workers/catalog");check(j.getString("version")=="1"&&j.getString("engineVersion")=="4A-math-v1"&&j.getInt("unitsPerLM")==100)
        val t=j.getJSONObject("tiers")
        return listOf("apprentice","bronze","silver","gold").map { name->
            val x=t.getJSONObject(name);val duration=x.getLong("durationMs");val price=amount(x.getLong("priceUnits"));val base=amount(x.getLong("baseUnits"))
            check(duration==(if(name=="apprentice")1800000L else 86400000L))
            WorkerOffer(name,price,base,duration)
        }
    }
    @Synchronized fun snapshot():WorkerView {
        return parseWorker(call(uid(),"/v1/workers"))
    }
    internal fun parseWorker(j:JSONObject):WorkerView {
        val rev=revision(j.getLong("revision"));if(j.isNull("contract"))return WorkerView(rev,null,null,null,0,0,0,0,0,0)
        val c=j.getJSONObject("contract");val tier=c.getString("tier");val status=c.getString("status");val slots=c.getInt("slots");val count=c.getJSONArray("results").length();val earned=amount(c.getLong("earnedUnits"));val base=amount(c.getLong("baseUnits"));val start=c.getLong("startMs");val end=c.getLong("endMs")
        check(tier in setOf("apprentice","bronze","silver","gold")&&status in setOf("ACTIVE","SETTLEMENT_PENDING","COMPLETED"));check(slots==(if(tier=="apprentice")1 else 24));check(count in 0..slots&&earned<=base&&start>=0&&end-start==(if(tier=="apprentice")1800000L else 86400000L));check((status=="COMPLETED")== (count==slots))
        return WorkerView(rev,c.getString("id"),tier,status,start,end,count,slots,earned,base)
    }
    @Synchronized fun pending()=journal.read(uid())!=null
    @Synchronized fun hire(offer:WorkerOffer):WorkerReceipt {
        val uid=uid();if(journal.read(uid)!=null)throw PendingExists();check(offer.tier in setOf("apprentice","bronze","silver","gold"));amount(offer.priceUnits)
        val id=UUID.randomUUID().toString();val body=JSONObject().put("requestId",id).put("tier",offer.tier).put("expectedVersion","1").put("expectedCostUnits",offer.priceUnits).toString()
        val pending=PendingCommand(uid,id,body);same(uid);journal.save(pending);return deliver(pending)
    }
    @Synchronized fun retry():WorkerReceipt?=journal.read(uid())?.let(::deliver)
    private fun deliver(p:PendingCommand):WorkerReceipt {
        same(p.uid);val j=call(p.uid,"/v1/workers/hire",p.body);val status=j.getString("status");check(status in setOf("HIRED","PRICE_CHANGED","CONTRACT_OPEN","CLOCK_REGRESSION","TRIAL_USED","BRONZE_REQUIRED","INSUFFICIENT_FUNDS"));val replayed=j.get("replayed") as? Boolean?:error("INVALID_RECEIPT");journal.clear(p);return WorkerReceipt(status,replayed)
    }
}
