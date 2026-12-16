package com.diegoluan.stackfactory.avatar

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.diegoluan.stackfactory.checkin.CheckInState
import com.diegoluan.stackfactory.checkin.MedalTier
import com.diegoluan.stackfactory.lumis.LumisRepository
import org.junit.*
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AvatarStudioUiTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "sf_avatar_ui_${UUID.randomUUID()}.db"
    private val day = "2026-12-07"
    private lateinit var repo: LumisRepository
    @Before fun setup() { repo = LumisRepository(context,name) }
    @After fun cleanup() { repo.close(); context.deleteDatabase(name) }
    private fun open(funded: Boolean = true): androidx.compose.runtime.MutableState<Boolean> {
        if(funded) repo.awardForProgress(CheckInState(40,MedalTier.BRONZE,1,1,List(7){MedalTier.NONE},0,0,0,day))
        val shown = mutableStateOf(true)
        compose.setContent { if(shown.value) AvatarStudioScreen(repo,{day},{shown.value=false}) }
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("avatar_mesh").fetchSemanticsNodes().isNotEmpty() }
        return shown
    }
    private fun node(tag: String) = compose.onNodeWithTag(tag)
    private fun click(tag: String) { node(tag).performScrollTo().performClick() }
    private fun rendererStats(phase: String, reset: Boolean = false) {
        val inst=InstrumentationRegistry.getInstrumentation()
        fun shell(cmd: String): String = android.os.ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(cmd)).bufferedReader().use { it.readText() }
        val pkg=context.packageName
        if(reset) shell("dumpsys gfxinfo $pkg reset")
        val g=shell("dumpsys gfxinfo $pkg").lineSequence().filter { it.contains("Total frames rendered:") || it.contains("Janky frames:") || it.contains("percentile:") }.take(10).joinToString("\n")
        val m=shell("dumpsys meminfo $pkg").lineSequence().firstOrNull { it.contains("TOTAL PSS:") } ?: "PSS unavailable"
        inst.sendStatus(2,android.os.Bundle().apply { putString("stream","\nSF_AVATAR $phase\n$g\n$m\n") })
    }
    @Test fun rotationAndFallbackDoNotChangeInventory() {
        open()
        val before=repo.avatarInventory()
        rendererStats("BEFORE_ROTATIONS",true)
        click("avatar_rotate_right")
        node("avatar_mesh").assertContentDescriptionEquals("Avatar 3D, rotação 70 graus")
        repeat(8) { click("avatar_rotate_right") }
        rendererStats("AFTER_ROTATIONS")
        click("avatar_rotate_reset")
        node("avatar_mesh").assertContentDescriptionEquals("Avatar 3D, rotação 25 graus")
        click("avatar_toggle_renderer")
        node("avatar_vector").assertExists()
        click("avatar_toggle_renderer")
        node("avatar_mesh").assertExists()
        Assert.assertEquals(before,repo.avatarInventory())
    }
    @Test fun previewCancelBuyEquipAndReturn() {
        val shown=open()
        click("avatar_preview_top_industrial")
        Assert.assertEquals(10L,repo.avatarInventory().balanceUnits)
        Assert.assertEquals("top_basic",repo.avatarInventory().equipped(AvatarSlot.TOP).id)
        click("avatar_action_top_industrial")
        node("avatar_cancel_purchase").performClick()
        Assert.assertEquals(10L,repo.avatarInventory().balanceUnits)
        click("avatar_action_top_industrial")
        node("avatar_confirm_purchase").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Compra concluída. O item está no seu inventário.").fetchSemanticsNodes().isNotEmpty() }
        Assert.assertEquals(0L,repo.avatarInventory().balanceUnits)
        Assert.assertEquals(setOf("top_industrial"),repo.avatarInventory().purchasedIds)
        click("avatar_action_top_industrial")
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Personalização salva.").fetchSemanticsNodes().isNotEmpty() }
        node("avatar_close").performClick()
        compose.runOnIdle { Assert.assertFalse(shown.value); shown.value=true }
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("avatar_mesh").fetchSemanticsNodes().isNotEmpty() }
        node("avatar_action_top_industrial").assertDoesNotExist()
        LumisRepository(context,name).use { reopened ->
            Assert.assertEquals("top_industrial",reopened.avatarInventory().equipped(AvatarSlot.TOP).id)
            Assert.assertEquals(0L,reopened.avatarInventory().balanceUnits)
        }
    }
    @Test fun insufficientFundsAndOwnedFilter() {
        open(false)
        node("avatar_action_top_industrial").performScrollTo().assertIsNotEnabled()
        click("avatar_preview_top_industrial")
        Assert.assertTrue(repo.avatarInventory().purchasedIds.isEmpty())
        click("avatar_owned_only")
        node("avatar_action_top_industrial").assertDoesNotExist()
        Assert.assertEquals(0L,repo.avatarInventory().balanceUnits)
    }
}
