package com.example.vlc.utils

object LanguageMatcher {

    private val accessibleCodeSuffixes = listOf("cc", "sdh", "impaired", "sordos", "hearing", "for hearing", "subtitles for the deaf")

    // Each entry is a list of PHRASES to match against the full (lowercase) track name.
    // Order within each list matters for priority in selectBestSpanishTrack().
    //
    // IMPORTANT: phrases are tested with phraseMatches() which does word-boundary aware
    // matching (no raw substring) for short codes like "es", "en", "de", etc.
    private val languageAliases = mapOf(
        // Generic "es" covers all Spanish flavours. When multiple Spanish tracks exist,
        // selectBestSpanishTrack() picks the right one based on user preference.
        "es" to listOf(
            // Latin/LATAM variants first (broader coverage). es-419 = BCP 47 "Latin America
            // and the Caribbean" (Netflix's "Español (Latinoamérica)"), not Spain.
            "es-mx", "es-419", "es-lat", "es-la", "es-latam",
            "espanol latino", "español latino", "spanish latin", "spanish latino",
            "spanish (latin america)", "spanish latin america", "latin american spanish",
            "latinoamerica", "latinoamericano", "latin america", "latin american",
            "latam", "latino", "latina",
            "espanol latinoamerica", "español latinoamérica",
            // European Spanish
            "es-es",
            "espanol europeo", "español europeo", "european spanish",
            "spanish (spain)", "spanish spain", "spain spanish",
            "castilian", "castellano", "españa",
            "espanol españa", "español españa",
            // Generic Spanish — kept LAST to avoid false positives from "es" alone
            "espanol", "español", "spanish",
            "esp", "espa",
            "es"   // bare ISO code — matched via word-boundary check
        ),
        // Explicit Latin variant (used when preference is "es-mx")
        "es-mx" to listOf(
            "es-mx", "es-419", "es-lat", "es-la", "es-latam",
            "espanol latino", "español latino", "spanish latin", "spanish latino",
            "spanish (latin america)", "spanish latin america", "latin american spanish",
            "latinoamerica", "latinoamericano", "latin america", "latin american",
            "latam", "latino", "latina"
        ),
        // Explicit Spain variant (used when preference is "es-es")
        "es-es" to listOf(
            "es-es",
            "espanol europeo", "español europeo", "european spanish",
            "spanish (spain)", "spanish spain", "spain spanish",
            "castilian", "castellano", "españa",
            "espanol españa", "español españa"
        ),
        "en" to listOf(
            "en-us", "en-gb", "en-au", "en-ca",
            "english (us)", "english us", "english (uk)", "english uk",
            "english (british)", "british english",
            "ingles", "inglés", "anglès",
            "english",
            "en", "eng"
        ),
        "fr" to listOf(
            "fr-be", "fr-ca", "fr-ch",
            "french canadian", "french (canada)",
            "français", "francais", "francés",
            "french",
            "fr"
        ),
        "pt" to listOf(
            "pt-br", "pt-pt",
            "portugues brasileiro", "português brasileiro", "brazilian portuguese",
            "portuguese (brazil)", "brazil",
            "português", "portugues", "portugués",
            "portuguese",
            "pt", "por"
        ),
        "de" to listOf(
            "german", "deutsch", "alemán", "alemán",
            "de"
        ),
        "it" to listOf(
            "italian", "italiano",
            "it"
        ),
        "ja" to listOf(
            "japanese", "日本語", "japonés",
            "ja", "jpn"
        ),
        "ko" to listOf(
            "korean", "한국어", "coreano",
            "ko"
        ),
        "zh" to listOf(
            "zh-cn", "zh-hk", "zh-tw",
            "chinese (simplified)", "chinese (traditional)",
            "simplified chinese", "traditional chinese",
            "mandarin", "mandarín",
            "chinese", "中文",
            "zh", "chi", "cmn"
        )
    )

    // ---------------------------------------------------------------------------
    // Internals
    // ---------------------------------------------------------------------------

    /**
     * Returns the word-list tokenization of a normalized (lowercase) string.
     * Handles both plain words and dash-separated codes like "es-mx".
     */
    private fun tokenize(text: String): List<String> =
        Regex("""[\w\-]+""").findAll(text).map { it.value }.toList()

