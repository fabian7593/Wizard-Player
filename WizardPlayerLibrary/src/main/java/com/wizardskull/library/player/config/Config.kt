package com.wizardskull.library.player.config

import com.wizardskull.library.player.utils.AppLogger
import org.videolan.libvlc.MediaPlayer

object Config {

    /** What the player writes to Logcat, in release builds too: set it to false to silence it. */
    @Volatile
    var SHOW_LOGS = true

    /**
     * Maps the profile's "buffer" setting to a prefetch read-ahead size, in KiB.
     *
     * ## Why this setting moved from network-caching to prefetch
     * The stored values (7777 / 11111 / 15000 / 25000) used to be milliseconds for
     * `--network-caching`, but that never reached playback: LibVLC's
     * `Media.setHWDecoderEnabled` injects `:network-caching=1500` on the Media, and a
     * media-level option beats an instance-level one. Wiring it through properly was tried
     * and reverted — `network-caching` is VLC's input `pts_delay`, so honouring 11111ms made
     * every audio/subtitle track switch go silent for ~11s while the restarted ES resynced.
     * See the note in `VideoViewModel.createMedia`.
     *
     * Prefetch is the right lever for the same goal: it downloads ahead without adding any
     * presentation delay, so track switching stays responsive.
     *
     * ## Measured on device (Honor DNY-NX9, MKV over HTTP, network cut mid-playback)
     * - `512` KiB (the previous hardcoded value): playback survived **8.9s**
     * - `16384` KiB (VLC's own default): playback survived **22.8s**
     *
     * The old 512 was 32x below VLC's default and was throttling the buffer.
     *
     * The values are read as the four labelled options the settings screen offers, so the
     * user's stored choice keeps its meaning ("fast" stays the leanest, "ultra" the deepest).
     */
    private fun prefetchBufferKiB(config: PlayerConfig): Int {
        val chosen = when (config.networkCachingMs ?: 11111) {
            in Int.MIN_VALUE..7777 -> 4_096    // "fast"    ~6s of cover
            in 7778..11111         -> 16_384   // "normal"  ~23s — VLC's own default
            in 11112..15000        -> 32_768   // "stable"  ~45s
            else                   -> 49_152   // "ultra"   ~68s
        }

        // Cap against what the device can actually spare, not against what kind of device it
        // is: a modern TV has plenty of headroom while a cheap box does not (one crash report
        // came from a device with 247 MiB available), and a phone already under memory
        // pressure deserves the same restraint. Taking at most an eighth of free memory keeps
        // a generous read-ahead from ever becoming the reason the process gets killed.
        val availableKiB = config.availableMemoryMb?.times(1_024) ?: return chosen
        val ceiling = (availableKiB / 8).coerceAtLeast(4_096)
        return chosen.coerceAtMost(ceiling)
    }

