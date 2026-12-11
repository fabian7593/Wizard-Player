package com.wizardskull.library.player.utils

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The old freeze watchdog reopening a stream (2026-11-02): a resumed episode must never go
 * back to the beginning because VLC still said 0 while it opened at the resume point.
 */
class FreezeResumePositionTest {

    @Test
    fun `a resumed episode that VLC still reports at 0 reopens at the resume point`() {
        assertEquals(1_461_000L, FreezeResumePosition.resumeAtMs(currentMs = 0, lastValidMs = 0, openedAtMs = 1_461_000))
        assertEquals(210_000L, FreezeResumePosition.resumeAtMs(currentMs = -1, lastValidMs = 0, openedAtMs = 210_000))
    }

    @Test
    fun `VLC's own time wins when it is valid`() {
        assertEquals(1_500_000L, FreezeResumePosition.resumeAtMs(currentMs = 1_500_000, lastValidMs = 1_499_000, openedAtMs = 1_461_000))
    }

    @Test
    fun `a stream that dropped to 0 after playing reopens where it was, not at the resume point`() {
        assertEquals(1_800_000L, FreezeResumePosition.resumeAtMs(currentMs = 0, lastValidMs = 1_800_000, openedAtMs = 1_461_000))
    }

    @Test
    fun `a title opened from the start goes back to the start only when nothing better is known`() {
        assertEquals(0L, FreezeResumePosition.resumeAtMs(currentMs = 0, lastValidMs = 0, openedAtMs = 0))
        assertEquals(42_000L, FreezeResumePosition.resumeAtMs(currentMs = -1, lastValidMs = 42_000, openedAtMs = 0))
    }
}