    /**
     * Safe phrase match: tests whether [phrase] is present in [normalizedName].
     *
     * - Multi-word phrases (e.g. "european spanish") → simple contains() is safe
     *   because false positives from partial words are unlikely across multiple words.
     * - Single short codes like "es", "en", "de", "it", "fr", "pt", "ko", "ja", "zh"
     *   → tested as a WHOLE WORD only (word-boundary), so "es" does NOT match "japanese".
     * - Longer single tokens (5+ chars, e.g. "spanish", "english") → contains() is fine.
     */
    private fun phraseMatches(normalizedName: String, phrase: String): Boolean {
        val p = phrase.trim().lowercase()
        if (p.isBlank()) return false

        return if (p.contains(' ')) {
            // Multi-word phrase: substring match is safe
            normalizedName.contains(p)
        } else if (p.length <= 4 && !p.contains('-')) {
            // Short bare code (es, en, de, fr, it, pt, ja, ko, zh, eng, por, jpn …)
            // Match only as a whole word/token
            val tokens = tokenize(normalizedName)
            p in tokens
        } else {
            // Longer single token or dash-code (es-mx, en-us, español …) — substring OK
            normalizedName.contains(p)
        }
    }

    /**
     * Returns true if [trackName] matches ANY alias for the given [preference] language code.
     *
     * Preference lookup is done by finding the longest key that [preference] starts with,
     * so "es-mx" maps to the "es-mx" entry and "es" maps to the "es" entry.
     */
    fun matchesLanguage(trackName: String, preference: String): Boolean {
        val normalizedName = trackName.lowercase()
        val prefLower = preference.lowercase()

        // Find the best (longest) matching key for the preference
        val aliases = languageAliases.entries
            .filter { prefLower.startsWith(it.key) }
            .maxByOrNull { it.key.length }
            ?.value ?: return false

        return aliases.any { phraseMatches(normalizedName, it) }
    }

    /**
     * Detects the language code of a track from its name.
     *
     * When [preference] is provided, it tries to match that language first (exact key lookup).
     * Falls back to testing all known languages in a fixed priority order.
     */
    fun detectLanguageCode(trackName: String, preference: String = ""): String? {
        val normalizedName = trackName.lowercase()
        val prefLower = preference.lowercase()

        // Step 1: try to match the preferred language (longest key match)
        if (prefLower.isNotEmpty()) {
            val preferredEntry = languageAliases.entries
                .filter { prefLower.startsWith(it.key) }
                .maxByOrNull { it.key.length }

            if (preferredEntry != null && preferredEntry.value.any { phraseMatches(normalizedName, it) }) {
                return preferredEntry.key
            }
        }

        // Step 2: try all languages in priority order (most common first)
        val detectionOrder = listOf("en", "es", "es-mx", "es-es", "pt", "fr", "de", "it", "ja", "ko", "zh")
        for (langCode in detectionOrder) {
            val aliases = languageAliases[langCode] ?: continue
            if (aliases.any { phraseMatches(normalizedName, it) }) {
                return langCode
            }
        }

        return null
    }