    fun createLibVlcConfig(config: PlayerConfig): ArrayList<String> {

        // TV: use "mediacodec_ndk,avcodec" so video stays HW-decoded while audio can
        // fall back to FFmpeg for codecs that MediaCodec doesn't support (EAC3, DTS, etc.).
        // Mobile/Tablet: use "mediacodec_ndk" only (all common audio codecs work fine via HW).
        val codec = when {
            config.preferHardwareDecoding == false -> "avcodec"
            config.isTv -> "mediacodec_ndk,avcodec"
            else -> "mediacodec_ndk"
        }

        if (config.isTv) {
            AppLogger.info("Config", "📺 TV mode: codec=$codec, audio filters disabled")
        }

        val vlcOptions = arrayListOf(
            // -- DECODING ENGINE OPTIONS --
            "--codec=$codec",

            // -- AUDIO DECODING: Always use software (avcodec) for audio on TV.
            // Some Xiaomi/Amlogic TVs report AC3/EAC3/DTS support via MediaCodec but
            // produce silence when decoding (missing Dolby/DTS license). By forcing audio
            // to software decoding we guarantee all audio codecs play correctly while
            // video remains hardware-accelerated.
            // NOTE: Now controlled via config.forceSoftwareAudio toggle (see below).

            // -- CACHING (BUFFERING) SETTINGS --
            "--file-caching=10000",
            "--network-caching=${config.networkCachingMs ?: 11111}",

            if (config.forceNoDropLateFrames == true) "--no-drop-late-frames" else "--drop-late-frames",
            if (config.forceNoSkipFrames == true) "--no-skip-frames" else "--skip-frames",

            // -- AUDIO DECODE: "Fix Silent Audio" toggle --
            // IMPORTANT VERSION NOTE: this app's LibVLC is version 3.6.3 (libvlc-android),
            // which packages VLC core 3.0.x. --mix-mode (AOUT_MIX_MODE_*) was checked and
            // does NOT exist in VLC 3.0.x's src/libvlc-module.c — it was only added in the
            // 4.0/master branch. Passing --mix-mode to 3.0.x's LibVLC broke player
            // initialization entirely (player got stuck on initial loading, not even
            // duration/time loaded) because LibVLC(options) fails/misbehaves on an unknown
            // option in this version. Confirmed by re-fetching and grepping the ACTUAL
            // libvlc-module.c for tag 3.0.21 (the version matching this app's LibVLC 3.6.3).
            //
            // On Android, both "mediacodec-audio" and "spdif" already default to false in
            // 3.0.x too, so --no-mediacodec-audio and --no-spdif remain no-ops here. Kept
            // below (harmless) for forward-compatibility only — they do NOT fix silent audio.
            //
            // The real fix for "video plays, audio silent" (multichannel 5.1/7.1 PCM sent to
            // a stereo-only TV output) in THIS VLC version is the legacy --stereo-mode=1
            // (AOUT_VAR_CHAN_STEREO), which does exist and is honored in 3.0.x. It is added
            // once below (shared with stereoDownmix) to avoid passing it twice when both
            // toggles are enabled.
            *(if (config.forceSoftwareAudio) arrayOf("--no-mediacodec-audio", "--no-spdif") else emptyArray()),

            // -- VOLUME NORMALIZATION: Levels volume across episodes/chapters --
            *(if (config.normalizeVolume) arrayOf("--audio-filter=normvol") else emptyArray()),

            // -- STEREO DOWNMIX: Improves voice clarity on 2-channel TVs receiving 5.1 audio,
            // AND is what actually fixes silent audio for the "Fix Silent Audio" toggle above --
            // Uses --stereo-mode=1 (AOUT_VAR_CHAN_STEREO), the option that actually exists and
            // is honored by VLC 3.0.x (this app's LibVLC version, 3.6.3). See the version note
            // above for why --mix-mode (4.0-only) was reverted.
            // Triggered by EITHER toggle (stereoDownmix OR forceSoftwareAudio) so both
            // settings keep working as the user expects without duplicating the option.
            *(if (config.stereoDownmix || config.forceSoftwareAudio) arrayOf("--stereo-mode=1") else emptyArray()),

            // -- DECODE PERFORMANCE: Skip loop filter to reduce CPU on software decode --
            // When "quality": omit entirely (let VLC use its defaults — no skip at all)
            *(when (config.decodePerformance) {
                "performance" -> arrayOf("--avcodec-skiploopfilter=3")  // Skip all (nonkey+nonref+bidir+all)
                "balanced" -> arrayOf("--avcodec-skiploopfilter=1")     // Skip non-ref frames only
                else -> emptyArray()                                    // quality: don't add the option
            }),

            // -- STREAM OUTPUT STABILITY --
            // Prevent VLC from reusing the sout (stream output) across media changes.
            // Without this, rapid stream switches can exhaust file descriptors (fd >= FD_SETSIZE),
            // triggering __FD_SET_chk abort in libvlcjni.so (the crash seen in Android Vitals).
            // Safe on all device types — it only affects VLC's internal sout reuse logic.
            "--no-sout-keep",

            // -- CLOCK & TIMING OPTIONS --
            "--clock-jitter=500",

            // -- UI & DISPLAY CLEANUP --
            "--no-osd",
            "--no-video-title-show",

            // -- SUBTITLE RENDERING ENGINE --
            "--sub-fps=5",

            // -- COLOR RENDERING OPTIMIZATIONS --
            "--dither-algo=-1",

            // -- SUBTITLE OVERLAP & TIMING CONTROL --
            "--subsdelay-mode=0",
            "--subsdelay-factor=0.0",
            "--subsdelay-overlap=0",

            // -- PREFETCH BUFFERING (driven by the profile's "buffer" setting) --
            // This is the read-ahead that actually protects playback from network hiccups.
            // Verified on device that the prefetch stream filter really is in the chain for
            // our streams: VLC logs `stream_filter module matching "prefetch,cache_block"` ->
            // `using stream_filter module "prefetch"` for the HTTP input. (Local files fall
            // through to cache_read, which is correct — prefetch declines when the OS can
            // seek fast.)
            "--prefetch-buffer-size=${prefetchBufferKiB(config)}",
            "--prefetch-read-size=262144",
            "--prefetch-seek-threshold=2097152",

            // -- AUDIO --
            "--no-audio-time-stretch",

            // -- PREFERRED AUDIO/SUBTITLE LANGUAGE (demuxer-level) --
            // Tells VLC to start playback with the preferred track from the container
            // metadata, avoiding the 1-2 second audio glitch caused by switching tracks
            // post-play via setAudioTrack(). If the preferred language is not available
            // in the container, VLC silently falls back to the container's default track.
            // applyTrackPreferences() still runs after ESAdded as a refinement pass for
            // cases where VLC's ISO-based matching doesn't cover (e.g. "Latino" label
            // without ISO tag, or selecting between multiple Spanish variants).
            *buildPreferredLanguageOptions(config),
        )

        // -- UNUSED OR EXPERIMENTAL OPTIONS (currently disabled due to compatibility issues) --
        // "--avcodec-fast",                    // Try fast decoding mode (may crash on some devices)
        // "--avcodec-hw=mediacodec",           // Explicitly use MediaCodec HW acceleration (conflicts in some setups)
        // "--codec=avcodec",                   // Use FFmpeg-based decoder instead of NDK (less efficient on Android)
        // "--freetype-spacing=0",              // Adjust inter-character spacing (not used)
        // "--freetype-monospaced",             // Force monospace font (not necessary)
        // "--effect-list=dummy",               // Disable audio visualizations (spectrum, etc.)
        // "--no-equalizer",                    // Disable audio equalizer (only needed if EQ was active)

        // -- FREETYPE FONT CONFIGURATION FOR SUBTITLES --
        // (Configured dynamically via buildSubtitleRenderingOptions below)

        val subtitleStyleOptions = buildSubtitleRenderingOptions(config)
        vlcOptions.addAll(subtitleStyleOptions)

        return vlcOptions
    }

