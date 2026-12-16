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
class EconomyRecoveryLabTest {
    private lateinit var context:Context
    private lateinit var namespace:String
    private val email="${UUID.randomUUID()}@example.test"
    private val password=UUID.randomUUID().toString()
    @Before fun setup(){
        check(InstrumentationRegistry.getArguments().getString("economyLab")=="true")
        context=InstrumentationRegistry.getInstrumentation().targetContext
        check(Settings.Global.getInt(context.contentResolver,Settings.Global.AIRPLANE_MODE_ON,0)==1)
        check(FirebaseApp.getApps(context).all{FirebaseAuth.getInstance(it).currentUser==null})
        namespace=UUID.randomUUID().toString()
    }
    @After fun cleanup(){if(::namespace.isInitialized){File(context.noBackupFilesDir,"economy-lab-snapshots/$namespace").deleteRecursively();File(context.noBackupFilesDir,"economy-lab/$namespace").deleteRecursively()}}
    @Test fun reauthenticateAndRecoverOriginalCommand(){
        val first=ReauthLabTokenProvider(email,password);val uid=first.signUp().uid
        val journal=AndroidRequestJournal(context,namespace);val wire=AndroidEconomyWire()
        val drop=object:EconomyWire by wire{override fun execute(token:String,body:String):Receipt{wire.execute(token,body);throw IOException("simulated response loss")}}
        try{EconomyApiClient(drop,first,journal).equip("item","body_b",0);fail("expected loss")}catch(_:IOException){}
        first.logout()
        val next=ReauthLabTokenProvider(email,password);next.signIn(uid)
        val reopened=AndroidRequestJournal(context,namespace);val client=EconomyApiClient(wire,next,reopened)
        val sync=EconomySnapshotSync(client,next,reopened,AndroidSnapshotStore(context,namespace))
        val result=EconomyRecovery(client,next,sync).recover(uid)
        assertEquals(RecoveryStatus.CONFIRMED,result.status);assertTrue(result.receipt!!.replayed)
        assertEquals(1L,result.view!!.account.revision);assertEquals("body_b",result.view!!.account.equippedIds["BODY"]);assertNull(reopened.read(uid))
    }
    @Test fun staleSecondDeviceMustReconfirm(){
        val first=ReauthLabTokenProvider(email,password);val uid=first.signUp().uid
        val second=ReauthLabTokenProvider(email,password);second.signIn(uid)
        val j1=AndroidRequestJournal(context,namespace);val j2=AndroidRequestJournal(context,namespace+"b")
        try{
            val wire=AndroidEconomyWire();val a=EconomyApiClient(wire,first,j1);val b=EconomyApiClient(wire,second,j2)
            val original=b.snapshot();assertEquals("EQUIPPED",a.equip("item","body_b",0).status)
            assertEquals("REVISION_CHANGED",b.equip("item","body_a",original.revision).status)
            val fresh=b.snapshot();assertEquals("body_b",fresh.equippedIds["BODY"]);assertEquals(1L,fresh.revision)
            assertEquals("EQUIPPED",b.equip("item","body_a",fresh.revision).status)
            assertEquals(2L,a.snapshot().revision)
        }finally{File(context.noBackupFilesDir,"economy-lab/${namespace}b").deleteRecursively()}
    }
    @Test fun wrongIdentityCannotReopenOriginalSession(){
        val first=ReauthLabTokenProvider(email,password);val uid=first.signUp().uid
        val second=ReauthLabTokenProvider(email,password)
        try{second.signIn("not_$uid");fail("wrong UID accepted")}catch(_:IdentityChanged){}
        assertNull(second.current())
    }
}
