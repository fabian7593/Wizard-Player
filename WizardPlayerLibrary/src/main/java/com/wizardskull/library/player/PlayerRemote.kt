package com.wizardskull.library.player

import kotlinx.coroutines.flow.StateFlow

/**
 * What the host can do with the player from outside its screen (2026-10-27, picture-in-picture):
 * the floating window's own buttons (−10 s, play/pause, +10 s) and saving the position when
 * another title replaces this one. Handed to the host through
 * [WizardVideoPlayer]'s `onPlayerRemoteReady` once the player exists.
 */
interface PlayerRemote {
    /** Playing or paused, for the play/pause button of the floating window. */
    val isPlaying: StateFlow<Boolean>

    /** Where the video is now, in seconds. */
    fun currentPositionSeconds(): Long

    /** Same as the play/pause button on screen. */
    fun togglePlayPause()

    /** Same as the ±10 s buttons on screen (negative goes back). */
    fun seekBy(seconds: Int)
}
