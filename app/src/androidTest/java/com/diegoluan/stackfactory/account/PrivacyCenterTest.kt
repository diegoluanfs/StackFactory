package com.diegoluan.stackfactory.account

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.compose.runtime.mutableStateOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrivacyCenterTest {
    @get:Rule val compose = createComposeRule()

    @Test fun bothPublicLinksAreAvailableWithoutAuthentication() {
        val opened = mutableListOf<String>()
        compose.setContent { PrivacyCenterDialog(onDismiss = {}, onOpenLink = { opened.add(it) }) }
        compose.onNodeWithTag("sf_privacy_policy").performClick()
        compose.onNodeWithTag("sf_privacy_delete_web").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(PrivacyLinks.POLICY, PrivacyLinks.DELETION), opened) }
    }

    @Test fun unavailableBrowserShowsCopyableAddress() {
        compose.setContent { PrivacyCenterDialog(onDismiss = {}, onOpenLink = { throw IllegalStateException("No browser") }) }
        compose.onNodeWithTag("sf_privacy_delete_web").performScrollTo().performClick()
        compose.onNodeWithTag("sf_privacy_link_fallback").performScrollTo().assertTextEquals(PrivacyLinks.DELETION)
    }
    @Test fun signedInCenterHasOnlyNativeDeletionEntry() {
        val opened = mutableListOf<String>()
        var requests = 0
        compose.setContent {
            PrivacyCenterDialog(onDismiss = {}, onOpenLink = { opened.add(it) }, onRequestDeletion = { requests++ })
        }
        compose.onNodeWithTag("sf_privacy_delete_account").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithTag("sf_privacy_delete_web").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, requests); assertTrue(opened.isEmpty()) }
    }

    @Test fun deletionRequiresExplicitConfirmationAndCanBeCancelled() {
        val open = mutableStateOf(true)
        var requests = 0
        compose.setContent {
            if (open.value) AccountDeletionConfirmation(onDismiss = { open.value = false },
                onRequest = { requests++ })
        }
        compose.onNodeWithTag("sf_delete_submit").assertIsNotEnabled()
        compose.onNodeWithTag("sf_delete_confirmation").performScrollTo().performTextInput("EXCLU")
        compose.onNodeWithTag("sf_delete_submit").assertIsNotEnabled()
        compose.onNodeWithTag("sf_delete_cancel").performClick()
        compose.runOnIdle { assertEquals(0, requests); open.value = true }
        compose.onNodeWithTag("sf_delete_submit").assertIsNotEnabled()
        compose.onNodeWithTag("sf_delete_confirmation").performScrollTo().performTextInput("EXCLUIR")
        compose.onNodeWithTag("sf_delete_submit").assertIsEnabled().performClick()
        compose.onNodeWithTag("sf_delete_submit").assertIsNotEnabled()
        compose.onNodeWithTag("sf_delete_cancel").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(1, requests) }
    }

    @Test fun failedDeletionRequiresNewConfirmationAndSuccessCannotResubmit() {
        var requests = 0
        compose.setContent {
            AccountDeletionConfirmation(onDismiss = {}, onRequest = { complete ->
                requests++
                if (requests == 1) complete(false, "Falha de rede") else complete(true, "Solicitação registrada")
            })
        }
        compose.onNodeWithTag("sf_delete_confirmation").performScrollTo().performTextInput("EXCLUIR")
        compose.onNodeWithTag("sf_delete_submit").performClick()
        compose.onNodeWithTag("sf_delete_result").assertTextEquals("Falha de rede")
        compose.onNodeWithTag("sf_delete_submit").assertIsNotEnabled()
        compose.onNodeWithTag("sf_delete_confirmation").performScrollTo().performTextInput("EXCLUIR")
        compose.onNodeWithTag("sf_delete_submit").performClick()
        compose.onNodeWithTag("sf_delete_submit").assertDoesNotExist()
        compose.onNodeWithTag("sf_delete_result").assertTextEquals("Solicitação registrada")
        compose.runOnIdle { assertEquals(2, requests) }
    }
}
