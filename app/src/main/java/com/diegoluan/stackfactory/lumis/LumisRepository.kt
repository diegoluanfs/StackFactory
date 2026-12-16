package com.diegoluan.stackfactory.lumis

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.Closeable
import com.diegoluan.stackfactory.avatar.AvatarCollections
import com.diegoluan.stackfactory.avatar.CollectionPurchaseResult
import com.diegoluan.stackfactory.avatar.AvatarCatalog
import com.diegoluan.stackfactory.avatar.AvatarInventory
import com.diegoluan.stackfactory.avatar.AvatarPurchaseResult
import com.diegoluan.stackfactory.avatar.AvatarSlot
import com.diegoluan.stackfactory.checkin.CheckInState
import com.diegoluan.stackfactory.checkin.MedalTier

/**
 * Carteira LOCAL de recompensas GRATUITAS. Nao e uma carteira blockchain.
 * A base SQLite grava em uma transacao o valor concedido e o evento correspondente.
 * IDs dos eventos e dias tornam a concessao idempotente contra callbacks repetidos.
 * O dispositivo nao e autoridade confiavel; backend sera necessario para prevenir fraude.
 */
class LumisRepository(context: Context, databaseName: String = "stackfactory_lumis_v1.db") : Closeable {
    private val helper = LumisDatabase(context.applicationContext, databaseName)

    @Synchronized
    override fun close() = helper.close()

