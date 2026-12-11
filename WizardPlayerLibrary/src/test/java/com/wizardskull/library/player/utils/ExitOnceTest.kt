package com.wizardskull.library.player.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Leaving the player is reported to the host once. */
class ExitOnceTest {

    @Test
    fun onlyTheFirstExitIsReported() {
        val exits = mutableListOf<Long>()
        val exitOnce = ExitOnce { exits += it }
        assertFalse(exitOnce.hasExited)

        // Back at 774 s closes the screen; its ON_STOP (exitOnBackground) came right after
        exitOnce.exit(774)
        exitOnce.exit(775)

        assertEquals(listOf(774L), exits)
        assertTrue(exitOnce.hasExited)
    }
}
