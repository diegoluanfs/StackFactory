package com.diegoluan.stackfactory.economylab

import com.diegoluan.stackfactory.avatar.AvatarCatalog
import com.diegoluan.stackfactory.avatar.AvatarSlot
import com.diegoluan.stackfactory.avatar.AvatarItem

/** Reuses the real Phase 2 avatar catalog and renderer, without touching LumisRepository. */
internal fun factoryOutfit(snapshot:AccountSnapshot):Map<AvatarSlot,AvatarItem>{
    val a=checkedSnapshot(snapshot)
    return AvatarSlot.entries.associateWith { slot ->
        val id=a.equippedIds.getValue(slot.name)
        val item=checkNotNull(AvatarCatalog.find(id));check(item.slot==slot&&AvatarCatalog.owned(item,a.purchasedIds));item
    }
}
