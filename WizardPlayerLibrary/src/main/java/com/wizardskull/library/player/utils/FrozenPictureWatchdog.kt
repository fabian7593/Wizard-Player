package com.wizardskull.library.player.utils

/**
 * Decides when the picture stands still while the sound plays, with the video output already there
 * (2026-11-07, app 4.4.4): a title resumed where it was opened with its «Reiniciar» prompt (which
 * only shows once VLC created its video output), the sound and the clock ran, the screen stayed
 * black, and moving the bar brought the picture back. Seen most on the first title after opening
 * the app.
 *
 * [MissingPictureWatchdog] only looks while VLC has NO video output, so it never acted here. This
 * one looks once the output exists: the count of pictures VLC showed does not move while the sound
 * and the clock do. Its fix is what the viewer's bar did: a seek to the same second ([Action.NUDGE]);
 * if the picture still stands still, one reload there ([Action.RELOAD]). Each at most once per title.
 *
 * Plain Kotlin so it is unit-tested (FrozenPictureWatchdogTest); VideoViewModel feeds it one
 * [Sample] per second and does the fix.
 *
 * The signals, ALL required, for [requiredMs] in a row:
 * - [Sample.conditionsOk]: playing, not buffering, not paused, not seeking or right after a seek or a
 *   track change, not casting, not in the floating window, no other recovery.
 * - [Sample.hasVideoTrack] and [Sample.seekable]: a video with a picture (never a live channel or a
 *   sound-only stream), where a seek is possible.
 * - [Sample.displayedPictures] (IMedia.Stats, per Media) did not grow since the window started.
 * - [Sample.playedAudioBuffers] grew: the sound plays now. It also proves VLC counts its statistics
 *   on this device (they are counted together: a device that counts none never fires).
 * - The clock ([Sample.positionMs]) moved at least [minAdvanceMs].
 */
class FrozenPictureWatchdog(
    private val requiredMs: Long = REQUIRED_MS,
    private val minAdvanceMs: Long = MIN_ADVANCE_MS
) {

    companion object {
        /** How long the picture must stand still with the sound going before acting. */
        const val REQUIRED_MS = 2_500L

        /** How far the playback clock must move in that time (it is really playing). */
        const val MIN_ADVANCE_MS = 2_000L
    }

    /** What the caller does now. */
    enum class Action { NONE, NUDGE, RELOAD }

    /** One reading of the player (VideoViewModel, on the VLC thread). */
    data class Sample(
        /** A monotonic clock (elapsedRealtime). */
        val nowMs: Long,
        /** MediaPlayer.time. */
        val positionMs: Long,
        val conditionsOk: Boolean,
        val hasVideoTrack: Boolean,
        val seekable: Boolean,
        val displayedPictures: Int,
        val playedAudioBuffers: Int
    )

    private var windowStartMs = -1L
    private var windowStartPositionMs = 0L
    private var windowStartPictures = 0
    private var windowStartAudioBuffers = 0

    /** What was already done for each title (the stream URL): the nudge first, then the reload. */
    private val nudged = mutableSetOf<String>()
    private val reloaded = mutableSetOf<String>()

    /**
     * Feeds one reading for [titleKey] (the stream URL).
     *
     * @return [Action.NUDGE] the first time the picture stood still for [requiredMs] of real playback
     *   of this title, [Action.RELOAD] the second time, [Action.NONE] otherwise (and always after both).
     */
    fun onSample(titleKey: String, sample: Sample): Action {
        if (titleKey in reloaded) return Action.NONE

        val watchable = sample.conditionsOk && sample.hasVideoTrack && sample.seekable
        if (!watchable) {
            reset()
            return Action.NONE
        }

        // First reading of a window, a new picture (it moves), or the clock went back (a reload, a seek)
        if (windowStartMs < 0 || sample.displayedPictures != windowStartPictures || sample.positionMs < windowStartPositionMs) {
            startWindow(sample)
            return Action.NONE
        }

        val stillForMs = sample.nowMs - windowStartMs
        val playedMs = sample.positionMs - windowStartPositionMs
        val soundGoesOn = sample.playedAudioBuffers > windowStartAudioBuffers
        if (stillForMs < requiredMs || playedMs < minAdvanceMs || !soundGoesOn) return Action.NONE

        reset()
        return if (nudged.add(titleKey)) {
            Action.NUDGE
        } else {
            reloaded += titleKey
            Action.RELOAD
        }
    }

    /** Starts the window again (a new Media, a seek, a pause…). What was done per title stays. */
    fun reset() {
        windowStartMs = -1L
        windowStartPositionMs = 0L
        windowStartPictures = 0
        windowStartAudioBuffers = 0
    }

    private fun startWindow(sample: Sample) {
        windowStartMs = sample.nowMs
        windowStartPositionMs = sample.positionMs
        windowStartPictures = sample.displayedPictures
        windowStartAudioBuffers = sample.playedAudioBuffers
    }
}
