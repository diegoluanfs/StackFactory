package com.diegoluan.stackfactory.auth

import android.app.KeyguardManager
import android.os.PowerManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class AccountUiTest {
    @get:Rule val compose = createAndroidComposeRule<AccountUiTestActivity>()
    private fun node(tag: String) = compose.onNodeWithTag(tag)

    @Before fun verifyResumedHost() {
        assertEquals("Account test host did not resume", Lifecycle.State.RESUMED,
            compose.activityRule.scenario.state)
        compose.activityRule.scenario.onActivity { activity ->
            assertFalse("Account test host is finishing", activity.isFinishing)
            assertTrue("Dedicated emulator display must be awake",
                activity.getSystemService(PowerManager::class.java)?.isInteractive == true)
            assertTrue("Unlock the dedicated emulator before running UI tests",
                activity.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false)
        }
    }

    /** Require a measured Compose root before exercising real account semantics. */
    private fun mount(content: @Composable () -> Unit) {
        val laidOut = AtomicBoolean(false)
        compose.setContent {
            Box(Modifier.fillMaxSize().testTag("sf_account_test_host").onGloballyPositioned {
                if (it.isAttached && it.size.width > 0 && it.size.height > 0) laidOut.set(true)
            }) { content() }
        }
        compose.waitUntil(timeoutMillis = 10_000) { laidOut.get() }
        node("sf_account_test_host").assertExists()
    }

    @Test fun dedicatedHostMountsComposeContent() {
        mount { Text("Account UI host", modifier = Modifier.testTag("sf_account_host_smoke")) }
        node("sf_account_host_smoke").assertIsDisplayed()
    }

    @Test fun loginActionsAndBusyState() {
        val busy = mutableStateOf(false)
        val actions = mutableListOf<String>()
        mount { StackLoginContent(busy.value, null, false, onGoogle = { actions.add("google") }) }
        node("sf_login_guest").assertDoesNotExist()
        node("sf_login_offline").assertDoesNotExist()
        node("sf_login_register").assertDoesNotExist()
        node("sf_email_switch_register").assertExists()
        node("sf_email_input").assertIsDisplayed()
        node("sf_password_input").assertIsDisplayed()
        node("sf_email_submit").assertIsNotEnabled()
        node("sf_login_email").assertDoesNotExist()
        node("sf_login_google").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("google"), actions); busy.value = true }
        for (tag in listOf("sf_login_google", "sf_email_input", "sf_password_input", "sf_email_switch_register", "sf_email_submit")) {
            node(tag).performScrollTo().assertIsNotEnabled()
        }
        node("sf_login_busy").performScrollTo().assertIsDisplayed()
    }

    @Test fun collisionRequiresExplicitChoice() {
        val actions = mutableListOf<String>()
        mount { StackLoginContent(false, "Conta existente", true,
            onExisting = { actions.add("existing") }, onCancelCollision = { actions.add("cancel") }) }
        node("sf_login_google").assertDoesNotExist()
        node("sf_login_error").performScrollTo().assertIsDisplayed()
        node("sf_login_cancel_collision").performScrollTo().performClick()
        node("sf_login_existing").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("cancel", "existing"), actions) }
    }

    @Test fun existingEmailLoginIsExplicitAndRequiresBothFields() {
        val actions = mutableListOf<Pair<String, String>>()
        mount { StackLoginContent(false, null, false,
            onEmail = { email, password -> actions.add(email to password) }) }
        node("sf_email_submit").performScrollTo().assertIsNotEnabled()
        node("sf_email_input").performScrollTo().performTextInput("example@example.invalid")
        node("sf_email_submit").performScrollTo().assertIsNotEnabled()
        node("sf_password_input").performScrollTo().performTextInput("synthetic-test-password")
        node("sf_email_submit").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("example@example.invalid" to "synthetic-test-password"), actions) }
    }

    @Test fun signupRequiresValidEmailAndMatchingPassword() {
        val actions = mutableListOf<Pair<String, String>>()
        mount { StackLoginContent(false, null, false,
            onRegister = { email, password -> actions.add(email to password) }) }
        node("sf_email_input").performScrollTo().performTextInput("example@example.invalid")
        node("sf_email_switch_register").performScrollTo().performClick()
        node("sf_email_input").performScrollTo().assertTextContains("example@example.invalid")
        node("sf_email_submit").performScrollTo().assertIsNotEnabled()
        node("sf_password_input").performScrollTo().performTextInput("synthetic-password")
        node("sf_email_submit").performScrollTo().assertIsNotEnabled()
        node("sf_confirm_password_input").performScrollTo().performTextInput("different-password")
        node("sf_email_submit").performScrollTo().assertIsNotEnabled()
        node("sf_confirm_password_input").performScrollTo().performTextReplacement("synthetic-password")
        node("sf_email_submit").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("example@example.invalid" to "synthetic-password"), actions) }
    }

    @Test fun failedSignupKeepsFormAndEmailForRetry() {
        val error = mutableStateOf<String?>(null)
        val busy = mutableStateOf(false)
        mount { StackLoginContent(busy.value, error.value, false,
            onRegister = { _, _ -> busy.value = true }) }
        node("sf_email_switch_register").performScrollTo().performClick()
        node("sf_email_input").performScrollTo().performTextInput("example@example.invalid")
        node("sf_password_input").performScrollTo().performTextInput("synthetic-password")
        node("sf_confirm_password_input").performScrollTo().performTextInput("synthetic-password")
        node("sf_email_submit").performScrollTo().performClick()
        node("sf_email_submit").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { busy.value = false; error.value = "Sem conexão" }
        node("sf_login_error").performScrollTo().assertTextContains("Sem conexão")
        node("sf_email_input").performScrollTo().assertTextContains("example@example.invalid")
        node("sf_email_submit").performScrollTo().assertIsEnabled()
        node("sf_email_switch_login").performScrollTo().performClick()
        node("sf_confirm_password_input").assertDoesNotExist()
        node("sf_email_submit").performScrollTo().assertIsNotEnabled()
        node("sf_email_input").performScrollTo().assertTextContains("example@example.invalid")
    }

    @Test fun debugErrorIsVisibleWithoutLosingRegistrationForm() {
        mount { StackLoginContent(false, "Método indisponível", false,
            diagnostic = "ERROR_OPERATION_NOT_ALLOWED", startInRegistration = true) }
        node("sf_email_input").assertExists()
        node("sf_confirm_password_input").assertExists()
        node("sf_auth_diagnostic").performScrollTo().assertTextContains("ERROR_OPERATION_NOT_ALLOWED", substring = true)
        node("sf_login_google").performScrollTo().assertIsEnabled()
    }

    @Test fun noDiagnosticWhenNotProvided() {
        mount { StackLoginContent(false, "Falha de conexão", false) }
        node("sf_auth_diagnostic").assertDoesNotExist()
    }

    @Test fun recoveryRequiresEmailButNotPassword() {
        val actions = mutableListOf<String>()
        mount { StackLoginContent(false, null, false, onReset = { actions.add(it) }) }
        node("sf_email_reset").performScrollTo().performClick()
        node("sf_password_input").assertDoesNotExist()
        node("sf_email_submit").performScrollTo().assertIsNotEnabled()
        node("sf_email_input").performScrollTo().performTextInput("example@example.invalid")
        node("sf_email_submit").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("example@example.invalid"), actions) }
    }

    @Test fun privacyCenterAvailableBeforeLogin() {
        mount { StackLoginContent(false, null, false) }
        node("sf_privacy_center").performScrollTo().performClick()
        node("sf_privacy_policy").assertIsDisplayed()
        node("sf_privacy_delete_web").performScrollTo().assertIsDisplayed()
    }

    @Test fun statisticsChoiceAlwaysExplicit() {
        val actions = mutableListOf<Boolean>()
        val open = mutableStateOf(true)
        mount {
            if (open.value) com.diegoluan.stackfactory.telemetry.StatisticsConsentDialog {
                actions.add(it); open.value = false
            }
        }
        compose.runOnIdle { assertTrue(actions.isEmpty()) }
        node("sf_stats_decline").performClick()
        compose.runOnIdle { assertEquals(listOf(false), actions); open.value = true }
        node("sf_stats_accept").performClick()
        compose.runOnIdle { assertEquals(listOf(false, true), actions) }
    }

    @Test fun logoutHasNoDeletionAction() {
        val open = mutableStateOf(true)
        val actions = mutableListOf<String>()
        mount { if (open.value) AccountSignOutDialog(true,
            { actions.add("logout"); open.value = false }, { actions.add("cancel"); open.value = false }) }
        node("sf_logout_delete").assertDoesNotExist()
        compose.onNodeWithText("Excluir conta", substring = true).assertDoesNotExist()
        node("sf_logout_cancel").performClick()
        compose.runOnIdle { assertEquals(listOf("cancel"), actions); open.value = true }
        node("sf_logout_confirm").performClick()
        compose.runOnIdle { assertEquals(listOf("cancel", "logout"), actions) }
        node("sf_logout_confirm").assertDoesNotExist()
    }

    @Test fun recoveryFeedbackAndRetryWithoutPassword() {
        val busy = mutableStateOf(false)
        val notice = mutableStateOf<String?>(null)
        val error = mutableStateOf<String?>(null)
        val requests = mutableListOf<String>()
        mount { StackLoginContent(busy.value, error.value, false, notice = notice.value,
            onReset = { requests.add(it); busy.value = true },
            onClearFeedback = { notice.value = null; error.value = null }) }
        node("sf_email_reset").performScrollTo().performClick()
        node("sf_email_input").performScrollTo().performTextInput("test@example.invalid")
        node("sf_email_submit").performScrollTo().performClick()
        node("sf_email_submit").assertIsNotEnabled()
        compose.runOnIdle { busy.value = false; error.value = "Sem conexão" }
        node("sf_login_error").performScrollTo().assertTextContains("Sem conexão")
        node("sf_email_submit").performScrollTo().performClick()
        compose.runOnIdle { busy.value = false; error.value = null; notice.value = "Solicitação recebida." }
        node("sf_login_notice").performScrollTo().assertIsDisplayed()
        node("sf_email_input").performScrollTo().assertTextContains("test@example.invalid")
        node("sf_password_input").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("test@example.invalid", "test@example.invalid"), requests) }
        node("sf_email_switch_login").performScrollTo().performClick()
        node("sf_login_notice").assertDoesNotExist()
        node("sf_password_input").assertExists()
    }
}