    /**
     * When multiple Spanish tracks are available (e.g. "Latino" and "European Spanish"),
     * this function picks the best one based on the user's preference.
     * Works for BOTH audio tracks and subtitle tracks.
     *
     * - preference "es" or "es-mx" → prefers Latin/LATAM variants first, European as fallback.
     * - preference "es-es"         → prefers European/Castilian variants first, Latin as fallback.
     * - Single Spanish track       → returns it directly (no selection needed).
     * - No Spanish track           → returns null.
     *
     * Additionally, when NO variant-specific match is found but there are multiple tracks
     * that all look "generic" (e.g. both named just "[Spanish]"), the function picks the
     * LAST one in the list — MKV files from common encoders typically place the Latin track
     * after the European one.
     */
    fun selectBestSpanishTrack(
        tracks: List<Pair<Int, String>>,
        preference: String
    ): Pair<Int, String>? {
        // Collect all Spanish tracks
        val spanishTracks = tracks.filter { (_, name) ->
            val n = name.lowercase()
            languageAliases["es"]?.any { phraseMatches(n, it) } == true
        }

        if (spanishTracks.isEmpty()) return null
        if (spanishTracks.size == 1) return spanishTracks.first()

        val prefLower = preference.lowercase()

        // Decide priority: LATAM first or European first?
        val latinPhrases = languageAliases["es-mx"] ?: emptyList()
        val europeanPhrases = languageAliases["es-es"] ?: emptyList()

        val (primaryPhrases, fallbackPhrases) = if (prefLower.startsWith("es-es")) {
            europeanPhrases to latinPhrases
        } else {
            // Default ("es", "es-mx", etc.) → prefer Latin/LATAM
            latinPhrases to europeanPhrases
        }

        // Try to find a track whose name explicitly identifies as primary variant
        val primary = spanishTracks.firstOrNull { (_, name) ->
            primaryPhrases.any { phraseMatches(name.lowercase(), it) }
        }
        if (primary != null) return primary

        // Before using the fallback (European/Latin), check if there's a "generic" Spanish track
        // that doesn't explicitly identify as either variant. Prefer generic over the opposite variant.
        val explicitlyEuropean = spanishTracks.filter { (_, name) ->
            val n = name.lowercase()
            n.contains("european") || n.contains("europa") || n.contains("castilian") ||
                    n.contains("castellano") || n.contains("spain") || n.contains("españa") ||
                    n.contains("es-es")
        }
        val explicitlyLatin = spanishTracks.filter { (_, name) ->
            val n = name.lowercase()
            n.contains("latin") || n.contains("latino") || n.contains("latina") ||
                    n.contains("latam") || n.contains("latinoamerica") ||
                    n.contains("es-419") || n.contains("es-mx")
        }
        val genericSpanish = spanishTracks.filter { it !in explicitlyEuropean && it !in explicitlyLatin }

        // If user prefers Latin ("es" or "es-mx") and there's a generic track, prefer it over European
        if (!prefLower.startsWith("es-es")) {
            // Prefer generic (likely Latin) over explicitly European. Of several generic ones,
            // the last (encoder convention: European first, then Latin) — the one the track
            // list names "Español Latino" (humanizeTrackNames); the first one was picked.
            if (genericSpanish.isNotEmpty()) return genericSpanish.last()
            // If only European exists, use it as last resort
            if (explicitlyEuropean.isNotEmpty()) return explicitlyEuropean.first()
        } else {
            // User prefers European ("es-es")
            if (genericSpanish.isNotEmpty()) return genericSpanish.first()
            if (explicitlyLatin.isNotEmpty()) return explicitlyLatin.first()
        }

        // Absolute last resort: for "es"/"es-mx" preference pick the LAST Spanish track
        // (common encoder convention: European first, then Latin).
        // For "es-es" pick the FIRST one.
        return if (prefLower.startsWith("es-es")) {
            spanishTracks.first()
        } else {
            spanishTracks.last()
        }
    }


    fun detectSubtitleCode(trackName: String): String? {
        val normalizedName = trackName.lowercase()
        val isAccessible = accessibleCodeSuffixes.any { normalizedName.contains(it) }

        // Normaliza y divide el nombre del track en palabras separadas
        val words = Regex("""\w+""").findAll(normalizedName).map { it.value }.toList()

        // Buscamos un alias exacto en las palabras (sin substring false match)
        val matchedLang = languageAliases.entries.firstOrNull { (_, aliases) ->
            aliases.any { alias ->
                alias.lowercase() in words
            }
        }?.key

        return when {
            matchedLang != null && isAccessible -> "$matchedLang-cc"
            matchedLang != null -> matchedLang
            isAccessible -> "unknown-cc"
            else -> "unknown"
        }
    }

    fun isSubtitleAllowed(name: String): Boolean {
        val normalized = name.lowercase()
        val bannedKeywords = listOf("forced", "force", "forzado", "forzados", "shc", "sign", "only", "music", "lyrics", "sdh")

        return bannedKeywords.none { normalized.contains(it) }
    }

