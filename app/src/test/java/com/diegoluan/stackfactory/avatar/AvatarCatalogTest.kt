package com.diegoluan.stackfactory.avatar
import org.junit.Assert.*
import org.junit.Test
class AvatarCatalogTest {
    @Test fun catalogIsStableAndHasFreeDefaults() {
        assertEquals(32, AvatarCatalog.items.size)
        assertEquals(32, AvatarCatalog.items.map { it.id }.toSet().size)
        assertEquals(8, AvatarCatalog.items.count { it.priceUnits == 0 })
        assertTrue(AvatarCatalog.items.all { it.priceUnits >= 0 && it.id.matches(Regex("[a-z_]+")) })
        AvatarSlot.entries.forEach { slot -> assertEquals(0, AvatarCatalog.default(slot).priceUnits) }
    }
    @Test fun allOwnershipAndSlotCombinations() {
        for(slot in AvatarSlot.entries) for(item in AvatarCatalog.items) for(owned in listOf(false,true)) {
            val ids=if(owned)setOf(item.id)else emptySet()
            val selected=AvatarCatalog.equipped(slot,mapOf(slot to item.id),ids)
            assertEquals(if(slot==item.slot && (owned||item.priceUnits==0))item.id else AvatarCatalog.default(slot).id, selected.id)
        }
    }
    @Test fun missingCatalogItemFallsBack() {
        assertEquals("top_basic",AvatarCatalog.equipped(AvatarSlot.TOP,mapOf(AvatarSlot.TOP to "removed"),setOf("removed")).id)
    }
}
