package com.diegoluan.stackfactory.avatar

/** IDs persistentes: nunca reutilizar um ID publicado para outro item. */
enum class AvatarSlot(val title: String) {
    BODY("Corpo"), HEAD("Cabeça"), TOP("Uniforme"), LEGS("Calças"),
    BOOTS("Calçados"), ACCESSORY("Acessórios"), SCENE("Cenário")
}
enum class AvatarRarity(val title: String) { COMMON("Comum"), UNCOMMON("Incomum"), RARE("Raro"), EPIC("Épico"), LEGENDARY("Lendário") }
data class AvatarItem(
    val id: String, val slot: AvatarSlot, val title: String, val priceUnits: Int,
    val rarity: AvatarRarity, val color: Long, val variant: Int
)
object AvatarCatalog {
    private fun item(slot: AvatarSlot, id: String, title: String, price: Int, color: Long, variant: Int) =
        AvatarItem(id, slot, title, price, when {
            price >= 500 -> AvatarRarity.LEGENDARY
            price >= 150 -> AvatarRarity.EPIC
            price >= 75 -> AvatarRarity.RARE
            price >= 30 -> AvatarRarity.UNCOMMON
            else -> AvatarRarity.COMMON
        }, color, variant)
    val items = listOf(
        item(AvatarSlot.BODY,"body_a","Operador A",0,0xFFCF9871,0),
        item(AvatarSlot.BODY,"body_b","Operador B",0,0xFF986447,1),
        item(AvatarSlot.HEAD,"head_basic","Cabelo curto",0,0xFF3A2C29,0),
        item(AvatarSlot.HEAD,"head_helmet","Capacete industrial",10,0xFFFFBD43,1),
        item(AvatarSlot.HEAD,"head_cap","Boné técnico",30,0xFF4B8FF2,2),
        item(AvatarSlot.HEAD,"head_visor","Visor cibernético",100,0xFF58E6E4,3),
        item(AvatarSlot.HEAD,"head_space","Capacete espacial",250,0xFFF0F5FF,4),
        item(AvatarSlot.TOP,"top_basic","Uniforme inicial",0,0xFF426D95,0),
        item(AvatarSlot.TOP,"top_industrial","Colete de segurança",10,0xFFFF932D,1),
        item(AvatarSlot.TOP,"top_explorer","Explorador",50,0xFF548D70,2),
        item(AvatarSlot.TOP,"top_cyber","Jaqueta neon",150,0xFF7857DE,3),
        item(AvatarSlot.TOP,"top_gold","Exotraje dourado",500,0xFFD9AB43,4),
        item(AvatarSlot.LEGS,"legs_basic","Calça padrão",0,0xFF34445C,0),
        item(AvatarSlot.LEGS,"legs_cargo","Calça cargo",10,0xFF596C57,1),
        item(AvatarSlot.LEGS,"legs_tech","Calça técnica",35,0xFF4C88B5,2),
        item(AvatarSlot.LEGS,"legs_cyber","Calça neon",100,0xFF6650A8,3),
        item(AvatarSlot.LEGS,"legs_gold","Blindagem dourada",250,0xFFB78C35,4),
        item(AvatarSlot.BOOTS,"boots_basic","Botas padrão",0,0xFF263345,0),
        item(AvatarSlot.BOOTS,"boots_work","Botas industriais",10,0xFF886B4B,1),
        item(AvatarSlot.BOOTS,"boots_sport","Tênis técnicos",30,0xFFB8CFDF,2),
        item(AvatarSlot.BOOTS,"boots_cyber","Botas neon",100,0xFF6655D3,3),
        item(AvatarSlot.BOOTS,"boots_gold","Botas de exotraje",250,0xFFD1A049,4),
        item(AvatarSlot.ACCESSORY,"acc_none","Sem acessórios",0,0xFF64748B,0),
        item(AvatarSlot.ACCESSORY,"acc_badge","Crachá",10,0xFF4BE3B5,1),
        item(AvatarSlot.ACCESSORY,"acc_pack","Mochila",40,0xFFDB9851,2),
        item(AvatarSlot.ACCESSORY,"acc_glasses","Óculos técnicos",75,0xFF53C9F4,3),
        item(AvatarSlot.ACCESSORY,"acc_core","Núcleo de energia",200,0xFFBDA0FF,4),
        item(AvatarSlot.SCENE,"scene_factory","Oficina",0,0xFF22364C,0),
        item(AvatarSlot.SCENE,"scene_forest","Floresta",75,0xFF234B42,1),
        item(AvatarSlot.SCENE,"scene_desert","Deserto",125,0xFF89694C,2),
        item(AvatarSlot.SCENE,"scene_space","Estação orbital",300,0xFF262445,3),
        item(AvatarSlot.SCENE,"scene_neon","Cidade neon",500,0xFF382954,4)
    )
    private val byId = items.associateBy { it.id }
    fun find(id: String): AvatarItem? = byId[id]
    fun default(slot: AvatarSlot): AvatarItem = items.first { it.slot == slot && it.priceUnits == 0 }
    fun owned(item: AvatarItem, purchasedIds: Set<String>): Boolean = item.priceUnits == 0 || item.id in purchasedIds
    fun equipped(slot: AvatarSlot, ids: Map<AvatarSlot,String>, purchasedIds: Set<String>): AvatarItem =
        ids[slot]?.let(::find)?.takeIf { it.slot == slot && owned(it, purchasedIds) } ?: default(slot)
}
data class AvatarInventory(val balanceUnits: Long, val purchasedIds: Set<String>, val equippedIds: Map<AvatarSlot,String>) {
    fun owns(item: AvatarItem) = AvatarCatalog.owned(item, purchasedIds)
    fun equipped(slot: AvatarSlot) = AvatarCatalog.equipped(slot, equippedIds, purchasedIds)
}
enum class AvatarPurchaseResult { PURCHASED, ALREADY_OWNED, INSUFFICIENT_FUNDS, UNKNOWN_ITEM }
