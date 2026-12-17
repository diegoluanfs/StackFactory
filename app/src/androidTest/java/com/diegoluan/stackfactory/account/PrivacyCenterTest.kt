package com.diegoluan.stackfactory.account

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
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
        compose.onNodeWithTag("sf_privacy_delete_web").performClick()
        compose.runOnIdle { assertEquals(listOf(PrivacyLinks.POLICY, PrivacyLinks.DELETION), opened) }
    }

    @Test fun unavailableBrowserShowsCopyableAddress() {
        compose.setContent { PrivacyCenterDialog(onDismiss = {}, onOpenLink = { throw IllegalStateException("No browser") }) }
        compose.onNodeWithTag("sf_privacy_delete_web").performClick()
        compose.onNodeWithTag("sf_privacy_link_fallback").assertTextEquals(PrivacyLinks.DELETION)
    }
}
