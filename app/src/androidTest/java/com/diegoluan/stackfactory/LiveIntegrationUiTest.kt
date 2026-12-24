package com.diegoluan.stackfactory

import android.content.Intent
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.diegoluan.stackfactory.ads.AdReleasePolicy
import com.diegoluan.stackfactory.game.GameUiTags
import com.diegoluan.stackfactory.telemetry.StackTelemetry
import com.google.firebase.auth.FirebaseAuth
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Online smoke on a disposable emulator, not a real-ad or cloud-delivery certification. */
@RunWith(AndroidJUnit4::class)
class LiveIntegrationUiTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun authenticatedDemoGame() {
        val inst = InstrumentationRegistry.getInstrumentation()
        org.junit.Assume.assumeTrue("Explicit online demo run required",
            InstrumentationRegistry.getArguments().getString("sfLiveIntegration") == "demo-only")
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        val context = inst.targetContext
        check(context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0)
        val intent = Intent(context, MainActivity::class.java)
            .putExtra("sf_test_ads", true)
            .putExtra("sf_test_firebase", true)
            .putExtra("sf_test_telemetry", false)
        ActivityScenario.launch<MainActivity>(intent).use {
            // A human enters the dedicated test account and makes an explicit consent choice.
            // Never populate passwords, select an age or accept consent programmatically.
            compose.waitUntil(timeoutMillis = 240_000) {
                FirebaseAuth.getInstance().currentUser?.isAnonymous == false &&
                    StackTelemetry.isEnabled(context) &&
                    runCatching { compose.onAllNodesWithText("JOGAR").fetchSemanticsNodes().size == 1 }.getOrDefault(false)
            }
            assertTrue("Only official demo ads allowed", AdReleasePolicy.isDemo(context))
            compose.onNodeWithText("JOGAR").assertIsDisplayed().performClick()
            compose.onNodeWithTag(GameUiTags.HUD_MENU).assertIsDisplayed().performClick()
            compose.onNodeWithTag(GameUiTags.EXIT_TITLE).assertIsDisplayed()
            compose.onNodeWithTag(GameUiTags.EXIT_CONFIRM).performClick()
            compose.onNodeWithText("JOGAR").assertIsDisplayed()
            // Allow asynchronous SDK load callbacks. Never tap/show an ad from this test.
            SystemClock.sleep(45_000)
            assertTrue("Demo mode changed", AdReleasePolicy.isDemo(context))
        }
    }
}