    val AspectRatioOptions = listOf(
        VideoSizePreference.AUTOFIT.value to "Auto Fit",
        VideoSizePreference.FILL.value to "Fill",
        VideoSizePreference.CINEMATIC.value to "Cinematic",
        VideoSizePreference.RATIO_16_9.value to "16:9",
        VideoSizePreference.RATIO_4_3.value to "4:3",
        VideoSizePreference.RATIO_ULTRAWIDE.value to "Ultra Wide (21:9)"
    )

    /**
     * Builds the aspect ratio dialog options using host-supplied [PlayerLabels] for the
     * display names, while keeping the same [VideoSizePreference] keys/order as
     * [AspectRatioOptions]. This lets the host app localize the labels (e.g. "Auto Fit"
     * vs "Ajuste Automático") without WizardPlayerLibrary depending on the host's string
     * resources — the library stays autonomous, the host just passes translated strings
     * through [PlayerLabels].
     */
    fun buildAspectRatioOptions(labels: PlayerLabels): List<Pair<String, String>> = listOf(
        VideoSizePreference.AUTOFIT.value to labels.videoSizeAutofitLabel,
        VideoSizePreference.FILL.value to labels.videoSizeFillLabel,
        VideoSizePreference.CINEMATIC.value to labels.videoSizeCinematicLabel,
        VideoSizePreference.RATIO_16_9.value to labels.videoSize16x9Label,
        VideoSizePreference.RATIO_4_3.value to labels.videoSize4x3Label,
        VideoSizePreference.RATIO_ULTRAWIDE.value to labels.videoSizeUltrawideLabel
    )


