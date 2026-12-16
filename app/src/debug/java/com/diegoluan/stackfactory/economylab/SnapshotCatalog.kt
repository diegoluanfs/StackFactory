package com.diegoluan.stackfactory.economylab

// Generated from the server catalog v1. Do not edit manually.
internal object SnapshotCatalog {
    const val version = "1"
    val items = mapOf(
        "body_a" to Pair("BODY", false),
        "body_b" to Pair("BODY", false),
        "head_basic" to Pair("HEAD", false),
        "head_helmet" to Pair("HEAD", true),
        "head_cap" to Pair("HEAD", true),
        "head_visor" to Pair("HEAD", true),
        "head_space" to Pair("HEAD", true),
        "top_basic" to Pair("TOP", false),
        "top_industrial" to Pair("TOP", true),
        "top_explorer" to Pair("TOP", true),
        "top_cyber" to Pair("TOP", true),
        "top_gold" to Pair("TOP", true),
        "legs_basic" to Pair("LEGS", false),
        "legs_cargo" to Pair("LEGS", true),
        "legs_tech" to Pair("LEGS", true),
        "legs_cyber" to Pair("LEGS", true),
        "legs_gold" to Pair("LEGS", true),
        "boots_basic" to Pair("BOOTS", false),
        "boots_work" to Pair("BOOTS", true),
        "boots_sport" to Pair("BOOTS", true),
        "boots_cyber" to Pair("BOOTS", true),
        "boots_gold" to Pair("BOOTS", true),
        "acc_none" to Pair("ACCESSORY", false),
        "acc_badge" to Pair("ACCESSORY", true),
        "acc_pack" to Pair("ACCESSORY", true),
        "acc_glasses" to Pair("ACCESSORY", true),
        "acc_core" to Pair("ACCESSORY", true),
        "scene_factory" to Pair("SCENE", false),
        "scene_forest" to Pair("SCENE", true),
        "scene_desert" to Pair("SCENE", true),
        "scene_space" to Pair("SCENE", true),
        "scene_neon" to Pair("SCENE", true)
    )
    val slots = items.values.map { it.first }.toSet()
}
