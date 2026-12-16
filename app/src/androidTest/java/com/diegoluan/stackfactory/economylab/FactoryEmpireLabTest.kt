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
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FactoryEmpireLabTest {
    private lateinit var context:Context
    private lateinit var ns:String
    @Before fun setup(){check(InstrumentationRegistry.getArguments().getString("economyLab")=="true");context=InstrumentationRegistry.getInstrumentation().targetContext;check(Settings.Global.getInt(context.contentResolver,Settings.Global.AIRPLANE_MODE_ON,0)==1);check(FirebaseApp.getApps(context).all{FirebaseAuth.getInstance(it).currentUser==null});ns=UUID.randomUUID().toString()}
    @After fun clean(){if(::ns.isInitialized){for(n in listOf(ns,"$ns-worker"))File(context.noBackupFilesDir,"economy-lab/$n").deleteRecursively();File(context.noBackupFilesDir,"economy-lab-snapshots/$ns").deleteRecursively()}}
    private fun client(t:EconomyTokenProvider)=FactoryEmpireClient(t,AndroidRequestJournal(context,ns),AndroidRequestJournal(context,"$ns-worker"),AndroidSnapshotStore(context,ns))
    @Test fun unifiedSnapshotAndFreeEquipment(){val t=DemoTokenProvider();t.signUp();val c=client(t);val a=c.refresh();assertEquals(0L,a.account.balanceUnits);assertEquals("workshop",a.progress.level);assertEquals(4,a.progress.collections.size);assertEquals(4,a.progress.showcases.size);assertNull(a.worker.contractId);assertEquals("EQUIPPED",c.equip("item","body_b",a.account.revision));val b=c.refresh();assertEquals("body_b",b.account.equippedIds["BODY"]);assertEquals("body_b",factoryOutfit(b.account)[com.diegoluan.stackfactory.avatar.AvatarSlot.BODY]?.id);assertEquals(1L,b.account.revision);assertEquals(0,b.progress.paidOwned);assertEquals("INSUFFICIENT_FUNDS",c.purchase(c.quote("collection","industrial")));assertEquals(0L,c.refresh().account.balanceUnits)}
    @Test fun contractAndWalletUseSameSnapshot(){val t=DemoTokenProvider();t.signUp();val c=client(t);val a=c.refresh();assertEquals("HIRED",c.hire(c.offers().first()));val b=c.refresh();assertEquals(a.account.revision+1,b.account.revision);assertEquals("apprentice",b.worker.tier);assertEquals(0L,b.account.balanceUnits);assertEquals(a.progress,b.progress)}
    @Test fun accountCacheAndWorkerIsolation(){val a=DemoTokenProvider();a.signUp();val c=client(a);c.refresh();assertEquals("HIRED",c.hire(c.offers().first()));val first=c.refresh();val b=DemoTokenProvider();b.signUp();val other=client(b);assertNull(other.cached());assertNull(other.refresh().worker.contractId);assertEquals(first.account,client(a).cached());assertEquals(first.worker.contractId,client(a).refresh().worker.contractId)}
    @Test fun pendingHireBlocksEquipmentUntilOriginalRecovered(){val t=DemoTokenProvider();val session=t.signUp();val c=client(t);val a=c.refresh();val id=UUID.randomUUID().toString();val body="""{"requestId":"$id","tier":"apprentice","expectedVersion":"1","expectedCostUnits":0}""";AndroidRequestJournal(context,"$ns-worker").save(PendingCommand(session.uid,id,body));assertTrue(c.pending());assertTrue(runCatching{c.equip("item","body_b",a.account.revision)}.exceptionOrNull() is PendingExists);assertEquals("HIRED",c.recover());assertFalse(c.pending());assertEquals(id,c.refresh().worker.contractId)}
}
