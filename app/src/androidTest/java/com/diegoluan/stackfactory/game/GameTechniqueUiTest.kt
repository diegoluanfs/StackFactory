package com.diegoluan.stackfactory.game

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.diegoluan.stackfactory.auth.AccountUiTestActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GameTechniqueUiTest {
    @get:Rule val compose = createAndroidComposeRule<AccountUiTestActivity>()

    @Test fun guideOpensShowsRealRulesAndCloses() {
        compose.setContent { Box(Modifier.fillMaxSize()) { StackTechniqueButton() } }
        compose.onNodeWithTag("sf_technique_open").performClick()
        compose.onNodeWithTag("sf_technique_title").assertIsDisplayed()
        compose.onNodeWithText("Tempo de reação").assertExists()
        compose.onNodeWithText("Estratégia de habilidades").assertExists()
        compose.onNodeWithTag("sf_technique_close").performClick()
        compose.onNodeWithTag("sf_technique_title").assertDoesNotExist()
        compose.onNodeWithTag("sf_technique_open").assertIsDisplayed()
    }
}