    @Synchronized
    fun snapshot(todayKey: String): LumisSnapshot {
        val db = helper.readableDatabase
        val balance = db.longQuery("SELECT COALESCE(SUM(delta_units), 0) FROM lumis_events")
        val earnedToday = db.longQuery(
            "SELECT COALESCE(SUM(delta_units), 0) FROM lumis_events WHERE day_key = ? AND delta_units > 0",
            arrayOf(todayKey)
        )
        val recent = mutableListOf<LumisEvent>()
        db.rawQuery(
            "SELECT event_id, label, delta_units, day_key FROM lumis_events " +
                "ORDER BY created_at DESC, rowid DESC LIMIT 5", null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                recent.add(
                    LumisEvent(
                        id = cursor.getString(0),
                        label = cursor.getString(1),
                        deltaUnits = cursor.getLong(2),
                        dayKey = cursor.getString(3)
                    )
                )
            }
        }
        return LumisSnapshot(balance, earnedToday, recent)
    }

    /**
     * Chamado somente apos onScoreChanged e depois do check-in ter sido persistido.
     * Nao concede Lumis por abrir o jogo e nao usa retorno do anuncio premiado.
     */
    @Synchronized
    fun awardForProgress(state: CheckInState): LumisSnapshot {
        val dayKey = state.dayKey
        require(dayKey.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) {
            "Dia invalido para recompensa"
        }
        if (!state.completedToday) return snapshot(dayKey)

        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val earnedBefore = db.longQuery(
                "SELECT COALESCE(awarded_units, 0) FROM lumis_daily_awards WHERE day_key = ?",
                arrayOf(dayKey)
            ).toInt()
            val totalTarget = LumisRules.totalDailyUnits(state.todayMedal)
            val earnedIncrement = LumisRules.dailyUpgradeUnits(earnedBefore, state.todayMedal)
            if (earnedIncrement > 0) {
                val values = ContentValues().apply {
                    put("day_key", dayKey)
                    put("awarded_units", totalTarget)
                }
                db.insertWithOnConflict(
                    "lumis_daily_awards", null, values, SQLiteDatabase.CONFLICT_REPLACE
                )
                db.insertEvent(
                    id = "daily:$dayKey:${state.todayMedal.name.lowercase()}",
                    dayKey = dayKey,
                    label = "Meta diaria ${state.todayMedal.title}",
                    units = earnedIncrement
                )
            }

            val streakBonus = LumisRules.streakBonusUnits(
                state.consecutiveDays,
                state.todayMedal != MedalTier.NONE
            )
            if (streakBonus > 0) {
                // UNIQUE(event_id): reabrir a partida ou voltar ao menu nao gera outro bonus.
                db.insertEvent(
                    id = "streak:$dayKey:${state.consecutiveDays}",
                    dayKey = dayKey,
                    label = "Consistencia de ${state.consecutiveDays} dias",
                    units = streakBonus
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return snapshot(dayKey)
    }

    @Synchronized
    fun avatarInventory(): AvatarInventory {
        val db = helper.readableDatabase
        db.beginTransaction()
        try {
            val ids = mutableSetOf<String>()
            db.rawQuery("SELECT item_id FROM avatar_inventory", null).use { c ->
                while (c.moveToNext()) ids.add(c.getString(0))
            }
            val equipped = mutableMapOf<AvatarSlot, String>()
            db.rawQuery("SELECT slot,item_id FROM avatar_equipped", null).use { c ->
                while (c.moveToNext()) {
                    AvatarSlot.entries.firstOrNull { it.name == c.getString(0) }?.let { equipped[it] = c.getString(1) }
                }
            }
            val balance = db.longQuery("SELECT COALESCE(SUM(delta_units), 0) FROM lumis_events")
            db.setTransactionSuccessful()
            return AvatarInventory(balance, ids.toSet(), equipped.toMap())
        } finally { db.endTransaction() }
    }

    /** O preço vem do catálogo, nunca da UI. Compra e débito na mesma transação. */
    @Synchronized
    fun purchaseAvatarItem(itemId: String, dayKey: String): AvatarPurchaseResult {
        require(dayKey.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        val item = AvatarCatalog.find(itemId) ?: return AvatarPurchaseResult.UNKNOWN_ITEM
        if (item.priceUnits == 0) return AvatarPurchaseResult.ALREADY_OWNED
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            if (db.longQuery("SELECT COUNT(*) FROM avatar_inventory WHERE item_id = ?", arrayOf(itemId)) != 0L) {
                return AvatarPurchaseResult.ALREADY_OWNED
            }
            val balance = db.longQuery("SELECT COALESCE(SUM(delta_units), 0) FROM lumis_events")
            if (balance < item.priceUnits) return AvatarPurchaseResult.INSUFFICIENT_FUNDS
            val now = System.currentTimeMillis()
            db.insertOrThrow("lumis_events", null, ContentValues().apply {
                put("event_id", "avatar:purchase:$itemId")
                put("day_key", dayKey)
                put("label", "Avatar: ${item.title}")
                put("delta_units", -item.priceUnits)
                put("created_at", now)
            })
            db.insertOrThrow("avatar_inventory", null, ContentValues().apply {
                put("item_id", itemId)
                put("purchased_at", now)
            })
            db.setTransactionSuccessful()
            return AvatarPurchaseResult.PURCHASED
        } finally { db.endTransaction() }
    }

    /** Requote under the write lock. A stale confirmation never charges a different amount. */
    @Synchronized
    fun purchaseCollection(collectionId: String, expectedUnits: Long, dayKey: String): CollectionPurchaseResult {
        require(dayKey.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        val collection = AvatarCollections.find(collectionId) ?: return CollectionPurchaseResult.UNKNOWN_COLLECTION
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val owned = db.ownedAvatarIds()
            val quote = AvatarCollections.quote(collection, owned)
            if (quote.complete) return CollectionPurchaseResult.ALREADY_OWNED
            if (expectedUnits != quote.costUnits) return CollectionPurchaseResult.PRICE_CHANGED
            if (db.longQuery("SELECT COALESCE(SUM(delta_units), 0) FROM lumis_events") < quote.costUnits) {
                return CollectionPurchaseResult.INSUFFICIENT_FUNDS
            }
            val now = System.currentTimeMillis()
            for (item in quote.missing) {
                // Same per-item ID as single purchases, preserving idempotency across paths.
                db.insertOrThrow("lumis_events", null, ContentValues().apply {
                    put("event_id", "avatar:purchase:${item.id}")
                    put("day_key", dayKey)
                    put("label", "Coleção: ${item.title}")
                    put("delta_units", -AvatarCollections.discountedUnits(item))
                    put("created_at", now)
                })
                db.insertOrThrow("avatar_inventory", null, ContentValues().apply {
                    put("item_id", item.id)
                    put("purchased_at", now)
                })
            }
            db.setTransactionSuccessful()
            return CollectionPurchaseResult.PURCHASED
        } finally { db.endTransaction() }
    }

    /** Equip the whole owned collection atomically. No partial change on rejection. */
    @Synchronized
    fun equipCollection(collectionId: String): Boolean {
        val collection = AvatarCollections.find(collectionId) ?: return false
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            if (!AvatarCollections.quote(collection, db.ownedAvatarIds()).complete) return false
            for (item in AvatarCollections.pieces(collection)) {
                check(db.insertWithOnConflict("avatar_equipped", null, ContentValues().apply {
                    put("slot", item.slot.name)
                    put("item_id", item.id)
                }, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
            }
            db.setTransactionSuccessful()
            return true
        } finally { db.endTransaction() }
    }

    private fun SQLiteDatabase.ownedAvatarIds(): Set<String> = buildSet {
        rawQuery("SELECT item_id FROM avatar_inventory", null).use { c ->
            while (c.moveToNext()) add(c.getString(0))
        }
    }

    @Synchronized
    fun equipAvatarItem(itemId: String): Boolean {
        val item = AvatarCatalog.find(itemId) ?: return false
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            if (item.priceUnits != 0 && db.longQuery(
                "SELECT COUNT(*) FROM avatar_inventory WHERE item_id = ?", arrayOf(itemId)
            ) == 0L) return false
            db.insertWithOnConflict("avatar_equipped", null, ContentValues().apply {
                put("slot", item.slot.name)
                put("item_id", itemId)
            }, SQLiteDatabase.CONFLICT_REPLACE).also { check(it != -1L) }
            db.setTransactionSuccessful()
            return true
        } finally { db.endTransaction() }
    }

    private fun SQLiteDatabase.insertEvent(
        id: String, dayKey: String, label: String, units: Int
    ) {
        if (units <= 0) return
        val values = ContentValues().apply {
            put("event_id", id)
            put("day_key", dayKey)
            put("label", label)
            put("delta_units", units)
            put("created_at", System.currentTimeMillis())
        }
        insertWithOnConflict("lumis_events", null, values, SQLiteDatabase.CONFLICT_IGNORE)
    }

    private fun SQLiteDatabase.longQuery(sql: String, args: Array<String>? = null): Long =
        rawQuery(sql, args).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
}

data class LumisEvent(val id: String, val label: String, val deltaUnits: Long, val dayKey: String)

data class LumisSnapshot(
    val balanceUnits: Long,
    val earnedTodayUnits: Long,
    val recentEvents: List<LumisEvent>
)

private class LumisDatabase(context: Context, databaseName: String) : SQLiteOpenHelper(
    context, databaseName, null, LumisSchema.VERSION
) {
    override fun onCreate(db: SQLiteDatabase) {
        LumisSchema.create.forEach { db.execSQL(it) }
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        check(oldVersion == 1 && newVersion == 2) { "Migração Lumis não suportada: $oldVersion -> $newVersion" }
        LumisSchema.upgrade1To2.forEach { db.execSQL(it) }
    }
}
