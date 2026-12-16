package com.diegoluan.stackfactory.lumis

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.diegoluan.lumis.*
import com.diegoluan.stackfactory.avatar.AvatarPurchaseResult
import com.diegoluan.stackfactory.checkin.CheckInState
import com.diegoluan.stackfactory.checkin.MedalTier
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CoreResilienceAndroidTest {
    @get:Rule val compose = createComposeRule()
    @Test fun isolatedWalletsAndReopen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val a = LumisIsolation.localWallet("test-a-${UUID.randomUUID()}")
        val b = LumisIsolation.localWallet("test-b-${UUID.randomUUID()}")
        val day = "2026-12-07"
        val gold = CheckInState(100, MedalTier.GOLD, 1, 1, List(7) { MedalTier.NONE }, 0, 0, 0, day)
        try {
            LumisRepository(context, a).use { repo ->
                assertEquals(30L, repo.awardForProgress(gold).balanceUnits)
                assertEquals(AvatarPurchaseResult.PURCHASED, repo.purchaseAvatarItem("head_helmet", day))
            }
            LumisRepository(context, b).use { repo -> assertEquals(0L, repo.snapshot(day).balanceUnits) }
            LumisRepository(context, a).use { repo -> assertEquals(20L, repo.snapshot(day).balanceUnits) }
        } finally { context.deleteDatabase(a); context.deleteDatabase(b) }
    }
    @Test fun durableCacheSeparatedByUid() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val a = "test-a-${UUID.randomUUID()}"; val b = "test-b-${UUID.randomUUID()}"
        val profile = ConfirmedProfile(4, "classic", "Teste", listOf("classic"))
        try {
            AndroidProfileCache(context).write(a, profile)
            val restarted = AndroidProfileCache(context)
            assertEquals(profile, restarted.read(a)); assertNull(restarted.read(b))
        } finally {
            val dir = File(context.noBackupFilesDir, "lumis_profiles_v1")
            android.util.AtomicFile(File(dir, LumisIsolation.uidKey(a) + ".json")).delete()
            android.util.AtomicFile(File(dir, LumisIsolation.uidKey(b) + ".json")).delete()
        }
    }
    @Test fun cachedProfileRemovedOnLogoutAndShowsOffline() {
        val state = mutableStateOf(CoreView(CoreStatus.RETRY_WAIT, ConfirmedProfile(1, "classic", "Teste", listOf("classic")), 10))
        compose.setContent { CoreProfileCard(state.value) {} }
        compose.onNodeWithTag("sf_core_status").assertTextContains("Core indisponível", substring = true)
        compose.onNodeWithText("Último perfil confirmado:", substring = true).assertIsDisplayed()
        compose.runOnIdle { state.value = CoreView(CoreStatus.VISITOR) }
        compose.onNodeWithText("Último perfil confirmado:", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("sf_core_status").assertTextContains("Visitante", substring = true)
    }
}
