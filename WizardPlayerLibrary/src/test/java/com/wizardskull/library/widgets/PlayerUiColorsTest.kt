package com.wizardskull.library.widgets

import androidx.compose.ui.graphics.Color
import com.wizardskull.library.player.config.PlayerConfig
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The overlay's colors come from the host's [PlayerConfig]: its accent (the host's brand) on the
 * progress bar, the panels' checks and the resume prompt's ring, and its panel color. A host
 * that passes none gets the colors the player always had; the focus over video stays white.
 */
class PlayerUiColorsTest {

    private val defaults = PlayerConfig(videoItems = emptyList())

    @Test
    fun theConfigDefaultsAreTheColorsOfBefore() {
        assertEquals(0xFF3399FF.toInt(), defaults.accentColor)
        assertEquals(0xF2141B24.toInt(), defaults.panelColor)
        assertEquals(0xFFFFFFFF.toInt(), defaults.focusColor)
    }

    @Test
    fun withoutColorsFromTheHostTheOverlayIsAsBefore() {
        val colors = PlayerUiColors.of(defaults)
        assertEquals(Color(0xFF3399FF), colors.accent)
        assertEquals(Color(0xF2141B24), colors.panel)
        // The focus: a white pill with dark text and icon
        assertEquals(Color.White, colors.focusContainer)
        assertEquals(Color(0xFF0B0F14), colors.onFocus)
        assertEquals(Color.White.copy(alpha = 0.92f), colors.content)
        assertEquals(Color.White.copy(alpha = 0.30f), colors.track)
    }

    @Test
    fun theHostsBrandOnlyChangesTheAccentAndThePanel() {
        val branded = PlayerUiColors.of(defaults.copy(accentColor = 0xFFF8636E.toInt(), panelColor = 0xFF121927.toInt()))
        assertEquals(Color(0xFFF8636E), branded.accent)
        assertEquals(Color(0xFF121927), branded.panel)
        // The white focus, the text and the track stay
        val before = PlayerUiColors.of(defaults)
        assertEquals(before, branded.copy(accent = before.accent, panel = before.panel))
    }
}
