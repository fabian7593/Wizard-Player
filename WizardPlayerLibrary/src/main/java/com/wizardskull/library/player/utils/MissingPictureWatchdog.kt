package com.wizardskull.library.player.utils

/**
 * Decides when the player is playing sound with no picture (2026-11-02): a low-end Android
 * TV (Durabrand, app 4.0.0) resumed an episode at minute 4 with audio and a black screen,
 * and only closing and reopening the player brought the picture back. Seen once, never on
 * the emulator, so this is deliberately conservative: it fires only when every signal
 * agrees, for a sustained time, and at most once per title.
 *
 * Plain Kotlin so it is unit-tested (MissingPictureWatchdogTest); VideoViewModel feeds it one
 * [Sample] per second and does the recovery (re-attach the vout, then one reload).
 *
 * The signals, the strongest this LibVLC (3.7.2) has, ALL required:
 * - [Sample.voutCount] == 0: no MediaPlayer.Event.Vout with a count above 0 for this Media
 *   (VLC created no video output).
 * - [Sample.displayedPictures] == 0: IMedia.Stats.displayedPictures for this Media (VLC
 *   showed no picture at all). Counted per Media, so a reload starts it again at 0.
 * - [Sample.playedAudioBuffers] > 0: IMedia.Stats.playedAbuffers — the sound really plays,
 *   which also proves the stats are being counted on this device (all zeros never fires).
 * - [Sample.hasVideoTrack]: VLC selected a video track (an audio-only stream never fires).
 * - [Sample.conditionsOk]: playing, not buffering, not paused, not seeking or right after a
 *   seek or a track change, not casting, not in the floating window, no other recovery,
 *   the surface attached.
 * - All of the above for [requiredMs] in a row while the clock moved at least [minAdvanceMs]
 *   and more sound was played (the audio is playing now, not only before).
 */
class MissingPictureWatchdog(
    private val requiredMs: Long = REQUIRED_MS,
    private val minAdvanceMs: Long = MIN_ADVANCE_MS
) {

    companion object {
        /** How long every signal must agree before acting. */
        const val REQUIRED_MS = 6_000L

        /** How far the playback clock must move in that time (it is really playing). */
        const val MIN_ADVANCE_MS = 4_000L
    }

    /** One reading of the player (VideoViewModel, on the VLC thread). */
    data class Sample(
        /** A monotonic clock (elapsedRealtime). */
        val nowMs: Long,
        /** MediaPlayer.time. */
        val positionMs: Long,
        val conditionsOk: Boolean,
        val hasVideoTrack: Boolean,
        val voutCount: Int,
        val displayedPictures: Int,
        val playedAudioBuffers: Int
    )

    private var windowStartMs = -1L
    private var windowStartPositionMs = 0L
    private var windowStartAudioBuffers = 0
    private val handledTitles = mutableSetOf<String>()

    /** The picture is there: VLC has a video output or showed at least one picture. */
    fun pictureShown(sample: Sample): Boolean = sample.voutCount > 0 || sample.displayedPictures > 0

    /**
     * Feeds one reading for [titleKey] (the stream URL).
     *
     * @return true exactly once per title, when the picture has been missing for
     *   [requiredMs] of real playback: the caller recovers it now.
     */
    fun onSample(titleKey: String, sample: Sample): Boolean {
        if (titleKey in handledTitles) return false

        val noPicture = sample.conditionsOk &&
            sample.hasVideoTrack &&
            sample.voutCount == 0 &&
            sample.displayedPictures == 0 &&
            sample.playedAudioBuffers > 0
        if (!noPicture) {
            reset()
            return false
        }

        // First reading of a window, or the clock went back (a reload, another media)
        if (windowStartMs < 0 || sample.positionMs < windowStartPositionMs) {
            windowStartMs = sample.nowMs
            windowStartPositionMs = sample.positionMs
            windowStartAudioBuffers = sample.playedAudioBuffers
            return false
        }

        val missingForMs = sample.nowMs - windowStartMs
        val playedMs = sample.positionMs - windowStartPositionMs
        val soundGoesOn = sample.playedAudioBuffers > windowStartAudioBuffers
        if (missingForMs < requiredMs || playedMs < minAdvanceMs || !soundGoesOn) return false

        handledTitles += titleKey
        reset()
        return true
    }

    /** Starts the window again (a new Media, a seek, a pause…). Titles already handled stay. */
    fun reset() {
        windowStartMs = -1L
        windowStartPositionMs = 0L
        windowStartAudioBuffers = 0
    }
}