    /**
     * Smart subtitle filtering that preserves SDH subtitles when they are the only option for a language
     * 
     * @param subtitles List of subtitle tracks (id to name pairs)
     * @return Filtered list with smart SDH handling
     */
    fun filterSubtitlesIntelligently(subtitles: List<Pair<Int, String>>): List<Pair<Int, String>> {
        if (subtitles.isEmpty()) return subtitles
        
        // Group subtitles by detected language
        val subtitlesByLanguage = subtitles.groupBy { (_, name) ->
            detectLanguageCode(name) ?: "unknown"
        }
        
        val result = mutableListOf<Pair<Int, String>>()
        
        subtitlesByLanguage.forEach { (language, subs) ->
            // Apply basic filtering first (forced, music, etc. - but not SDH)
            val basicFiltered = subs.filter { (_, name) ->
                val normalized = name.lowercase()
                val bannedKeywords = listOf("forced", "force", "forzado", "forzados", "shc", "sign", "only", "music", "lyrics")
                bannedKeywords.none { normalized.contains(it) }
            }
            
            if (basicFiltered.isEmpty()) {
                // If basic filtering removed everything, skip this language entirely
                return@forEach
            }
            
            // Separate SDH and non-SDH subtitles
            val nonSdhSubs = basicFiltered.filter { (_, name) ->
                val normalized = name.lowercase()
                !normalized.contains("sdh")
            }
            
            val sdhSubs = basicFiltered.filter { (_, name) ->
                val normalized = name.lowercase()
                normalized.contains("sdh")
            }
            
            when {
                // If we have non-SDH subtitles, prefer them over SDH
                nonSdhSubs.isNotEmpty() -> result.addAll(nonSdhSubs)
                // If we only have SDH subtitles, include them (better than nothing)
                sdhSubs.isNotEmpty() -> result.addAll(sdhSubs)
                // This shouldn't happen given our logic above, but just in case
                else -> result.addAll(basicFiltered)
            }
        }
        
        return result
    }

    /**
     * Cleans a track display name by removing embedded website URLs/domains.
     *
     * VLC track names often contain promotional URLs from the source file, e.g.:
     *   "Audio Latino [WwW.CinemaniaHD.org] - [Spanish]"
     *   "Subtitulos Latino [WwW.CinemaniaHD.org] - [Spanish]"
     *   "[WwW.CinemaniaHD.org]"
     *   "gdadcitos.com"
     *
     * This function removes:
     *   1. Content in brackets [..] or parentheses (..) that contains a domain-like pattern
     *   2. Standalone URLs/domains (www.x.y or x.y with known TLDs)
     *   3. Residual separators (dangling " - ", " – ", leading/trailing dashes)
     *   4. Excess whitespace
     *
     * @param name The raw track name from VLC
     * @return Cleaned name, or empty string if nothing meaningful remains
     */
    fun cleanTrackDisplayName(name: String): String {
        var cleaned = name

        // 1. Remove content in brackets that looks like a domain (e.g. [WwW.CinemaniaHD.org])
        cleaned = cleaned.replace(Regex("""\[[^\]]*\w+\.\w{2,}[^\]]*\]"""), "")

        // 2. Remove content in parentheses that looks like a domain (e.g. (www.site.com))
        cleaned = cleaned.replace(Regex("""\([^)]*\w+\.\w{2,}[^)]*\)"""), "")

        // 3. Remove standalone domains/URLs not in brackets
        //    Matches patterns like: www.something.ext, WwW.something.ext, something.com/org/net/etc.
        cleaned = cleaned.replace(Regex("""(?i)\b(?:https?://)?(?:www\.)\S+\.\w{2,}\b"""), "")
        cleaned = cleaned.replace(Regex("""(?i)\b\w+\.(?:com|org|net|io|tv|cc|me|info|co|xyz|site|online|live|stream|club|top|pro|vip)\b"""), "")

        // 4. Clean up residual separators and whitespace
        //    Remove dangling " - " or " – " that remain after URL removal
        cleaned = cleaned.replace(Regex("""\s*[-–]\s*[-–]\s*"""), " - ") // collapse double dashes
        cleaned = cleaned.replace(Regex("""^\s*[-–]\s*"""), "")          // leading dash
        cleaned = cleaned.replace(Regex("""\s*[-–]\s*$"""), "")          // trailing dash
        cleaned = cleaned.replace(Regex("""\s*[-–]\s*[-–]\s*"""), " - ") // double separators

        // 5. Collapse multiple spaces and trim
        cleaned = cleaned.replace(Regex("""\s{2,}"""), " ").trim()

        // 6. Remove empty bracket pairs that might remain (e.g. "[]" or "()")
        cleaned = cleaned.replace(Regex("""\[\s*\]"""), "")
        cleaned = cleaned.replace(Regex("""\(\s*\)"""), "")

        // Final trim
        cleaned = cleaned.trim()

        // If only separators or punctuation remain, treat as empty
        if (cleaned.replace(Regex("""[-–·\s\[\]().,]"""), "").isEmpty()) {
            return ""
        }

        return cleaned
    }

    // ─── Track Sorting ────────────────────────────────────────────────────────

