package com.diegoluan.stackfactory.auth

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountUiTest {
    @get:Rule val compose = createComposeRule()
    private fun node(tag: String) = compose.onNodeWithTag(tag)
    @Test fun loginActionsAndBusyState() {
        val busy = mutableStateOf(false)
        val actions = mutableListOf<String>()
        compose.setContent {
            StackLoginContent(busy.value, null, false,
                { actions.add("google") }, { actions.add("guest") }, { actions.add("offline") }, {}, {})
        }
        for (name in listOf("google", "guest", "offline")) node("sf_login_$name").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("google", "guest", "offline"), actions); busy.value = true }
        for (name in listOf("google", "guest", "offline")) node("sf_login_$name").performScrollTo().assertIsNotEnabled()
        node("sf_login_busy").performScrollTo().assertIsDisplayed()
    }
    @Test fun collisionRequiresExplicitChoice() {
        val actions = mutableListOf<String>()
        compose.setContent { StackLoginContent(false, "Conta existente", true, {}, {}, {},
            { actions.add("existing") }, { actions.add("keep") }) }
        node("sf_login_google").performScrollTo().assertIsNotEnabled()
        node("sf_login_error").performScrollTo().assertIsDisplayed()
        node("sf_login_keep_guest").performScrollTo().performClick()
        node("sf_login_existing").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("keep", "existing"), actions) }
    }
    @Test fun existingEmailLoginIsExplicitAndRequiresBothFields() {
        val actions = mutableListOf<Pair<String, String>>()
        compose.setContent {
            StackLoginContent(false, null, false, {}, {}, {}, {}, {},
                onEmail = { email, password -> actions.add(email to password) })
        }
        node("sf_login_email").performScrollTo().performClick()
        node("sf_email_submit").assertIsNotEnabled()
        node("sf_email_input").performTextInput("example@example.invalid")
        node("sf_email_submit").assertIsNotEnabled()
        node("sf_password_input").performTextInput("synthetic-test-password")
        node("sf_email_submit").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("example@example.invalid" to "synthetic-test-password"), actions) }
        node("sf_password_input").assertDoesNotExist()
    }

    @Test fun privacyCenterAvailableBeforeLogin() {
        compose.setContent { StackLoginContent(false, null, false, {}, {}, {}, {}, {}) }
        node("sf_privacy_center").performScrollTo().performClick()
        node("sf_privacy_policy").assertIsDisplayed()
        node("sf_privacy_delete_web").assertIsDisplayed()
    }

    @Test fun logoutCancelAndConfirmAreDifferentFromDeletion() {
        val open = mutableStateOf(true)
        val actions = mutableListOf<String>()
        compose.setContent { if (open.value) AccountSignOutDialog(true,
            { actions.add("logout"); open.value = false }, { actions.add("cancel"); open.value = false },
            { actions.add("delete"); open.value = false }) }
        node("sf_logout_cancel").performClick()
        compose.runOnIdle { assertEquals(listOf("cancel"), actions); open.value = true }
        node("sf_logout_confirm").performClick()
        compose.runOnIdle { assertEquals(listOf("cancel", "logout"), actions) }
        node("sf_logout_confirm").assertDoesNotExist()
    }
}
