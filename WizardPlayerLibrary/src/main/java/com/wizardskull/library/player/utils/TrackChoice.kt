package com.wizardskull.library.player.utils

import com.example.vlc.utils.LanguageMatcher

/**
 * Which audio and subtitle track the choice in use asks for (2026-11-05): the title's own choice (a series counts as one
 * title) or else the profile's, as PlayerConfig carries them, plus what the viewer picked by hand in the panel for the
 * media on screen. Free of VLC, so it is unit tested (TrackChoiceTest).
 *
 * Why: the player applied the choice ONCE, when the tracks appeared, and skipped what "was already right". VLC then
 * turned on by itself the subtitle the file marks as default (or the one of its --sub-language hint), after that check:
 * with «Desactivado» chosen for a series, its Spanish subtitles came back on (reported on a TV on 2026-11-04 after a
 * long jump; reproduced on the emulator at the very start). The player now also asks this every time VLC selects a track
 * by itself (MediaPlayer.Event.ESSelected) and puts the choice back.
 */
object TrackChoice {

    /** No subtitles: no preference, "off" or "disabled" (PlayerActivity turns a title's "off" into ""). */
    fun subtitlesOff(preference: String?): Boolean =
        preference.isNullOrBlank() || preference.equals("off", ignoreCase = true) || preference.equals("disabled", ignoreCase = true)

    /**
     * The audio track to play: the one picked by hand for this media while it still exists, else the preferred
     * language (Latin American before Castilian for "es"), else any Spanish one. Null: none matches (VLC's stays).
     */
    fun audioId(audios: List<Pair<Int, String>>, preference: String, userChosenId: Int?): Int? {
        if (userChosenId != null && audios.any { it.first == userChosenId }) return userChosenId
        val preferred = if (preference.lowercase().startsWith("es")) {
            LanguageMatcher.selectBestSpanishTrack(audios, preference)
        } else {
            audios.find { LanguageMatcher.matchesLanguage(it.second, preference) }
        }
        return (preferred
            ?: LanguageMatcher.selectBestSpanishTrack(audios, "es")
            ?: audios.find { LanguageMatcher.matchesLanguage(it.second, "es") })?.first
    }

    /**
     * The subtitle track to show: -1 = off. The one picked by hand for this media first (-1 included); then off when
     * the choice is off; else the preferred language. Null: the preferred language has no track here (VLC's stays,
     * as before).
     */
    fun subtitleId(subtitles: List<Pair<Int, String>>, preference: String?, userChosenId: Int?): Int? {
        if (userChosenId != null && (userChosenId == -1 || subtitles.any { it.first == userChosenId })) return userChosenId
        if (subtitlesOff(preference)) return -1
        val code = preference!!
        val preferred = if (code.lowercase().startsWith("es")) {
            LanguageMatcher.selectBestSpanishTrack(subtitles, code)
        } else {
            subtitles.find { LanguageMatcher.matchesLanguage(it.second, code) }
        }
        return preferred?.first
    }

    /**
     * VLC selected [selectedId] by itself: the id to put back, or null when it already is the choice (or the choice has
     * no track here). Never fights the viewer: a track picked by hand is the choice.
     */
    fun correction(selectedId: Int, wantedId: Int?): Int? =
        if (wantedId == null || wantedId == selectedId) null else wantedId
}
