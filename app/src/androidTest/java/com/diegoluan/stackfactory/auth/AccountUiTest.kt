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
        mount {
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
        mount { StackLoginContent(false, "Conta existente", true, {}, {}, {},
            { actions.add("existing") }, { actions.add("keep") }) }
        node("sf_login_google").performScrollTo().assertIsNotEnabled()
        node("sf_login_error").performScrollTo().assertIsDisplayed()
        node("sf_login_keep_guest").performScrollTo().performClick()
        node("sf_login_existing").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("keep", "existing"), actions) }
    }
    @Test fun existingEmailLoginIsExplicitAndRequiresBothFields() {
        val actions = mutableListOf<Pair<String, String>>()
        mount {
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
        mount { StackLoginContent(false, null, false, {}, {}, {}, {}, {}) }
        node("sf_privacy_center").performScrollTo().performClick()
        node("sf_privacy_policy").assertIsDisplayed()
        node("sf_privacy_delete_web").assertIsDisplayed()
    }

    @Test fun logoutCancelAndConfirmAreDifferentFromDeletion() {
        val open = mutableStateOf(true)
        val actions = mutableListOf<String>()
        mount { if (open.value) AccountSignOutDialog(true,
            { actions.add("logout"); open.value = false }, { actions.add("cancel"); open.value = false },
            { actions.add("delete"); open.value = false }) }
        node("sf_logout_cancel").performClick()
        compose.runOnIdle { assertEquals(listOf("cancel"), actions); open.value = true }
        node("sf_logout_confirm").performClick()
        compose.runOnIdle { assertEquals(listOf("cancel", "logout"), actions) }
        node("sf_logout_confirm").assertDoesNotExist()
        compose.runOnIdle { open.value = true }
        node("sf_logout_delete").performClick()
        compose.runOnIdle { assertEquals(listOf("cancel", "logout", "delete"), actions) }
        node("sf_logout_delete").assertDoesNotExist()
    }
}
