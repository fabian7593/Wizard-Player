package com.wizardskull.library.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.example.vlc.utils.LanguageMatcher
import com.example.vlc.utils.NetworkMonitor
import com.wizardskull.library.player.composable.SeekFeedbackOverlay
import com.wizardskull.library.player.composable.ToastAnimatedVisibility
import com.wizardskull.library.player.composable.WatermarkBranding
import com.wizardskull.library.player.config.Config.applyAspectRatio
import com.wizardskull.library.player.config.Config.buildAspectRatioOptions
import com.wizardskull.library.player.config.PlayerConfig
import com.wizardskull.library.player.config.PlayerLabels
import com.wizardskull.library.player.config.VideoItem
import com.wizardskull.library.player.config.VideoSizePreference
import com.wizardskull.library.player.gesture.HandleBackPressVisibleControls
import com.wizardskull.library.player.gesture.handlePlayerGestures
import com.wizardskull.library.player.handler.HandleAppLifecycle
import com.wizardskull.library.player.handler.HandleConnectionLoss
import com.wizardskull.library.player.handler.HandleExitRequest
import com.wizardskull.library.player.handler.HandleInitialFocus
import com.wizardskull.library.player.handler.HandleMediaPlayerReinit
import com.wizardskull.library.player.handler.HandleNetworkMonitor
import com.wizardskull.library.player.handler.HandlePlayerCleanup
import com.wizardskull.library.player.handler.HandleResumePlayback
import com.wizardskull.library.player.handler.ReportCurrentPlaybackStatus
import com.wizardskull.library.player.surface.WizardPlayerView
import com.wizardskull.library.player.utils.AppLogger
import com.wizardskull.library.player.utils.DeviceTypeUtils
import com.wizardskull.library.player.utils.ExitOnce
import com.wizardskull.library.player.utils.SetupFullscreenLandscape
import com.wizardskull.library.player.utils.playNextOrExit
import com.wizardskull.library.utils.GeneralUtils
import com.wizardskull.library.viewmodel.VideoViewModel
import com.wizardskull.library.widgets.CustomVideoSlider
import com.wizardskull.library.widgets.PanelHint
import com.wizardskull.library.widgets.PanelOption
import com.wizardskull.library.widgets.PanelOptionColumn
import com.wizardskull.library.widgets.PlayerButtonSize
import com.wizardskull.library.widgets.PlayerControlButton
import com.wizardskull.library.widgets.PlayerScrims
import com.wizardskull.library.widgets.PlayerSidePanel
import com.wizardskull.library.widgets.PlayerUiColors
import com.wizardskull.library.widgets.PlayerUiDimens
import com.wizardskull.library.widgets.ResumePrompt
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.MediaPlayer

/**
 * A stream that has not reported its duration after this long is considered stuck: normal
 * starts take a few seconds even on slow connections, and network-caching is ~11s at most.
 */
private const val PLAYBACK_START_TIMEOUT_MS = 20_000L

/**
 * D-pad presses on the seek bar closer than this are one seek, applied once they stop: each
 * seek makes VLC request and buffer the stream again.
 */
private const val KEY_SEEK_SETTLE_MS = 500L

/**
 * Where the resume prompt sits, as a fraction of the screen height from the bottom: above
 * two lines of subtitles at their largest size (each line is 1/16 of the height, see
 * Config.buildSubtitleRenderingOptions), which take about 17% with VLC's margin.
 */
private const val RESUME_PROMPT_BOTTOM_FRACTION = 0.2f

/**
 * WizardVideoPlayer composable
 * Displays fullscreen VLC-based video playback with customizable controls and multilingual labels.
 *
 * Only [config] and [onExit] are required: [onExit] is where the host closes the player, with the
 * position in seconds to save.
 */
