package com.diegoluan.stackfactory.lumis

/** SQL compartilhado com testes de migração; SQLiteOpenHelper abre transação de upgrade. */
internal object LumisSchema {
    const val VERSION = 2
    const val DAILY = "CREATE TABLE lumis_daily_awards (day_key TEXT PRIMARY KEY NOT NULL, awarded_units INTEGER NOT NULL CHECK(awarded_units >= 0))"
    const val EVENTS = "CREATE TABLE lumis_events (event_id TEXT PRIMARY KEY NOT NULL, day_key TEXT NOT NULL, label TEXT NOT NULL, delta_units INTEGER NOT NULL CHECK(delta_units <> 0), created_at INTEGER NOT NULL)"
    const val INDEX = "CREATE INDEX ix_lumis_events_day ON lumis_events(day_key)"
    const val INVENTORY = "CREATE TABLE avatar_inventory (item_id TEXT PRIMARY KEY NOT NULL, purchased_at INTEGER NOT NULL)"
    const val EQUIPPED = "CREATE TABLE avatar_equipped (slot TEXT PRIMARY KEY NOT NULL, item_id TEXT NOT NULL)"
    val create = listOf(DAILY, EVENTS, INDEX, INVENTORY, EQUIPPED)
    val upgrade1To2 = listOf(
        "ALTER TABLE lumis_events RENAME TO lumis_events_v1",
        EVENTS,
        "INSERT INTO lumis_events(rowid,event_id,day_key,label,delta_units,created_at) SELECT rowid,event_id,day_key,label,delta_units,created_at FROM lumis_events_v1",
        "DROP TABLE lumis_events_v1", INDEX, INVENTORY, EQUIPPED
    )
}
