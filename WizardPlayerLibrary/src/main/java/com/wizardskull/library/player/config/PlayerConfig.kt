package com.wizardskull.library.player.config
import kotlinx.parcelize.Parcelize
import android.os.Parcelable


// -- VIDEO ITEM DATA MODEL --
@Parcelize
data class VideoItem(
    val title: String,                       // Video title
    val subtitle: String? = null,            // Optional subtitle text
    val url: String,                         // Video URL
    val season: Number? = null,              // Optional season number
    val episodeNumber: Number? = null,       // Optional episode number
    val lastSecondView: Number? = null,      // Resume playback from this time (in seconds)
) : Parcelable


// -- PLAYER CONFIGURATION (UI, PREFERENCES, BEHAVIOR) --
@Parcelize
data class PlayerConfig(
    // Playlist of videos to play
    val videoItems: List<VideoItem>,

    // -- UI Colors --
    val primaryColor: Int = 0xFF2C7414.toInt(),  // Flash of a double tap on touch screens (a dark tint of the brand)
    val focusColor: Int = 0xFFFFFFFF.toInt(),    // No effect: the focus is always white over video
    val inactiveColor: Int = 0xFF888888.toInt(), // No effect, kept so existing code compiles

    // -- UI Sizes --
    val diameterButtonCircleDp: Int = 48,       // No effect, kept so existing code compiles
    val iconSizeDp: Int = 24,                   // No effect, kept so existing code compiles

    // -- UI Controls Visibility --
    val showSubtitleButton: Boolean = true,     // Show the subtitles button
    val showAudioButton: Boolean = true,        // Show the audio button
    val showUnifiedLanguageButton: Boolean = false, // One "Audio & Subtitles" button instead of those two
    val showAspectRatioButton: Boolean = true,  // Show aspect ratio button

    // -- Playback Behavior --
    val autoPlay: Boolean = true,               // Starts by itself, and plays the next video at the end (false = closes at the end)
    val startEpisodeNumber: Int? = null,        // Optional: start from this episode (by number)
    val playbackProgress: Long = 180_000,       // How often (ms) onGetCurrentTime and onGetCurrentItem report while playing

    // -- Language Preferences --
    val preferenceLanguage: String = "en",      // Preferred audio language -> es, es-es, es-mx, en, fr, pt, de, it, ja, ko, zh
    val preferenceSubtitle: String? = "es",      // Preferred subtitle language -> es, es-es, es-mx, en, fr, pt, de, it, ja, ko, zh

    // -- Aspect Ratio Preference --
    val preferenceVideoSize: VideoSizePreference = VideoSizePreference.AUTOFIT,

    // -- Legacy 4:3 auto-detection --
    // When true AND preferenceVideoSize resolves to AUTOFIT (i.e. no explicit per-content
    // override and no profile-level choice pointing at a specific mode — see
    // Config.resolveEffectiveVideoSize), old "square-ish" content (4:3, 5:4, 1:1 — content
    // mastered for pre-widescreen TVs) is automatically stretched to 16:9 instead of
    // showing pillarbox bars. This intentionally allows distortion for that narrow-aspect
    // legacy content — an explicit product decision. Any explicit user selection (Fill,
    // 16:9, 4:3, Cinematic, Ultra Wide, or even an explicit "Auto Fit" saved as a
    // per-content override) always takes priority and is never overridden by this.
    // Default false: existing WizardPlayerLibrary consumers are entirely unaffected unless
    // they opt in explicitly.
    val enableLegacyAspectRatioAutoDetect: Boolean = false,

    // -- Watermark / Branding --
    val watermarkResId: Int? = null, // Optional watermark
    val showWatermark: Boolean = true,        // Show watermark
    val brandingSize: Int? = 32,              // Size of watermark in dp

    // -- Subtitle Style Preferences --
    val fontSize: FontSize = FontSize.MEDIUM,      // Subtitle font size: SMALL, MEDIUM, HIGH
    val borderType: BorderType = BorderType.BASIC, // Subtitle border: NONE, BASIC, NORMAL
    val hasShadowText: Boolean = true,             // Whether to render text shadow
    val textColor: Int = 0xffffff,                  // Subtitle text color (e.g. white),

    val forceNoDropLateFrames: Boolean? = false,
    val forceNoSkipFrames: Boolean? = false,
    val networkCachingMs: Int? = 7777,

    // Decoding (HW/SW)
    val preferHardwareDecoding: Boolean? = true, // null = auto (use heuristic shouldForceHWDecoding)
    val forceHardwareStrict: Boolean? = false,    // null = default VLC (false). true = withouth fallback to SW

    // -- Audio pipeline settings --
    val forceSoftwareAudio: Boolean = false,      // Force audio decode via software (fixes silent AC3/EAC3 on some TVs)
    val normalizeVolume: Boolean = false,         // Apply volume normalization (levels volume across episodes)
    val stereoDownmix: Boolean = false,           // Downmix surround to stereo (improves voice clarity on 2-channel TVs)

    // -- Decode performance setting --
    val decodePerformance: String = "quality",    // "quality" / "balanced" / "performance" (controls skiploopfilter)

    // -- Device type (affects audio pipeline and codec fallback) --
    val isTv: Boolean = false,                    // true = TV device (no audio filters, codec fallback chain)

    // -- Memory headroom, in MiB, as reported by ActivityManager.MemoryInfo.availMem --
    // Used to size the prefetch read-ahead against what the device can actually spare
    // rather than against what kind of device it is. null = unknown, no cap applied.
    val availableMemoryMb: Int? = null,

    // -- Touch double-tap seek (mobile/tablet only — TV always uses D-pad/focus) --
    val touchSeekEnabled: Boolean = true,         // Enable double-tap to seek on touch devices
    val touchSeekStepSeconds: Int = 10,           // Seconds per tap (each new tap adds this many seconds)

    // -- Cast integration (enables cast-related UI hooks from host app) --
    val castEnabled: Boolean = false,             // No effect: WizardVideoPlayer(showCastButton = true)

    // -- Overlay accent --
    // Progress bar fill (and its buffering hint), the check of the active option in the panels
    // and the TV focus ring of the resume prompt's button: a host with its own brand passes its
    // bright accent. Must read well over dark video: a light, saturated color works best. The
    // focus itself stays white over video whatever this is.
    val accentColor: Int = 0xFF3399FF.toInt(),
    // Background of the side panels (audio & subtitles, picture), so they match the host's own
    // side panels. Keep it nearly opaque: the panel sits over moving video.
    val panelColor: Int = 0xF2141B24.toInt(),

    // -- Leaving the app --
    // true = when the player stops being visible (Home button, another app, the TV turned
    // off) it exits through onExit with the current position, as if the user had pressed
    // Back, instead of pausing and resuming on return. Meant for TVs, where coming back to a
    // video that starts playing by itself is unexpected. Ignored while casting.
    val exitOnBackground: Boolean = false,

    // -- Resuming after a long pause --
    // Paused longer than this, Play reopens the stream at the same position instead of just
    // resuming. While paused, the server closes the idle connection: plain play() then runs
    // what VLC had buffered ahead (seconds to a minute) and stops when that runs out (seen
    // after 20 min, not after 6, on the production server: 2 min leaves margin). 0 =
    // always plain play(). Ignored while casting.
    val reopenAfterPauseMs: Long = 120_000L,
) : Parcelable


