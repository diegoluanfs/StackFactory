package com.diegoluan.stackfactory.avatar

import org.junit.Assert.*
import org.junit.Test

class AvatarCollectionsTest {
    @Test fun everySubsetQuotesOnlyMissingPieces() {
        for (collection in AvatarCollections.all) {
            val pieces = AvatarCollections.pieces(collection)
            assertEquals(pieces.size, pieces.map { it.slot }.distinct().size)
            assertTrue(pieces.all { it.priceUnits > 0 })
            for (mask in 0 until (1 shl pieces.size)) {
                val owned = pieces.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.map { it.id }.toSet()
                val missing = pieces.filter { it.id !in owned }
                val quote = AvatarCollections.quote(collection, owned)
                assertEquals(missing, quote.missing)
                assertEquals(missing.sumOf { it.priceUnits.toLong() * 80 / 100 }, quote.costUnits)
                assertEquals(missing.sumOf { it.priceUnits.toLong() }, quote.regularUnits)
                assertEquals(missing.isEmpty(), quote.complete)
            }
        }
    }
    @Test fun previewPreservesSlotsNotInCollection() {
        val inv = AvatarInventory(100, emptySet(), mapOf(AvatarSlot.BODY to "body_b"))
        val collection = AvatarCollections.find("industrial")!!
        val preview = AvatarCollections.preview(collection, inv)
        assertEquals("body_b", preview.getValue(AvatarSlot.BODY).id)
        assertEquals("top_industrial", preview.getValue(AvatarSlot.TOP).id)
        assertEquals("top_basic", inv.equipped(AvatarSlot.TOP).id)
        assertEquals(40L, AvatarCollections.quote(collection, emptySet()).costUnits)
        assertEquals(32L, AvatarCollections.quote(collection, setOf("head_helmet")).costUnits)
    }
}
