package com.wizardskull.library.utils

import com.example.vlc.utils.LanguageMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How the player picks and names audio and subtitle tracks from the names in the files
 * (VLC reports them as the encoder wrote them).
 */
class LanguageMatcherTest {

    // ── Matching a preference ─────────────────────────────────────────────────

    @Test
    fun shortCodesMatchOnlyAsWholeWords() {
        assertTrue(LanguageMatcher.matchesLanguage("Audio [es]", "es"))
        assertTrue(LanguageMatcher.matchesLanguage("Español Latino", "es"))
        // "es" inside another word is not Spanish
        assertFalse(LanguageMatcher.matchesLanguage("Japanese", "es"))
        assertFalse(LanguageMatcher.matchesLanguage("Chinese", "es"))
        assertTrue(LanguageMatcher.matchesLanguage("English (US)", "en"))
        assertFalse(LanguageMatcher.matchesLanguage("Español", "en"))
    }

    @Test
    fun aRegionalPreferenceUsesItsOwnList() {
        assertTrue(LanguageMatcher.matchesLanguage("Spanish (Latin America)", "es-mx"))
        assertFalse(LanguageMatcher.matchesLanguage("Castellano", "es-mx"))
        assertTrue(LanguageMatcher.matchesLanguage("Castellano", "es-es"))
        assertFalse(LanguageMatcher.matchesLanguage("Klingon", "tlh"))
    }

    @Test
    fun es419IsLatinAmericanSpanish() {
        // BCP 47: 419 = Latin America and the Caribbean ("Español (Latinoamérica)")
        assertTrue(LanguageMatcher.matchesLanguage("Spanish (es-419)", "es-mx"))
        assertFalse(LanguageMatcher.matchesLanguage("Spanish (es-419)", "es-es"))
    }

    @Test
    fun theLanguageIsDetectedFromTheName() {
        assertEquals("en", LanguageMatcher.detectLanguageCode("English 5.1"))
        assertEquals("es", LanguageMatcher.detectLanguageCode("Español"))
        assertEquals("pt", LanguageMatcher.detectLanguageCode("Português (Brasil)"))
        assertEquals("ja", LanguageMatcher.detectLanguageCode("Japanese"))
        assertNull(LanguageMatcher.detectLanguageCode("Track 1"))
        // The preference wins when the name fits it
        assertEquals("es-mx", LanguageMatcher.detectLanguageCode("Español Latino", "es-mx"))
    }

    // ── Choosing between Spanish tracks ───────────────────────────────────────

    @Test
    fun theLatinTrackIsPreferredByDefault() {
        val tracks = listOf(1 to "Español Castellano", 2 to "Español Latino", 3 to "English")
        assertEquals(2 to "Español Latino", LanguageMatcher.selectBestSpanishTrack(tracks, "es"))
        assertEquals(1 to "Español Castellano", LanguageMatcher.selectBestSpanishTrack(tracks, "es-es"))
    }

    @Test
    fun theLatinTrackTaggedEs419IsPickedForLatinViewers() {
        val tracks = listOf(1 to "Spanish (es-ES)", 2 to "Spanish (es-419)")
        assertEquals(2 to "Spanish (es-419)", LanguageMatcher.selectBestSpanishTrack(tracks, "es"))
        assertEquals(1 to "Spanish (es-ES)", LanguageMatcher.selectBestSpanishTrack(tracks, "es-es"))
    }

    @Test
    fun twoUnlabelledSpanishTracksFollowTheEncoderConvention() {
        // European first, Latin last
        val tracks = listOf(1 to "[Spanish]", 2 to "[Spanish]")
        assertEquals(2 to "[Spanish]", LanguageMatcher.selectBestSpanishTrack(tracks, "es"))
        assertEquals(1 to "[Spanish]", LanguageMatcher.selectBestSpanishTrack(tracks, "es-es"))
    }

