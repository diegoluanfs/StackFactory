package com.diegoluan.stackfactory.economylab

import android.content.Context
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import org.junit.Assert.*
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class EconomySnapshotLabTest {
    private lateinit var context:Context
    private lateinit var namespace:String
    private lateinit var tokens:DemoTokenProvider
    private lateinit var journal:AndroidRequestJournal
    private lateinit var store:AndroidSnapshotStore
    private lateinit var client:EconomyApiClient
    private lateinit var sync:EconomySnapshotSync
    @Before fun setup(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        check(InstrumentationRegistry.getArguments().getString("economyLab")=="true")
        context=instrumentation.targetContext
        check(Settings.Global.getInt(context.contentResolver,Settings.Global.AIRPLANE_MODE_ON,0)==1)
        check(FirebaseApp.getApps(context).all{FirebaseAuth.getInstance(it).currentUser==null})
        namespace=UUID.randomUUID().toString()
        tokens=DemoTokenProvider();tokens.signUp()
        journal=AndroidRequestJournal(context,namespace);store=AndroidSnapshotStore(context,namespace)
        client=EconomyApiClient(AndroidEconomyWire(),tokens,journal)
        sync=EconomySnapshotSync(client,tokens,journal,store)
    }
    @After fun cleanup(){if(::namespace.isInitialized){File(context.noBackupFilesDir,"economy-lab-snapshots/$namespace").deleteRecursively();File(context.noBackupFilesDir,"economy-lab/$namespace").deleteRecursively()}}
    @Test fun snapshotPersistsAndReopensAsStale(){
        assertNull(sync.cached());val view=sync.refresh();assertFalse(view.stale);assertEquals(0L,view.account.balanceUnits)
        val reopened=EconomySnapshotSync(EconomyApiClient(AndroidEconomyWire(),tokens,journal),tokens,journal,AndroidSnapshotStore(context,namespace))
        assertEquals(view.account,reopened.cached()!!.account);assertTrue(reopened.cached()!!.stale);assertEquals(SnapshotSource.CACHE,reopened.cached()!!.source)
    }
    @Test fun equipmentChangesRefreshWholeSnapshot(){
        val initial=sync.refresh().account
        assertEquals("EQUIPPED",client.equip("item","body_b",initial.revision).status)
        assertEquals(initial,sync.cached()!!.account);assertTrue(sync.cached()!!.stale)
        val next=sync.refresh().account;assertEquals(initial.revision+1,next.revision);assertEquals("body_b",next.equippedIds["BODY"]);assertEquals(initial.balanceUnits,next.balanceUnits)
        assertEquals(next,AndroidSnapshotStore(context,namespace).read(tokens.current()!!.uid))
    }
    @Test fun accountsNeverShareCache(){
        val a=sync.refresh().account
        val other=DemoTokenProvider();other.signUp()
        val bClient=EconomyApiClient(AndroidEconomyWire(),other,journal)
        val b=EconomySnapshotSync(bClient,other,journal,store)
        assertNull(b.cached());assertEquals("EQUIPPED",bClient.equip("item","body_b",0).status)
        assertEquals("body_b",b.refresh().account.equippedIds["BODY"]);assertEquals(a,sync.cached()!!.account)
    }
    @Test fun lostResponseMarksCacheStaleUntilRefresh(){
        val first=sync.refresh().account;val wire=AndroidEconomyWire()
        val drop=object:EconomyWire by wire{override fun execute(token:String,body:String):Receipt{wire.execute(token,body);throw IOException("simulated loss")}}
        val interrupted=EconomyApiClient(drop,tokens,journal)
        try{interrupted.equip("item","body_b",first.revision);fail("expected lost response")}catch(_:IOException){}
        assertTrue(sync.cached()!!.pendingCommand);assertTrue(sync.refresh().stale)
        val receipt=client.retry()!!;assertTrue(receipt.replayed)
        val confirmed=sync.refresh();assertFalse(confirmed.stale);assertEquals(first.revision+1,confirmed.account.revision);assertEquals("body_b",confirmed.account.equippedIds["BODY"])
    }
    @Test fun staleAndCorruptDiskRecordsFailClosed(){
        val initial=sync.refresh().account;val uid=tokens.current()!!.uid
        // Synthetic cache fixture only; never writes to the remote economy.
        store.write(uid,initial.copy(revision=initial.revision+1))
        try{sync.refresh();fail("stale revision accepted")}catch(_:IllegalStateException){}
        assertEquals(initial.revision+1,store.read(uid)!!.revision)
        val file=File(context.noBackupFilesDir,"economy-lab-snapshots/$namespace/$uid.bin")
        file.writeBytes(byteArrayOf(1,2,3));var rejected=false
        try{sync.cached()}catch(_:Exception){rejected=true}
        assertTrue("corrupt record accepted",rejected)
    }
}
