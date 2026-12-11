package com.wizardskull.library.player.utils

/**
 * Where the old freeze watchdog (VideoViewModel.detectFreeze) reopens a stream it thinks
 * froze (2026-11-02). Resuming an episode at minute 24, VLC reports time 0 for a moment while
 * it opens at :start-time; when the 15 s check landed right then, the episode was reopened
 * from the beginning and the viewer lost their place (3 of 4 resumes on the TV emulator).
 *
 * The position, best first: VLC's own time when it is valid, else the last valid time VLC
 * reported for this Media, else where this Media was opened (the resume point). Never 0
 * unless the title really started at 0.
 *
 * Plain Kotlin so it is unit-tested (FreezeResumePositionTest).
 */
object FreezeResumePosition {

    /**
     * @param currentMs mediaPlayer.time now (-1 or 0 while VLC has no time)
     * @param lastValidMs the last time above 0 VLC reported for this Media (0 when none yet)
     * @param openedAtMs the position this Media was opened at (:start-time, 0 for the start)
     */
    fun resumeAtMs(currentMs: Long, lastValidMs: Long, openedAtMs: Long): Long = when {
        currentMs > 0 -> currentMs
        lastValidMs > 0 -> lastValidMs
        else -> openedAtMs.coerceAtLeast(0)
    }
}
