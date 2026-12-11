package com.wizardskull.library.utils

import org.junit.Assert.assertEquals
import org.junit.Test

/** The player's clock labels (current time, duration, "Continuando desde…"). */
class FormatTimeTest {

    @Test
    fun underAnHourShowsMinutesAndSeconds() {
        assertEquals("00:00", GeneralUtils.formatTime(0))
        assertEquals("12:02", GeneralUtils.formatTime(722))
        assertEquals("59:59", GeneralUtils.formatTime(3_599))
    }

    @Test
    fun fromAnHourShowsHours() {
        assertEquals("01:00:00", GeneralUtils.formatTime(3_600))
        assertEquals("01:44:40", GeneralUtils.formatTime(6_280))
    }

    @Test
    fun anUnknownPositionShowsZero() {
        // LibVLC's -1 while the stream opens used to read "00:-1"
        assertEquals("00:00", GeneralUtils.formatTime(-1))
        assertEquals("00:00", GeneralUtils.formatTime(-3_700))
    }
}