// -- CUSTOMIZABLE UI TEXT LABELS --

@Parcelize
data class PlayerLabels(
    val nextLabel: String = "Next ▶",                       // Next video
    val audioLabel: String = "Audio",                       // Audio track label
    val subtitleLabel: String = "Subtitles",                // Subtitle track label
    val aspectRatioLabel: String = "Aspect",                // Aspect ratio toggle label
    val exitPrompt: String = "Press back again to exit",    // Double back to exit
    val selectAudioTitle: String = "Select Audio",          // Dialog title for audio tracks
    val selectSubtitleTitle: String = "Select Subtitles",   // Dialog title for subtitle tracks
    val aspectRatioTitle: String = "Aspect Ratio",          // Dialog title for aspect ratio
    val titleContinueWatching: String = "Do you want to continue watching?", // Resume question
    val buttonContinueWatching: String = "Continue Watching",               // Button for resume
    val buttonResetVideo: String = "Reset Video",           // Button for restart
    val errorConnectionMessage: String = "No Internet Connection", // Network error message
    // Unified Language/Subtitle Dialog Labels
    val unifiedLanguageTitle: String = "Select Option",     // Title for unified language/subtitle selection
    val audioOptionLabel: String = "Audio Language",        // Option for audio language selection
    val subtitleOptionLabel: String = "Subtitles",          // Option for subtitle selection
    // Video Size / Aspect Ratio option labels (shown in the aspect ratio selection dialog).
    // Host app supplies localized strings; defaults below preserve the previous hardcoded
    // English labels so existing callers that don't pass these keep working unchanged.
    val videoSizeAutofitLabel: String = "Auto Fit",
    val videoSizeFillLabel: String = "Fill",
    val videoSizeCinematicLabel: String = "Cinematic",
    val videoSize16x9Label: String = "16:9",
    val videoSize4x3Label: String = "4:3",
    val videoSizeUltrawideLabel: String = "Ultra Wide (21:9)",

    // -- Accessibility labels for the transport controls --
    // These are what a screen reader announces, so they describe the ACTION the button
    // performs. Play/pause share one button, hence two labels swapped by state.
    val playLabel: String = "Play",
    val pauseLabel: String = "Pause",
    val castLabel: String = "Cast",
    val pictureInPictureLabel: String = "Picture in picture",

    // -- Controls with text (the labels shown next to the icons) --
    val audioSubtitlesLabel: String = "Audio & Subtitles",  // Button + panel title
    val pictureLabel: String = "Picture",                   // Button + panel title (video size)
    val nextEpisodeLabel: String = "Next episode",
    val audioSectionLabel: String = "Audio",                // Column header in the panel
    val subtitlesSectionLabel: String = "Subtitles",        // Column header in the panel
    val subtitlesOffLabel: String = "Off",                  // The "no subtitles" option

    // -- Remote hints at the bottom of the TV panels ("[OK] select · [Back] close") --
    val hintKeyOk: String = "OK",
    val hintKeyBack: String = "Back",
    val hintSelect: String = "select",
    val hintApply: String = "apply",
    val hintChangeColumn: String = "change column",
    val hintClose: String = "close",
    val closeLabel: String = "Close",
    val backLabel: String = "Back",
    val rewindLabel: String = "Rewind %1${'$'}d seconds",       // %1$d = seconds
    val forwardLabel: String = "Forward %1${'$'}d seconds",     // %1$d = seconds

    // -- Picture panel: one line under each video size explaining what it does --
    val videoSizeAutofitDescription: String = "Adapts automatically to your screen",
    val videoSizeFillDescription: String = "No black bars, crops the edges",
    val videoSizeCinematicDescription: String = "Wide cinema format",
    val videoSize16x9Description: String = "Standard widescreen",
    val videoSize4x3Description: String = "Classic TV format",
    val videoSizeUltrawideDescription: String = "Ultra-wide cinema format",

    // -- Resume prompt (replaces the "continue watching?" dialog) --
    val resumingFromLabel: String = "Resuming from %1${'$'}s",  // %1$s = time, e.g. 04:14
    val startOverLabel: String = "Start over"
) : Parcelable
