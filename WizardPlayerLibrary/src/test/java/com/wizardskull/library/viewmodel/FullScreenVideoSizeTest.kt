package com.wizardskull.library.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The full-screen size VLC draws for (2026-11-12): a size read while the home screen stood up
 * is turned around when the surface lies; any other case leaves VLC as it is.
 */
class FullScreenVideoSizeTest {

    @Test
    fun `a standing size with a lying surface is turned around`() {
        // The Honor of the test: the view was built in the background (1264x2736), the screen lies
        assertEquals(2736 to 1264, FullScreenVideoSize.correctedFor(1264, 2736, 2736, 1264))
    }

    @Test
    fun `a lying size with a standing surface is turned around too`() {
        assertEquals(1080 to 1920, FullScreenVideoSize.correctedFor(1920, 1080, 1080, 1920))
    }

    @Test
    fun `sizes lying the same way change nothing`() {
        // Normal playback, the TV, and a surface a bit smaller than the screen (bars, cutouts)
        assertNull(FullScreenVideoSize.correctedFor(2736, 1264, 2736, 1264))
        assertNull(FullScreenVideoSize.correctedFor(1920, 1080, 1920, 1080))
        assertNull(FullScreenVideoSize.correctedFor(2736, 1264, 2604, 1264))
    }

    @Test
    fun `unknown or square sizes change nothing`() {
        assertNull(FullScreenVideoSize.correctedFor(0, 0, 2736, 1264))
        assertNull(FullScreenVideoSize.correctedFor(1264, 2736, 0, 0))
        assertNull(FullScreenVideoSize.correctedFor(1000, 1000, 2736, 1264))
        assertNull(FullScreenVideoSize.correctedFor(1264, 2736, 1000, 1000))
    }
}
