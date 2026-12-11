package com.wizardskull.library.player.handler

import androidx.compose.material3.Text
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test

class InitialFocusTest {
    @get:Rule
    val compose = createComposeRule()

    /** The floating window's buttons ask for the controls while they are not drawn: it closed the app. */
    @Test
    fun askingForControlsThatAreNotDrawnDoesNotCrash() {
        compose.setContent {
            HandleInitialFocus(showControls = true, playFocusRequester = FocusRequester())
            Text("video")
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("video").assertIsDisplayed()
    }
}