@Composable
fun WizardVideoPlayer(
    config: PlayerConfig,
    labels: PlayerLabels = PlayerLabels(),
    onAspectRatioChanged: (String) -> Unit = {},
    onAudioChanged: (String) -> Unit = {},
    onSubtitleChanged: (String) -> Unit = {},
    onGetCurrentTime: (Long) -> Unit = {},
    onGetCurrentItem: (VideoItem?) -> Unit = {},
    onExit: (Long) -> Unit,
    // ─── Cast hooks (backward-compatible defaults) ───
    isCasting: Boolean = false,
    castDeviceName: String? = null,
    onCastButtonClick: (() -> Unit)? = null,
    onStopCastClick: (() -> Unit)? = null,
    showCastButton: Boolean = false,
    castOverlayContent: (@Composable () -> Unit)? = null,
    // When true, local playback pauses (and resumes automatically once this goes back to
    // false, unless [isCasting] became true in the meantime — the local surface is about to
    // be hidden by castOverlayContent then anyway). Handled internally via the ViewModel
    // instead of exposing the raw MediaPlayer, so this can never drift out of sync with the
    // player's own isPlaying/controls state the way an external mediaPlayer.pause() call can.
    isPreparingCast: Boolean = false,
    // ─── LibVLC/MediaPlayer exposure hook (for cast renderer control) ───
    onMediaPlayerReady: ((LibVLC, MediaPlayer) -> Unit)? = null,
    // ─── User-initiated aspect ratio selection hook ───
    // Unlike [onAspectRatioChanged] (which also fires on the AUTO-APPLY path when the
    // surface is (re)configured on every episode change, via VideoViewModel.configureVOut),
    // this callback ONLY fires when the user explicitly picks an option from the aspect
    // ratio dialog. Hosts should use this one (not onAspectRatioChanged) to persist a
    // per-content override, mirroring how onAudioChanged/onSubtitleChanged are used for
    // per-content language overrides. Optional with a no-op default so existing callers
    // that don't pass it keep compiling and behaving exactly as before.
    onUserSelectedAspectRatio: ((String) -> Unit)? = null,
    // ─── Non-fatal error reporting hook ───
    // Optional: the host app wires this to its own crash-reporting SDK (e.g.
    // FirebaseCrashlytics.recordException). Null by default so WizardPlayerLibrary
    // stays free of any host dependency — see HandlerEffects.kt / VideoViewModel.kt
    // call sites for what gets reported (already-existing catch blocks and bounded
    // timeouts around known potential hangs, nothing new is caught or delayed).
    onNonFatalError: ((Throwable, Map<String, String>) -> Unit)? = null,
    // ─── Playback self-recovery hook ───
    // Optional: fires when a stall/freeze/error recovers on its own (opposite signal from
    // onNonFatalError). Null by default, same decoupling reasoning.
    onPlaybackRecovered: ((source: String) -> Unit)? = null,
    // ─── Playback-start watchdog hook ───
    // Optional: fires once per stream when it never reported a duration within
    // PLAYBACK_START_TIMEOUT_MS of being opened — the "black player, disabled buttons,
    // time never loads" state. Receives the stream URL (so the host can probe it; it may
    // carry credentials, so the host must never log or report it as-is) and the player
    // state at that moment. Null by default, same decoupling reasoning as above.
    onPlaybackStartTimeout: ((streamUrl: String, details: Map<String, String>) -> Unit)? = null,
    // ─── Alternative stream address hook ───
    // Optional: another address for a stream that could not be opened (error before it
    // played, the retries used up, or the start watchdog above), or null when there is none.
    // Null by default: nothing changes for a host that does not pass it.
    onStreamUrlFailed: ((failedUrl: String) -> String?)? = null,
    // ─── Real duration hook ───
    // Optional: the length of each item's stream (seconds) once LibVLC knows it. Hosts that
    // keep watch progress should judge "finished" against this rather than catalog
    // metadata, which can be missing or nominal. Null by default.
    onDurationKnown: ((item: VideoItem, durationSeconds: Long) -> Unit)? = null,
    // ─── Player lifetime while casting ───
    // true (default): leaving the player while casting keeps the LibVLC MediaPlayer alive,
    // for hosts casting through it (VLC renderer). false: the host's cast does not use this
    // player (e.g. the receiver loads the stream itself), so it is released like any exit.
    keepPlayerAliveWhileCasting: Boolean = true,
    // ─── Continuing on this device after a cast ───
    // (stream url, seconds): where local playback continues once casting stops — the TV's
    // position. Applies while the current item has that url, without the resume prompt.
    // Without it the surface reopened at the saved position, or at 0 if the prompt had
    // already been shown for the episode.
    localResumeAfterCast: Pair<String, Long>? = null,
    // ─── Picture-in-picture (the host's floating window) ───
    // While true only the video and a thin progress bar show: no controls, panels or prompts
    // (the window is small and takes no touches; its buttons are the system's).
    isInPictureInPicture: Boolean = false,
    // Button next to Cast that opens the floating window (touch screens; the host decides
    // when the device allows it).
    showPictureInPictureButton: Boolean = false,
    onPictureInPictureClick: (() -> Unit)? = null,
    // Asked when the screen is left (ON_PAUSE): true keeps the video playing, for the floating
    // window. Then, when the screen stops (the window was closed, or the screen turned off),
    // the player exits through onExit with its position, like the back arrow.
    keepPlayingWhenLeaving: () -> Boolean = { false },
    // The player's remote, for the floating window's buttons (see [PlayerRemote]).
    onPlayerRemoteReady: ((PlayerRemote) -> Unit)? = null
) {
    val context = LocalContext.current
    SetupFullscreenLandscape(context)
    val latestOnDurationKnown by rememberUpdatedState(onDurationKnown)
    // Every way out (Back, the end of the last item, the app leaving the screen) goes through
    // here: the ON_STOP after a Back exit used to report it a second time
    val latestOnExit by rememberUpdatedState(onExit)
    val exitOnce = remember { ExitOnce { seconds -> latestOnExit(seconds) } }

    // ───────────────────────────────────────────────────────
    // 🎞️ VLC engine and media player setup
    // ───────────────────────────────────────────────────────
    var libVLC by remember { mutableStateOf<LibVLC?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    // ───────────────────────────────────────────────────────
    // 🔁 State and UI holders
    // ───────────────────────────────────────────────────────
    // Used to request focus for the play/pause button (especially important on Android TV).
    val playFocusRequester = remember { FocusRequester() }

    // Used to request focus for the video slider (for keyboard/remote navigation).
    val sliderFocusRequester = remember { FocusRequester() }

    // The main ViewModel handling player state and logic.
    val viewModel = remember { VideoViewModel() }
    // Wire the host's non-fatal error reporting hook (if any) into the ViewModel so
    // its internal recovery routines (performStreamRecovery, attemptErrorRecovery) can
    // reach it — those are plain class methods, not Composables, so they can't receive
    // onNonFatalError as a parameter directly.
    viewModel.onNonFatalError = onNonFatalError
    viewModel.onPlaybackRecovered = onPlaybackRecovered
    viewModel.onStreamUrlFailed = onStreamUrlFailed

    // Indicates whether the video is currently playing.
    val isPlaying by viewModel.isPlaying.collectAsState()

    // Indicates whether the video is buffering/loading.
    val isBuffering by viewModel.isBuffering.collectAsState()

    // Indicates whether next episode is loading (prevents multiple rapid clicks)
    val isLoadingNextEpisode by viewModel.isLoadingNextEpisode.collectAsState()

    // The current playback position of the video in seconds.
    val currentTime by viewModel.currentTime.collectAsState()

    // The total duration of the video in seconds.
    val videoLength by viewModel.videoLength.collectAsState()

    // Whether the playback controls should be visible on screen.
    val showControls by viewModel.showControls.collectAsState()

    // The current URL of the video being played.
    val videoUrl by viewModel.videoUrl.collectAsState()

    // Whether the player should trigger an exit action (e.g. user requested exit).
    val shouldExitApp by viewModel.shouldExitApp.collectAsState()

    // Whether to display a prompt asking the user to confirm exiting.
    val showExitPrompt by viewModel.showExitPrompt.collectAsState()

    // ✅ Enhanced: Collect seeking state in Composable context
    val isUserSeeking by viewModel.isUserSeeking.collectAsState()

    // A list of available audio tracks (index and display name).
    val audioTracks = remember { mutableStateListOf<Pair<Int, String>>() }

    // A list of available subtitle tracks (index and display name).
    val subtitleTracks = remember { mutableStateListOf<Pair<Int, String>>() }

    // Cast is a mobile/tablet-only feature: on a TV the button must NEVER be drawn.
    // The host already gates `showCastButton`, but this is checked again here — with the
    // library's own detection on top of config.isTv — so no host wiring (or a stale
    // config flag) can put the button on a TV screen.
    val isTvDevice = remember(config.isTv) { config.isTv || DeviceTypeUtils.isTv(context) }

    //connection
    val isConnected by NetworkMonitor.isConnected.collectAsState()
    val showConnectionWarning = remember { mutableStateOf(false) }

    // Determines the starting index of the video to be played, based on the episode number.
    // If the episode number is not found, defaults to index 0.
    val initialIndex = remember(config.startEpisodeNumber, config.videoItems) {
        config.videoItems.indexOfFirst { item ->
            item.episodeNumber?.toInt() == config.startEpisodeNumber
        }.takeIf { it >= 0 } ?: 0
    }

    // Holds the currently selected video index.
    val currentIndex = remember { mutableStateOf(initialIndex) }

    // The actual video item (title, URL, subtitle, etc.) based on the current index.
    val currentItem = remember(currentIndex.value) {
        config.videoItems.getOrNull(currentIndex.value)
    }

    val TAG = "WizardVideoPlayer"
    
    // Track previous item to detect episode changes
    val previousItem = remember { mutableStateOf<VideoItem?>(null) }
    
    // Flag to prevent showing the resume prompt multiple times for the same episode
    val hasShownContinueDialog = remember { mutableStateOf<String?>(null) }
    

    // ───────────────────────────────────────────────────────
    // Validate Internet Connection
    // ───────────────────────────────────────────────────────
    val coroutineScope = rememberCoroutineScope()

    // ───────────────────────────────────────────────────────
    // 🎛️ Overlay: look, actions, panels, resume prompt
    // ───────────────────────────────────────────────────────
    val uiColors = remember(config.accentColor, config.panelColor) { PlayerUiColors.of(config) }
    val dimens = remember(isTvDevice) { PlayerUiDimens.of(isTvDevice) }
    // The player draws under a phone's camera cutout: keep the controls clear of it.
    val edgeInsets = if (isTvDevice) Modifier
        else Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))

    val tracksReady = (audioTracks.isNotEmpty() || subtitleTracks.isNotEmpty()) && isConnected
    val canControlPlayback = videoUrl.isNotEmpty() && videoLength > 0 && isConnected
    val hasNextEpisode = config.videoItems.size > 1 && currentIndex.value < config.videoItems.lastIndex

    fun keepControlsVisible() {
        viewModel.setUserInteracting(true)
        viewModel.startUserInteractionTimeout()
    }

    fun togglePlayback() {
        if (!canControlPlayback) return
        try {
            // Through the view model: it reopens the stream after a long pause
            if (isPlaying) viewModel.pausePlayback() else viewModel.resumePlayback(allowReopen = !isCasting)
            viewModel.toggleControls(true)
            keepControlsVisible()
        } catch (e: Exception) {
            AppLogger.error(TAG, "❌ Playback toggle failed: ${e.message}")
        }
    }

    /** The ±10 s buttons of touch screens (step = config.touchSeekStepSeconds). */
    fun seekBy(deltaSeconds: Int) {
        if (!canControlPlayback) return
        val target = (viewModel.currentTime.value + deltaSeconds)
            .coerceIn(0L, (viewModel.videoLength.value - 1).coerceAtLeast(0L))
        viewModel.quickSeek(target)
        keepControlsVisible()
    }

    // The floating window's buttons act like the on-screen ones (latest state at each press)
    val latestTogglePlayback by rememberUpdatedState({ togglePlayback() })
    val latestSeekBy by rememberUpdatedState({ seconds: Int -> seekBy(seconds) })
    val playerRemote = remember(viewModel) {
        object : PlayerRemote {
            override val isPlaying = viewModel.isPlaying
            override fun currentPositionSeconds(): Long = viewModel.currentTime.value
            override fun togglePlayPause() = latestTogglePlayback()
            override fun seekBy(seconds: Int) = latestSeekBy(seconds)
        }
    }
    val latestOnPlayerRemoteReady by rememberUpdatedState(onPlayerRemoteReady)
    LaunchedEffect(playerRemote) { latestOnPlayerRemoteReady?.invoke(playerRemote) }
    // Entering the window: the controls are hidden, so they are not there when it comes back
    // to full screen (panels: below, with closePanel)
    LaunchedEffect(isInPictureInPicture) {
        if (isInPictureInPicture) viewModel.toggleControls(false)
        // The whole picture in the window, the chosen size back in full screen
        viewModel.setPictureInPicture(isInPictureInPicture)
    }
    // Casting: the black-screen watchdog has no picture to look for on this surface
    LaunchedEffect(isCasting) { viewModel.setCasting(isCasting) }

    fun playNextEpisode() {
        // Prevent multiple clicks while loading
        if (isLoadingNextEpisode) {
            AppLogger.debug(TAG, "🚫 Next episode clicked but already loading, ignoring")
            return
        }
        try {
            // Set loading state immediately to prevent multiple clicks
            viewModel.setLoadingNextEpisode(true)
            // Save current time before switching episode
            onGetCurrentTime(currentTime * 1000L)
            // Switch to next episode. The onGetCurrentItem callback runs automatically
            // through HandleMediaPlayerReinit when currentItem changes.
            currentIndex.value += 1
            runCatching { playFocusRequester.requestFocus() }
            AppLogger.debug(TAG, "🎬 Next episode clicked - episode changed to index ${currentIndex.value}")
        } catch (e: Exception) {
            AppLogger.warning(TAG, "⚠️ Failed to switch video: ${e.message}")
            viewModel.setLoadingNextEpisode(false)
        }
    }

    // Panels (audio & subtitles / picture). The button that opened one gets the focus back
    // when it closes; the controls stay up underneath while it is open.
    var activePanel by remember { mutableStateOf<PlayerPanel?>(null) }
    var panelOpener by remember { mutableStateOf<FocusRequester?>(null) }
    var selectedAudioId by remember { mutableStateOf<Int?>(null) }
    var selectedSubtitleId by remember { mutableStateOf<Int?>(null) }
    val audioSubsButtonFocus = remember { FocusRequester() }
    val audioButtonFocus = remember { FocusRequester() }
    val subtitlesButtonFocus = remember { FocusRequester() }
    val pictureButtonFocus = remember { FocusRequester() }

    fun openPanel(panel: PlayerPanel, opener: FocusRequester) {
        selectedAudioId = viewModel.getCurrentAudioTrack()
        selectedSubtitleId = viewModel.getCurrentSubtitleTrack()
        panelOpener = opener
        viewModel.setOverlayOpen(true)
        viewModel.toggleControls(true)
        activePanel = panel
    }

    fun closePanel() {
        activePanel = null
        viewModel.setOverlayOpen(false)
        keepControlsVisible()
        val opener = panelOpener
        coroutineScope.launch {
            kotlinx.coroutines.delay(120)
            runCatching { opener?.requestFocus() }
        }
    }

    // A panel open when the floating window starts is closed: it would come back over the
    // video in full screen
    LaunchedEffect(isInPictureInPicture) {
        if (isInPictureInPicture && activePanel != null) {
            activePanel = null
            viewModel.setOverlayOpen(false)
        }
    }

    // Some stream events reload the track lists (cleared, then filled again). If they stay
    // empty while the audio & subtitles panel is open it would be an empty panel: close it.
    val hasNoTracks = audioTracks.isEmpty() && subtitleTracks.isEmpty()
    LaunchedEffect(hasNoTracks, activePanel) {
        if (!hasNoTracks || activePanel == null || activePanel == PlayerPanel.PICTURE) return@LaunchedEffect
        kotlinx.coroutines.delay(800)
        closePanel()
    }

    fun selectAudioTrack(id: Int, name: String) {
        // First: VLC's ESSelected for this pick must find it is the choice (VideoViewModel.onVlcSelectedTrack)
        viewModel.onUserChoseAudio(id)
        mediaPlayer?.setAudioTrack(id)
        selectedAudioId = id
        val langCode = LanguageMatcher.detectLanguageCode(name)
        // A track that says no language has nothing to remember (the text "null" was saved)
        langCode?.let { onAudioChanged.invoke(it) }
        // Update playerConfig so the next episode auto-selects the same language
        viewModel.playerConfig = viewModel.playerConfig?.copy(
            preferenceLanguage = langCode ?: viewModel.playerConfig?.preferenceLanguage ?: ""
        )
    }

    fun selectSubtitleTrack(id: Int, name: String) {
        // First: VLC's ESSelected for this pick must find it is the choice (VideoViewModel.onVlcSelectedTrack)
        viewModel.onUserChoseSubtitle(id)
        mediaPlayer?.setSpuTrack(id)
        selectedSubtitleId = id
        val langCode = LanguageMatcher.detectSubtitleCode(name)
        // «Desactivado» (-1) is "off": its label went through the detector and was saved as
        // "unknown", so it did not stay off next time. A track with no language: nothing to remember.
        if (id == -1) onSubtitleChanged.invoke("off") else langCode?.let { onSubtitleChanged.invoke(it) }
        // Update playerConfig so the next episode auto-selects the same subtitle
        val subtitlePref = if (id == -1) "" else (langCode ?: viewModel.playerConfig?.preferenceSubtitle ?: "")
        viewModel.playerConfig = viewModel.playerConfig?.copy(preferenceSubtitle = subtitlePref)
    }

    fun selectPictureSize(selectedKey: String) {
        applyAspectRatio(mediaPlayer, selectedKey) {
            onAspectRatioChanged.invoke(it)
        }
        // Update playerConfig so the next episode of this series auto-applies the same
        // video size (mirrors the audio/subtitle persistence above).
        viewModel.playerConfig = viewModel.playerConfig?.copy(
            preferenceVideoSize = VideoSizePreference.entries.firstOrNull { it.value == selectedKey }
                ?: viewModel.playerConfig?.preferenceVideoSize
                ?: VideoSizePreference.AUTOFIT
        )
        // FILL: playback is already running, so the real video size is known — refine the
        // zoom-to-cover scale now instead of waiting for the next Vout event. No-op for
        // every other mode.
        viewModel.refreshFillCoverScaleIfNeeded()
        // Notify the host of the USER-INITIATED selection only (not the auto-apply path in
        // VideoViewModel.configureVOut), so it can persist a per-content override.
        onUserSelectedAspectRatio?.invoke(selectedKey)
    }

    // Resume: the stream opens directly at the saved position (see startAtSeconds below:
    // one load, no "load from 0:00, then seek" double load) and a short prompt offers
    // "Start over". It replaced a dialog that stopped the video to ask.
    var resumeFromSeconds by remember { mutableStateOf<Long?>(null) }
    var pendingResumeSeconds by remember { mutableStateOf<Long?>(null) }
    var pendingResumeNeedsSeek by remember { mutableStateOf(false) }
    var resumeRequest by remember { mutableIntStateOf(0) }

    /**
     * Shows the resume prompt for [seconds]. [seek] = true only when playback is NOT
     * already there (the saved position changed while this episode was playing).
     */
    fun requestResume(seconds: Long, seek: Boolean) {
        pendingResumeSeconds = seconds
        pendingResumeNeedsSeek = seek
        resumeRequest++
    }

    LaunchedEffect(resumeRequest) {
        if (resumeRequest == 0) return@LaunchedEffect
        val seconds = pendingResumeSeconds ?: return@LaunchedEffect
        if (pendingResumeNeedsSeek) {
            kotlinx.coroutines.delay(300)
            AppLogger.debug(TAG, "🎯 Seeking to the saved position ${seconds}s")
            viewModel.quickSeek(seconds)
        }
        // The prompt lives where the controls do: hide them while it shows
        viewModel.toggleControls(false)
        resumeFromSeconds = seconds
    }

    // Any key or tap that brings the controls back dismisses the prompt
    LaunchedEffect(showControls) {
        if (showControls) resumeFromSeconds = null
    }

    // ───────────────────────────────────────────────────────
    // ⏩ Double-tap seek state (accumulative, touch only)
    // ───────────────────────────────────────────────────────

    // Whether the seek feedback overlay is currently visible
    var showSeekOverlay by remember { mutableStateOf(false) }

    // Direction of the last seek gesture
    var seekOverlayIsForward by remember { mutableStateOf(true) }

    // Live tap counter — accumulates within the current burst, RESET immediately after commit
    // so a new tap during the post-seek display window restarts the count from zero.
    var seekTapCount by remember { mutableIntStateOf(0) }

    // Decoupled display counter — drives what the overlay shows. Holds the latest visible value
    // even after seekTapCount has been reset, so the overlay does not flash "+0s" during the
    // post-seek fade-out window.
    var seekDisplayCount by remember { mutableIntStateOf(0) }

    // Monotonically increasing trigger: bumped on every double-tap to wake the LaunchedEffect
    var seekTrigger by remember { mutableIntStateOf(0) }

    // LaunchedEffect reacts to each new seekTrigger, waits 900ms for more taps, then commits
    LaunchedEffect(seekTrigger) {
        if (seekTrigger == 0) return@LaunchedEffect // Skip initial state

        // Wait for more taps to arrive within the burst window.
        // 900ms gives enough time for users to chain 3-4 taps comfortably without feeling rushed.
        kotlinx.coroutines.delay(900)

        // Snapshot before resetting so the actual seek matches what the user saw on the overlay
        val tapsToCommit = seekTapCount
        val deltaSeconds = tapsToCommit * config.touchSeekStepSeconds
        val newTime = if (seekOverlayIsForward) {
            (viewModel.currentTime.value + deltaSeconds).coerceAtMost(viewModel.videoLength.value - 1)
        } else {
            (viewModel.currentTime.value - deltaSeconds).coerceAtLeast(0L)
        }

        AppLogger.debug(
            TAG,
            "⏩ Seek committed: ${if (seekOverlayIsForward) "+" else "-"}${deltaSeconds}s → ${newTime}s"
        )

        // Reset the live counter IMMEDIATELY so a tap during the fade-out window starts at 1.
        // seekDisplayCount is intentionally left untouched so the overlay keeps showing the
        // committed value during the fade-out (e.g. "+20s" stays visible until the overlay hides).
        seekTapCount = 0

        viewModel.quickSeek(newTime)

        // Keep overlay visible briefly after the seek so the user reads the final value
        kotlinx.coroutines.delay(500)
        showSeekOverlay = false
    }

    // ───────────────────────────────────────────────────────
    // Handle Continue Watching Dialog for Episode Changes and Progress Updates
    // ───────────────────────────────────────────────────────
    LaunchedEffect(currentItem, currentItem?.lastSecondView) {
        currentItem?.let { item ->
            val previous = previousItem.value
            
            // Check if this is an episode change (not initial load) OR if lastSecondView was updated
            val isEpisodeChange = previous != null && previous != item
            val isProgressUpdate = previous != null && previous == item && 
                                 previous.lastSecondView != item.lastSecondView
            
            // Reset dialog flag when episode changes
            if (isEpisodeChange) {
                hasShownContinueDialog.value = null
                AppLogger.debug(TAG, "🔄 Episode changed, reset continue dialog flag")
            }
            
            // An episode change is handled when its video starts (onStart below): the new
            // stream opens directly at its saved position. Only a saved position that
            // changes while this episode is already playing needs a seek here.
            if (isProgressUpdate) {
                // For series episodes, check if we have lastSecondView > 0
                if (item.lastSecondView?.toLong()?.takeIf { it > 0 } != null) {
                    val lastSecondViewSec = item.lastSecondView!!.toLong()
                    val episodeKey = "${item.title}_${item.season}_${item.episodeNumber}"
                    
                    // Only show popup if not already shown for this episode
                    if (hasShownContinueDialog.value != episodeKey) {
                        AppLogger.debug(TAG, "🔄 Progress updated for ${item.title} with lastSecondView: ${lastSecondViewSec}s - showing resume prompt")

                        requestResume(lastSecondViewSec, seek = true)
                        hasShownContinueDialog.value = episodeKey
                    } else {
                        AppLogger.debug(TAG, "🚫 Continue dialog already shown for ${item.title}, skipping")
                    }
                }
            }
            
            // Update previous item reference
            previousItem.value = item
        }
    }

    //change the player to new video
    HandleMediaPlayerReinit(
        currentItem = currentItem,
        context = context,
        mediaPlayer = mediaPlayer,
        libVLC = libVLC,
        setMediaPlayer = { newPlayer ->
            mediaPlayer = newPlayer
            // Notify host app when LibVLC and MediaPlayer are ready (for cast renderer control)
            if (newPlayer != null && libVLC != null) {
                onMediaPlayerReady?.invoke(libVLC!!, newPlayer)
            }
        },
        setLibVLC = { libVLC = it },
        viewModel = viewModel,
        config = config,
        onGetCurrentItem = onGetCurrentItem,
        onGetCurrentTime = onGetCurrentTime,
        onNonFatalError = onNonFatalError
    )
    //get current item and get current time
    // Enhanced: Pass mediaPlayer to get real-time directly
    ReportCurrentPlaybackStatus(
        currentItem = currentItem,
        currentTime = currentTime,
        mediaPlayer = mediaPlayer,
        onGetCurrentTime = onGetCurrentTime,
        onGetCurrentItem = onGetCurrentItem,
        intervalMillis = config.playbackProgress
    )
    
    // Enhanced: Also report time on seek events
    LaunchedEffect(isUserSeeking) {
        if (!isUserSeeking && currentTime > 0) {
            // Report time when seeking finishes
            onGetCurrentTime(currentTime * 1000L)
        }
    }

    //Network Monitor
    HandleNetworkMonitor(context)

    // Heartbeat: periodically recheck connectivity when the player reports disconnected.
    // Fixes stale NetworkMonitor state on devices where the onAvailable callback
    // doesn't fire reliably after a transient network loss.
    LaunchedEffect(isConnected) {
        if (!isConnected) {
            // Start periodic recheck while disconnected
            while (true) {
                kotlinx.coroutines.delay(5_000) // Check every 5 seconds
                NetworkMonitor.recheckConnection()
                // If recheckConnection corrected the state, isConnected will update
                // via collectAsState and this LaunchedEffect will be cancelled/relaunched
                if (NetworkMonitor.isConnected.value) break
            }
        }
    }

    // Playback-start watchdog: a stream that never reports its duration leaves the player
    // black with every control disabled (they all require videoLength > 0) and nothing in
    // Crashlytics, because no exception is ever thrown. Restarts per stream and per
    // MediaPlayer (episode change / reinit); fires at most once for each.
    LaunchedEffect(videoUrl, mediaPlayer) {
        val url = videoUrl
        val player = mediaPlayer
        if (url.isEmpty() || player == null || onPlaybackStartTimeout == null) return@LaunchedEffect
        kotlinx.coroutines.delay(PLAYBACK_START_TIMEOUT_MS)
        if (viewModel.videoLength.value > 0L || isCasting) return@LaunchedEffect

        val vlcState = try {
            if (player.isReleased) "released" else player.playerState.toString()
        } catch (_: Exception) {
            "unavailable"
        }
        AppLogger.warning("WizardVideoPlayer", "⏱️ No duration after ${PLAYBACK_START_TIMEOUT_MS}ms — reporting playback start timeout")
        onPlaybackStartTimeout(
            url,
            mapOf(
                "timeout_ms" to PLAYBACK_START_TIMEOUT_MS.toString(),
                "is_connected" to NetworkMonitor.isConnected.value.toString(),
                "is_buffering" to viewModel.isBuffering.value.toString(),
                "is_playing" to viewModel.isPlaying.value.toString(),
                "vlc_state" to vlcState
            )
        )
        viewModel.onPlaybackStartTimedOut()
    }

    // Pause local playback while the host is preparing a cast session (e.g. transcoding
    // audio) so the video doesn't keep advancing behind the "Preparing..." dialog — both
    // wasting battery decoding a view about to be hidden and making the eventual cast
    // handoff position stale. Goes through mediaPlayer.pause() + viewModel.setIsPlaying so
    // the player's own state stays consistent (an external pause() call the ViewModel
    // doesn't know about can get silently overridden by the player's normal state handling).
    // Resumes automatically once preparation ends, but only if playback was actually running
    // beforehand and casting didn't succeed (isCasting hides this surface anyway).
    var wasPlayingBeforeCastPrep by remember { mutableStateOf(false) }
    LaunchedEffect(isPreparingCast) {
        if (isPreparingCast) {
            wasPlayingBeforeCastPrep = isPlaying
            if (isPlaying) {
                mediaPlayer?.pause()
                viewModel.setIsPlaying(false)
            }
        } else if (wasPlayingBeforeCastPrep && !isCasting) {
            mediaPlayer?.play()
            viewModel.setIsPlaying(true)
        }
    }

    //Reconnect when get internet
    HandleResumePlayback(
        isConnected = isConnected,
        currentItem = currentItem,
        mediaPlayer = mediaPlayer,
        viewModel = viewModel,
        coroutineScope = coroutineScope
    )
    //Show toast when the connection is loss
    HandleConnectionLoss(
        isConnected = isConnected,
        coroutineScope = coroutineScope,
        mediaPlayer = mediaPlayer,
        viewModel = viewModel,
        showConnectionWarning = showConnectionWarning,
        onNonFatalError = onNonFatalError
    )

    //Press back button
    //get the time and close
    HandleExitRequest(
        shouldExitApp = shouldExitApp,
        currentTime = currentTime,
        onExit = exitOnce::exit,
        onGetCurrentTime = onGetCurrentTime
    )
    // Handle back button behavior
    HandleBackPressVisibleControls(viewModel)

    //focus when visible buttons are visible
    HandleInitialFocus(
        showControls = showControls,
        playFocusRequester = playFocusRequester
    )

    // ✅ Enhanced: Handle background/foreground lifecycle
    HandleAppLifecycle(
        viewModel = viewModel,
        isCasting = isCasting,
        exitOnBackground = config.exitOnBackground,
        keepPlayingWhenLeaving = keepPlayingWhenLeaving,
        onBackgroundExit = { positionSeconds ->
            if (!exitOnce.hasExited) {
                onGetCurrentTime(positionSeconds * 1000L)
                exitOnce.exit(positionSeconds)
            }
        }
    )

    // Similar to Garbage Collector
    HandlePlayerCleanup(viewModel, libVLC, isCasting = isCasting && keepPlayerAliveWhileCasting)

    // Where the current episode's stream opens: its saved position until the resume prompt
    // has been handled for it, 0 afterwards (e.g. if the surface is rebuilt).
    val currentEpisodeKey = "${currentItem?.title}_${currentItem?.season}_${currentItem?.episodeNumber}"
    val castHandoffSeconds = localResumeAfterCast
        ?.takeIf { it.first == currentItem?.url && it.second > 0 }?.second
    val resumeStartSeconds = castHandoffSeconds
        ?: if (hasShownContinueDialog.value == currentEpisodeKey) 0L
        else currentItem?.lastSecondView?.toLong()?.takeIf { it > 0 } ?: 0L

    // ───────────────────────────────────────────────────────
    // 🧱 Main player container with interactions
    // ───────────────────────────────────────────────────────
    Box(

        modifier = Modifier
            .fillMaxSize()
            .handlePlayerGestures(
                isPlaying = isPlaying,
                videoUrl = videoUrl,
                showControls = showControls,
                viewModel = viewModel,
                isPlayButtonEnabled = videoUrl.isNotEmpty() && videoLength > 0 && isConnected,
                mediaPlayer = mediaPlayer,
                allowReopen = !isCasting,
                onSeekTap = { isForward ->
                    // Respect the configuration switch — when disabled, ignore the gesture entirely.
                    if (!config.touchSeekEnabled) return@handlePlayerGestures

                    // If the direction changed, reset the count so the label restarts from ×1
                    if (showSeekOverlay && seekOverlayIsForward != isForward) {
                        seekTapCount = 0
                    }

                    seekOverlayIsForward = isForward
                    seekTapCount += 1
                    // Keep the visible counter in sync with the live counter — they only diverge
                    // briefly after a commit (so the overlay keeps showing the committed value
                    // while seekTapCount is reset to 0).
                    seekDisplayCount = seekTapCount
                    showSeekOverlay = true

                    // Bump the trigger so LaunchedEffect(seekTrigger) restarts its 600ms window
                    seekTrigger += 1
                }
            )
    ) {
        // ───── Video Background ─────
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            if (!isCasting && videoUrl.isNotEmpty() && mediaPlayer != null) {

                key(videoUrl + mediaPlayer.hashCode()) {
                    val executor = viewModel.getExecutor()
                    // This view plays exactly this URL: its LengthChanged belongs to that item,
                    // even while the episode on screen is already changing
                    val viewVideoUrl = videoUrl

                    WizardPlayerView(
                        modifier = Modifier.fillMaxSize(),
                        config = config,
                        mediaPlayer = mediaPlayer!!,
                        videoUrl = videoUrl,
                        executor = executor,
                        videoViewModel = viewModel, // ← Agregar el parámetro faltante
                        onAspectRatioChanged = {
                            onAspectRatioChanged(it)
                        },
                        onAudioChanged = {
                            onAudioChanged(it)
                        },
                        onTracksLoaded = {
                            val deviceLang = java.util.Locale.getDefault().language
                            // Humanize first (assigns variant names), then sort by priority
                            // so "Español Latino" / "Spanish Latin" sorts before Castellano
                            val humanized = LanguageMatcher.humanizeTrackNames(it, deviceLang)
                            audioTracks.clear()
                            audioTracks.addAll(LanguageMatcher.sortTracksByPriority(humanized))
                        },
                        onSubtitleLoaded = {
                            val deviceLang = java.util.Locale.getDefault().language
                            // Humanize first (assigns variant names), then sort by priority
                            // so "Español Latino" / "Spanish Latin" sorts before Castellano
                            val humanized = LanguageMatcher.humanizeTrackNames(it, deviceLang)
                            subtitleTracks.clear()
                            subtitleTracks.addAll(LanguageMatcher.sortTracksByPriority(humanized))
                        },
                        onPlaybackStateChanged = { viewModel.onPlaybackChanged(it) },
                        onBufferingChanged = {
                            // Pass through LibVLC's buffering state directly.
                            // Previously this had `it || !isConnected` which forced
                            // isBuffering=true whenever the network was down. This caused
                            // the loading spinner to get stuck permanently after reconnection
                            // because LibVLC doesn't always emit Buffering(100%) after
                            // pause→play. The connection loss UI is already handled by
                            // HandleConnectionLoss (toast) and HandleResumePlayback (resume).
                            viewModel.onBufferingChanged(it)
                        },
                        onEndReached = {
                            playNextOrExit(
                                config = config,
                                currentIndex = currentIndex,
                                currentTime = currentTime,
                                onGetCurrentTime = onGetCurrentTime,
                                onExit = exitOnce::exit,
                                viewModel = viewModel
                            )
                        },
                        onDurationChanged = { durationMs ->
                            viewModel.onDurationChanged(durationMs)
                            if (durationMs > 0) {
                                config.videoItems.firstOrNull { it.url == viewVideoUrl }
                                    ?.let { latestOnDurationKnown?.invoke(it, durationMs / 1000) }
                            }
                        },
                        startAtSeconds = resumeStartSeconds,
                        onStart = {
                            // Continuing where the TV was: no "continuing from" prompt (its
                            // saved position is not where playback is)
                            if (castHandoffSeconds != null) {
                                hasShownContinueDialog.value = currentEpisodeKey
                                return@WizardPlayerView
                            }
                            currentItem?.lastSecondView?.toLong()?.takeIf { it > 0 }?.let { lastSecondViewSec ->
                                val episodeKey = "${currentItem?.title}_${currentItem?.season}_${currentItem?.episodeNumber}"
                                
                                // Only show popup if not already shown for this episode
                                if (hasShownContinueDialog.value != episodeKey) {
                                    AppLogger.debug(TAG, "🎬 Video started at its saved position ${lastSecondViewSec}s - showing resume prompt")

                                    // Already there: the media was opened at startAtSeconds
                                    requestResume(lastSecondViewSec, seek = false)
                                    hasShownContinueDialog.value = episodeKey
                                } else {
                                    AppLogger.debug(TAG, "🚫 Continue dialog already shown for ${currentItem?.title}, skipping onStart")
                                }
                            }
                        }
                    )
                }
            }

            // ───── Cast Overlay (shown when casting) ─────
            if (isCasting && castOverlayContent != null) {
                castOverlayContent()
            }
        }

        // ───── Buffer Indicator ─────
        // Reflects the LOCAL player's buffering state, which stops updating once
        // WizardPlayerView unmounts for casting (see the !isCasting gate above) — without
        // this guard a spinner frozen mid-buffer could linger on top of castOverlayContent.
        if (isBuffering && !isCasting) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Color.White
            )
        }

        // ───── Double-tap seek feedback overlay (Netflix-style half-moon) ─────
        // Local-only gesture feedback — meaningless (and confusing) once taps stop reaching
        // the local mediaPlayer, so it's suppressed the same way as the controls below.
        // Left side overlay (rewind) — circle is shifted off the left edge
        SeekFeedbackOverlay(
            visible = showSeekOverlay && !seekOverlayIsForward && !isCasting && !isInPictureInPicture,
            isForward = false,
            tapCount = seekDisplayCount,
            seekStepSeconds = config.touchSeekStepSeconds,
            primaryColor = Color(config.primaryColor),
            modifier = Modifier.align(Alignment.CenterStart)
        )
        // Right side overlay (fast-forward) — circle is shifted off the right edge
        SeekFeedbackOverlay(
            visible = showSeekOverlay && seekOverlayIsForward && !isCasting && !isInPictureInPicture,
            isForward = true,
            tapCount = seekDisplayCount,
            seekStepSeconds = config.touchSeekStepSeconds,
            primaryColor = Color(config.primaryColor),
            modifier = Modifier.align(Alignment.CenterEnd)
        )

        // ───── UI Controls Overlay ─────
        // Hidden entirely while casting — castOverlayContent (added above, inside the video
        // background Box) is the only UI that should show; these controls act on the LOCAL
        // player, which isn't what's actually playing once isCasting is true, and used to sit
        // layered on top of the cast overlay (its seek bar even intercepted taps meant for the
        // cast overlay's own stop button).
        //
        // Layout: dark gradients top and bottom; title on top (touch: back arrow + cast);
        // touch: big play/pause with ±10 s in the center; bottom: progress bar with times,
        // then a row of labeled buttons (TV: play/pause first).
        AnimatedVisibility(
            visible = showControls && !isCasting && !isInPictureInPicture,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                PlayerScrims(dimens)

                // ─── Top: (back) title + subtitle (cast) ───
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .then(edgeInsets)
                        .padding(horizontal = dimens.edgePadding, vertical = if (isTvDevice) 28.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(dimens.buttonGap)
                ) {
                    if (!isTvDevice) {
                        PlayerControlButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = labels.backLabel,
                            onClick = { viewModel.exitNow() },
                            isTv = false,
                            colors = uiColors,
                            dimens = dimens
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentItem?.title ?: "",
                            color = Color.White,
                            fontSize = dimens.titleSize,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!currentItem?.subtitle.isNullOrBlank()) {
                            Text(
                                text = currentItem?.subtitle ?: "",
                                color = uiColors.contentDim,
                                fontSize = dimens.subtitleSize,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (showCastButton && !isTvDevice && onCastButtonClick != null) {
                        PlayerControlButton(
                            icon = Icons.Default.Cast,
                            contentDescription = labels.castLabel,
                            onClick = {
                                // Snapshot the position right now — the periodic
                                // onGetCurrentTime beacon only fires every playbackProgress ms
                                // (2 min by design, see ReportCurrentPlaybackStatus), far too
                                // stale to reflect a seek the user just made before tapping Cast.
                                if (currentTime > 0) {
                                    onGetCurrentTime(currentTime * 1000L)
                                }
                                onCastButtonClick.invoke()
                            },
                            isTv = false,
                            colors = uiColors,
                            dimens = dimens,
                            // Same readiness gate as the other controls, so every control
                            // "wakes up" together.
                            enabled = tracksReady
                        )
                    }
                    if (showPictureInPictureButton && !isTvDevice && onPictureInPictureClick != null) {
                        PlayerControlButton(
                            icon = Icons.Default.PictureInPictureAlt,
                            contentDescription = labels.pictureInPictureLabel,
                            onClick = {
                                // The controls go first: the window grows out of what is on
                                // screen, and they showed in it for a moment (phone test, 2026-10-28)
                                viewModel.toggleControls(false)
                                coroutineScope.launch {
                                    repeat(2) { withFrameNanos { } }
                                    onPictureInPictureClick()
                                }
                            },
                            isTv = false,
                            colors = uiColors,
                            dimens = dimens,
                            enabled = canControlPlayback
                        )
                    }
                }

                // ─── Center (touch): −10 s · play/pause · +10 s ───
                if (!isTvDevice) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(48.dp)
                    ) {
                        PlayerControlButton(
                            icon = Icons.Default.Replay10,
                            contentDescription = labels.rewindLabel.format(config.touchSeekStepSeconds),
                            onClick = { seekBy(-config.touchSeekStepSeconds) },
                            isTv = false,
                            colors = uiColors,
                            dimens = dimens,
                            enabled = canControlPlayback,
                            size = PlayerButtonSize.Seek
                        )
                        PlayerControlButton(
                            icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) labels.pauseLabel else labels.playLabel,
                            onClick = { togglePlayback() },
                            isTv = false,
                            colors = uiColors,
                            dimens = dimens,
                            enabled = canControlPlayback,
                            size = PlayerButtonSize.Primary,
                            focusRequester = playFocusRequester
                        )
                        PlayerControlButton(
                            icon = Icons.Default.Forward10,
                            contentDescription = labels.forwardLabel.format(config.touchSeekStepSeconds),
                            onClick = { seekBy(config.touchSeekStepSeconds) },
                            isTv = false,
                            colors = uiColors,
                            dimens = dimens,
                            enabled = canControlPlayback,
                            size = PlayerButtonSize.Seek
                        )
                    }
                }

                // ─── Bottom: progress bar, then the buttons ───
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .then(edgeInsets)
                        .padding(
                            start = dimens.edgePadding,
                            end = dimens.edgePadding,
                            bottom = if (isTvDevice) 28.dp else 16.dp
                        ),
                    verticalArrangement = Arrangement.spacedBy(if (isTvDevice) 14.dp else 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = GeneralUtils.formatTime(currentTime),
                            color = Color.White,
                            fontSize = dimens.timeSize,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                        )
                        CustomVideoSlider(
                            enabled = isConnected,
                            currentTime = currentTime,
                            videoLength = videoLength,
                            onSeekChanged = { newTime ->
                                // ✅ Enhanced: Start seeking on first change, then just update
                                if (!isUserSeeking) {
                                    viewModel.onSeekStart()
                                }
                                viewModel.onSeekUpdate(newTime)
                            },
                            onSeekFinished = { _ ->
                                // On TV the bar moves with the D-pad: one seek once the
                                // presses stop, not one per press
                                viewModel.onSeekFinished(settleMs = if (isTvDevice) KEY_SEEK_SETTLE_MS else 0L)
                            },
                            onFocusDown = { runCatching { playFocusRequester.requestFocus() } },
                            onUserInteracted = { keepControlsVisible() },
                            isBuffering = isBuffering,
                            activeColor = uiColors.accent,
                            focusColor = Color.White,
                            inactiveColor = uiColors.track,
                            modifier = Modifier
                                .weight(1f)
                                .padding(top = 8.dp)
                                .focusRequester(sliderFocusRequester)
                        )
                        Text(
                            text = GeneralUtils.formatTime(videoLength),
                            color = Color.White,
                            fontSize = dimens.timeSize,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = if (isTvDevice) {
                            Arrangement.spacedBy(dimens.buttonGap)
                        } else {
                            Arrangement.spacedBy(dimens.buttonGap, Alignment.CenterHorizontally)
                        }
                    ) {
                        if (isTvDevice) {
                            PlayerControlButton(
                                icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) labels.pauseLabel else labels.playLabel,
                                onClick = { togglePlayback() },
                                isTv = true,
                                colors = uiColors,
                                dimens = dimens,
                                enabled = canControlPlayback,
                                focusRequester = playFocusRequester
                            )
                            Spacer(modifier = Modifier.weight(1f))
                        }

                        if (config.showUnifiedLanguageButton) {
                            PlayerControlButton(
                                icon = Icons.Default.Subtitles,
                                label = labels.audioSubtitlesLabel,
                                contentDescription = labels.audioSubtitlesLabel,
                                onClick = { openPanel(PlayerPanel.AUDIO_SUBTITLES, audioSubsButtonFocus) },
                                isTv = isTvDevice,
                                colors = uiColors,
                                dimens = dimens,
                                enabled = tracksReady,
                                focusRequester = audioSubsButtonFocus
                            )
                        } else {
                            // Separate buttons (hosts that opted out of the unified one)
                            if (config.showAudioButton) {
                                PlayerControlButton(
                                    icon = Icons.Default.RecordVoiceOver,
                                    label = labels.audioLabel,
                                    contentDescription = labels.audioLabel,
                                    onClick = { openPanel(PlayerPanel.AUDIO, audioButtonFocus) },
                                    isTv = isTvDevice,
                                    colors = uiColors,
                                    dimens = dimens,
                                    enabled = audioTracks.isNotEmpty() && isConnected,
                                    focusRequester = audioButtonFocus
                                )
                            }
                            if (config.showSubtitleButton) {
                                PlayerControlButton(
                                    icon = Icons.Default.Subtitles,
                                    label = labels.subtitleLabel,
                                    contentDescription = labels.subtitleLabel,
                                    onClick = { openPanel(PlayerPanel.SUBTITLES, subtitlesButtonFocus) },
                                    isTv = isTvDevice,
                                    colors = uiColors,
                                    dimens = dimens,
                                    enabled = subtitleTracks.isNotEmpty() && isConnected,
                                    focusRequester = subtitlesButtonFocus
                                )
                            }
                        }

                        if (config.showAspectRatioButton) {
                            PlayerControlButton(
                                icon = Icons.Default.AspectRatio,
                                label = labels.pictureLabel,
                                contentDescription = labels.pictureLabel,
                                onClick = { openPanel(PlayerPanel.PICTURE, pictureButtonFocus) },
                                isTv = isTvDevice,
                                colors = uiColors,
                                dimens = dimens,
                                enabled = audioTracks.isNotEmpty() && isConnected,
                                focusRequester = pictureButtonFocus
                            )
                        }

                        if (hasNextEpisode) {
                            PlayerControlButton(
                                icon = Icons.Default.SkipNext,
                                label = labels.nextEpisodeLabel,
                                contentDescription = labels.nextEpisodeLabel,
                                onClick = { playNextEpisode() },
                                isTv = isTvDevice,
                                colors = uiColors,
                                dimens = dimens,
                                enabled = isConnected && !isLoadingNextEpisode
                            )
                        }
                    }
                }
            }
        }

        // ───── Resume prompt ("Resuming from 04:14 · Start over") ─────
        // Shown while the controls are hidden (any key or tap that brings the controls back
        // dismisses it), so the two never overlap.
        val resumeSeconds = resumeFromSeconds
        if (resumeSeconds != null && !isCasting && !isInPictureInPicture) {
            ResumePrompt(
                message = labels.resumingFromLabel.format(GeneralUtils.formatTime(resumeSeconds)),
                actionLabel = labels.startOverLabel,
                isTv = isTvDevice,
                colors = uiColors,
                dimens = dimens,
                onStartOver = {
                    AppLogger.debug(TAG, "⏮️ Start over requested from the resume prompt")
                    resumeFromSeconds = null
                    viewModel.quickSeek(0L)
                },
                onDismiss = { resumeFromSeconds = null },
                // The countdown waits while the video is still loading, so the prompt
                // never disappears and leaves the user looking at a spinner.
                isCountdownRunning = isPlaying && !isBuffering && videoLength > 0,
                // Above the subtitles, which VLC draws at the bottom (it covered them), at
                // the controls' left edge
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .then(edgeInsets)
                    .padding(
                        start = dimens.edgePadding,
                        bottom = LocalConfiguration.current.screenHeightDp.dp * RESUME_PROMPT_BOTTOM_FRACTION
                    )
            )
        }

        // ───── Panels: audio & subtitles / picture ─────
        when (activePanel) {
            PlayerPanel.AUDIO_SUBTITLES, PlayerPanel.AUDIO, PlayerPanel.SUBTITLES -> {
                val showAudio = activePanel != PlayerPanel.SUBTITLES && audioTracks.isNotEmpty()
                val showSubtitles = activePanel != PlayerPanel.AUDIO && subtitleTracks.isNotEmpty()
                PlayerSidePanel(
                    title = when (activePanel) {
                        PlayerPanel.AUDIO -> labels.audioLabel
                        PlayerPanel.SUBTITLES -> labels.subtitleLabel
                        else -> labels.audioSubtitlesLabel
                    },
                    isTv = isTvDevice,
                    colors = uiColors,
                    closeLabel = labels.closeLabel,
                    onDismiss = { closePanel() },
                    // One column: the usual side-panel size (40%, 340-560dp), like the host app's
                    widthFraction = if (showAudio && showSubtitles) (if (isTvDevice) 0.46f else 0.62f) else 0.40f,
                    minWidth = if (showAudio && showSubtitles) 400.dp else 340.dp,
                    maxWidth = if (showAudio && showSubtitles) 640.dp else 560.dp,
                    hints = listOfNotNull(
                        PanelHint(listOf(labels.hintKeyOk), labels.hintSelect),
                        if (showAudio && showSubtitles) PanelHint(listOf("←", "→"), labels.hintChangeColumn) else null,
                        PanelHint(listOf(labels.hintKeyBack), labels.hintClose)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (showAudio) {
                            PanelOptionColumn(
                                options = audioTracks.map { (id, name) -> PanelOption(id, name) },
                                selectedId = selectedAudioId,
                                onSelect = { selectAudioTrack(it.id, it.title) },
                                isTv = isTvDevice,
                                colors = uiColors,
                                header = if (showSubtitles) labels.audioSectionLabel else null,
                                takeInitialFocus = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (showSubtitles) {
                            PanelOptionColumn(
                                options = subtitleTracks.map { (id, name) ->
                                    // -1 is the "no subtitles" entry the ViewModel adds
                                    PanelOption(id, if (id == -1) labels.subtitlesOffLabel else name)
                                },
                                selectedId = selectedSubtitleId,
                                onSelect = { selectSubtitleTrack(it.id, it.title) },
                                isTv = isTvDevice,
                                colors = uiColors,
                                header = if (showAudio) labels.subtitlesSectionLabel else null,
                                takeInitialFocus = !showAudio,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            PlayerPanel.PICTURE -> {
                // Options built from host-supplied labels so the panel shows localized text.
                val pictureOptions = remember(labels) { buildPictureOptions(labels) }
                val currentPicture = viewModel.playerConfig?.preferenceVideoSize?.value
                    ?: config.preferenceVideoSize.value
                PlayerSidePanel(
                    title = labels.pictureLabel,
                    isTv = isTvDevice,
                    colors = uiColors,
                    closeLabel = labels.closeLabel,
                    onDismiss = { closePanel() },
                    widthFraction = if (isTvDevice) 0.40f else 0.5f,
                    minWidth = 340.dp,
                    maxWidth = 560.dp,
                    hints = listOf(
                        PanelHint(listOf(labels.hintKeyOk), labels.hintApply),
                        PanelHint(listOf(labels.hintKeyBack), labels.hintClose)
                    )
                ) {
                    PanelOptionColumn(
                        options = pictureOptions,
                        selectedId = currentPicture,
                        onSelect = { option ->
                            selectPictureSize(option.id)
                            closePanel()
                        },
                        isTv = isTvDevice,
                        colors = uiColors,
                        takeInitialFocus = true,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp)
                    )
                }
            }

            null -> Unit
        }

        // ───── Watermark Branding ─────
        if (!isInPictureInPicture) {
            WatermarkBranding(
                modifier = Modifier
                    .align(Alignment.BottomEnd),
                config = config,
                showControls = showControls
            )
        }

        // ───── Floating window: a thin progress bar at the bottom, the only thing over the video ─────
        if (isInPictureInPicture && videoLength > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.25f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth((currentTime.toFloat() / videoLength).coerceIn(0f, 1f))
                        .background(Color(config.primaryColor))
                )
            }
        }

        // ───── Exit Prompt (double back) ─────
        ToastAnimatedVisibility(isVisible = showExitPrompt,
            text = labels.exitPrompt,
            modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 32.dp))

        // ⚡ Internet connection warning
        ToastAnimatedVisibility(isVisible = showConnectionWarning.value,
                                text = labels.errorConnectionMessage,
                                modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = 32.dp))
    }
}

/** The panels the player can show over the video. */
private enum class PlayerPanel { AUDIO_SUBTITLES, AUDIO, SUBTITLES, PICTURE }

/** Picture (video size) choices: the localized name plus one line explaining each. */
private fun buildPictureOptions(labels: PlayerLabels): List<PanelOption<String>> {
    val descriptions = mapOf(
        VideoSizePreference.AUTOFIT.value to labels.videoSizeAutofitDescription,
        VideoSizePreference.FILL.value to labels.videoSizeFillDescription,
        VideoSizePreference.CINEMATIC.value to labels.videoSizeCinematicDescription,
        VideoSizePreference.RATIO_16_9.value to labels.videoSize16x9Description,
        VideoSizePreference.RATIO_4_3.value to labels.videoSize4x3Description,
        VideoSizePreference.RATIO_ULTRAWIDE.value to labels.videoSizeUltrawideDescription
    )
    return buildAspectRatioOptions(labels).map { (key, name) ->
        PanelOption(id = key, title = name, description = descriptions[key])
    }
}
