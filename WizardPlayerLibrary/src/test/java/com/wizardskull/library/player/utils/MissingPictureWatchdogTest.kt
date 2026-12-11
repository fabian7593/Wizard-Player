package com.wizardskull.library.player.utils

import com.wizardskull.library.player.utils.MissingPictureWatchdog.Sample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The black-screen watchdog (2026-11-02): it must never act on normal playback, only on
 * sound playing with no picture for 6 s of real playback, and only once per title.
 */
class MissingPictureWatchdogTest {

    private val title = "http://server/series/user/pass/1234.mkv"

    /**
     * One reading per second for [seconds] seconds of playback starting at [fromSecond]: the
     * clock advances a second per reading and the sound plays 40 buffers per second.
     */
    private fun playback(
        seconds: Int,
        fromSecond: Int = 0,
        conditionsOk: (Int) -> Boolean = { true },
        hasVideoTrack: Boolean = true,
        voutCount: (Int) -> Int = { 0 },
        displayedPictures: (Int) -> Int = { 0 },
        playedAudioBuffers: (Int) -> Int = { it * 40 + 40 },
        positionMs: (Int) -> Long = { 240_000L + it * 1_000L }
    ): List<Sample> = (fromSecond until fromSecond + seconds).map { second ->
        Sample(
            nowMs = 1_000_000L + second * 1_000L,
            positionMs = positionMs(second),
            conditionsOk = conditionsOk(second),
            hasVideoTrack = hasVideoTrack,
            voutCount = voutCount(second),
            displayedPictures = displayedPictures(second),
            playedAudioBuffers = playedAudioBuffers(second)
        )
    }

    private fun MissingPictureWatchdog.firings(samples: List<Sample>, titleKey: String = title): List<Int> =
        samples.mapIndexedNotNull { index, sample -> index.takeIf { onSample(titleKey, sample) } }

    // ── Normal playback: never ───────────────────────────────────────────────

    @Test
    fun normalPlaybackWithVideoOutputAndPicturesNeverFires() {
        val samples = playback(
            seconds = 600,
            voutCount = { if (it >= 1) 1 else 0 },
            displayedPictures = { it * 24 }
        )
        assertTrue(MissingPictureWatchdog().firings(samples).isEmpty())
    }

    @Test
    fun picturesShownWithoutTheVoutEventReachingUsNeverFires() {
        // The Vout event got lost (count stays 0) but VLC shows pictures
        val samples = playback(seconds = 600, voutCount = { 0 }, displayedPictures = { 10 + it * 24 })
        assertTrue(MissingPictureWatchdog().firings(samples).isEmpty())
    }

    @Test
    fun aVoutWithStatsThatShowNoPicturesNeverFires() {
        // A device whose decoder does not count displayed pictures: the vout exists
        val samples = playback(seconds = 600, voutCount = { 1 }, displayedPictures = { 0 })
        assertTrue(MissingPictureWatchdog().firings(samples).isEmpty())
    }

    @Test
    fun aDeviceWhoseStatsCountNothingNeverFires() {
        // All stats at zero (not counted on this device): no proof the sound plays
        val samples = playback(seconds = 600, playedAudioBuffers = { 0 })
        assertTrue(MissingPictureWatchdog().firings(samples).isEmpty())
    }

    @Test
    fun anAudioOnlyStreamNeverFires() {
        val samples = playback(seconds = 600, hasVideoTrack = false)
        assertTrue(MissingPictureWatchdog().firings(samples).isEmpty())
    }

    @Test
    fun theStartOfPlaybackBeforeTheFirstPictureNeverFires() {
        // Buffering for 3 s, then the Vout and the pictures arrive 2 s into playback
        val samples = playback(
            seconds = 120,
            conditionsOk = { it >= 3 },
            voutCount = { if (it >= 5) 1 else 0 },
            displayedPictures = { if (it >= 5) (it - 4) * 24 else 0 }
        )
        assertTrue(MissingPictureWatchdog().firings(samples).isEmpty())
    }

    @Test
    fun pausesBufferingAndSeeksEveryFewSecondsNeverFire() {
        // conditionsOk false every 5th second (pause, spinner, seek, track change, floating
        // window, casting): the 6 s in a row never happen
        val samples = playback(seconds = 600, conditionsOk = { it % 5 != 0 })
        assertTrue(MissingPictureWatchdog().firings(samples).isEmpty())
    }

    @Test
    fun aStalledClockNeverFires() {
        // Sound buffers counted but the clock does not move: a stall, not playback
        val samples = playback(seconds = 600, positionMs = { 240_000L })
        assertTrue(MissingPictureWatchdog().firings(samples).isEmpty())
    }

    @Test
    fun soundThatStoppedNeverFires() {
        // Audio buffers played earlier but none during the window
        val samples = playback(seconds = 600, playedAudioBuffers = { 500 })
        assertTrue(MissingPictureWatchdog().firings(samples).isEmpty())
    }

    // ── Sound with no picture: once, after 6 s ───────────────────────────────

    @Test
    fun soundWithNoPictureForSixSecondsOfPlaybackFiresOnce() {
        val firings = MissingPictureWatchdog().firings(playback(seconds = 120))
        // Window opens at the first reading (second 0); 6 s later it fires, and never again
        assertEquals(listOf(6), firings)
    }

    @Test
    fun fiveSecondsAreNotEnough() {
        val firings = MissingPictureWatchdog().firings(playback(seconds = 6))
        assertTrue(firings.isEmpty())
    }

    @Test
    fun aPictureAppearingStartsTheWindowAgain() {
        // No picture for 4 s, a picture at second 4, then none again from a new Media at 5
        val watchdog = MissingPictureWatchdog()
        val firings = watchdog.firings(
            playback(seconds = 30, displayedPictures = { if (it == 4) 3 else 0 })
        )
        // Window restarts at second 5: fires at 11
        assertEquals(listOf(11), firings)
    }

    @Test
    fun theClockGoingBackStartsTheWindowAgain() {
        // At second 4 the media is reloaded at an earlier position
        val samples = playback(
            seconds = 30,
            positionMs = { if (it < 4) 240_000L + it * 1_000L else 200_000L + it * 1_000L }
        )
        assertEquals(listOf(10), MissingPictureWatchdog().firings(samples))
    }

    @Test
    fun neverTwiceForTheSameTitleEvenAfterAReset() {
        val watchdog = MissingPictureWatchdog()
        assertEquals(listOf(6), watchdog.firings(playback(seconds = 10)))
        watchdog.reset()
        assertTrue(watchdog.firings(playback(seconds = 600, fromSecond = 100)).isEmpty())
    }

    @Test
    fun anotherTitleCanStillBeHelped() {
        val watchdog = MissingPictureWatchdog()
        assertEquals(listOf(6), watchdog.firings(playback(seconds = 10)))
        assertEquals(listOf(6), watchdog.firings(playback(seconds = 10, fromSecond = 50), titleKey = "$title-e5"))
    }

    @Test
    fun pictureShownMeansAVoutOrAPicture() {
        val base = playback(seconds = 1).single()
        val watchdog = MissingPictureWatchdog()
        assertFalse(watchdog.pictureShown(base))
        assertTrue(watchdog.pictureShown(base.copy(voutCount = 1)))
        assertTrue(watchdog.pictureShown(base.copy(displayedPictures = 1)))
    }
}
