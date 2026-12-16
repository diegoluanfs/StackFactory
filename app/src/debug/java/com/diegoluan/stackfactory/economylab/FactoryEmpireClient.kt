package com.diegoluan.stackfactory.economylab

import org.json.JSONObject
internal data class FactoryView(val account:AccountSnapshot,val worker:WorkerView,val progress:FactoryProgress,val pending:Boolean)
/** Single account, one UI coordinator. No automatic mutation or optimistic balance. */
internal class FactoryEmpireClient(private val tokens:EconomyTokenProvider,private val journal:RequestJournal,private val workerJournal:RequestJournal,private val store:SnapshotStore){
    private val wire=AndroidEconomyWire()
    private val economy=EconomyApiClient(wire,tokens,journal)
    private val workers=WorkerLabClient(tokens,workerJournal)
    private var previousWorker:Pair<String,WorkerView>?=null
    private fun uid()=tokens.current()?.uid?:throw IdentityChanged()
    private fun same(uid:String){if(this.uid()!=uid)throw IdentityChanged()}
    private fun request(uid:String):JSONObject {
        val s=tokens.current()?:throw IdentityChanged();if(s.uid!=uid)throw IdentityChanged()
        val raw=try{LabHttp.request("/v1/factory",s.token)}catch(e:HttpFailure){if(e.status!=401)throw e;same(uid);val next=tokens.refresh(uid)?:throw IdentityChanged();if(next.uid!=uid)throw IdentityChanged();same(uid);LabHttp.request("/v1/factory",next.token)}
        same(uid);return JSONObject(raw)
    }
    @Synchronized fun pending():Boolean {val u=uid();val p=journal.read(u)!=null||workerJournal.read(u)!=null;same(u);return p}
    @Synchronized fun cached():AccountSnapshot?{val u=uid();val a=store.read(u)?.let(::checkedSnapshot);same(u);return a}
    @Synchronized fun refresh():FactoryView {
        val u=uid();val j=request(u);check(j.getInt("schema")==1&&j.getString("catalogVersion")==SnapshotCatalog.version)
        val a=FactoryCatalog.validateTransition(store.read(u),wire.parseAccount(j.getJSONObject("account")))
        val w=workers.parseWorker(j.getJSONObject("worker"));val before=previousWorker?.takeIf{it.first==u}?.second
        if(before!=null){check(w.revision>=before.revision);if(w.revision==before.revision)check(w.copy(status=before.status)==before)}
        val p=FactoryCatalog.progress(a);val remote=j.getJSONObject("progress")
        check(remote.getString("version")=="1"&&remote.getInt("paidOwned")==p.paidOwned&&remote.getInt("paidTotal")==p.paidTotal&&remote.getString("level")==p.level&&remote.getInt("levelIndex")==p.levelIndex)
        check(if(p.nextAt==null)remote.isNull("nextAt") else remote.getInt("nextAt")==p.nextAt)
        fun verify(key:String,expected:List<FactoryCount>){val arr=remote.getJSONArray(key);check(arr.length()==expected.size);for((i,v) in expected.withIndex()){val x=arr.getJSONObject(i);check(x.getString("id")==v.id&&x.getInt("owned")==v.owned&&x.getInt("total")==v.total)}}
        verify("collections",p.collections);verify("showcases",p.showcases);same(u);store.write(u,a);same(u);previousWorker=u to w
        return FactoryView(a,w,p,pending())
    }
    private fun clearToMutate(){if(pending())throw PendingExists()}
    @Synchronized fun quote(kind:String,id:String):Quote{clearToMutate();return economy.quote(kind,id)}
    @Synchronized fun purchase(quote:Quote):String{clearToMutate();return economy.purchase(quote).status}
    @Synchronized fun equip(kind:String,id:String,rev:Long):String{clearToMutate();return economy.equip(kind,id,rev).status}
    @Synchronized fun offers():List<WorkerOffer> = workers.catalog()
    @Synchronized fun hire(offer:WorkerOffer):String{clearToMutate();return workers.hire(offer).status}
    @Synchronized fun recover():String {
        val u=uid();val a=journal.read(u);val w=workerJournal.read(u);check(a==null||w==null){"MULTIPLE_PENDING_MANUAL_REVIEW"}
        return when{a!=null->economy.retry()?.status?:"NO_PENDING";w!=null->workers.retry()?.status?:"NO_PENDING";else->"NO_PENDING"}
    }
}
