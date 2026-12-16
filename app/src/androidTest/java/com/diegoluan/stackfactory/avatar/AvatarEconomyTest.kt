package com.diegoluan.stackfactory.avatar
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.diegoluan.stackfactory.checkin.CheckInState
import com.diegoluan.stackfactory.checkin.MedalTier
import com.diegoluan.stackfactory.lumis.LumisRepository
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
@RunWith(AndroidJUnit4::class)
class AvatarEconomyTest {
    private val day = "2026-12-07"
    private fun state(medal: MedalTier) = CheckInState(medal.threshold, medal,1,1,List(7){MedalTier.NONE},0,0,0,day)
    private fun isolated(block: (Context,String) -> Unit) {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="sf_avatar_test_${UUID.randomUUID()}.db"
        try { block(context,name) } finally { context.deleteDatabase(name) }
    }
    @Test fun migrateV1PreservesCreditsAndDailyAwards() = isolated { context,name ->
        context.openOrCreateDatabase(name,Context.MODE_PRIVATE,null).use { db ->
            db.execSQL("CREATE TABLE lumis_daily_awards (day_key TEXT PRIMARY KEY NOT NULL, awarded_units INTEGER NOT NULL CHECK(awarded_units >= 0))")
            db.execSQL("CREATE TABLE lumis_events (event_id TEXT PRIMARY KEY NOT NULL, day_key TEXT NOT NULL, label TEXT NOT NULL, delta_units INTEGER NOT NULL CHECK(delta_units > 0), created_at INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX ix_lumis_events_day ON lumis_events(day_key)")
            db.execSQL("INSERT INTO lumis_daily_awards VALUES (?,10)",arrayOf(day))
            db.execSQL("INSERT INTO lumis_events VALUES (?,?,?,10,100)",arrayOf("daily:$day:bronze",day,"Meta diaria Bronze"))
            db.version=1
        }
        LumisRepository(context,name).use { repo ->
            assertEquals(10L,repo.snapshot(day).balanceUnits)
            assertEquals(10L,repo.awardForProgress(state(MedalTier.BRONZE)).balanceUnits)
            assertEquals(30L,repo.awardForProgress(state(MedalTier.GOLD)).balanceUnits)
            assertEquals(AvatarPurchaseResult.PURCHASED,repo.purchaseAvatarItem("head_helmet",day))
            assertEquals(20L,repo.snapshot(day).balanceUnits)
            assertEquals(30L,repo.snapshot(day).earnedTodayUnits)
            assertTrue(repo.snapshot(day).recentEvents.any { it.deltaUnits == -10L })
        }
    }
    @Test fun purchaseEquipAndReopenWithoutDoubleDebit() = isolated { context,name ->
        LumisRepository(context,name).use { repo ->
            assertFalse(repo.equipAvatarItem("head_helmet"))
            assertEquals(AvatarPurchaseResult.INSUFFICIENT_FUNDS,repo.purchaseAvatarItem("head_helmet",day))
            repo.awardForProgress(state(MedalTier.BRONZE))
            assertEquals(AvatarPurchaseResult.PURCHASED,repo.purchaseAvatarItem("head_helmet",day))
            assertEquals(AvatarPurchaseResult.ALREADY_OWNED,repo.purchaseAvatarItem("head_helmet",day))
            assertEquals(AvatarPurchaseResult.UNKNOWN_ITEM,repo.purchaseAvatarItem("invalid",day))
            assertTrue(repo.equipAvatarItem("head_helmet"))
            assertTrue(repo.equipAvatarItem("body_b"))
        }
        LumisRepository(context,name).use { repo ->
            val inv=repo.avatarInventory()
            assertEquals(0L,inv.balanceUnits)
            assertEquals(setOf("head_helmet"),inv.purchasedIds)
            assertEquals("head_helmet",inv.equipped(AvatarSlot.HEAD).id)
            assertEquals("body_b",inv.equipped(AvatarSlot.BODY).id)
            assertEquals(0L,repo.awardForProgress(state(MedalTier.BRONZE)).balanceUnits)
        }
    }
    @Test fun concurrentPurchasesCannotOverspend() = isolated { context,name ->
        LumisRepository(context,name).use { it.awardForProgress(state(MedalTier.BRONZE)) }
        val pool=Executors.newFixedThreadPool(2); val gate=CountDownLatch(1)
        try {
            val futures=listOf("head_helmet","top_industrial").map { id ->
                pool.submit<AvatarPurchaseResult> { gate.await(); LumisRepository(context,name).use { it.purchaseAvatarItem(id,day) } }
            }
            gate.countDown()
            val results=futures.map { it.get(20,TimeUnit.SECONDS) }
            assertEquals(1,results.count { it==AvatarPurchaseResult.PURCHASED })
            assertEquals(1,results.count { it==AvatarPurchaseResult.INSUFFICIENT_FUNDS })
            LumisRepository(context,name).use { assertEquals(0L,it.avatarInventory().balanceUnits); assertEquals(1,it.avatarInventory().purchasedIds.size) }
        } finally { pool.shutdownNow(); pool.awaitTermination(20,TimeUnit.SECONDS) }
    }
}
