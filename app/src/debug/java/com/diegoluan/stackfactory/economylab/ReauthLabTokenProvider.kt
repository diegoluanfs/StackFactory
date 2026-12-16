package com.diegoluan.stackfactory.economylab
import org.json.JSONObject
/** Explicit reauthentication for synthetic accounts only. Credentials are supplied in memory. */
internal class ReauthLabTokenProvider(private val email:String,private val password:String): EconomyTokenProvider {
    init { require(email.matches(Regex("[A-Za-z0-9_-]{1,100}@example\\.test")));require(password.length in 8..128) }
    private var active:LabSession?=null
    @Synchronized fun signUp():LabSession {check(active==null);return auth("signUp").also{active=it}}
    @Synchronized fun signIn(expectedUid:String):LabSession {snapshotUid(expectedUid);check(active==null);val next=auth("signInWithPassword");if(next.uid!=expectedUid)throw IdentityChanged();active=next;return next}
    @Synchronized override fun current()=active
    @Synchronized override fun refresh(expectedUid:String):LabSession? {if(active?.uid!=expectedUid)return null;val next=auth("signInWithPassword");if(next.uid!=expectedUid)throw IdentityChanged();active=next;return next}
    @Synchronized fun logout(){active=null}
    private fun auth(action:String):LabSession {
        val j=JSONObject(LabHttp.request("/identitytoolkit.googleapis.com/v1/accounts:$action?key=demo-api-key",body=JSONObject().put("email",email).put("password",password).put("returnSecureToken",true).toString()))
        return LabSession(j.get("localId") as String,j.get("idToken") as String)
    }
    override fun toString()="ReauthLabTokenProvider(redacted)"
}
