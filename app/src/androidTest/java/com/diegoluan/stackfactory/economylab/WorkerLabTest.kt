package com.diegoluan.stackfactory.economylab

import android.content.Context
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WorkerLabTest {
    private lateinit var context:Context
    private lateinit var namespace:String
    @Before fun setup(){
        check(InstrumentationRegistry.getArguments().getString("economyLab")=="true")
        context=InstrumentationRegistry.getInstrumentation().targetContext
        check(Settings.Global.getInt(context.contentResolver,Settings.Global.AIRPLANE_MODE_ON,0)==1)
        check(FirebaseApp.getApps(context).all{FirebaseAuth.getInstance(it).currentUser==null})
        namespace=UUID.randomUUID().toString()
    }
    @After fun clean(){if(::namespace.isInitialized)File(context.noBackupFilesDir,"economy-lab/$namespace").deleteRecursively()}
    @Test fun catalogAndPaidWorkerRequireManualBronze(){
        val t=DemoTokenProvider();val s=t.signUp();val c=WorkerLabClient(t,AndroidRequestJournal(context,namespace));val offers=c.catalog()
        assertEquals(listOf(0L,5L,20L,50L),offers.map{it.priceUnits});assertEquals(listOf(0L,8L,28L,65L),offers.map{it.baseUnits})
        assertEquals("BRONZE_REQUIRED",c.hire(offers[1]).status);assertNull(c.snapshot().contractId);assertEquals(0L,AndroidEconomyWire().account(s.token).balanceUnits)
    }
    @Test fun freeContractAndAccountIsolation(){
        val t=DemoTokenProvider();val first=t.signUp();val c=WorkerLabClient(t,AndroidRequestJournal(context,namespace));val o=c.catalog().first()
        assertEquals("HIRED",c.hire(o).status);val snapshot=c.snapshot();assertEquals("ACTIVE",snapshot.status);assertEquals("apprentice",snapshot.tier);assertEquals(1800000L,snapshot.endMs-snapshot.startMs)
        assertEquals("CONTRACT_OPEN",c.hire(o).status);val other=DemoTokenProvider();other.signUp();assertNull(WorkerLabClient(other,AndroidRequestJournal(context,namespace)).snapshot().contractId);assertEquals(0L,AndroidEconomyWire().account(first.token).balanceUnits)
    }
    @Test fun lostResponseReopensJournalAndReplaysHire(){
        val email="${UUID.randomUUID()}@example.test";val password=UUID.randomUUID().toString();val t=ReauthLabTokenProvider(email,password);val s=t.signUp();val id=UUID.randomUUID().toString()
        val body=JSONObject().put("requestId",id).put("tier","apprentice").put("expectedVersion","1").put("expectedCostUnits",0).toString();val journal=AndroidRequestJournal(context,namespace);journal.save(PendingCommand(s.uid,id,body))
        // Deliver once, intentionally discard response; reopen same identity and pending request.
        LabHttp.request("/v1/workers/hire",s.token,body);t.logout();val next=ReauthLabTokenProvider(email,password);next.signIn(s.uid)
        val c=WorkerLabClient(next,AndroidRequestJournal(context,namespace));assertTrue(c.pending());val r=c.retry()!!;assertEquals("HIRED",r.status);assertTrue(r.replayed);assertFalse(c.pending());assertEquals(id,c.snapshot().contractId)
    }
}
