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
import java.util.concurrent.*

@RunWith(AndroidJUnit4::class)
class AvatarCollectionsEconomyTest {
    private val day = "2026-12-07"
    private fun isolated(block: (Context, String) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "sf_collection_test_${UUID.randomUUID()}.db"
        try { block(context, name) } finally { context.deleteDatabase(name) }
    }
    private fun fund(repo: LumisRepository) {
        for (d in listOf("2026-12-06", day)) repo.awardForProgress(CheckInState(100, MedalTier.GOLD, 1, 1, List(7) { MedalTier.NONE }, 0, 0, 0, d))
    }
    @Test fun purchaseEquipAndReopen() = isolated { context, name ->
        LumisRepository(context,name).use { repo ->
            fund(repo)
            assertEquals(60L, repo.avatarInventory().balanceUnits)
            assertFalse(repo.equipCollection("industrial"))
            assertEquals(CollectionPurchaseResult.PURCHASED, repo.purchaseCollection("industrial",40,day))
            assertEquals(CollectionPurchaseResult.ALREADY_OWNED, repo.purchaseCollection("industrial",40,day))
            assertEquals(AvatarPurchaseResult.ALREADY_OWNED, repo.purchaseAvatarItem("head_helmet",day))
            assertEquals(20L, repo.avatarInventory().balanceUnits)
            assertEquals(30L, repo.snapshot(day).earnedTodayUnits)
            assertEquals("top_basic", repo.avatarInventory().equipped(AvatarSlot.TOP).id)
            assertTrue(repo.equipCollection("industrial"))
        }
        LumisRepository(context,name).use { repo ->
            val inv = repo.avatarInventory()
            assertEquals(20L, inv.balanceUnits)
            val pieces = AvatarCollections.pieces(AvatarCollections.find("industrial")!!)
            assertEquals(pieces.map { it.id }.toSet(), inv.purchasedIds)
            pieces.forEach { assertEquals(it.id, inv.equipped(it.slot).id) }
        }
    }
    @Test fun staleQuoteAndPartialOwnership() = isolated { context, name ->
        LumisRepository(context,name).use { repo ->
            fund(repo)
            assertEquals(AvatarPurchaseResult.PURCHASED,repo.purchaseAvatarItem("head_helmet",day))
            assertEquals(CollectionPurchaseResult.PRICE_CHANGED,repo.purchaseCollection("industrial",40,day))
            assertEquals(50L,repo.avatarInventory().balanceUnits)
            assertEquals(CollectionPurchaseResult.PURCHASED,repo.purchaseCollection("industrial",32,day))
            assertEquals(18L,repo.avatarInventory().balanceUnits)
        }
    }
    @Test fun invalidOrInsufficientCannotMutate() = isolated { context, name ->
        LumisRepository(context,name).use { repo ->
            val before=repo.avatarInventory()
            assertEquals(CollectionPurchaseResult.UNKNOWN_COLLECTION,repo.purchaseCollection("invalid",0,day))
            assertEquals(CollectionPurchaseResult.INSUFFICIENT_FUNDS,repo.purchaseCollection("industrial",40,day))
            assertFalse(repo.equipCollection("industrial"))
            assertEquals(before,repo.avatarInventory())
        }
    }
    @Test fun concurrentSameCollectionChargedOnce() = isolated { context, name ->
        LumisRepository(context,name).use { fund(it) }
        val pool=Executors.newFixedThreadPool(2); val gate=CountDownLatch(1)
        try {
            val futures=(1..2).map { pool.submit<CollectionPurchaseResult> { gate.await(); LumisRepository(context,name).use { it.purchaseCollection("industrial",40,day) } } }
            gate.countDown()
            val outcomes=futures.map { it.get(20,TimeUnit.SECONDS) }
            assertEquals(1,outcomes.count { it==CollectionPurchaseResult.PURCHASED })
            assertEquals(1,outcomes.count { it==CollectionPurchaseResult.ALREADY_OWNED })
            LumisRepository(context,name).use { assertEquals(20L,it.avatarInventory().balanceUnits); assertEquals(5,it.avatarInventory().purchasedIds.size) }
        } finally { pool.shutdownNow(); pool.awaitTermination(20,TimeUnit.SECONDS) }
    }
    @Test fun transactionRollsBackWhenThirdItemFails() = isolated { context, name ->
        LumisRepository(context,name).use { fund(it) }
        context.openOrCreateDatabase(name,Context.MODE_PRIVATE,null).use { db ->
            db.execSQL("CREATE TRIGGER test_fail BEFORE INSERT ON avatar_inventory WHEN NEW.item_id = 'legs_cargo' BEGIN SELECT RAISE(ABORT, 'injected failure'); END")
        }
        LumisRepository(context,name).use { repo ->
            val before=repo.avatarInventory()
            try { repo.purchaseCollection("industrial",40,day); fail("Expected SQLite failure") }
            catch (e: android.database.sqlite.SQLiteException) { assertEquals(before,repo.avatarInventory()) }
        }
    }
}
