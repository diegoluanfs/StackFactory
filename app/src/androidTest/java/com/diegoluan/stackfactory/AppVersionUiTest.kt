package com.diegoluan.stackfactory

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.content.pm.PackageInfoCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.diegoluan.stackfactory.auth.AccountUiTestActivity
import com.diegoluan.stackfactory.auth.StackLoginContent
import com.diegoluan.stackfactory.daily.DailyMissionManager
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppVersionUiTest {
    @get:Rule val compose = createAndroidComposeRule<AccountUiTestActivity>()

    @Suppress("DEPRECATION")
    private fun assertActualVersion() {
        val context = compose.activity
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        assertTrue("Installed package must have a version name", !info.versionName.isNullOrBlank())
        assertTrue("Installed package must have a positive version code", PackageInfoCompat.getLongVersionCode(info) > 0L)
        compose.onNodeWithTag("sf_app_version").assertIsDisplayed()
            .assertTextEquals("v${info.versionName} • build ${PackageInfoCompat.getLongVersionCode(info)}\nDEBUG")
    }

    @Test fun mainMenuDisplaysActualInstalledVersionWithoutScrolling() {
        val mission = DailyMissionManager(compose.activity).today()
        compose.setContent { Box(Modifier.fillMaxSize()) {
            StartScreen(mission = mission, streak = 0, onStartGame = {})
        } }
        assertActualVersion()
    }

    @Test fun loginDisplaysActualInstalledVersionBeforeAuthentication() {
        compose.setContent { StackLoginContent(false, null, false) }
        assertActualVersion()
    }
}
