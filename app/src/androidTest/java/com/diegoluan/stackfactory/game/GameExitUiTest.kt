package com.diegoluan.stackfactory.game

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.diegoluan.stackfactory.auth.AccountUiTestActivity
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real GameScreen without login or remote integrations, only on disposable test devices. */
@RunWith(AndroidJUnit4::class)
class GameExitUiTest {
    @get:Rule val compose = createAndroidComposeRule<AccountUiTestActivity>()
    private fun node(tag: String) = compose.onNodeWithTag(tag)
    private val playing = mutableStateOf(true)
    private val completedScores = mutableListOf<Int>()
    private var exits = 0

    private fun mount() {
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                if (playing.value) GameScreen(
                    onBackToMenu = { exits++; playing.value = false },
                    onGameFinished = { completedScores.add(it) }
                ) else Text("Menu", modifier = Modifier.testTag("sf_returned_menu"))
            }
        }
        node(GameUiTags.HUD_MENU).assertIsDisplayed()
    }

    @Test fun hudCancelPreservesRunAndConfirmFinishesExactlyOnce() {
        mount()
        node(GameUiTags.HUD_MENU).performClick()
        node(GameUiTags.EXIT_TITLE).assertIsDisplayed()
        node(GameUiTags.EXIT_CANCEL).performClick()
        node(GameUiTags.EXIT_TITLE).assertDoesNotExist()
        node(GameUiTags.PAUSED_TITLE).assertDoesNotExist()
        node(GameUiTags.PAUSE).assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, exits); assertTrue(completedScores.isEmpty()) }
        node(GameUiTags.HUD_MENU).performClick()
        node(GameUiTags.EXIT_CONFIRM).performClick()
        node("sf_returned_menu").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, exits); assertEquals(listOf(0), completedScores) }
    }

    @Test fun pauseMenuCancelReturnsToPauseNotToGameplay() {
        mount()
        node(GameUiTags.PAUSE).performClick()
        node(GameUiTags.PAUSED_TITLE).assertIsDisplayed()
        node(GameUiTags.PAUSE_MENU).performClick()
        node(GameUiTags.EXIT_TITLE).assertIsDisplayed()
        node(GameUiTags.EXIT_CANCEL).performClick()
        node(GameUiTags.PAUSED_TITLE).assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, exits); assertTrue(completedScores.isEmpty()) }
        node(GameUiTags.RESUME).performClick()
        node(GameUiTags.PAUSE).assertIsDisplayed()
    }

    @Test fun systemBackOpensConfirmationAndBackAgainCancels() {
        mount()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        node(GameUiTags.EXIT_TITLE).assertIsDisplayed()
        Espresso.pressBack()
        node(GameUiTags.EXIT_TITLE).assertDoesNotExist()
        node(GameUiTags.PAUSE).assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, exits); assertTrue(completedScores.isEmpty()) }
    }
}
