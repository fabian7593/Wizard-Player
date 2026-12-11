package com.wizardskull.library.player.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The choice of audio and subtitles the player keeps (2026-11-05): with «Desactivado» chosen for a series, VLC turned on
 * the subtitle the file marks as default after the player had looked, and nothing put it back.
 */
class TrackChoiceTest {

    private val audios = listOf(1 to "English - [English]", 2 to "Español Latino - [Spanish]")
    private val subtitles = listOf(3 to "Español - [Spanish]", 4 to "English - [English]")

    @Test
    fun subtitlesOffForEveryWayOfSayingIt() {
        assertTrue(TrackChoice.subtitlesOff(null))
        assertTrue(TrackChoice.subtitlesOff(""))
        assertTrue(TrackChoice.subtitlesOff("off"))
        assertTrue(TrackChoice.subtitlesOff("Disabled"))
        assertFalse(TrackChoice.subtitlesOff("es"))
    }

    @Test
    fun aSeriesWithSpanishAudioAndNoSubtitles() {
        // PlayerActivity passes a title's "off" as ""
        assertEquals(2, TrackChoice.audioId(audios, "es", null))
        assertEquals(-1, TrackChoice.subtitleId(subtitles, "", null))
    }

    @Test
    fun vlcTurningOnTheFilesDefaultSubtitleIsPutBackOff() {
        val wanted = TrackChoice.subtitleId(subtitles, "", null)
        assertEquals(-1, TrackChoice.correction(selectedId = 3, wantedId = wanted))
        // Already off: nothing to do (and no loop after the correction)
        assertNull(TrackChoice.correction(selectedId = -1, wantedId = wanted))
    }

    @Test
    fun vlcPickingTheProfilesAudioIsPutBackToTheSeriesOne() {
        val wanted = TrackChoice.audioId(audios, "es", null)
        assertEquals(2, TrackChoice.correction(selectedId = 1, wantedId = wanted))
        assertNull(TrackChoice.correction(selectedId = 2, wantedId = wanted))
    }

    @Test
    fun aPickInThePanelIsTheChoiceAndNeverUndone() {
        // Subtitles off for the series, then the viewer turns on the English ones by hand
        assertEquals(4, TrackChoice.subtitleId(subtitles, "", userChosenId = 4))
        assertNull(TrackChoice.correction(selectedId = 4, wantedId = TrackChoice.subtitleId(subtitles, "", 4)))
        // And «Desactivado» picked by hand while the preference says Spanish
        assertEquals(-1, TrackChoice.subtitleId(subtitles, "es", userChosenId = -1))
        // English audio picked by hand while the series says Spanish
        assertEquals(1, TrackChoice.audioId(audios, "es", userChosenId = 1))
    }

    @Test
    fun aPickOfAnotherVideoThatIsNotHereFallsBackToThePreference() {
        assertEquals(2, TrackChoice.audioId(audios, "es", userChosenId = 9))
        assertEquals(3, TrackChoice.subtitleId(subtitles, "es", userChosenId = 9))
    }

    @Test
    fun aLanguageWithoutATrackLeavesVlcsOwn() {
        assertNull(TrackChoice.subtitleId(subtitles, "pt", null))
        assertNull(TrackChoice.correction(selectedId = 3, wantedId = null))
        // Audio falls back to Spanish when the preferred language is missing (as before)
        assertEquals(2, TrackChoice.audioId(audios, "pt", null))
    }

    @Test
    fun theProfilesEnglishAudioAndSpanishSubtitles() {
        assertEquals(1, TrackChoice.audioId(audios, "en", null))
        assertEquals(3, TrackChoice.subtitleId(subtitles, "es", null))
    }
}