    /**
     * Computes the "zoom to cover" scale factor for FILL mode using the video's REAL
     * decoded dimensions (corrected by the container's Sample Aspect Ratio), instead of a
     * fixed/guessed value. This guarantees the video always covers 100% of the window in
     * both dimensions — cropping only the overflowing axis — WITHOUT distorting the image.
     *
     * Why this can never distort: [MediaPlayer.setScale]'s own Javadoc defines `scale` as
     * "the ratio of the number of pixels on screen to the number of pixels in the original
     * decoded video IN EACH DIMENSION" — a single float applied uniformly to both axes.
     * It can only zoom in/out proportionally; it structurally cannot stretch one axis more
     * than the other (that distortion risk lives only in `aspectRatio`, which this FILL
     * mode leaves at "" / unset — see the rollback history in [applyAspectRatio]'s FILL
     * branch for why that matters).
     *
     * Verified against the actual libvlc-android source (MediaPlayer.java / VideoHelper.java,
     * fetched from code.videolan.org for the version matching this app's LibVLC) before
     * implementing this, to confirm `scale` really is a single uniform factor and not a
     * per-axis stretch.
     *
     * @return the computed scale factor, or null if the video track isn't known yet (e.g.
     *   called before media is assigned/parsed on the player) or the window size hasn't
     *   been reported yet. Callers MUST fall back to `scale = 0f` (Auto-Fit-equivalent,
     *   never distorts) when this returns null.
     */
    fun computeCoverScale(mediaPlayer: MediaPlayer?, windowWidthPx: Int, windowHeightPx: Int): Float? {
        if (mediaPlayer == null || windowWidthPx <= 0 || windowHeightPx <= 0) return null
        return try {
            val track = mediaPlayer.currentVideoTrack ?: return null
            if (track.width <= 0 || track.height <= 0) return null

            // Apply Sample Aspect Ratio (container pixel aspect ratio) to get the TRUE
            // display width — same correction VLC's own vout layout code applies
            // internally (see VideoHelper.updateVideoSurfaces' "ar" computation).
            val sarNum = if (track.sarNum > 0) track.sarNum else 1
            val sarDen = if (track.sarDen > 0) track.sarDen else 1
            val displayWidth = track.width.toDouble() * sarNum / sarDen
            val displayHeight = track.height.toDouble()
            if (displayWidth <= 0 || displayHeight <= 0) return null

            // "Cover" = take the LARGER of the two per-axis ratios so BOTH dimensions end
            // up fully covered (the smaller axis would otherwise leave a gap/letterbox).
            // Same concept as CSS `object-fit: cover` or Netflix's "Zoom" mode.
            val scaleX = windowWidthPx / displayWidth
            val scaleY = windowHeightPx / displayHeight
            maxOf(scaleX, scaleY).toFloat()
        } catch (e: Exception) {
            AppLogger.warning("Config", "⚠️ Could not compute Fill cover scale, falling back to Auto Fit: ${e.message}")
            null
        }
    }