    /**
     * Priority languages for display order in audio/subtitle selection dialogs.
     * Tracks matching these languages appear first (in this order),
     * followed by all remaining tracks sorted alphabetically.
     *
     * Priority: Spanish Latino → Spanish Castellano → English → Portuguese → rest alphabetically.
     */
    private val displayPriorityPatterns = listOf(
        // 1. Spanish Latino
        listOf("es-mx", "es-419", "es-lat", "es-la", "es-latam", "espanol latino", "español latino",
            "spanish latin", "latin america", "latinoamerica", "latam", "latino", "latina"),
        // 2. Spanish Castellano / generic Spanish
        listOf("es-es", "castellano", "castilian", "espanol europeo", "español europeo",
            "spanish (spain)", "spain", "españa", "espanol", "español", "spanish", "es"),
        // 3. English
        listOf("english", "ingles", "inglés", "en-us", "en-gb", "en"),
        // 4. Portuguese
        listOf("portuguese", "portugues", "português", "portugués", "pt-br", "pt")
    )

    /**
     * Sorts a list of tracks (audio or subtitle) by display priority.
     *
     * Tracks matching the priority languages appear first in the defined order.
     * Remaining tracks are sorted alphabetically by their display name.
     *
     * @param tracks List of Pair(trackId, displayName)
     * @return Sorted list with priority languages first, then alphabetical
     */
    fun sortTracksByPriority(tracks: List<Pair<Int, String>>): List<Pair<Int, String>> {
        if (tracks.size <= 1) return tracks

        return tracks.sortedWith(Comparator { a, b ->
            val priorityA = getDisplayPriority(a)
            val priorityB = getDisplayPriority(b)

            when {
                priorityA != priorityB -> priorityA.compareTo(priorityB)
                // Same priority group → alphabetical by display name
                else -> a.second.lowercase().compareTo(b.second.lowercase())
            }
        })
    }

    /**
     * Returns the display priority for a track.
     * Lower number = higher priority (shown first).
     *
     * Priority order:
     * -1 = "Off" (disable subtitles) — always first
     *  0 = Spanish Latino
     *  1 = Spanish Castellano / generic Spanish
     *  2 = English
     *  3 = Portuguese
     *  Int.MAX_VALUE = everything else (sorted alphabetically)
     */
    private fun getDisplayPriority(track: Pair<Int, String>): Int {
        // "Off" option (id = -1) always comes first
        if (track.first == -1) return -1

        val lower = track.second.lowercase()

        for ((index, patterns) in displayPriorityPatterns.withIndex()) {
            for (pattern in patterns) {
                if (phraseMatches(lower, pattern)) {
                    return index
                }
            }
        }

        return Int.MAX_VALUE // No priority match → sort alphabetically after priority tracks
    }

    // ─── Track Name Humanization ──────────────────────────────────────────────

    /**
     * Localized display names for languages.
     * Key = internal language code, Value = Pair(Spanish name, English name)
     */
    private val localizedLanguageNames = mapOf(
        "es" to ("Español" to "Spanish"),
        "es-mx" to ("Español Latino" to "Spanish Latin"),
        "es-es" to ("Español Castellano" to "Spanish Castilian"),
        "en" to ("Inglés" to "English"),
        "fr" to ("Francés" to "French"),
        "pt" to ("Portugués" to "Portuguese"),
        "de" to ("Alemán" to "German"),
        "it" to ("Italiano" to "Italian"),
        "ja" to ("Japonés" to "Japanese"),
        "ko" to ("Coreano" to "Korean"),
        "zh" to ("Chino" to "Chinese")
    )

    /** Phrases that indicate a Latin American Spanish track */
    private val latinIndicators = listOf(
        "es-mx", "es-419", "es-lat", "es-la", "es-latam",
        "latino", "latina", "latam", "latin america", "latinoamerica",
        "espanol latino", "español latino", "spanish latin"
    )

    /** Phrases that indicate a European/Castilian Spanish track */
    private val europeanIndicators = listOf(
        "es-es", "castellano", "castilian", "españa", "spain",
        "espanol europeo", "español europeo", "european spanish"
    )