    @Test
    fun aSingleOrNoSpanishTrack() {
        assertEquals(4 to "Spanish", LanguageMatcher.selectBestSpanishTrack(listOf(3 to "English", 4 to "Spanish"), "es-es"))
        assertNull(LanguageMatcher.selectBestSpanishTrack(listOf(3 to "English", 5 to "Japanese"), "es"))
    }

    // ── Subtitles ─────────────────────────────────────────────────────────────

    @Test
    fun forcedAndSongSubtitlesAreNotOffered() {
        assertFalse(LanguageMatcher.isSubtitleAllowed("Spanish (Forced)"))
        assertFalse(LanguageMatcher.isSubtitleAllowed("Canciones / Music"))
        assertTrue(LanguageMatcher.isSubtitleAllowed("Español"))
    }

    @Test
    fun sdhSubtitlesStayOnlyWhenTheyAreTheOnlyOnesOfTheirLanguage() {
        val subtitles = listOf(1 to "English", 2 to "English SDH", 3 to "Spanish SDH", 4 to "Spanish Forced")
        assertEquals(listOf(1 to "English", 3 to "Spanish SDH"), LanguageMatcher.filterSubtitlesIntelligently(subtitles))
        assertEquals(emptyList<Pair<Int, String>>(), LanguageMatcher.filterSubtitlesIntelligently(emptyList()))
    }

    @Test
    fun subtitleCodesMarkAccessibleTracks() {
        assertEquals("en", LanguageMatcher.detectSubtitleCode("English"))
        assertEquals("en-cc", LanguageMatcher.detectSubtitleCode("English SDH"))
        assertEquals("unknown-cc", LanguageMatcher.detectSubtitleCode("CC"))
        assertEquals("unknown", LanguageMatcher.detectSubtitleCode("Track 3"))
    }

    // ── Names on screen ───────────────────────────────────────────────────────

    @Test
    fun websitesAreRemovedFromTrackNames() {
        assertEquals("Audio Latino - [Spanish]", LanguageMatcher.cleanTrackDisplayName("Audio Latino [WwW.CinemaniaHD.org] - [Spanish]"))
        assertEquals("", LanguageMatcher.cleanTrackDisplayName("[WwW.CinemaniaHD.org]"))
        assertEquals("", LanguageMatcher.cleanTrackDisplayName("gdadcitos.com"))
        assertEquals("English 5.1", LanguageMatcher.cleanTrackDisplayName("English 5.1"))
    }

    @Test
    fun tracksAreListedLatinCastilianEnglishPortugueseThenTheRest() {
        val sorted = LanguageMatcher.sortTracksByPriority(
            listOf(1 to "Japanese", 2 to "English", 3 to "Castellano", 4 to "Latino", 5 to "Portuguese", -1 to "Off", 6 to "French")
        )
        assertEquals(listOf(-1, 4, 3, 2, 5, 6, 1), sorted.map { it.first })
    }

    @Test
    fun namesAreShownInTheDeviceLanguage() {
        assertEquals(
            listOf(1 to "Español Castellano", 2 to "Español Latino", 3 to "Inglés", -1 to "Off", 4 to "Track 4"),
            LanguageMatcher.humanizeTrackNames(
                listOf(1 to "[Spanish]", 2 to "[Spanish]", 3 to "English", -1 to "Off", 4 to "Track 4"),
                deviceLanguage = "es"
            )
        )
        assertEquals(
            listOf(1 to "Spanish", 2 to "English"),
            LanguageMatcher.humanizeTrackNames(listOf(1 to "Español", 2 to "Inglés"), deviceLanguage = "en")
        )
    }

    @Test
    fun anEs419TrackIsNamedLatinNextToACastilianOne() {
        assertEquals(
            listOf(1 to "Español Castellano", 2 to "Español Latino"),
            LanguageMatcher.humanizeTrackNames(listOf(1 to "Spanish (es-ES)", 2 to "Spanish (es-419)"), deviceLanguage = "es")
        )
    }
}
