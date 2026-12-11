package com.wizardskull.library.player.handler

import com.wizardskull.library.player.handler.LeavingScreen.Action
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the player does when its screen is left and comes back, with and without the floating window. */
class LeavingScreenTest {

    @Test
    fun leavingAsAlwaysPausesSavesAndRestores() {
        // Screen off, another app, the phone's home with the window turned off: as before it
        val leaving = LeavingScreen(keepPlayingWhenLeaving = { false })

        assertEquals(Action.PAUSE, leaving.onPause(isCasting = false))
        assertEquals(Action.SAVE_POSITION, leaving.onStop(isCasting = false))
        assertEquals(Action.RESTORE, leaving.onResume(isCasting = false))
    }

    @Test
    fun theFloatingWindowKeepsPlayingAndComesBackAsItWas() {
        val leaving = LeavingScreen(keepPlayingWhenLeaving = { true })

        assertEquals(Action.KEEP_PLAYING, leaving.onPause(isCasting = false))
        // Back to full screen: it never stopped, so nothing is restored (no jump back)
        assertEquals(Action.NOTHING, leaving.onResume(isCasting = false))
    }

    @Test
    fun closingTheFloatingWindowClosesThePlayerWithItsPosition() {
        val leaving = LeavingScreen(keepPlayingWhenLeaving = { true })

        leaving.onPause(isCasting = false)
        assertEquals(Action.EXIT, leaving.onStop(isCasting = false))
    }

    @Test
    fun afterTheWindowTheNextLeaveIsDecidedAgain() {
        var window = true
        val leaving = LeavingScreen(keepPlayingWhenLeaving = { window })

        leaving.onPause(isCasting = false)
        leaving.onResume(isCasting = false)
        // Back in full screen, the screen turns off: an ordinary pause, the player stays
        window = false
        assertEquals(Action.PAUSE, leaving.onPause(isCasting = false))
        assertEquals(Action.SAVE_POSITION, leaving.onStop(isCasting = false))
        assertEquals(Action.RESTORE, leaving.onResume(isCasting = false))
    }

    @Test
    fun castingNeverPausesOrExits() {
        val leaving = LeavingScreen(keepPlayingWhenLeaving = { false })

        assertEquals(Action.NOTHING, leaving.onPause(isCasting = true))
        assertEquals(Action.NOTHING, leaving.onStop(isCasting = true))
        assertEquals(Action.NOTHING, leaving.onResume(isCasting = true))
    }
}
