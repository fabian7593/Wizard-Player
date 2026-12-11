package com.wizardskull.library.player.handler

/**
 * What the player does when its screen is left and when it comes back ([HandleAppLifecycle]).
 *
 * As always: leaving pauses (ON_PAUSE), stopping saves the position (ON_STOP) and coming back
 * restores it (ON_RESUME); while casting nothing pauses. The floating window (2026-10-27):
 * when [keepPlayingWhenLeaving] says so at ON_PAUSE the video keeps playing; the ON_RESUME after
 * it (back to full screen) has nothing to restore, and an ON_STOP before that (the window was
 * closed, or the screen turned off) closes the player with its position saved.
 */
internal class LeavingScreen(private val keepPlayingWhenLeaving: () -> Boolean) {

    enum class Action { PAUSE, KEEP_PLAYING, RESTORE, SAVE_POSITION, EXIT, NOTHING }

    /** The last ON_PAUSE kept the video playing. */
    private var keptPlaying = false

    fun onPause(isCasting: Boolean): Action = when {
        isCasting -> Action.NOTHING
        keepPlayingWhenLeaving() -> {
            keptPlaying = true
            Action.KEEP_PLAYING
        }
        else -> Action.PAUSE
    }

    fun onResume(isCasting: Boolean): Action = when {
        keptPlaying -> {
            keptPlaying = false
            Action.NOTHING
        }
        isCasting -> Action.NOTHING
        else -> Action.RESTORE
    }

    fun onStop(isCasting: Boolean): Action = when {
        keptPlaying -> {
            keptPlaying = false
            Action.EXIT
        }
        isCasting -> Action.NOTHING
        else -> Action.SAVE_POSITION
    }
}
