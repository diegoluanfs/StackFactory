package com.diegoluan.stackfactory.economylab

// Catalog v1 generated from src/catalog.json. No monetary authority on the device.
internal data class FactoryItem(val id:String,val title:String,val slot:String,val price:Long)
internal data class FactoryCollection(val id:String,val title:String,val ids:List<String>)
internal data class FactoryCount(val id:String,val owned:Int,val total:Int)
internal data class FactoryProgress(val paidOwned:Int,val paidTotal:Int,val level:String,val levelIndex:Int,val nextAt:Int?,val collections:List<FactoryCount>,val showcases:List<FactoryCount>)
internal object FactoryCatalog {
    val items=listOf(
        FactoryItem("body_a", "Operador A", "BODY", 0L),
        FactoryItem("body_b", "Operador B", "BODY", 0L),
        FactoryItem("head_basic", "Cabelo curto", "HEAD", 0L),
        FactoryItem("head_helmet", "Capacete industrial", "HEAD", 10L),
        FactoryItem("head_cap", "Boné técnico", "HEAD", 30L),
        FactoryItem("head_visor", "Visor cibernético", "HEAD", 100L),
        FactoryItem("head_space", "Capacete espacial", "HEAD", 250L),
        FactoryItem("top_basic", "Uniforme inicial", "TOP", 0L),
        FactoryItem("top_industrial", "Colete de segurança", "TOP", 10L),
        FactoryItem("top_explorer", "Explorador", "TOP", 50L),
        FactoryItem("top_cyber", "Jaqueta neon", "TOP", 150L),
        FactoryItem("top_gold", "Exotraje dourado", "TOP", 500L),
        FactoryItem("legs_basic", "Calça padrão", "LEGS", 0L),
        FactoryItem("legs_cargo", "Calça cargo", "LEGS", 10L),
        FactoryItem("legs_tech", "Calça técnica", "LEGS", 35L),
        FactoryItem("legs_cyber", "Calça neon", "LEGS", 100L),
        FactoryItem("legs_gold", "Blindagem dourada", "LEGS", 250L),
        FactoryItem("boots_basic", "Botas padrão", "BOOTS", 0L),
        FactoryItem("boots_work", "Botas industriais", "BOOTS", 10L),
        FactoryItem("boots_sport", "Tênis técnicos", "BOOTS", 30L),
        FactoryItem("boots_cyber", "Botas neon", "BOOTS", 100L),
        FactoryItem("boots_gold", "Botas de exotraje", "BOOTS", 250L),
        FactoryItem("acc_none", "Sem acessórios", "ACCESSORY", 0L),
        FactoryItem("acc_badge", "Crachá", "ACCESSORY", 10L),
        FactoryItem("acc_pack", "Mochila", "ACCESSORY", 40L),
        FactoryItem("acc_glasses", "Óculos técnicos", "ACCESSORY", 75L),
        FactoryItem("acc_core", "Núcleo de energia", "ACCESSORY", 200L),
        FactoryItem("scene_factory", "Oficina", "SCENE", 0L),
        FactoryItem("scene_forest", "Floresta", "SCENE", 75L),
        FactoryItem("scene_desert", "Deserto", "SCENE", 125L),
        FactoryItem("scene_space", "Estação orbital", "SCENE", 300L),
        FactoryItem("scene_neon", "Cidade neon", "SCENE", 500L)
    )
    val collections=listOf(
        FactoryCollection("industrial", "Operação industrial", listOf("head_helmet", "top_industrial", "legs_cargo", "boots_work", "acc_badge")),
        FactoryCollection("explorer", "Exploração", listOf("head_cap", "top_explorer", "legs_tech", "boots_sport", "acc_pack", "scene_forest")),
        FactoryCollection("cyber", "Neon tecnológico", listOf("head_visor", "top_cyber", "legs_cyber", "boots_cyber", "acc_glasses", "scene_neon")),
        FactoryCollection("gold", "Elite dourada", listOf("head_space", "top_gold", "legs_gold", "boots_gold", "acc_core", "scene_space"))
    )
    val showcases=listOf("headgear" to "HEAD","footwear" to "BOOTS","accessories" to "ACCESSORY","worlds" to "SCENE").map { (id,slot)->FactoryCollection(id,id,items.filter{it.slot==slot&&it.price>0}.map{it.id}) }
    val names=listOf("workshop","assembly","production","automation","empire")
    val thresholds=listOf(0,4,8,16,24)
    fun owned(a:AccountSnapshot,id:String)=items.any{it.id==id&&(it.price==0L||id in a.purchasedIds)}
    fun progress(snapshot:AccountSnapshot):FactoryProgress {
        val a=checkedSnapshot(snapshot);val n=a.purchasedIds.size;val i=thresholds.indexOfLast{it<=n}
        fun count(c:FactoryCollection)=FactoryCount(c.id,c.ids.count{owned(a,it)},c.ids.size)
        return FactoryProgress(n,items.count{it.price>0},names[i],i+1,thresholds.getOrNull(i+1),collections.map(::count),showcases.map(::count))
    }
    fun validateTransition(old:AccountSnapshot?,next:AccountSnapshot):AccountSnapshot {
        val a=checkedSnapshot(next);if(old!=null){check(a.revision>=old.revision){"STALE_FACTORY_ACCOUNT"};check(a.revision!=old.revision||a==old){"CONFLICTING_FACTORY_ACCOUNT"};check(a.purchasedIds.containsAll(old.purchasedIds)){"FACTORY_OWNERSHIP_REGRESSION"}};return a
    }
}
