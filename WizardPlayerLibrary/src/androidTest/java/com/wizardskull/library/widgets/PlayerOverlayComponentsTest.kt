package com.wizardskull.library.widgets

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The player overlay building blocks: labeled buttons, the option panels and the resume
 * prompt (which replaced the blocking "continue watching?" dialog).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PlayerOverlayComponentsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val colors = PlayerUiColors(accent = Color(0xFF3399FF))

    /** Remote-control focus tests: a phone is in touch mode, where the focus does not show. */
    private fun assumeTv() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
        assumeTrue("D-pad test: runs on a TV", uiMode.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION)
    }

    @Test
    fun labeledButtonShowsItsTextAndClicks() {
        var clicks = 0
        composeRule.setContent {
            PlayerControlButton(
                icon = Icons.Default.Subtitles,
                label = "Audio y subtítulos",
                contentDescription = "Audio y subtítulos",
                onClick = { clicks++ },
                isTv = true,
                colors = colors,
                dimens = PlayerUiDimens.of(isTv = true)
            )
        }
        composeRule.onNodeWithText("Audio y subtítulos").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(1, clicks) }
    }

    @Test
    fun disabledButtonIgnoresClicks() {
        var clicks = 0
        composeRule.setContent {
            PlayerControlButton(
                icon = Icons.Default.Subtitles,
                contentDescription = "Subtítulos",
                onClick = { clicks++ },
                isTv = false,
                colors = colors,
                dimens = PlayerUiDimens.of(isTv = false),
                enabled = false
            )
        }
        composeRule.onNodeWithContentDescription("Subtítulos").performClick()
        composeRule.runOnIdle { assertEquals(0, clicks) }
    }

    @Test
    fun optionColumnMarksTheActiveOptionAndFocusesIt() {
        assumeTv()
        var selected by mutableStateOf(2)
        val options = listOf(
            PanelOption(-1, "Desactivados"),
            PanelOption(1, "Español"),
            PanelOption(2, "Inglés")
        )
        composeRule.setContent {
            Box {
                PanelOptionColumn(
                    options = options,
                    selectedId = selected,
                    onSelect = { selected = it.id },
                    isTv = true,
                    colors = colors,
                    takeInitialFocus = true
                )
            }
        }
        composeRule.waitUntil(3_000) {
            runCatching { composeRule.onNodeWithText("Inglés").assertIsFocused() }.isSuccess
        }
        composeRule.onNodeWithText("Inglés").assertIsSelected()
        composeRule.onNodeWithText("Español").assertIsNotSelected()

        composeRule.onNodeWithText("Desactivados").performClick()
        composeRule.runOnIdle { assertEquals(-1, selected) }
        composeRule.onNodeWithText("Desactivados").assertIsSelected()
    }

    @Test
    fun resumePromptFocusesStartOverAndHandlesOkAndBack() {
        assumeTv()
        var startOver = 0
        var dismissed = 0
        // Manual clock: with auto-advance the 60 s countdown would finish (and dismiss the
        // prompt) the moment the test waits for idle.
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            ResumePrompt(
                message = "Continuando desde 04:14",
                actionLabel = "Empezar de nuevo",
                isTv = true,
                colors = colors,
                dimens = PlayerUiDimens.of(isTv = true),
                onStartOver = { startOver++ },
                onDismiss = { dismissed++ },
                durationMs = 60_000
            )
        }
        // One OK must be enough: the action takes the focus by itself
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.onNodeWithText("Empezar de nuevo").assertIsFocused()
        composeRule.onNodeWithText("Empezar de nuevo").performKeyInput { pressKey(Key.Enter) }
        composeRule.runOnIdle { assertEquals(1, startOver) }

        composeRule.onNodeWithText("Empezar de nuevo").performKeyInput { pressKey(Key.Back) }
        composeRule.runOnIdle { assertEquals(1, dismissed) }
    }

    @Test
    fun resumePromptDismissesItselfAfterItsDuration() {
        var dismissed = 0
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            ResumePrompt(
                message = "Continuando desde 04:14",
                actionLabel = "Empezar de nuevo",
                isTv = false,
                colors = colors,
                dimens = PlayerUiDimens.of(isTv = false),
                onStartOver = {},
                onDismiss = { dismissed++ },
                durationMs = 2_000
            )
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.runOnIdle { assertEquals(0, dismissed) }
        composeRule.mainClock.advanceTimeBy(1_500)
        composeRule.runOnIdle { assertEquals(1, dismissed) }
    }
}
