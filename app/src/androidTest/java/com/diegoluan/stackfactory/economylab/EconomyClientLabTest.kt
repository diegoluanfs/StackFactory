package com.diegoluan.stackfactory.economylab

import android.content.Context
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class EconomyClientLabTest {
    private lateinit var context: Context
    private lateinit var journal: AndroidRequestJournal
    private lateinit var namespace: String
    private lateinit var tokens: DemoTokenProvider
    private lateinit var client: EconomyApiClient
    @Before fun setup() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        check(InstrumentationRegistry.getArguments().getString("economyLab")=="true") { "Use the dedicated offline Economy Lab runner" }
        context=instrumentation.targetContext
        check(Settings.Global.getInt(context.contentResolver,Settings.Global.AIRPLANE_MODE_ON,0)==1)
        check(FirebaseApp.getApps(context).all { FirebaseAuth.getInstance(it).currentUser==null }) { "Real Firebase account detected" }
        namespace=UUID.randomUUID().toString()
        journal=AndroidRequestJournal(context,namespace)
        tokens=DemoTokenProvider();tokens.signUp()
        client=EconomyApiClient(AndroidEconomyWire(),tokens,journal)
    }
    @Test fun accountAndQuote() {
        val account=client.snapshot(); assertEquals(0L,account.balanceUnits);assertEquals(0L,account.revision);assertTrue(account.purchasedIds.isEmpty());assertEquals(7,account.equippedIds.size)
        assertEquals(40L,client.quote("collection","industrial").costUnits)
        assertEquals(10L,client.quote("item","head_helmet").costUnits)
        assertEquals(account,client.cachedAccount())
    }
    @Test fun insufficientFundsAndFreeEquipment() {
        val result=client.purchase(client.quote("item","head_helmet"));assertEquals("INSUFFICIENT_FUNDS",result.status);assertNull(client.pending())
        assertEquals("EQUIPPED",client.equip("item","body_b",0).status)
        assertEquals("REVISION_CHANGED",client.equip("item","body_a",0).status)
        val account=client.snapshot();assertEquals("body_b",account.equippedIds["BODY"]);assertEquals(1L,account.revision);assertEquals(0L,account.balanceUnits)
    }
    @Test fun lostResponseReplaysExactCommandAfterJournalReopen() {
        val wire=AndroidEconomyWire()
        val drop=object: EconomyWire by wire {override fun execute(token:String,body:String): Receipt {wire.execute(token,body);throw IOException("simulated lost response")}}
        val interrupted=EconomyApiClient(drop,tokens,journal)
        try{interrupted.equip("item","body_b",0);fail("expected lost response")}catch(_:IOException){}
        val reopened=AndroidRequestJournal(context,namespace)
        val retry=EconomyApiClient(wire,tokens,reopened)
        assertNotNull(retry.pending());val result=retry.retry()!!;assertTrue(result.replayed);assertEquals("EQUIPPED",result.status);assertNull(retry.pending());assertEquals(1L,retry.snapshot().revision)
    }
    @Test fun distinctSyntheticAccountsAndTokenRefresh() {
        val accountA=client.snapshot();val q=client.quote("item","head_helmet")
        val other=DemoTokenProvider();other.signUp()
        val b=EconomyApiClient(AndroidEconomyWire(),other,journal)
        try{b.purchase(q);fail("cross-account quote accepted")}catch(_:IdentityChanged){}
        assertEquals("EQUIPPED",b.equip("item","body_b",0).status)
        assertEquals(accountA,client.snapshot());assertEquals("body_b",b.snapshot().equippedIds["BODY"])
        val old=tokens.current()!!;assertEquals(old.uid,tokens.refresh(old.uid)!!.uid)
    }
}