    /**
     * Transforms a list of track display names into user-friendly, localized names.
     *
     * Rules:
     * - If a language is detected, replace the entire track name with its localized name.
     * - If two Spanish tracks exist, differentiate as "Español Latino" / "Español Castellano".
     * - If only one Spanish track exists, show just "Español".
     * - If the track has no identifiable language (no match), leave it as-is.
     * - Display language names in the device locale (Spanish or English).
     *
     * This is purely visual — track IDs remain unchanged.
     *
     * @param tracks List of Pair(trackId, cleanedDisplayName)
     * @param deviceLanguage ISO 639-1 code of the device language (e.g., "es", "en")
     * @return Same list with humanized display names
     */
    fun humanizeTrackNames(
        tracks: List<Pair<Int, String>>,
        deviceLanguage: String = "es"
    ): List<Pair<Int, String>> {
        if (tracks.isEmpty()) return tracks

        val isDeviceSpanish = deviceLanguage.lowercase().startsWith("es")

        // First pass: detect languages for all tracks (excluding "Off")
        val trackLanguages = tracks.map { (id, name) ->
            if (id == -1) null // "Off" — skip detection
            else detectLanguageCode(name)
        }

        // Collect Spanish tracks indices for variant differentiation
        val spanishIndices = trackLanguages.indices.filter { i ->
            trackLanguages[i] != null && trackLanguages[i]!!.startsWith("es")
        }
        val spanishCount = spanishIndices.size

        // When multiple Spanish tracks exist but neither has a variant indicator,
        // apply the encoder heuristic: last track = Latino, earlier = Castellano.
        val spanishVariantAssignments = mutableMapOf<Int, String>() // index → "latin" | "european"
        if (spanishCount >= 2) {
            val spanishTracks = spanishIndices.map { i -> tracks[i] }
            var anyHasIndicator = false

            spanishIndices.forEach { i ->
                val lower = tracks[i].second.lowercase()
                val isLatin = latinIndicators.any { phraseMatches(lower, it) }
                val isEuropean = europeanIndicators.any { phraseMatches(lower, it) }
                if (isLatin) {
                    spanishVariantAssignments[i] = "latin"
                    anyHasIndicator = true
                } else if (isEuropean) {
                    spanishVariantAssignments[i] = "european"
                    anyHasIndicator = true
                }
            }

            // If no explicit indicators found, use heuristic:
            // last Spanish track = Latino, first = Castellano
            if (!anyHasIndicator && spanishIndices.size == 2) {
                spanishVariantAssignments[spanishIndices.first()] = "european"
                spanishVariantAssignments[spanishIndices.last()] = "latin"
            } else if (!anyHasIndicator) {
                // More than 2 without indicators — number them
                spanishIndices.forEachIndexed { idx, trackIdx ->
                    spanishVariantAssignments[trackIdx] = "generic_${idx + 1}"
                }
            }
        }

        // Second pass: build humanized names
        return tracks.mapIndexed { index, (id, originalName) ->
            if (id == -1) {
                // "Off" stays as-is
                id to originalName
            } else {
                val detectedLang = trackLanguages[index]
                if (detectedLang == null) {
                    // No language detected — leave name as-is
                    id to originalName
                } else {
                    val humanName = buildHumanName(
                        detectedLang = detectedLang,
                        originalName = originalName,
                        spanishCount = spanishCount,
                        isDeviceSpanish = isDeviceSpanish,
                        variantAssignment = spanishVariantAssignments[index]
                    )
                    id to humanName
                }
            }
        }
    }

    /**
     * Builds a human-friendly display name for a single track.
     */
    private fun buildHumanName(
        detectedLang: String,
        originalName: String,
        spanishCount: Int,
        isDeviceSpanish: Boolean,
        variantAssignment: String? = null
    ): String {
        // Spanish with variant differentiation
        if (detectedLang.startsWith("es")) {
            if (spanishCount >= 2 && variantAssignment != null) {
                return when {
                    variantAssignment == "latin" ->
                        if (isDeviceSpanish) "Español Latino" else "Spanish Latin"
                    variantAssignment == "european" ->
                        if (isDeviceSpanish) "Español Castellano" else "Spanish Castilian"
                    variantAssignment.startsWith("generic_") -> {
                        val num = variantAssignment.removePrefix("generic_")
                        if (isDeviceSpanish) "Español $num" else "Spanish $num"
                    }
                    else -> if (isDeviceSpanish) "Español" else "Spanish"
                }
            } else {
                // Single Spanish track — just "Español" / "Spanish"
                return if (isDeviceSpanish) "Español" else "Spanish"
            }
        }

        // All other languages: use the localized name map
        val names = localizedLanguageNames[detectedLang]
        return if (names != null) {
            if (isDeviceSpanish) names.first else names.second
        } else {
            // Unknown language code but was detected — keep original
            originalName
        }
    }
}