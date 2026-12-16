package com.diegoluan.stackfactory.lumis

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.diegoluan.stackfactory.avatar.AvatarPurchaseResult
import com.diegoluan.stackfactory.checkin.CheckInState
import com.diegoluan.stackfactory.checkin.MedalTier
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WalletUiTest {
    @get:Rule val compose = createComposeRule()
    @Test fun emptyWalletShowsNoEvents() {
        compose.setContent { LumisWalletCard(LumisSnapshot(0,0,emptyList())) }
        compose.onNodeWithTag("sf_wallet_balance", useUnmergedTree = true).assertTextEquals("0,00 LM")
        compose.onNodeWithTag("sf_wallet_card").performClick()
        compose.onNodeWithTag("sf_wallet_empty").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("sf_wallet_close").performClick()
        compose.onNodeWithTag("sf_wallet_empty").assertDoesNotExist()
    }
    @Test fun balanceAndSignedEntriesFollowActualLocalRepository() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "sf_wallet_ui_${UUID.randomUUID()}.db"
        val day = "2026-12-07"
        try {
            LumisRepository(context,name).use { repo ->
                val state = mutableStateOf(repo.snapshot(day))
                compose.setContent { LumisWalletCard(state.value) }
                val gold = CheckInState(100,MedalTier.GOLD,1,1,List(7){MedalTier.NONE},0,0,0,day)
                assertEquals(30L, repo.awardForProgress(gold).balanceUnits)
                assertEquals(30L, repo.awardForProgress(gold).balanceUnits)
                assertEquals(AvatarPurchaseResult.PURCHASED, repo.purchaseAvatarItem("head_helmet",day))
                assertEquals(AvatarPurchaseResult.ALREADY_OWNED, repo.purchaseAvatarItem("head_helmet",day))
                val snapshot = repo.snapshot(day)
                assertEquals(20L,snapshot.balanceUnits)
                compose.runOnIdle { state.value = snapshot }
                compose.onNodeWithTag("sf_wallet_balance",useUnmergedTree=true).assertTextEquals("0,20 LM")
                compose.onNodeWithTag("sf_wallet_card").performClick()
                compose.onNodeWithTag("sf_wallet_detail_balance").assertTextEquals("0,20 LM")
                compose.onNodeWithText("-0,10 LM").performScrollTo().assertIsDisplayed()
                compose.onNodeWithText("+0,30 LM").performScrollTo().assertIsDisplayed()
                compose.onNodeWithTag("sf_wallet_close").performClick()
                assertEquals(snapshot,repo.snapshot(day))
            }
        } finally { context.deleteDatabase(name) }
    }
}
