package com.diegoluan.stackfactory.avatar

/** Stable bundle IDs. Existing item IDs, prices and ownership are unchanged. */
data class AvatarCollection(val id: String, val title: String, val itemIds: List<String>)
data class CollectionQuote(val missing: List<AvatarItem>, val regularUnits: Long, val costUnits: Long) {
    val savingsUnits: Long get() = regularUnits - costUnits
    val complete: Boolean get() = missing.isEmpty()
}
enum class CollectionPurchaseResult { PURCHASED, ALREADY_OWNED, INSUFFICIENT_FUNDS, PRICE_CHANGED, UNKNOWN_COLLECTION }
object AvatarCollections {
    val all = listOf(
        AvatarCollection("industrial", "Operação industrial", listOf("head_helmet", "top_industrial", "legs_cargo", "boots_work", "acc_badge")),
        AvatarCollection("explorer", "Exploração", listOf("head_cap", "top_explorer", "legs_tech", "boots_sport", "acc_pack", "scene_forest")),
        AvatarCollection("cyber", "Neon tecnológico", listOf("head_visor", "top_cyber", "legs_cyber", "boots_cyber", "acc_glasses", "scene_neon")),
        AvatarCollection("gold", "Elite dourada", listOf("head_space", "top_gold", "legs_gold", "boots_gold", "acc_core", "scene_space"))
    )
    private val byId = all.associateBy { it.id }
    fun find(id: String): AvatarCollection? = byId[id]
    fun pieces(collection: AvatarCollection): List<AvatarItem> = collection.itemIds.map { requireNotNull(AvatarCatalog.find(it)) }
    // Price is exact integer centilumis; floor per piece, never below one unit.
    fun discountedUnits(item: AvatarItem): Long = if (item.priceUnits == 0) 0 else (item.priceUnits.toLong() * 80 / 100).coerceAtLeast(1)
    fun quote(collection: AvatarCollection, owned: Set<String>): CollectionQuote {
        val missing = pieces(collection).filterNot { AvatarCatalog.owned(it, owned) }
        return CollectionQuote(missing, missing.sumOf { it.priceUnits.toLong() }, missing.sumOf(::discountedUnits))
    }
    fun preview(collection: AvatarCollection, inventory: AvatarInventory): Map<AvatarSlot, AvatarItem> {
        val set = pieces(collection).associateBy { it.slot }
        return AvatarSlot.entries.associateWith { set[it] ?: inventory.equipped(it) }
    }
}
