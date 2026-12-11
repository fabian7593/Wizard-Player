package com.wizardskull.library.player.utils

import com.wizardskull.library.player.utils.FrozenPictureWatchdog.Action
import com.wizardskull.library.player.utils.FrozenPictureWatchdog.Sample
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The picture standing still while the sound plays, once VLC has its video output (2026-11-07):
 * the black screen with the «Reiniciar» prompt on resume. First a seek to the same second (what
 * moving the bar did), then one reload; never on normal playback, a pause, a live channel or a
 * device that counts no statistics.
 */
class FrozenPictureWatchdogTest {

    private val title = "http://server/movie/u/p/228.mkv"

    /** One reading a second from [startMs], with the clock and the sound moving and the pictures at [pictures]. */
    private fun sample(
        second: Int,
        pictures: Int,
        audio: Int = 10 + second * 40,
        position: Long = 240_000L + second * 1_000L,
        conditionsOk: Boolean = true,
        hasVideoTrack: Boolean = true,
        seekable: Boolean = true,
    ) = Sample(
        nowMs = 1_000_000L + second * 1_000L,
        positionMs = position,
        conditionsOk = conditionsOk,
        hasVideoTrack = hasVideoTrack,
        seekable = seekable,
        displayedPictures = pictures,
        playedAudioBuffers = audio
    )

    private fun FrozenPictureWatchdog.feed(vararg samples: Sample): List<Action> = samples.map { onSample(title, it) }

    @Test
    fun aMovingPictureNeverFires() {
        val watchdog = FrozenPictureWatchdog()
        val actions = watchdog.feed(*Array(30) { sample(it, pictures = it * 24) })
        assertEquals(List(30) { Action.NONE }, actions)
    }

    @Test
    fun aBlackScreenWithSoundGetsTheSeekFirst() {
        val watchdog = FrozenPictureWatchdog()
        val actions = watchdog.feed(sample(0, 0), sample(1, 0), sample(2, 0), sample(3, 0))
        assertEquals(listOf(Action.NONE, Action.NONE, Action.NONE, Action.NUDGE), actions)
    }

    @Test
    fun aPictureThatFreezesAfterAFewFramesCountsToo() {
        val watchdog = FrozenPictureWatchdog()
        val actions = watchdog.feed(sample(0, 5), sample(1, 12), sample(2, 12), sample(3, 12), sample(4, 12))
        assertEquals(Action.NUDGE, actions.last())
    }

    @Test
    fun ifTheSeekDidNotHelpOneReloadThenNothingMore() {
        val watchdog = FrozenPictureWatchdog()
        val first = watchdog.feed(sample(0, 0), sample(1, 0), sample(2, 0), sample(3, 0))
        assertEquals(Action.NUDGE, first.last())
        // The seek moved the clock a little back: a new window, still black
        val second = watchdog.feed(sample(4, 0, position = 242_000L), sample(5, 0, position = 243_000L),
            sample(6, 0, position = 244_000L), sample(7, 0, position = 245_000L))
        assertEquals(Action.RELOAD, second.last())
        val third = watchdog.feed(*Array(10) { sample(8 + it, 0, position = 246_000L + it * 1_000L) })
        assertEquals(List(10) { Action.NONE }, third)
    }

    @Test
    fun theSeekFixedItThePictureMovesAgain() {
        val watchdog = FrozenPictureWatchdog()
        watchdog.feed(sample(0, 0), sample(1, 0), sample(2, 0), sample(3, 0))
        val after = watchdog.feed(*Array(10) { sample(4 + it, pictures = 24 * (it + 1)) })
        assertEquals(List(10) { Action.NONE }, after)
    }

    @Test
    fun withoutSoundOrWithoutClockItWaits() {
        // No more sound played (a device that counts nothing, or the sound stopped too)
        val noSound = FrozenPictureWatchdog().feed(*Array(8) { sample(it, 0, audio = 0) })
        assertEquals(List(8) { Action.NONE }, noSound)
        // The clock does not move: that is a stall, other checks own it
        val noClock = FrozenPictureWatchdog().feed(*Array(8) { sample(it, 0, position = 240_000L) })
        assertEquals(List(8) { Action.NONE }, noClock)
    }

    @Test
    fun pausedSeekingCastingOrALiveChannelNeverFire() {
        assertEquals(List(8) { Action.NONE }, FrozenPictureWatchdog().feed(*Array(8) { sample(it, 0, conditionsOk = false) }))
        assertEquals(List(8) { Action.NONE }, FrozenPictureWatchdog().feed(*Array(8) { sample(it, 0, seekable = false) }))
        assertEquals(List(8) { Action.NONE }, FrozenPictureWatchdog().feed(*Array(8) { sample(it, 0, hasVideoTrack = false) }))
    }

    @Test
    fun aBreakInTheConditionsStartsTheWindowAgain() {
        val watchdog = FrozenPictureWatchdog()
        val actions = watchdog.feed(sample(0, 0), sample(1, 0), sample(2, 0, conditionsOk = false), sample(3, 0), sample(4, 0), sample(5, 0))
        assertEquals(listOf(Action.NONE, Action.NONE, Action.NONE, Action.NONE, Action.NONE, Action.NONE), actions)
        assertEquals(Action.NUDGE, watchdog.onSample(title, sample(6, 0)))
    }

    @Test
    fun eachTitleHasItsOwnTurns() {
        val watchdog = FrozenPictureWatchdog()
        watchdog.feed(sample(0, 0), sample(1, 0), sample(2, 0), sample(3, 0))
        val other = "http://server/series/u/p/9001.mkv"
        val actions = (4..7).map { watchdog.onSample(other, sample(it, 0)) }
        assertEquals(Action.NUDGE, actions.last())
    }
}