    /**
     * Detects whether the CURRENT video track's real aspect ratio is "narrow" — i.e.
     * content mastered for pre-widescreen (4:3) TVs: true 4:3 (~1.33), 5:4 (~1.25), or
     * square-ish (~1:1). Used ONLY by the legacy auto-detect feature
     * ([PlayerConfig.enableLegacyAspectRatioAutoDetect]) to decide whether AUTOFIT should
     * be replaced by a 16:9 stretch for this specific content.
     *
     * Deliberately excludes:
     * - Modern widescreen ratios (16:9 ≈ 1.78, cinema 1.85/2.39, ultrawide) — nothing to fix.
     * - Portrait/vertical content (ratio < 0.9, e.g. mobile-shot 9:16 ≈ 0.56) — stretching
     *   vertical video horizontally to 16:9 would be nonsensical; this is not the
     *   "old square TV" case this feature targets at all.
     *
     * Returns false (safe no-op) if the video track isn't known yet — callers already
     * handle that by falling back to unmodified AUTOFIT, same pattern as [computeCoverScale].
     */
    fun isLegacyNarrowAspectRatio(mediaPlayer: MediaPlayer?): Boolean {
        if (mediaPlayer == null) return false
        return try {
            val track = mediaPlayer.currentVideoTrack ?: return false
            if (track.width <= 0 || track.height <= 0) return false
            val sarNum = if (track.sarNum > 0) track.sarNum else 1
            val sarDen = if (track.sarDen > 0) track.sarDen else 1
            val displayWidth = track.width.toDouble() * sarNum / sarDen
            val ratio = displayWidth / track.height.toDouble()
            ratio in 0.9..1.5
        } catch (e: Exception) {
            AppLogger.warning("Config", "⚠️ Could not determine video aspect ratio for legacy auto-detect: ${e.message}")
            false
        }
    }

    /**
     * Resolves which aspect ratio key should actually be applied, taking the legacy
     * auto-detect feature into account.
     *
     * Precedence (never overrides an explicit choice):
     * 1. If [enableLegacyAutoDetect] is false, OR [preferenceVideoSize] is anything other
     *    than AUTOFIT (user or profile explicitly picked Fill/16:9/4:3/Cinematic/Ultra Wide,
     *    or a per-content override exists) → return it UNCHANGED. This is the only branch
     *    that matters for every existing caller (default `enableLegacyAspectRatioAutoDetect
     *    = false`), so this function is a complete no-op for them.
     * 2. Otherwise (truly no explicit choice — resolves to AUTOFIT), check whether the
     *    CURRENT content is a legacy narrow-ratio video via [isLegacyNarrowAspectRatio].
     *    If so, return 16:9 (which stretches the image — an accepted tradeoff for this
     *    specific legacy-content case, confirmed acceptable by product decision). If not
     *    narrow (already widescreen) or unknown yet, return AUTOFIT unchanged.
     *
     * NOTE on "Auto Fit" picked explicitly by the user: if a user manually opens the
     * aspect ratio dialog and picks "Auto Fit" (rare — it's already the default), that
     * choice can get persisted as a per-content override of "autofit". On the NEXT
     * episode, this function cannot distinguish that from "nothing was ever chosen" —
     * both resolve to AUTOFIT — so the legacy stretch would still kick in if detected.
     * This is considered acceptable: "Auto Fit" semantically means "let the system decide
     * the best fit", which is exactly what this feature does for legacy content.
     */
    fun resolveEffectiveAspectRatioKey(
        mediaPlayer: MediaPlayer?,
        preferenceVideoSize: VideoSizePreference,
        enableLegacyAutoDetect: Boolean
    ): String {
        if (!enableLegacyAutoDetect || preferenceVideoSize != VideoSizePreference.AUTOFIT) {
            return preferenceVideoSize.value
        }
        return if (isLegacyNarrowAspectRatio(mediaPlayer)) {
            VideoSizePreference.RATIO_16_9.value
        } else {
            VideoSizePreference.AUTOFIT.value
        }
    }

