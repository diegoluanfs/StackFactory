package com.diegoluan.stackfactory.avatar

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.diegoluan.stackfactory.checkin.CheckInState
import com.diegoluan.stackfactory.checkin.MedalTier
import com.diegoluan.stackfactory.lumis.LumisRepository
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AvatarCollectionsUiTest {
    @get:Rule val compose = createComposeRule()
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    private val name="sf_collections_ui_${UUID.randomUUID()}.db"
    private lateinit var repo: LumisRepository
    @Before fun setup() { repo=LumisRepository(context,name) }
    @After fun cleanup() { repo.close(); context.deleteDatabase(name) }
    private fun open(fund: Boolean) {
        if(fund) for(d in listOf("2026-12-06","2026-12-07")) repo.awardForProgress(CheckInState(100,MedalTier.GOLD,1,1,List(7){MedalTier.NONE},0,0,0,d))
        compose.setContent { AvatarStudioScreen(repo,{"2026-12-07"},{}) }
        waitTag("avatar_collections"); click("avatar_collections"); waitTag("collection_buy")
    }
    private fun node(tag:String)=compose.onNodeWithTag(tag)
    private fun waitTag(tag:String)=compose.waitUntil(15_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    private fun click(tag:String) { node(tag).performScrollTo().performClick() }
    @Test fun previewCancelPurchaseEquipAndReturn() {
        open(true)
        val before=repo.avatarInventory()
        click("collection_select_explorer"); assertEquals(before,repo.avatarInventory())
        click("collection_select_industrial")
        click("collection_buy"); node("collection_cancel").performClick(); assertEquals(before,repo.avatarInventory())
        click("collection_buy"); node("collection_confirm").performClick(); waitTag("collection_equip")
        assertEquals(20L,repo.avatarInventory().balanceUnits)
        click("collection_equip")
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Coleção equipada.").fetchSemanticsNodes().isNotEmpty() }
        node("collections_close").performClick(); waitTag("avatar_collections")
        assertEquals("top_industrial",repo.avatarInventory().equipped(AvatarSlot.TOP).id)
        node("avatar_balance").assertTextEquals("0,20 LM")
    }
    @Test fun insufficientFundsDoesNotAllowPurchase() {
        open(false)
        node("collection_buy").performScrollTo().assertIsNotEnabled()
        assertEquals(0L,repo.avatarInventory().balanceUnits)
        assertTrue(repo.avatarInventory().purchasedIds.isEmpty())
    }
}