    /**
     * Applies the desired aspect ratio setting to the MediaPlayer.
     * REGLA FUNDAMENTAL: TODOS los modos toman el MAX HEIGHT del device.
     * REGLA FUNDAMENTAL: Los subtítulos SIEMPRE deben ser visibles.
     * 
     * @param mediaPlayer The VLC media player instance
     * @param aspectRatio One of: "autofit", "fill", "cinematic", "16:9", "4:3", "21:9"
     * @param windowWidthPx Real window/screen width in pixels, used ONLY by FILL mode to
     *   compute the real zoom-to-cover scale via [computeCoverScale]. Defaults to 0 (unknown),
     *   which makes FILL fall back to the same safe scale=0f behavior as before this
     *   parameter existed — existing callers that don't pass it are entirely unaffected.
     * @param windowHeightPx Same as [windowWidthPx], for the height axis.
     * @param onApplied Optional callback invoked with the applied mode (useful for state sync).
     *   IMPORTANT: kept as the LAST parameter (even though windowWidthPx/windowHeightPx were
     *   added after it conceptually) so existing trailing-lambda call sites
     *   (`applyAspectRatio(mp, value) { ... }`) keep compiling unchanged — Kotlin's trailing
     *   lambda syntax requires the lambda to be the last parameter.
     */
    fun applyAspectRatio(
        mediaPlayer: MediaPlayer?,
        aspectRatio: String,
        windowWidthPx: Int = 0,
        windowHeightPx: Int = 0,
        onApplied: ((String) -> Unit)? = null
    ) {
        try {
            when (aspectRatio.lowercase()) {
                VideoSizePreference.AUTOFIT.value -> {
                    // Auto Fit: MAX HEIGHT del device, adapta width manteniendo proporción original
                    mediaPlayer?.aspectRatio = ""
                    mediaPlayer?.scale = 0f
                    mediaPlayer?.videoScale = MediaPlayer.ScaleType.SURFACE_FILL
                    //mediaPlayer?.videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
                    onApplied?.invoke(VideoSizePreference.AUTOFIT.value)
                }
                VideoSizePreference.FILL.value -> {
                    // ── ROLLBACK BLOCK #1 (kept commented on purpose) ───────────────────
                    // ORIGINAL implementation. Root cause of the reported bug ("Fill rompe
                    // la imagen / se sale del tamaño real"): mediaPlayer.aspectRatio forces
                    // the DISPLAY aspect ratio VLC uses to render the video, not a "crop
                    // mode". Hardcoding "21:9" here made VLC STRETCH/DISTORT any content
                    // that isn't already 21:9 (the vast majority of the catalog: 16:9,
                    // 4:3, 2.39:1 cinema, etc.) to force it into a 21:9 shape, on top of
                    // SURFACE_FILL. That combination is what caused the visible distortion.
                    // If newer implementations below misbehave on some device, uncomment
                    // this block (and comment out the others) to revert to this original.
                    //
                    // mediaPlayer?.aspectRatio = "21:9"
                    // mediaPlayer?.scale = 1f
                    // mediaPlayer?.videoScale = MediaPlayer.ScaleType.SURFACE_FILL
                    // //mediaPlayer?.videoScale = MediaPlayer.ScaleType.SURFACE_FIT_SCREEN

                    // ── ROLLBACK BLOCK #2 (kept commented on purpose) ───────────────────
                    // Intermediate fix: removed the forced "21:9" aspectRatio, so VLC keeps
                    // the video's REAL aspect ratio (no more distortion). This IS safe and
                    // does eliminate the distortion bug, but has a known limitation: with
                    // scale=0f there is no real "zoom to cover" — visually it behaves like
                    // Auto Fit (may show letterbox bars) instead of the Netflix-style
                    // "fills the screen, crops the excess" effect the Fill button implies.
                    // Kept here as a safe rollback target if the cover-zoom calculation
                    // below ever misbehaves (e.g. wrong scale on some exotic codec/container).
                    //
                    // mediaPlayer?.aspectRatio = ""
                    // mediaPlayer?.scale = 0f
                    // mediaPlayer?.videoScale = MediaPlayer.ScaleType.SURFACE_FILL

                    // ── CURRENT IMPLEMENTATION ───────────────────────────────────────────
                    // Real "zoom to cover" (same idea as CSS `object-fit: cover` / Netflix's
                    // "Zoom"): aspectRatio stays "" so VLC never forces a fake DAR (no
                    // distortion, same guarantee as rollback #2 above), but `scale` is now
                    // computed from the video's REAL decoded dimensions vs. the actual
                    // window size, so it reliably fills 100% of the screen on any source
                    // proportion (16:9, 4:3, cinema, vertical, etc.) instead of relying on a
                    // fixed guessed value. See computeCoverScale()'s KDoc for why a single
                    // uniform `scale` factor can never distort the image.
                    //
                    // computeCoverScale() safely returns null when the video track isn't
                    // known yet (e.g. this runs before Media is parsed) — in that case we
                    // fall back to scale=0f, IDENTICAL to rollback #2's safe behavior, so
                    // this can never regress to something worse than the already-safe
                    // intermediate fix. A refinement pass re-applies the accurate cover
                    // scale once the video track becomes known (see the Vout event handler
                    // in VideoViewModel.handleMediaPlayerEvent).
                    val coverScale = computeCoverScale(mediaPlayer, windowWidthPx, windowHeightPx)
                    mediaPlayer?.aspectRatio = ""
                    mediaPlayer?.scale = coverScale ?: 0f
                    mediaPlayer?.videoScale = MediaPlayer.ScaleType.SURFACE_FILL
                    onApplied?.invoke(VideoSizePreference.FILL.value)
                }
                VideoSizePreference.CINEMATIC.value -> {
                    // Cinematic 2:1: MAX HEIGHT del device, width calculado según ratio 2:1
                    mediaPlayer?.aspectRatio = "2:1"
                    mediaPlayer?.scale = 1f
                    mediaPlayer?.videoScale = MediaPlayer.ScaleType.SURFACE_FILL
                    onApplied?.invoke(VideoSizePreference.CINEMATIC.value)
                }
                VideoSizePreference.RATIO_16_9.value -> {
                    // 16:9: MAX HEIGHT del device, width calculado según ratio 16:9
                    mediaPlayer?.aspectRatio = "16:9"
                    mediaPlayer?.scale = 0f
                    mediaPlayer?.videoScale = MediaPlayer.ScaleType.SURFACE_16_9
                    onApplied?.invoke(VideoSizePreference.RATIO_16_9.value)
                }
                VideoSizePreference.RATIO_4_3.value -> {
                    // 4:3: MAX HEIGHT del device, width calculado según ratio 4:3
                    mediaPlayer?.aspectRatio = "4:3"
                    mediaPlayer?.scale = 0f
                    mediaPlayer?.videoScale = MediaPlayer.ScaleType.SURFACE_FILL
                    onApplied?.invoke(VideoSizePreference.RATIO_4_3.value)
                }
                VideoSizePreference.RATIO_ULTRAWIDE.value -> {
                    // Ultra Wide 21:9: MAX HEIGHT del device, width calculado según ratio 21:9
                    // Perfecto para pantallas de vehículos como Geely Coolray
                    mediaPlayer?.aspectRatio = "21:9"
                    mediaPlayer?.scale = 2f
                    mediaPlayer?.videoScale = MediaPlayer.ScaleType.SURFACE_FILL
                    onApplied?.invoke(VideoSizePreference.RATIO_ULTRAWIDE.value)
                }
                else -> {
                    // Default: Auto Fit
                    mediaPlayer?.aspectRatio = ""
                    mediaPlayer?.scale = 0f
                    mediaPlayer?.videoScale = MediaPlayer.ScaleType.SURFACE_FILL
                    onApplied?.invoke(VideoSizePreference.AUTOFIT.value)
                }
            }
        } catch (e: Exception) {
            AppLogger.error("Config", "❌ Error applying aspect ratio: ${e.message}")
        }
    }



    fun buildSubtitleRenderingOptions(config: PlayerConfig): List<String> {
        val options = mutableListOf<String>()

        // -- FONT SIZE LOGIC --
        val fontSizeValue = when (config.fontSize) {
            FontSize.XSMALL -> 25
            FontSize.SMALL -> 22
            FontSize.MEDIUM -> 19
            FontSize.HIGH -> 16
        }
        options += "--freetype-rel-fontsize=$fontSizeValue"

        // -- BORDER OUTLINE THICKNESS --
        val outlineThickness = when (config.borderType) {
            BorderType.NONE -> 0
            BorderType.BASIC -> 1
            BorderType.NORMAL -> 2
        }
        options += "--freetype-outline-thickness=$outlineThickness"

        // -- SHADOW OPACITY --
        val shadowOpacity = if (config.hasShadowText) 80 else 0
        options += "--freetype-shadow-opacity=$shadowOpacity"

        // -- FONT COLOR --
        val hexColor = String.format("0x%06x", config.textColor)
        options += "--freetype-color=$hexColor"

        // -- CONFIGURACIÓN MEJORADA PARA VISIBILIDAD DE SUBTÍTULOS --
        options += "--freetype-background-opacity=0"
        options += "--freetype-opacity=255"  // Máxima opacidad para mejor visibilidad
        options += "--freetype-font=Arial"
        
        // -- POSICIONAMIENTO CRÍTICO DE SUBTÍTULOS --
        // IMPORTANTE: Asegurar que los subtítulos SIEMPRE sean visibles
        options += "--sub-margin=15"  // Margen más grande desde el borde inferior
        options += "--subsdec-encoding=UTF-8"  // Codificación UTF-8 para caracteres especiales
        
        // -- CONFIGURACIÓN ANTI-OVERLAP PARA MODO FILL --
        // Evitar que los subtítulos se oculten cuando la imagen llena toda la pantalla
        options += "--sub-autodetect-file"  // Auto-detectar archivos de subtítulos
        //options += "--sub-text-scale=1.0"  // Escala normal de texto
        
        // -- POSICIÓN FORZADA DE SUBTÍTULOS --
        // Forzar posición en la parte inferior visible de la pantalla
        //options += "--subpos=95"  // Posición vertical: 95% desde arriba (muy abajo)

        return options
    }

    /**
     * Builds VLC --audio-language and --sub-language options from user preferences.
     *
     * VLC expects ISO 639-1 (2-letter: "es", "en") or ISO 639-2/B (3-letter: "spa", "eng")
     * codes. Our app uses codes like "es", "es-mx", "es-es", "en", etc. Since VLC does not
     * understand regional variants (e.g. "es-mx"), we extract the base language code.
     *
     * Behavior when the preferred language is NOT in the container:
     * - VLC silently ignores the option and uses the container's default track.
     * - No crash, no error, no silence — just the default track plays.
     *
     * This eliminates the 1-2 second audio glitch on start for the common case where
     * the container DOES have the preferred language tagged with an ISO code.
     */
    private fun buildPreferredLanguageOptions(config: PlayerConfig): Array<String> {
        val options = mutableListOf<String>()

        // Extract base ISO 639-1 code from preference (e.g. "es-mx" → "es", "en" → "en")
        val audioBase = config.preferenceLanguage.lowercase().split("-").firstOrNull()
        if (!audioBase.isNullOrEmpty()) {
            options += "--audio-language=$audioBase"
            AppLogger.debug("Config", "🔊 VLC audio-language hint: $audioBase (from preference: ${config.preferenceLanguage})")
        }

        // Only set subtitle language if the user has an active subtitle preference.
        // Empty or "off" means subtitles should be disabled — do NOT pass --sub-language
        // in that case, otherwise VLC would activate the container's default subtitle track.
        val subtitlePref = config.preferenceSubtitle
        if (!subtitlePref.isNullOrEmpty() &&
            !subtitlePref.equals("off", ignoreCase = true) &&
            !subtitlePref.equals("disabled", ignoreCase = true)
        ) {
            val subBase = subtitlePref.lowercase().split("-").firstOrNull()
            if (!subBase.isNullOrEmpty()) {
                options += "--sub-language=$subBase"
                AppLogger.debug("Config", "📝 VLC sub-language hint: $subBase (from preference: $subtitlePref)")
            }
        }

        return options.toTypedArray()
    }

}