package com.wizardskull.library.viewmodel

import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.vlc.utils.LanguageMatcher
import com.example.vlc.utils.LanguageMatcher.isSubtitleAllowed
import com.example.vlc.utils.NetworkMonitor
import com.wizardskull.library.player.config.Config.applyAspectRatio
import com.wizardskull.library.player.config.PlayerConfig
import com.wizardskull.library.player.utils.AppLogger
import com.wizardskull.library.player.utils.FreezeResumePosition
import com.wizardskull.library.player.utils.FrozenPictureWatchdog
import com.wizardskull.library.player.utils.MissingPictureWatchdog
import com.wizardskull.library.player.utils.TrackChoice
import org.videolan.libvlc.interfaces.IMedia
import com.wizardskull.library.utils.GeneralUtils.shouldForceHWDecoding
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import com.wizardskull.library.player.utils.VlcRelease

class VideoViewModel : ViewModel() {

    // ──────────────────────────────────────────────────────────────
    // 🔒 LibVLC Lifecycle Gate
    // ──────────────────────────────────────────────────────────────
    // HandleMediaPlayerReinit tears the native stack down (mediaPlayer.release() +
    // libVLC.release()) and only rebuilds it ~100ms later, while HandleResumePlayback and
    // performStreamRecovery build a fresh Media from mediaPlayer.libVLC on their own
    // coroutines. Reinit and resume are BOTH keyed on currentItem, so on every episode
    // change they ran concurrently — and a Media built from an already-released LibVLC
    // aborts the process inside libvlc_retain → vlc_mutex_lock. That SIGABRT was
    // symbolized from a production crash; being a native abort, no JVM catch can stop it.
    //
    // [withLibVlcLifecycle] serializes teardown/rebuild against those coroutines.
    // [isLibVlcTornDown] covers the one caller that is NOT a coroutine (WizardPlayerView's
    // executor thread) by making createMedia refuse instead of dereferencing freed memory.
    private val libVlcLifecycleMutex = Mutex()

    @Volatile
    private var libVlcTornDown = false

    /** True while no valid LibVLC instance backs [mediaPlayer]. */
    val isLibVlcTornDown: Boolean get() = libVlcTornDown

    /**
     * Runs [block] with exclusive access to the LibVLC/MediaPlayer lifecycle. Every path
     * that releases the native instance, or builds a Media from it, must go through here.
     */
    suspend fun <T> withLibVlcLifecycle(block: suspend () -> T): T =
        libVlcLifecycleMutex.withLock { block() }

    /** Marks the native instance as gone. Call BEFORE releasing it. */
    fun beginLibVlcTeardown() {
        libVlcTornDown = true
    }

    /** Marks a freshly built native instance as usable. Call AFTER wiring it up. */
    fun endLibVlcTeardown() {
        libVlcTornDown = false
    }

    // ───────────────────────────────────────────────────────────────
    // ▶ Playback State
    // ───────────────────────────────────────────────────────────────
    // Indicates whether the video is currently playing
    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying

    // Indicates whether the video is buffering
    private val _isBuffering = MutableStateFlow(true)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    // Indicates whether next episode is loading (prevents multiple rapid clicks)
    private val _isLoadingNextEpisode = MutableStateFlow(false)
    val isLoadingNextEpisode: StateFlow<Boolean> = _isLoadingNextEpisode.asStateFlow()

    // Current playback time in seconds
    private val _currentTime = MutableStateFlow(0L)
    val currentTime: StateFlow<Long> = _currentTime.asStateFlow()

    // Total duration of the video in seconds
    private val _videoLength = MutableStateFlow(0L)
    val videoLength: StateFlow<Long> = _videoLength.asStateFlow()

    // Flag to indicate seeking in progress
    private var seeking: Boolean = false

    // Last known playback position in milliseconds
    private var lastKnownPosition: Long = 0
    @Volatile
    private var recoveringFromFreeze = false

    /**
     * Exposes [recoveringFromFreeze] read-only for external event-handling code (e.g.
     * WizardPlayerView's backward-compat callback path) that needs to ignore stale
     * Stopped/Paused events arriving from an old media session during active recovery.
     * See [handleMediaPlayerEvent]'s Paused/Stopped branch for the primary guard and the
     * full explanation of why this is necessary.
     */
    fun isRecoveringFromFreeze(): Boolean = recoveringFromFreeze

    // Marks that real content playback has actually started at least once for the
    // current media (Vout/Playing event received). Used to gate freeze/stall detection
    // so it NEVER misfires during the initial buffer fill — which can legitimately take
    // up to networkCachingMs (e.g. 25s on the "Ultra Estable" preset).
    @Volatile
    private var hasStartedPlayback = false

    // Where detectFreeze reopens a stream when VLC has no valid time (FreezeResumePosition):
    // the position the current Media was opened at, and the last valid time VLC reported for
    // it. Both set again by createMedia, so nothing leaks across episodes or recoveries.
    @Volatile
    private var mediaOpenedAtMs = 0L

    @Volatile
    private var lastValidTimeMs = 0L

    // ───────────────────────────────────────────────────────────────
    // 🐌 Mid-playback stall detection (symmetric — raises AND clears its own spinner)
    // ───────────────────────────────────────────────────────────────
    // LibVLC does not reliably re-emit MediaPlayer.Event.Buffering for stalls that
    // happen mid-playback (after the initial buffer fill) on slow/rural connections.
    // Without this, _isBuffering could stay false while the video was actually frozen,
    // giving the "completely stuck, no loading indicator" feeling reported on the
    // Estable/Ultra Estable buffer presets. This poller is a SEPARATE authority that
    // both raises AND clears its own spinner, so it can never leave it stuck.
    private var stallPollerRaisedBuffering = false

    // ───────────────────────────────────────────────────────────────
    // 🫧 Intermittent micro-buffering smoothing ("buffer lock")
    // ───────────────────────────────────────────────────────────────
    // Problem this solves: when the stream's bitrate exceeds the connection's real
    // throughput, VLC fills its cache, plays for a few seconds, drains the cache, and
    // emits Buffering(<100) again — over and over. The old code mapped that event
    // straight to the spinner (`onBufferingChanged(event.buffering != 100f)`), producing
    // the "loading → 3s of video → loading → 3s of video" flicker users described as
    // worse than a single longer wait.
    //
    // Note this pattern NEVER reached performStreamRecovery: both detectFreeze and the
    // stall poller require the position to STOP advancing, and here it does advance
    // (a few seconds) between each micro-stall, so their counters kept resetting.
    //
    // Two-part fix:
    // 1. Debounce — a micro-buffering that resolves within BUFFERING_SPINNER_DEBOUNCE_MS
    //    never shows a spinner at all, killing the flicker for brief dips.
    // 2. Buffer lock — once INTERMITTENT_BUFFERING_THRESHOLD buffering cycles complete
    //    within INTERMITTENT_BUFFERING_WINDOW_MS, deliberately pause the player and hold
    //    the spinner for the user's full configured networkCachingMs. VLC keeps reading
    //    ahead into its cache while paused, so this genuinely accumulates buffer instead
    //    of just hiding the symptom — trading many short interruptions for one longer,
    //    predictable one (explicit product decision).
    private companion object {
        // How long the VLC thread waits for more work before it ends (see vlcExecutor)
        const val VLC_THREAD_IDLE_SECONDS = 30L

        // Track reads after the first one (see scanAndLoadTracks): this far apart, until this
        // many in a row find the same tracks, and never more than TRACK_MAX_READS in all
        const val TRACK_READ_INTERVAL_MS = 120L
        const val TRACK_STABLE_READS = 2
        const val TRACK_MAX_READS = 12

        // Subtitle "tracks" that are VLC's placeholders, not subtitles
        val TRACK_PLACEHOLDER_WORDS = setOf(
            "disable", "desactivar", "default", "predeterminado",
            "undefined", "off", "ninguno", "none"
        )

        // A buffering dip shorter than this never surfaces a spinner (anti-flicker).
        const val BUFFERING_SPINNER_DEBOUNCE_MS = 1500L
        // Rolling window used to recognize the "intermittent" pattern.
        const val INTERMITTENT_BUFFERING_WINDOW_MS = 20_000L
        // Completed buffering cycles within the window that trigger the buffer lock.
        const val INTERMITTENT_BUFFERING_THRESHOLD = 2

        // Buffering events within this window after a seek are attributed to the seek
        // itself (VLC re-requesting from the new byte offset), not to a bad connection,
        // and are excluded from the intermittent-buffering cycle count.
        const val POST_SEEK_BUFFERING_GRACE_MS = 5_000L

        // After a seek the spinner stays until the clock has run this far from where it
        // landed (see showSpinnerUntilPlaybackMoves); checked every SEEK_WATCH_TICK_MS
        const val SEEK_PLAYING_AGAIN_MS = 200L
        const val SEEK_WATCH_TICK_MS = 100L
        // A seek that never plays is left to the stall poller and detectFreeze after this
        const val SEEK_WATCH_TIMEOUT_MS = 20_000L
        // A clock step larger than this is a jump (the seek landing), not playback
        const val SEEK_JUMP_MS = 1_500L

        // Sound with no picture (see watchForMissingPicture): one reading a second; nothing
        // is read this long after a seek or a track change; after re-attaching the vout it
        // gets this long to show a picture; after the reload, this many seconds
        const val MISSING_PICTURE_TICK_MS = 1_000L
        const val MISSING_PICTURE_SETTLE_MS = 6_000L
        const val MISSING_PICTURE_REATTACH_WAIT_MS = 2_000L
        const val MISSING_PICTURE_RELOAD_CHECKS = 8

        // The picture standing still with the video output there (see FrozenPictureWatchdog):
        // nothing is read this long after a seek or a track change (VLC is already showing the
        // new spot by then, and a black screen should not last longer than needed)
        const val FROZEN_PICTURE_SETTLE_MS = 2_000L
    }

    // Timestamps of recently COMPLETED buffering cycles (i.e. when VLC reported 100%
    // after having reported <100%). One entry per cycle, pruned to the rolling window.
    private val recentBufferingCycles = mutableListOf<Long>()
    // True while VLC is currently reporting an incomplete buffer (<100%).
    private var vlcBufferingActive = false
    private var spinnerDebounceJob: Job? = null
    private var bufferLockJob: Job? = null
    private var lastStallCheckPosition: Long = -1
    private var stallStreak = 0

    // ───────────────────────────────────────────────────────────────
    // 🔌 EncounteredError recovery (bounded retries)
    // ───────────────────────────────────────────────────────────────
    private var errorRecoveryAttempts = 0
    private val maxErrorRecoveryAttempts = 3

    // ───────────────────────────────────────────────────────────────
    // ⏸️ Long pause (see PlayerConfig.reopenAfterPauseMs)
    // ───────────────────────────────────────────────────────────────
    // When playback was paused (by the user or by going to the background), or null while
    // playing. elapsedRealtime: keeps counting with the screen off.
    private var pausedAtMs: Long? = null

    // Where the last "end well before the end" was reconnected (seconds), -1 for none. The
    // same spot again means the file really ends there (its duration is wrong): reconnecting
    // would loop forever, since every successful Playing resets the error retry budget.
    private var lastPrematureEndSec: Long = -1

    // Reconnecting after a long pause or a cut connection resumes this much earlier
    private val RESUME_REWIND_MS = 3_000L

    // ───────────────────────────────────────────────────────────────
    // 🎯 Enhanced Seeking State (DRY - Centralized)
    // ───────────────────────────────────────────────────────────────
    
    // Indicates if user is actively seeking (prevents conflicts)
    private val _isUserSeeking = MutableStateFlow(false)
    val isUserSeeking: StateFlow<Boolean> = _isUserSeeking.asStateFlow()
    
    // Temporary seek position while user is seeking
    private var pendingSeekPosition: Long = 0
    
    // Debounce seeking to prevent rapid seeks
    private var lastSeekTime: Long = 0
    private val seekDebounceMs = 300L

    // From a seek until the picture moves again (see showSpinnerUntilPlaybackMoves)
    private var seekPictureJob: Job? = null
    @Volatile
    private var isAwaitingSeekPicture = false

    // ───────────────────────────────────────────────────────────────
    // 📱 Background/Foreground State Management
    // ───────────────────────────────────────────────────────────────
    // NOTE: onAppGoesToBackground / onAppComesToForeground / saveCurrentPosition
    // are called by HandleAppLifecycle (HandlerEffects.kt) which is included in
    // WizardVideoPlayer. The state is managed here so the composable stays stateless.

    // Saved position when app goes to background
    private var savedPlaybackPosition: Long = 0
    private var wasPlayingBeforeBackground: Boolean = false

    // Flag to prevent multiple background/foreground operations
    private var backgroundOperationInProgress = false

    // ───────────────────────────────────────────────────────────────
    // 👤 User Interaction State
    // ───────────────────────────────────────────────────────────────
    // Indicates whether the user is currently interacting with controls
    private val _isUserInteracting = MutableStateFlow(false)
    val isUserInteracting: StateFlow<Boolean> = _isUserInteracting.asStateFlow()

    // ───────────────────────────────────────────────────────────────
    // 🎛 UI Controls Visibility
    // ───────────────────────────────────────────────────────────────
    // Whether the video controls are currently shown on screen
    private val _showControls = MutableStateFlow(true)
    val showControls: StateFlow<Boolean> = _showControls.asStateFlow()

    // ───────────────────────────────────────────────────────────────
    // 📺 Media Player & Video Source
    // ───────────────────────────────────────────────────────────────

    // Video URL to be played
    private val _videoUrl = MutableStateFlow("")
    val videoUrl: StateFlow<String> = _videoUrl.asStateFlow()

    // VLC media player instance (must be initialized externally)
    lateinit var mediaPlayer: MediaPlayer

    // Player configuration
    var playerConfig: PlayerConfig? = null

    // Optional host hook for non-fatal error reporting (e.g. Crashlytics). Null by
    // default so WizardPlayerLibrary stays decoupled from any specific crash-reporting
    // SDK — the host app decides what "report" means. Wired once by WizardVideoPlayer.
    var onNonFatalError: ((Throwable, Map<String, String>) -> Unit)? = null

    // Optional host hook fired when performStreamRecovery SELF-HEALS a stall/freeze/error
    // without exhausting the retry budget — i.e. the opposite signal from onNonFatalError.
    // Lets the host measure how often streams recover on their own (product/CDN-quality
    // signal), not just the worst case where retries run out. Null by default, same
    // decoupling reasoning as onNonFatalError.
    var onPlaybackRecovered: ((source: String) -> Unit)? = null

    // Optional host hook: another address for a stream that could not be opened, or null when
    // there is none. Null by default: a host that does not set it behaves exactly as before.
    var onStreamUrlFailed: ((failedUrl: String) -> String?)? = null

    // Where the alternative address opens when the stream was already playing (seconds)
    private var fallbackStartSeconds: Long? = null

    // ───────────────────────────────────────────────────────────────
    // 🎵 Audio & Subtitle Tracks
    // ───────────────────────────────────────────────────────────────
    
    // Available audio tracks
    private val _audioTracks = MutableStateFlow<List<Pair<Int, String>>>(emptyList())
    val audioTracks: StateFlow<List<Pair<Int, String>>> = _audioTracks.asStateFlow()

    // Available subtitle tracks (includes "Off" option)
    private val _subtitleTracks = MutableStateFlow<List<Pair<Int, String>>>(emptyList())
    val subtitleTracks: StateFlow<List<Pair<Int, String>>> = _subtitleTracks.asStateFlow()

    // Track loading state
    private var tracksLoaded = false
    private val trackScanRunning = AtomicBoolean(false)

    // ───────────────────────────────────────────────────────────────
    // 🚪 App Exit Management (Double back press)
    // ───────────────────────────────────────────────────────────────
    // Timestamp of the last back press
    private var lastBackPressTime: Long = 0

    // Show toast/prompt to press back again to exit
    private val _showExitPrompt = MutableStateFlow(false)
    val showExitPrompt: StateFlow<Boolean> = _showExitPrompt.asStateFlow()

    // Flag that triggers actual app exit
    private val _shouldExitApp = MutableStateFlow(false)
    val shouldExitApp: StateFlow<Boolean> = _shouldExitApp.asStateFlow()

    // ───────────────────────────────────────────────────────────────
    // 🖤 Sound with no picture (2026-11-02, see MissingPictureWatchdog)
    // ───────────────────────────────────────────────────────────────
    private val missingPictureWatchdog = MissingPictureWatchdog()

    // 🖼️ The picture standing still with the sound going, once the video output exists
    // (2026-11-07, see FrozenPictureWatchdog): the black screen with the «Reiniciar» prompt on resume
    private val frozenPictureWatchdog = FrozenPictureWatchdog()

    // Latest MediaPlayer.Event.Vout count for the current Media, 0 again for each new one
    // (createMedia). Above 0 the picture is there and nothing is read from VLC.
    @Volatile
    private var voutCount = 0

    // Each createMedia is a new Media: the watchdog starts its window again
    @Volatile
    private var mediaGeneration = 0

    // The surface configureVOut gave the vout last, to give it again
    @Volatile
    private var lastSurfaceView: java.lang.ref.WeakReference<android.view.SurfaceView>? = null

    // A track change (like a seek) makes VLC rebuild its pipeline: the watchdog waits
    @Volatile
    private var lastTrackChangeMs = 0L

    // The tracks picked by hand in the panel for the video on screen (2026-11-05, TrackChoice): they win over the
    // preference, and VLC's own selections are put back to them. Kept across a reopen of the same video (recovery,
    // long pause: same track ids), forgotten for another video (the language stays in playerConfig).
    @Volatile
    private var userAudioId: Int? = null
    @Volatile
    private var userSubtitleId: Int? = null
    private var userChoiceUrl: String? = null

    /** The viewer picked [id] in the panel: call BEFORE setting it on VLC, so its ESSelected is not undone. */
    fun onUserChoseAudio(id: Int) {
        userAudioId = id
        userChoiceUrl = videoUrl.value
    }

    /** The viewer picked subtitle [id] (-1 = off) in the panel: call BEFORE setting it on VLC. */
    fun onUserChoseSubtitle(id: Int) {
        userSubtitleId = id
        userChoiceUrl = videoUrl.value
    }

    // Casting: nothing plays on this surface (WizardVideoPlayer)
    @Volatile
    private var castingNow = false

    // ───────────────────────────────────────────────────────────────
    // 🔁 INIT block - Setup Observers
    // ───────────────────────────────────────────────────────────────
    init {
        observeVideoPosition()
        detectFreeze()
        monitorPlaybackStall()
        autoHideControlsWhenPlaying()
        watchForMissingPicture()
    }

    // ───────────────────────────────────────────────────────────────
    // 🎞 Load & Play Video
    // ───────────────────────────────────────────────────────────────
    fun prepareVideoUrl(url: String) {
        _videoUrl.value = url
        resetTrackScanState()

        // Reset per-media detection state so nothing leaks across episode changes:
        // - hasStartedPlayback=false re-arms the "don't misfire during initial buffer
        //   fill" guard for freeze/stall detection on the new episode.
        // - Stall poller and error-recovery counters start fresh for the new stream.
        hasStartedPlayback = false
        stallPollerRaisedBuffering = false
        // Buffer-lock / debounce state must not leak across streams: a pending debounce or
        // a stale cycle history from the previous episode could otherwise raise a spinner
        // or trigger a lock against the newly-loaded stream.
        // NOTE: bufferLockJob is deliberately NOT cancelled here. Its `finally` clears the
        // shared `recoveringFromFreeze` guard, and cancelling would run that cleanup at an
        // unpredictable moment — potentially clearing a guard a NEWER recovery had just
        // claimed. Instead the lock detects the stream change itself (it compares
        // videoUrl.value each tick) and exits cleanly within ~200ms on its own.
        spinnerDebounceJob?.cancel()
        spinnerDebounceJob = null
        vlcBufferingActive = false
        recentBufferingCycles.clear()
        lastStallCheckPosition = -1
        stallStreak = 0
        lastPrematureEndSec = -1
        errorRecoveryAttempts = 0
        // A seek in the previous episode no longer has a picture to wait for. Cleared before
        // the cancel, so the watch leaves the new stream's spinner alone (see seekJob).
        val seekWatch = seekPictureJob
        seekPictureJob = null
        isAwaitingSeekPicture = false
        seekWatch?.cancel()
    }

    /**
     * Resets ONLY the track-scanning state (tracksLoaded flag + published track lists),
     * NOT playback/retry state. Used to force [scanAndLoadTracks] (and, through it,
     * [applyTrackPreferences]) to run again for a newly-assigned [Media] object.
     *
     * ## Why this is needed (bug fix context)
     * VLC audio/subtitle track IDs are per-[Media]-session — they do NOT survive across
     * a `mediaPlayer.media = newMedia` reassignment. When network recovery creates a new
     * Media object (see [performStreamRecovery] and [HandleResumePlayback] in
     * HandlerEffects.kt), the OLD `tracksLoaded = true` flag from the previous session
     * silently blocks the new session's `ESAdded` event from re-triggering
     * [scanAndLoadTracks]. Without a re-scan, [applyTrackPreferences] never re-runs, so
     * the series-specific language override (or the user's manual in-episode choice) never
     * gets re-applied to the new session's track IDs — VLC falls back to its own default
     * track selection for the new session instead, which is what caused audio/subtitles to
     * silently revert to the profile's general Settings language after a network recovery.
     *
     * ## Why this is narrower than [prepareVideoUrl]
     * [prepareVideoUrl] ALSO resets `errorRecoveryAttempts` to 0. Calling it from inside
     * [performStreamRecovery] would reset that counter on every reconnect attempt —
     * defeating [attemptErrorRecovery]'s bounded retry budget (`maxErrorRecoveryAttempts`)
     * and risking an UNBOUNDED reconnect loop against a genuinely broken stream. This
     * function intentionally does NOT touch `errorRecoveryAttempts`, `hasStartedPlayback`,
     * or the stall-poller counters — those remain owned by the caller's existing
     * `recoveringFromFreeze` guard, which already prevents `detectFreeze` /
     * `monitorPlaybackStall` from misfiring during an active recovery.
     *
     * IMPORTANT: does NOT touch `playerConfig.preferenceLanguage`/`preferenceSubtitle` —
     * the series-specific override or user's manual choice stored there is preserved and
     * is exactly what gets re-applied once the new session's tracks are re-scanned.
     */
    fun resetTrackScanState() {
        tracksLoaded = false
        trackScanRunning.set(false)
        _audioTracks.value = emptyList()
        _subtitleTracks.value = emptyList()
    }

    // ───────────────────────────────────────────────────────────────
    // 🎬 Media Creation (DRY - Centralized)
    // ───────────────────────────────────────────────────────────────
    /**
     * Creates a VLC Media object with proper configuration
     * This centralizes the media creation logic used in both VideoViewModel and WizardPlayerView
     *
     * @param startAtSeconds > 0 opens the stream directly at that position (resume). The
     *  first load then already happens there, instead of loading from 0:00 and loading
     *  again after a seek. Duration and tracks are discovered the same way either way.
     */
    fun createMedia(url: String, startAtSeconds: Long = 0L): Media {
        val opensAtSeconds = fallbackStartSeconds ?: startAtSeconds
        fallbackStartSeconds = null
        // Guards the use-after-free described on the LibVLC lifecycle gate above:
        // WizardPlayerView's executor thread can reach here after the native instance was
        // already released. Throwing keeps the failure on the JVM side — all three callers
        // (WizardPlayerView, HandleResumePlayback, performStreamRecoveryLocked) already
        // wrap this in catch (Exception), and each retries once the player is rebuilt.
        check(!libVlcTornDown) { "createMedia() while LibVLC is torn down" }
        check(::mediaPlayer.isInitialized) { "createMedia() before mediaPlayer was initialized" }

        // Another video: the tracks picked by hand were of the one before (their language stays in playerConfig)
        if (userChoiceUrl != null && userChoiceUrl != url) {
            userAudioId = null
            userSubtitleId = null
            userChoiceUrl = null
        }

        // A new Media: no video output yet, and the black-screen watchdog starts again
        voutCount = 0
        mediaGeneration++
        mediaOpenedAtMs = opensAtSeconds.coerceAtLeast(0) * 1000
        lastValidTimeMs = 0L

        val media = Media(mediaPlayer.libVLC, url.toUri())
        
        // Apply hardware decoding preferences
        val config = playerConfig
        val preferHW: Boolean = config?.preferHardwareDecoding ?: shouldForceHWDecoding()
        val forceStrict: Boolean = config?.forceHardwareStrict ?: false
        
        // NOTE — do NOT set ":network-caching" on the Media here.
        //
        // LibVLC's Media.setHWDecoderEnabled injects ":network-caching=1500" unless the Media
        // already carries that option (it tracks it per-Media via mNetworkCachingSet), and a
        // media-level option beats Config.kt's instance-level "--network-caching". So the
        // profile's "buffer" setting does not reach playback while hardware decoding is on.
        //
        // That was tried and reverted: network-caching is VLC's input pts_delay, so raising it
        // to the profile value (11111ms) meant that every audio/subtitle track switch had to
        // resync against an 11-second delay. Playback went silent for ~11s after each switch —
        // measured on device. 1500ms keeps track switching responsive, which matters far more
        // than honouring a setting whose only effect here would be to make switching unusable.
        // Raising the buffer needs a different lever than pts_delay; see the player notes.
        media.setHWDecoderEnabled(preferHW, forceStrict)

        if (opensAtSeconds > 0) {
            media.addOption(":start-time=$opensAtSeconds")
        }
        
        // Safe parsing to discover tracks early
        try {
            media.parse()
        } catch (e: Exception) {
            AppLogger.warning("VideoViewModel", "⚠️ Media parse failed (optional): ${e.message}")
        }
        
        return media
    }

    // ───────────────────────────────────────────────────────────────
    // 🎛️ VLC VOut Configuration (DRY - Centralized)
    // ───────────────────────────────────────────────────────────────
    // Last known window/surface size passed to configureVOut(). Cached so the FILL
    // "zoom to cover" refinement pass (triggered by the Vout event, once the video
    // track's real dimensions become known) can recompute the correct scale without
    // needing to re-measure the surface. Defaults to 0 (unknown) — harmless if the
    // refinement never fires, since applyAspectRatio()/computeCoverScale() already
    // treat 0 as "size unknown" and fall back to the safe scale=0f behavior.
    private var lastWindowWidthPx: Int = 0
    private var lastWindowHeightPx: Int = 0

    /**
     * Exposes the last known window size read-only for external callers (e.g.
     * HandlerEffects.HandleResumePlayback's "media never loaded" branch) that need to
     * re-apply the aspect ratio with an accurate FILL cover-zoom after reassigning
     * mediaPlayer.media, mirroring the same pattern as [isRecoveringFromFreeze].
     */
    fun getLastWindowSize(): Pair<Int, Int> = lastWindowWidthPx to lastWindowHeightPx

    /**
     * Configures VLC VOut with surface view and aspect ratio
     * This centralizes the VOut setup logic
     */
    fun configureVOut(
        surfaceView: android.view.SurfaceView,
        onAspectRatioChanged: ((String) -> Unit)? = null
    ) {
        try {
            val context = surfaceView.context
            val displayMetrics = context.resources.displayMetrics
            val width = displayMetrics.widthPixels
            val height = displayMetrics.heightPixels
            lastWindowWidthPx = width
            lastWindowHeightPx = height

            lastSurfaceView = java.lang.ref.WeakReference(surfaceView)
            val vout = mediaPlayer.vlcVout
            vout.detachViews()
            vout.setVideoView(surfaceView)
            
            // Configure surface for MAX HEIGHT of device
            // Subtitles are rendered by VLC over the video
            vout.setWindowSize(width, height)
            vout.attachViews(null)

            // Apply aspect ratio AFTER configuring the surface.
            // NOTE: at this point the video track (real width/height) is usually NOT
            // known yet (Media hasn't been assigned/parsed), so FILL mode's cover-zoom
            // computation inside applyAspectRatio() will safely fall back to scale=0f
            // here. See refreshFillCoverScaleIfNeeded() below for the refinement pass
            // that re-applies the accurate zoom once the track becomes known.
            playerConfig?.let { config ->
                applyAspectRatio(mediaPlayer, config.preferenceVideoSize.value, width, height) {
                    onAspectRatioChanged?.invoke(it)
                }
            }
        } catch (e: Exception) {
            AppLogger.error("VideoViewModel", "❌ Error configuring VOut: ${e.message}")
        }
    }

    /**
     * Refinement pass for FILL mode: once the video track's real dimensions are known
     * (called from the Vout event, right after [computeCoverScale] would first have real
     * data to work with), recompute and re-apply the accurate "zoom to cover" scale.
     *
     * This is a no-op for every other aspect ratio mode and a no-op if the current mode
     * isn't FILL, so it cannot affect Auto Fit/Cinematic/16:9/4:3/Ultra Wide in any way.
     * It also does NOT invoke the onAspectRatioChanged callback — this is a purely visual
     * correction of an already-applied mode, not a new user-facing aspect ratio change,
     * so it must not trigger any state-sync/persistence side effects a second time.
     */
    fun refreshFillCoverScaleIfNeeded() {
        try {
            // The floating window shows the whole picture; the zoom comes back with full screen
            if (inPictureInPicture) return
            val config = playerConfig ?: return
            if (config.preferenceVideoSize != com.wizardskull.library.player.config.VideoSizePreference.FILL) return
            val coverScale = com.wizardskull.library.player.config.Config.computeCoverScale(
                mediaPlayer, lastWindowWidthPx, lastWindowHeightPx
            ) ?: return
            mediaPlayer.scale = coverScale
            AppLogger.debug("VideoViewModel", "🔍 Fill cover scale refined: $coverScale")
        } catch (e: Exception) {
            AppLogger.warning("VideoViewModel", "⚠️ Error refining Fill cover scale: ${e.message}")
        }
    }

    /**
     * Refinement pass for the legacy 4:3 auto-detect feature: once the video track's real
     * dimensions are known (Vout event), check whether this specific content is narrow
     * (4:3/5:4/1:1 — pre-widescreen legacy content) and, if so AND the user/profile has no
     * explicit aspect ratio choice for it (preferenceVideoSize resolves to AUTOFIT), apply
     * a 16:9 stretch instead of leaving it at Auto Fit's pillarbox behavior.
     *
     * Complete no-op unless [PlayerConfig.enableLegacyAspectRatioAutoDetect] is explicitly
     * true — every existing caller (default false) is entirely unaffected. Also a no-op if
     * preferenceVideoSize is anything other than AUTOFIT, so it NEVER overrides an explicit
     * user selection or a per-content override (those already resolve to a non-AUTOFIT
     * value before this runs — see [PlayerActivity.createBasePlayerConfig] and
     * [Config.resolveEffectiveAspectRatioKey]'s KDoc for the full precedence rules).
     *
     * Does NOT invoke onAspectRatioChanged — same reasoning as [refreshFillCoverScaleIfNeeded]:
     * this is an automatic content-driven correction, not a user-facing selection change,
     * so it must not trigger persistence/state-sync side effects meant for manual picks.
     */
    fun refreshLegacyAspectRatioIfNeeded() {
        try {
            if (inPictureInPicture) return
            val config = playerConfig ?: return
            if (!config.enableLegacyAspectRatioAutoDetect) return
            if (config.preferenceVideoSize != com.wizardskull.library.player.config.VideoSizePreference.AUTOFIT) return
            if (!com.wizardskull.library.player.config.Config.isLegacyNarrowAspectRatio(mediaPlayer)) return

            AppLogger.info("VideoViewModel", "📺 Legacy narrow-aspect content detected — auto-applying 16:9")
            com.wizardskull.library.player.config.Config.applyAspectRatio(
                mediaPlayer,
                com.wizardskull.library.player.config.VideoSizePreference.RATIO_16_9.value
            )
        } catch (e: Exception) {
            AppLogger.warning("VideoViewModel", "⚠️ Error in legacy aspect ratio auto-detect: ${e.message}")
        }
    }

    // ── Floating window (picture-in-picture) ──
    // VLC was told the video's size once, in configureVOut(), for the full screen, and kept
    // drawing that picture into the small window: only its top-left corner showed (first
    // phone test, 2026-10-28). In the window it gets the window's size and the whole picture
    // fits, whatever size the user chose (Imagen); back in full screen, the full-screen size
    // and the chosen size come back. Nothing changes outside the window (TVs never open it).
    private var inPictureInPicture = false
    private var videoAreaWidthPx = 0
    private var videoAreaHeightPx = 0

    /** The floating window opened or closed (WizardVideoPlayer). */
    fun setPictureInPicture(inWindow: Boolean) {
        if (inPictureInPicture == inWindow) return
        inPictureInPicture = inWindow
        relayoutForPictureInPicture()
    }

    /**
     * The video's surface changed size (WizardPlayerView). In the window VLC follows it. In full
     * screen only when the size configureVOut() read lies the other way (FullScreenVideoSize):
     * the view was built while the app was in the background with the home screen standing up,
     * and the picture showed as a strip in the top corner (phone test, 2026-11-12).
     */
    fun onVideoAreaChanged(widthPx: Int, heightPx: Int) {
        videoAreaWidthPx = widthPx
        videoAreaHeightPx = heightPx
        if (inPictureInPicture) {
            relayoutForPictureInPicture()
            return
        }
        val corrected = FullScreenVideoSize.correctedFor(lastWindowWidthPx, lastWindowHeightPx, widthPx, heightPx) ?: return
        AppLogger.debug(
            "VideoViewModel",
            "🔄 Full-screen size was ${lastWindowWidthPx}x$lastWindowHeightPx, surface is ${widthPx}x$heightPx: " +
                "VLC now draws for ${corrected.first}x${corrected.second}"
        )
        lastWindowWidthPx = corrected.first
        lastWindowHeightPx = corrected.second
        relayoutForPictureInPicture()
    }

    private fun relayoutForPictureInPicture() {
        val inWindow = inPictureInPicture
        val width = if (inWindow) videoAreaWidthPx else lastWindowWidthPx
        val height = if (inWindow) videoAreaHeightPx else lastWindowHeightPx
        if (width <= 0 || height <= 0) return
        // On the VLC thread, after the playback start: the main thread never asks isReleased()
        vlcExecutor.execute {
            try {
                if (!::mediaPlayer.isInitialized || mediaPlayer.isReleased) return@execute
                val vout = mediaPlayer.vlcVout
                if (!vout.areViewsAttached()) return@execute
                vout.setWindowSize(width, height)
                if (inWindow) {
                    applyAspectRatio(mediaPlayer, com.wizardskull.library.player.config.VideoSizePreference.AUTOFIT.value)
                } else {
                    playerConfig?.let { config ->
                        applyAspectRatio(mediaPlayer, config.preferenceVideoSize.value, width, height)
                    }
                    refreshLegacyAspectRatioIfNeeded()
                }
                AppLogger.debug("VideoViewModel", "🪟 Video area ${width}x$height (floating window: $inWindow)")
            } catch (e: Exception) {
                AppLogger.warning("VideoViewModel", "⚠️ Could not fit the video to the window: ${e.message}")
            }
        }
    }

    // ───────────────────────────────────────────────────────────────
    // 🕓 Track Playback Time
    // ───────────────────────────────────────────────────────────────
    private var observeJob: Job? = null

    fun observeVideoPosition() {
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            while (isActive) {
                delay(1000)
                try {
                    // ✅ Enhanced: Always update time when MediaPlayer is initialized.
                    // Not while the user picks a position: the time shown is the target
                    if (::mediaPlayer.isInitialized && !recoveringFromFreeze && !_isUserSeeking.value) {
                        // Always get current time, regardless of playing state
                        val currentTimeMs = mediaPlayer.time
                        if (currentTimeMs >= 0) { // Only update if we get a valid time
                            _currentTime.value = currentTimeMs / 1000
                        }
                        if (currentTimeMs > 0) lastValidTimeMs = currentTimeMs
                    }
                } catch (e: Exception) {
                    AppLogger.error("VideoViewModel", "❌ Error getting playback time: ${e.message}")
                    cancel()
                }
            }
        }
    }

    // ───────────────────────────────────────────────────────────────
    // 🧊 Detect Frozen Playback & Auto-Recover
    // ──────────────────────────────────────────────────────────────
    /**
     * Detecta si la reproducción está congelada y la recupera automáticamente.
     *
     * ## Lógica de red
     * Antes de reiniciar el player, se verifica [NetworkMonitor.isConnected]:
     *
     * - **Sin red**: el freeze es casi seguro por pérdida de conectividad.
     *   Reiniciar el player en este estado empeora el problema — LibVLC intenta
     *   reconectar, agota timeouts y aumenta el buffering. En su lugar, esperamos
     *   a que la red vuelva (el composable [HandleConnectionLoss] pausa el player
     *   y [HandleResumePlayback] lo reanuda cuando hay conexión).
     *
     * - **Con red**: el freeze es por un problema del stream (servidor lento,
     *   paquete perdido, etc.). Reiniciar con `stop() + play()` es la recuperación
     *   correcta.
     */

    // ───────────────────────────────────────────────────────────────
    // 🖤 Sound with no picture (2026-11-02)
    // ───────────────────────────────────────────────────────────────
    /** Casting started or ended (WizardVideoPlayer): nothing is watched while casting. */
    fun setCasting(casting: Boolean) {
        castingNow = casting
    }

    /**
     * Once a second, while playback really runs, reads VLC's signals into one of two watchdogs
     * (each decides; see their KDoc for every condition):
     * - no Vout event came for the current Media: [MissingPictureWatchdog], which recovers at most
     *   once per title ([recoverMissingPicture]);
     * - the video output exists (2026-11-07): [FrozenPictureWatchdog], for a picture that stands
     *   still while the sound goes on. It seeks to the same second, then reloads once
     *   ([nudgeFrozenPicture], [reloadFrozenPicture]).
     */
    private fun watchForMissingPicture() {
        viewModelScope.launch {
            var watchedGeneration = -1
            while (isActive) {
                delay(MISSING_PICTURE_TICK_MS)
                try {
                    val generation = mediaGeneration
                    if (generation != watchedGeneration) {
                        watchedGeneration = generation
                        missingPictureWatchdog.reset()
                        frozenPictureWatchdog.reset()
                    }
                    val url = videoUrl.value
                    val ready = ::mediaPlayer.isInitialized && !libVlcTornDown && url.isNotBlank()
                    if (ready && voutCount == 0) {
                        frozenPictureWatchdog.reset()
                        // Cheap checks first: VLC is asked only while nothing explains a missing picture
                        val sample = if (missingPictureConditionsOk()) readPictureSample() else null
                        if (sample == null) {
                            missingPictureWatchdog.reset()
                        } else if (missingPictureWatchdog.onSample(url, sample)) {
                            recoverMissingPicture(url, sample)
                        }
                    } else {
                        missingPictureWatchdog.reset()
                        val sample = if (ready && frozenPictureConditionsOk()) readFrozenPictureSample() else null
                        if (sample == null) {
                            frozenPictureWatchdog.reset()
                        } else {
                            when (frozenPictureWatchdog.onSample(url, sample)) {
                                FrozenPictureWatchdog.Action.NUDGE -> nudgeFrozenPicture(sample)
                                FrozenPictureWatchdog.Action.RELOAD -> reloadFrozenPicture(url, sample)
                                FrozenPictureWatchdog.Action.NONE -> Unit
                            }
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.warning("VideoViewModel", "⚠️ Missing-picture check failed: ${e.message}")
                    missingPictureWatchdog.reset()
                    frozenPictureWatchdog.reset()
                }
            }
        }
    }

    /**
     * Playing for real, as [missingPictureConditionsOk], but waiting only
     * [FROZEN_PICTURE_SETTLE_MS] after a seek or a track change.
     */
    private fun frozenPictureConditionsOk(): Boolean {
        val now = System.currentTimeMillis()
        return _isPlaying.value && !_isBuffering.value && !recoveringFromFreeze &&
            !_isUserSeeking.value && !isAwaitingSeekPicture && !_isLoadingNextEpisode.value &&
            !inPictureInPicture && !castingNow &&
            now - lastSeekTime >= FROZEN_PICTURE_SETTLE_MS &&
            now - lastTrackChangeMs >= FROZEN_PICTURE_SETTLE_MS
    }

    /** VLC's side of the reading for [FrozenPictureWatchdog], on the VLC thread. Null when there is nothing to read. */
    private suspend fun readFrozenPictureSample(): FrozenPictureWatchdog.Sample? = onVlcThread {
        if (mediaPlayer.isReleased || !mediaPlayer.isPlaying || !mediaPlayer.vlcVout.areViewsAttached()) {
            return@onVlcThread null
        }
        // getMedia() retains the Media: released right after reading its counters
        val media = mediaPlayer.media ?: return@onVlcThread null
        val stats = try {
            media.stats
        } finally {
            media.release()
        }
        stats ?: return@onVlcThread null
        FrozenPictureWatchdog.Sample(
            nowMs = android.os.SystemClock.elapsedRealtime(),
            positionMs = mediaPlayer.time,
            conditionsOk = frozenPictureConditionsOk(),
            hasVideoTrack = mediaPlayer.videoTrack >= 0,
            // A movie or an episode: a live channel has no length and cannot seek
            seekable = mediaPlayer.isSeekable && mediaPlayer.length > 0,
            displayedPictures = stats.displayedPictures,
            playedAudioBuffers = stats.playedAbuffers
        )
    }

    /**
     * The picture stands still with the sound going ([FrozenPictureWatchdog], first time for this
     * title): a seek to the same second, what moving the bar did for the viewer. VLC starts its
     * decoders again there; the watchdog keeps looking and reloads if it was not enough.
     */
    private suspend fun nudgeFrozenPicture(sample: FrozenPictureWatchdog.Sample) {
        AppLogger.warning(
            "VideoViewModel",
            "🖼️ Picture still for ${FrozenPictureWatchdog.REQUIRED_MS / 1000}s with sound at ${sample.positionMs / 1000}s — seeking to the same second"
        )
        val seekedTo = onVlcThread {
            if (mediaPlayer.isReleased || !mediaPlayer.isPlaying) return@onVlcThread -1L
            val atMs = mediaPlayer.time
            if (atMs <= 0) return@onVlcThread -1L
            // A seek for the other checks too: they leave the player alone while it settles
            lastSeekTime = System.currentTimeMillis()
            mediaPlayer.setTime(atMs)
            atMs
        }
        reportFrozenPicture(sample, if (seekedTo > 0) "nudge" else "nudge_skipped")
    }

    /**
     * The seek was not enough (second time for this title): one reload at the current position,
     * as a missing picture does ([reloadAtCurrentPosition]).
     */
    private suspend fun reloadFrozenPicture(url: String, sample: FrozenPictureWatchdog.Sample) {
        AppLogger.warning("VideoViewModel", "🖼️ Picture still after the seek — reloading once at ${sample.positionMs / 1000}s")
        val reloaded = reloadAtCurrentPosition(url, "frozenPicture")
        reportFrozenPicture(sample, if (reloaded) "reload" else "reload_skipped")
    }

    /** A non-fatal report with the device and what was done, to see how often it happens and where. */
    private fun reportFrozenPicture(sample: FrozenPictureWatchdog.Sample, result: String) {
        onNonFatalError?.invoke(
            Exception("Picture still with sound for ${FrozenPictureWatchdog.REQUIRED_MS / 1000}s"),
            mapOf(
                "context" to "frozenPictureWatchdog",
                "frozen_picture_result" to result,
                "device_model" to "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
                "android_version" to "${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})",
                "frozen_picture_position_s" to (sample.positionMs / 1000).toString(),
                "frozen_picture_displayed" to sample.displayedPictures.toString()
            )
        )
    }

    /**
     * Playing for real: not paused, not buffering, no other recovery, not seeking or right
     * after a seek or a track change, not loading the next episode, not in the floating
     * window, not casting.
     */
    private fun missingPictureConditionsOk(): Boolean {
        val now = System.currentTimeMillis()
        return _isPlaying.value && !_isBuffering.value && !recoveringFromFreeze &&
            !_isUserSeeking.value && !isAwaitingSeekPicture && !_isLoadingNextEpisode.value &&
            !inPictureInPicture && !castingNow &&
            now - lastSeekTime >= MISSING_PICTURE_SETTLE_MS &&
            now - lastTrackChangeMs >= MISSING_PICTURE_SETTLE_MS
    }

    /** VLC's side of the reading, on the VLC thread. Null when there is nothing to read. */
    private suspend fun readPictureSample(): MissingPictureWatchdog.Sample? = onVlcThread {
        if (mediaPlayer.isReleased || !mediaPlayer.isPlaying || !mediaPlayer.vlcVout.areViewsAttached()) {
            return@onVlcThread null
        }
        // getMedia() retains the Media: released right after reading its counters
        val media = mediaPlayer.media ?: return@onVlcThread null
        val stats = try {
            media.stats
        } finally {
            media.release()
        }
        stats ?: return@onVlcThread null
        MissingPictureWatchdog.Sample(
            nowMs = android.os.SystemClock.elapsedRealtime(),
            positionMs = mediaPlayer.time,
            conditionsOk = missingPictureConditionsOk(),
            hasVideoTrack = mediaPlayer.videoTrack >= 0,
            voutCount = voutCount,
            displayedPictures = stats.displayedPictures,
            playedAudioBuffers = stats.playedAbuffers
        )
    }

    /** VLC has a video output, or showed a picture, for the current Media. */
    private suspend fun isPictureBack(): Boolean {
        if (voutCount > 0) return true
        return onVlcThread {
            if (mediaPlayer.isReleased) return@onVlcThread false
            val media = mediaPlayer.media ?: return@onVlcThread false
            try {
                (media.stats?.displayedPictures ?: 0) > 0
            } finally {
                media.release()
            }
        }
    }

    /**
     * The picture is missing (see [MissingPictureWatchdog]), once per title: first the vout
     * gets the current surface again; if no picture shows within
     * [MISSING_PICTURE_REATTACH_WAIT_MS], a single reload at the current position through
     * [performStreamRecovery] (as freezes and errors do: keeps the track preferences and the
     * picture size). Reported as a non-fatal either way, with the device and what worked.
     */
    private suspend fun recoverMissingPicture(url: String, sample: MissingPictureWatchdog.Sample) {
        AppLogger.warning(
            "VideoViewModel",
            "🖤 Sound with no picture for ${MissingPictureWatchdog.REQUIRED_MS / 1000}s at ${sample.positionMs / 1000}s — recovering once"
        )
        var result = "not_fixed"

        // 1. The vout gets the surface again
        val surface = lastSurfaceView?.get()?.takeIf { it.holder.surface?.isValid == true }
        if (surface != null) {
            onVlcThread {
                if (!mediaPlayer.isReleased && !inPictureInPicture) configureVOut(surface)
            }
            delay(MISSING_PICTURE_REATTACH_WAIT_MS)
            if (isPictureBack()) result = "reattach"
        }

        // 2. One reload where it is, only if it is still playing this title as before
        if (result == "not_fixed") {
            if (reloadAtCurrentPosition(url, "missingPicture")) {
                repeat(MISSING_PICTURE_RELOAD_CHECKS) {
                    if (result == "not_fixed") {
                        delay(1_000L)
                        if (isPictureBack()) result = "reload"
                    }
                }
            } else {
                result = "reload_skipped"
            }
        }

        AppLogger.warning("VideoViewModel", "🖤 Missing picture: $result")
        onNonFatalError?.invoke(
            Exception("Sound with no picture: no video output for ${MissingPictureWatchdog.REQUIRED_MS / 1000}s"),
            mapOf(
                "context" to "missingPictureWatchdog",
                "missing_picture_result" to result,
                "device_model" to "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
                "android_version" to "${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})",
                "missing_picture_position_s" to (sample.positionMs / 1000).toString(),
                "missing_picture_vout_count" to sample.voutCount.toString(),
                "missing_picture_displayed" to sample.displayedPictures.toString()
            )
        )
    }

    /**
     * One reload where playback is ([performStreamRecovery], which keeps the track preferences and
     * the picture size), only if it is still playing [url] as before: not seeking, not casting, not in
     * the floating window, with network. False when it was skipped.
     */
    private suspend fun reloadAtCurrentPosition(url: String, source: String): Boolean {
        val stillSame = videoUrl.value == url && _isPlaying.value && !_isUserSeeking.value &&
            !recoveringFromFreeze && !inPictureInPicture && !castingNow && NetworkMonitor.isConnected.value
        if (!stillSame) return false
        val positionMs = onVlcThread { if (mediaPlayer.isReleased) -1L else mediaPlayer.time }
            .takeIf { it > 0 } ?: (_currentTime.value * 1000)
        recoveringFromFreeze = true
        _isBuffering.value = true
        try {
            performStreamRecovery(positionMs, source)
        } finally {
            recoveringFromFreeze = false
        }
        return true
    }

    // ───────────────────────────────────────────────────────────────
    // 🔧 Shared recovery routine (DRY - Centralized)
    // ───────────────────────────────────────────────────────────────
    /**
     * Shared low-level recovery routine: stop → recreate Media → play → resume position →
     * wait for buffer confirmation, with a bounded safety timeout so the spinner NEVER
     * stays up forever regardless of who calls it.
     *
     * Used by [detectFreeze] (15s periodic safety-net check), [attemptErrorRecovery]
     * (immediate reaction to MediaPlayer.Event.EncounteredError), AND the stall-poller
     * escalation inside [monitorPlaybackStall] (fast reaction to a mid-playback stall
     * that never fires an explicit error event). Centralizing this avoids the recovery
     * paths silently drifting apart from each other over time (DRY, matches the rest of
     * this codebase's convention).
     *
     * Callers are responsible for setting `recoveringFromFreeze = true` and
     * `_isBuffering.value = true` BEFORE calling this, and resetting
     * `recoveringFromFreeze = false` (typically in a `finally`) AFTER it returns — this
     * function only clears the spinner on completion (success or bounded timeout), it
     * never leaves it stuck, but it does not own the `recoveringFromFreeze` flag itself.
     *
     * @return true if the recovery sequence ran to completion (surface was attached and
     *   play() was issued), false if it aborted early (e.g. surface not attached).
     */
    private suspend fun performStreamRecovery(resumeAtMs: Long, source: String): Boolean {
        if (!::mediaPlayer.isInitialized) {
            _isBuffering.value = false
            return false
        }

        try {
            // The gate covers ONLY the native sequence below. The buffer wait further
            // down must NOT hold it: that loop deliberately backs off when another
            // recovery takes over, so holding the gate across it blocks the very work it
            // waits for. That is what broke audio/subtitle track switching when the gate
            // was first introduced around this whole function.
            var restarted = false
            withLibVlcLifecycle {
                onVlcThread { if (!mediaPlayer.isReleased) mediaPlayer.stop() }
                delay(300)

                // Force a fresh track scan for the new Media session so applyTrackPreferences
                // re-applies the series-specific language override (or the user's manual
                // in-episode choice) to the new session's track IDs. Without this, the stale
                // tracksLoaded=true flag from the PREVIOUS session silently blocks the new
                // ESAdded event from re-scanning, and VLC falls back to its own default track
                // selection — which is what caused audio/subtitles to revert to the profile's
                // general Settings language after a network recovery. See resetTrackScanState's
                // KDoc for why this is intentionally narrower than prepareVideoUrl (does not
                // touch errorRecoveryAttempts, which must stay bounded across retries).
                resetTrackScanState()

                // Opened right at the position (:start-time, as every resume already does)
                // instead of from 0 and seeking 500ms later, which showed the first frames
                // of the video for a moment and fetched its beginning for nothing.
                val media = createMedia(videoUrl.value, startAtSeconds = resumeAtMs / 1000)
                mediaPlayer.media = media
                media.release()

                val vout = mediaPlayer.vlcVout
                if (!vout.areViewsAttached()) {
                    AppLogger.warning("VideoViewModel", "⚠️ [$source] Surface not attached — cannot recover")
                    _isBuffering.value = false
                    return@withLibVlcLifecycle
                }

                // Re-apply the aspect ratio/video-size preference (including any per-series
                // override) to this new Media session. Same root cause as the audio/subtitle
                // override bug this mirrors: aspect ratio/scale/videoScale live on the vout
                // module, which VLC reconfigures whenever a new Media is assigned to the
                // MediaPlayer. Without this, a recovery (freeze/stall/error) would silently
                // drop the user's aspect ratio choice back to VLC's own default instead of
                // keeping whatever configureVOut() originally applied for this content.
                // Passing the cached window size lets FILL mode's cover-zoom compute correctly
                // right away if the track is already parsed; the Vout event's refinement pass
                // (refreshFillCoverScaleIfNeeded) covers the case where it isn't yet.
                playerConfig?.let { cfg ->
                    // In the floating window the whole picture, as relayoutForPictureInPicture() left it
                    val sizeKey = if (inPictureInPicture) {
                        com.wizardskull.library.player.config.VideoSizePreference.AUTOFIT.value
                    } else cfg.preferenceVideoSize.value
                    applyAspectRatio(mediaPlayer, sizeKey, lastWindowWidthPx, lastWindowHeightPx)
                }

                mediaPlayer.play()

                // The position comes from :start-time above — never setPosition(fraction)
                // here: right after play() the duration can still be unknown, and a fraction
                // of a garbage duration resumed at the very end (the old "resumes at the end
                // instead of where it was paused, progress lost" bug).
                if (resumeAtMs > 0) _currentTime.value = resumeAtMs / 1000
                _isPlaying.value = true
                restarted = true
            }

            if (!restarted) return false

            // ── Gate released: nothing below touches the native instance. ──

            // Wait for LibVLC to report buffer is full (Buffering 100%) instead of
            // optimistically declaring playback ready, with a bounded safety timeout
            // to avoid an infinite spinner.
            val maxWaitMs = (playerConfig?.networkCachingMs ?: 11111).toLong() + 5000L
            val waitStart = System.currentTimeMillis()
            while (_isBuffering.value && (System.currentTimeMillis() - waitStart) < maxWaitMs) {
                delay(200)
            }

            if (_isBuffering.value) {
                AppLogger.warning("VideoViewModel", "⚠️ [$source] Buffer wait timeout (${maxWaitMs}ms) — clearing spinner")
                _isBuffering.value = false
            } else {
                AppLogger.info(
                    "VideoViewModel",
                    "✅ [$source] Recovery successful (${System.currentTimeMillis() - waitStart}ms) — " +
                        "asked ${resumeAtMs / 1000}s, playing at ${_currentTime.value}s"
                )
                onPlaybackRecovered?.invoke(source)
            }

            return true
        } catch (e: Exception) {
            AppLogger.error("VideoViewModel", "❌ [$source] Error during recovery: ${e.message}")
            // Non-fatal report only — no behavior change. This catch already existed;
            // we are only adding visibility into how often it actually fires.
            onNonFatalError?.invoke(e, mapOf("context" to "performStreamRecovery", "source" to source))
            _isBuffering.value = false
            return false
        }
    }

    /**
     * Scales how long the stall-poller waits before escalating from "show spinner" to
     * "actively reconnect" based on the user's own buffer preference (networkCachingMs
     * from the Video Buffer setting — Rápido/Normal/Estable/Ultra Estable).
     *
     * Why scale instead of a fixed number: [detectFreeze]'s own 15s-cycle can take up to
     * ~30s (two matching 15s-apart readings) to kick in, which is what left the UI feeling
     * "stuck" even after the spinner started showing correctly. A single fixed threshold
     * for everyone would either react too slowly for "Rápido" users (who explicitly chose
     * speed over patience) or fight against the exact cushion "Ultra Estable" users asked
     * for on purpose. Scaling to half of their own configured buffer respects that intent
     * while still reacting well before detectFreeze's worst case:
     *
     * - Rápido (7777ms)         → ~3s before active recovery
     * - Normal (11111ms)        → ~5s
     * - Estable (15000ms)       → ~7s
     * - Ultra Estable (25000ms) → ~12s
     *
     * Bounded to [3, 13] seconds so it never becomes instant (flicker risk) nor drifts
     * close to detectFreeze's own worst-case latency.
     */
    private fun activeRecoveryEscalationThresholdSeconds(): Int {
        val cachingMs = playerConfig?.networkCachingMs ?: 11111
        return (cachingMs / 2000).coerceIn(3, 13)
    }

    private fun detectFreeze() {
        viewModelScope.launch {
            while (true) {
                delay(15000)

                if (!::mediaPlayer.isInitialized || !mediaPlayer.vlcVout.areViewsAttached()) continue

                try {
                    val current = mediaPlayer.time
                    val duration = mediaPlayer.length.coerceAtLeast(1)

                    if (recoveringFromFreeze) {
                        lastKnownPosition = current
                        continue
                    }

                    // Only treat an invalid/zero time (-1 or 0) as a potential freeze if
                    // playback had ALREADY started at least once for this media. Before
                    // hasStartedPlayback, time==0/-1 is normal initial buffering — which
                    // can legitimately take up to networkCachingMs (25s on "Ultra Estable").
                    // Misfiring here would interrupt the exact buffer behavior the user
                    // configured, so this guard is mandatory, not optional.
                    val isStuckAtInvalidTime = hasStartedPlayback &&
                            current <= 0 &&
                            lastKnownPosition <= 0 &&
                            _isPlaying.value &&
                            !_isUserSeeking.value

                    // No disparar recuperación durante un seek activo del usuario
                    if ((current > 0 && current == lastKnownPosition && _isPlaying.value && !_isUserSeeking.value) ||
                        isStuckAtInvalidTime) {

                        if (isStuckAtInvalidTime) {
                            AppLogger.warning(
                                "VideoViewModel",
                                "🧊 Freeze detectado (tiempo inválido tras reproducción iniciada) — reiniciando stream"
                            )
                        }

                        // ── Verificar conectividad antes de reiniciar ─────────
                        // Si no hay red, el freeze es por pérdida de conexión.
                        // Reiniciar el player en este estado empeora el buffering.
                        // HandleConnectionLoss ya pausa el player; esperamos a que
                        // HandleResumePlayback lo reactive cuando vuelva la red.
                        if (!NetworkMonitor.isConnected.value) {
                            AppLogger.warning(
                                "VideoViewModel",
                                "🧊 Freeze detectado pero sin red — omitiendo reinicio, esperando reconexión"
                            )
                            lastKnownPosition = current
                            continue
                        }

                        AppLogger.warning(
                            "VideoViewModel",
                            "🧊 Freeze detectado con red activa — reiniciando stream"
                        )

                        // When `current` is invalid (<=0), fall back to the last valid time VLC
                        // reported for this Media, else where it was opened (the resume point).
                        // _currentTime was not enough: it takes VLC's 0 too, so a resume caught
                        // while VLC still said 0 went back to the start (2026-11-02).
                        val resumeMs = FreezeResumePosition.resumeAtMs(current, lastValidTimeMs, mediaOpenedAtMs)

                        recoveringFromFreeze = true
                        _isBuffering.value = true

                        performStreamRecovery(resumeMs, "detectFreeze")

                        // Cooldown to prevent immediate re-triggers
                        delay(6000)
                        recoveringFromFreeze = false
                    }

                    lastKnownPosition = current

                } catch (e: Exception) {
                    AppLogger.error("VideoViewModel", "❌ Error en recuperación de freeze: ${e.message}")
                    recoveringFromFreeze = false
                }
            }
        }
    }

    // ───────────────────────────────────────────────────────────────
    // 🐌 Mid-playback stall detection (fast, symmetric, self-clearing + escalates)
    // ───────────────────────────────────────────────────────────────
    /**
     * Fast-cycle watchdog (checks every ~1s) that shows a buffering spinner as soon as
     * playback position stops advancing, WITHOUT waiting for LibVLC's Buffering event
     * (which is not reliably re-emitted for mid-playback stalls on some devices/streams).
     *
     * This is now the PRIMARY responder for mid-playback stalls: it shows the spinner
     * within ~2s and, if the stall persists past a buffer-scaled threshold (see
     * [activeRecoveryEscalationThresholdSeconds]), escalates to the same active recovery
     * routine ([performStreamRecovery]) that [detectFreeze] uses. [detectFreeze]'s own
     * 15s-cycle remains untouched as a slower-but-independent safety net — if this poller
     * somehow misses a stall (e.g. it was paused/seeking exactly when the stall started),
     * detectFreeze will still catch it within its normal ~15-30s window.
     *
     * Safeguards (each mirrors a documented risk):
     * - Gated by `hasStartedPlayback`: never fires during the initial buffer fill, so the
     *   Estable/Ultra Estable presets (up to 25s) are never mistaken for a stall.
     * - Gated by `_isPlaying.value`: a manual pause is never treated as a stall.
     * - Gated by `!_isUserSeeking.value`: seeking naturally jumps/holds position; ignored.
     * - Gated by `!recoveringFromFreeze`: don't fight with detectFreeze's own recovery.
     * - Requires 2 consecutive stale reads (~2s) before raising the spinner, to avoid
     *   flicker from single dropped time readings.
     * - Tracks `stallPollerRaisedBuffering` so it ONLY clears a spinner IT raised — it
     *   never fights with or masks a spinner that LibVLC's own Buffering event is
     *   legitimately showing during real network buffering.
     */
    private fun monitorPlaybackStall() {
        viewModelScope.launch {
            while (isActive) {
                delay(1000)

                try {
                    if (!::mediaPlayer.isInitialized) continue
                    if (!hasStartedPlayback) continue
                    if (!_isPlaying.value) {
                        // Paused/stopped — not a stall. Clear any spinner we raised.
                        if (stallPollerRaisedBuffering) {
                            _isBuffering.value = false
                            stallPollerRaisedBuffering = false
                        }
                        stallStreak = 0
                        lastStallCheckPosition = -1
                        continue
                    }
                    if (_isUserSeeking.value || recoveringFromFreeze) {
                        stallStreak = 0
                        lastStallCheckPosition = -1
                        continue
                    }

                    val current = mediaPlayer.time

                    if (current > 0 && current == lastStallCheckPosition) {
                        stallStreak++
                        // Right after a seek the seek watch already shows (and clears) the
                        // spinner; this poller only keeps counting, to escalate below
                        if (stallStreak >= 2 && !stallPollerRaisedBuffering && !isAwaitingSeekPicture) {
                            AppLogger.debug("VideoViewModel", "🐌 Stall detected mid-playback — showing spinner")
                            stallPollerRaisedBuffering = true
                            _isBuffering.value = true
                        }

                        // ── Escalate to ACTIVE recovery if the stall persists ──────────
                        // detectFreeze's own 15s cycle can take up to ~30s worst-case to
                        // kick in (needs two 15s-apart matching readings). That gap is what
                        // left mid-playback stalls feeling "stuck" even with the spinner
                        // now showing correctly. Escalating here — using the SAME shared
                        // recovery routine and the SAME network/seek/already-recovering
                        // guards — reacts much sooner while respecting how patient the
                        // user asked the player to be via their own buffer preset.
                        val escalationThreshold = activeRecoveryEscalationThresholdSeconds()
                        if (stallStreak >= escalationThreshold && !recoveringFromFreeze) {
                            if (!NetworkMonitor.isConnected.value) {
                                // No network: defer to HandleConnectionLoss/HandleResumePlayback,
                                // same rule as detectFreeze and attemptErrorRecovery. Don't
                                // reset stallStreak — keep counting so we escalate again
                                // promptly once the network flag flips back to connected.
                                AppLogger.debug("VideoViewModel", "🐌 Stall persists but no network — deferring, not escalating")
                            } else {
                                AppLogger.warning(
                                    "VideoViewModel",
                                    "🐌 Stall persisted ${stallStreak}s (threshold=${escalationThreshold}s) — escalating to active recovery"
                                )
                                stallStreak = 0
                                lastStallCheckPosition = -1
                                stallPollerRaisedBuffering = false // performStreamRecovery owns the spinner from here
                                recoveringFromFreeze = true
                                _isBuffering.value = true
                                val resumeMs = if (current > 0) current else (_currentTime.value * 1000L)
                                launch {
                                    try {
                                        performStreamRecovery(resumeMs, "stallEscalation")
                                    } finally {
                                        recoveringFromFreeze = false
                                    }
                                }
                                // Recovery launched — skip the position bookkeeping below for
                                // this tick, the recoveringFromFreeze guard at the top of the
                                // loop will own state resets from the next tick onward.
                                continue
                            }
                        }
                    } else {
                        // Position moved (or is a fresh/invalid read) — playback is alive.
                        stallStreak = 0
                        if (stallPollerRaisedBuffering) {
                            AppLogger.debug("VideoViewModel", "✅ Stall cleared — position advancing again")
                            _isBuffering.value = false
                            stallPollerRaisedBuffering = false
                        }
                    }

                    lastStallCheckPosition = current

                } catch (e: Exception) {
                    AppLogger.error("VideoViewModel", "❌ Error in stall monitor: ${e.message}")
                }
            }
        }
    }


    // ───────────────────────────────────────────────────────────────
    // 🗑️ Player Cleanup (Enhanced)
    // ───────────────────────────────────────────────────────────────
    fun disposePlayer() {
        try {
            observeJob?.cancel()
            
            // Reset track state
            tracksLoaded = false
            trackScanRunning.set(false)
            _audioTracks.value = emptyList()
            _subtitleTracks.value = emptyList()
            
            // Stop and release media player, on the VLC thread (see onVlcThread)
            if (::mediaPlayer.isInitialized) releaseOnVlcThread(mediaPlayer)
        } catch (e: Exception) {
            AppLogger.error("VideoViewModel", "❌ Error disposing player: ${e.message}")
        }
    }

    // ───────────────────────────────────────────────────────────────
    // 🙈 Auto-Hide Controls After Inactivity
    // ───────────────────────────────────────────────────────────────
    fun autoHideControlsWhenPlaying() {
        viewModelScope.launch {
            while (true) {
                if (_isPlaying.value && _showControls.value && !_isUserInteracting.value && !_isOverlayOpen.value) {
                    delay(7_000)
                    if (!_isUserInteracting.value && !_isOverlayOpen.value) {
                        _showControls.value = false
                    }
                }
                delay(1000)
            }
        }
    }

    // ───────────────────────────────────────────────────────────────
    // 🧑 User Interaction Tracking
    // ───────────────────────────────────────────────────────────────
    fun setUserInteracting(interacting: Boolean) {
        _isUserInteracting.value = interacting
    }

    // A panel (audio & subtitles, picture) is open over the controls: they must not
    // auto-hide underneath it, or closing it would return the focus to a button that is
    // no longer on screen.
    private val _isOverlayOpen = MutableStateFlow(false)

    fun setOverlayOpen(open: Boolean) {
        _isOverlayOpen.value = open
    }

    fun startUserInteractionTimeout() {
        viewModelScope.launch {
            delay(10_000)
            _isUserInteracting.value = false
        }
    }

    // ───────────────────────────────────────────────────────────────
    // 🎮 UI Controls State
    // ───────────────────────────────────────────────────────────────
    fun toggleControls(visible: Boolean = true) {
        _showControls.value = visible
    }

    // ───────────────────────────────────────────────────────────────
    // 🎵 Audio & Subtitle Track Management (DRY - Centralized)
    // ───────────────────────────────────────────────────────────────
    
    /**
     * Reads the audio and subtitle tracks, publishes them (the "Audio & subtitles" panel) and
     * selects the preferred ones ([applyTrackPreferences]).
     *
     * The first read is published and applied right away (2026-10-27). VLC adds every track of
     * a file together when it opens it (ESAdded arrives before Playing), and its own
     * --audio-language/--sub-language choose by language only: the FIRST Spanish track, often
     * «Forzados» or Castilian. Waiting first for the list to settle (12 reads 120 ms apart: the
     * old loop never stopped early) put the switch to the preferred track after the first frame,
     * so the subtitles VLC had already read were lost (2 s on the emulator, more on a TV), the
     * audio restarted, and the panel's buttons stayed disabled meanwhile. The reads that follow
     * only catch tracks that show up later (streams): a list that changed is published and
     * applied again.
     */
    fun scanAndLoadTracks(
        executor: ExecutorService,
        onAudioChanged: ((String) -> Unit)? = null,
        onSubtitleChanged: ((String) -> Unit)? = null
    ) {
        // Prevent multiple concurrent scans
        if (!trackScanRunning.compareAndSet(false, true)) return

        executor.execute {
            try {
                var tracks = readTrackLists()
                var published = false
                if (tracks.isNotEmpty()) {
                    publishTrackLists(tracks)
                    applyTrackPreferences(tracks.audios, tracks.subtitles, onAudioChanged, onSubtitleChanged)
                    published = true
                }

                var stableReads = 0
                var reads = 1
                while (stableReads < TRACK_STABLE_READS && reads < TRACK_MAX_READS) {
                    try { Thread.sleep(TRACK_READ_INTERVAL_MS) } catch (_: InterruptedException) {}
                    reads++
                    val next = readTrackLists()
                    if (next == tracks) {
                        stableReads++
                        continue
                    }
                    stableReads = 0
                    tracks = next
                    if (tracks.isNotEmpty()) {
                        publishTrackLists(tracks)
                        applyTrackPreferences(tracks.audios, tracks.subtitles, onAudioChanged, onSubtitleChanged)
                        published = true
                    }
                }

                // Nothing found: the same empty lists (and "Off") as always
                if (!published) {
                    publishTrackLists(tracks)
                    applyTrackPreferences(tracks.audios, tracks.subtitles, onAudioChanged, onSubtitleChanged)
                }

                tracksLoaded = true
            } catch (e: Exception) {
                tracksLoaded = false
                AppLogger.warning("VideoViewModel", "⚠️ Error loading media tracks: ${e.message}")
            } finally {
                trackScanRunning.set(false)
            }
        }
    }

    /** The audio and subtitle tracks of one read, as the panel lists them (id to display name). */
    private data class TrackLists(
        val audios: List<Pair<Int, String>>,
        val subtitles: List<Pair<Int, String>>
    ) {
        fun isNotEmpty() = audios.isNotEmpty() || subtitles.isNotEmpty()
    }

    /** The player's tracks now: audio without "disable"/negative ids; subtitles without placeholders, filtered. */
    private fun readTrackLists(): TrackLists {
        val audios = (mediaPlayer.audioTracks?.toList() ?: emptyList())
            .filter { it.id >= 0 }
            .map { it.id to (LanguageMatcher.cleanTrackDisplayName(it.name ?: "").ifEmpty { "Audio ${it.id}" }) }

        val basicCleanSubs = (mediaPlayer.spuTracks?.toList() ?: emptyList()).mapNotNull { t ->
            val raw = t.name ?: return@mapNotNull null
            val normalized = raw.trim().lowercase(Locale.ROOT)
            val nameOk = TRACK_PLACEHOLDER_WORDS.none { normalized.contains(it) }
            if (t.id >= 0 && nameOk) {
                val cleanName = LanguageMatcher.cleanTrackDisplayName(raw).ifEmpty { "Sub ${t.id}" }
                t.id to cleanName
            } else null
        }
        // Apply intelligent SDH filtering
        return TrackLists(audios, LanguageMatcher.filterSubtitlesIntelligently(basicCleanSubs))
    }

    /** Publishes [tracks] for the panel; the subtitles always start with "Off". */
    private fun publishTrackLists(tracks: TrackLists) {
        _audioTracks.value = tracks.audios
        _subtitleTracks.value = listOf((-1) to "Off") + tracks.subtitles
    }

    /**
     * Applies user preferences for audio and subtitle tracks
     */
    private fun markTrackChange() {
        lastTrackChangeMs = System.currentTimeMillis()
    }

    private fun applyTrackPreferences(
        audioTracks: List<Pair<Int, String>>,
        subtitleTracks: List<Pair<Int, String>>,
        onAudioChanged: ((String) -> Unit)?,
        onSubtitleChanged: ((String) -> Unit)?
    ) {
        markTrackChange()
        val config = playerConfig ?: return

        // ── AUDIO preference ──
        // NOTE: onAudioChanged/onSubtitleChanged are NOT invoked here.
        // These callbacks should only fire when the USER manually changes tracks
        // via the selection dialog. Auto-selection based on preferences must NOT
        // trigger a save to LanguageOverrideManager — otherwise it would overwrite
        // a previously stored manual choice with the auto-detected value on every
        // player open.

        // The preferred language (Latin American before Castilian for "es"), else any Spanish one; a track picked by
        // hand for this video wins (TrackChoice, 2026-11-05)
        val audioToSet = TrackChoice.audioId(audioTracks, config.preferenceLanguage, userAudioId)
            ?.let { id -> audioTracks.firstOrNull { it.first == id } }

        audioToSet?.let { (id, name) ->
            try {
                // Skip setAudioTrack if VLC already started with this track (via --audio-language).
                // Calling setAudioTrack when the track is already active causes a brief audio
                // interruption as LibVLC resets the decoder pipeline unnecessarily.
                val currentAudioId = try { mediaPlayer.audioTrack } catch (_: Exception) { -1 }
                if (currentAudioId == id) {
                    AppLogger.debug("VideoViewModel", "🔊 Audio already on preferred track: $name (id=$id) — skipping switch")
                } else {
                    mediaPlayer.setAudioTrack(id)
                    AppLogger.debug("VideoViewModel", "🔊 Auto-selected audio: $name (id=$id, was=$currentAudioId)")
                }
            } catch (e: Exception) {
                AppLogger.warning("VideoViewModel", "⚠️ setAudioTrack failed: ${e.message}")
            }
        }

        // ── SUBTITLE preference ──
        // Off (no preference, "off", "disabled" or «Desactivado» picked by hand), or the preferred language. VLC can
        // still turn on the file's default subtitle AFTER this: onVlcSelectedTrack puts the choice back (2026-11-05).
        val wantedSubtitleId = TrackChoice.subtitleId(subtitleTracks, config.preferenceSubtitle, userSubtitleId)
        if (wantedSubtitleId == -1) {
            val currentSpuId = try { mediaPlayer.spuTrack } catch (_: Exception) { -1 }
            if (currentSpuId != -1) {
                mediaPlayer.spuTrack = -1
                AppLogger.debug("VideoViewModel", "🔇 Subtitles disabled (preference='${config.preferenceSubtitle}', was=$currentSpuId)")
            } else {
                AppLogger.debug("VideoViewModel", "🔇 Subtitles already off (preference='${config.preferenceSubtitle}')")
            }
        } else {
            run {
                val preferredSub = wantedSubtitleId?.let { id -> subtitleTracks.firstOrNull { it.first == id } }
                preferredSub?.let { (id, name) ->
                    try {
                        // Skip spuTrack assignment if VLC already started with this track
                        // (via --sub-language). Avoids subtitle flicker/reset on start.
                        val currentSpuId = try { mediaPlayer.spuTrack } catch (_: Exception) { -1 }
                        if (currentSpuId == id) {
                            AppLogger.debug("VideoViewModel", "📝 Subtitle already on preferred track: $name (id=$id) — skipping switch")
                        } else {
                            mediaPlayer.spuTrack = id
                            AppLogger.debug("VideoViewModel", "📝 Auto-selected subtitle: $name (id=$id, was=$currentSpuId)")
                        }
                    } catch (e: Exception) {
                        AppLogger.warning("VideoViewModel", "⚠️ setSpuTrack failed: ${e.message}")
                    }
                }
            }
        }
    }

    /**
     * VLC selected audio or subtitle track [selectedId] (MediaPlayer.Event.ESSelected). When it is not the choice in use
     * (TrackChoice: picked by hand, else the title's or the profile's preference) it is put back. This is what keeps
     * «Desactivado» off: VLC turns on the subtitle the file marks as default, or the one of its --sub-language hint,
     * after applyTrackPreferences already looked (on open, after a seek, after a recovery). Only before the tracks are
     * known nothing is done: the scan applies the choice then. The correction selects the choice, whose own ESSelected
     * then matches: no loop. A pick in the panel is registered before VLC hears of it (onUserChose*), so it is never undone.
     */
    private fun onVlcSelectedTrack(type: Int, selectedId: Int) {
        if (type != IMedia.Track.Type.Audio && type != IMedia.Track.Type.Text) return
        if (!::mediaPlayer.isInitialized || mediaPlayer.isReleased) return
        val config = playerConfig ?: return
        try {
            if (type == IMedia.Track.Type.Text) {
                // The panel's list: "Off" plus the real tracks; empty = the tracks are not known yet
                val subtitles = _subtitleTracks.value.filter { it.first >= 0 }
                if (subtitles.isEmpty() && _audioTracks.value.isEmpty()) return
                val wanted = TrackChoice.subtitleId(subtitles, config.preferenceSubtitle, userSubtitleId)
                val fix = TrackChoice.correction(selectedId, wanted) ?: return
                mediaPlayer.spuTrack = fix
                markTrackChange()
                AppLogger.info("VideoViewModel", "📝 VLC selected subtitle $selectedId by itself — back to the choice ($fix)")
            } else {
                val audios = _audioTracks.value
                if (audios.isEmpty() || selectedId < 0) return
                val wanted = TrackChoice.audioId(audios, config.preferenceLanguage, userAudioId)
                val fix = TrackChoice.correction(selectedId, wanted) ?: return
                mediaPlayer.setAudioTrack(fix)
                markTrackChange()
                AppLogger.info("VideoViewModel", "🔊 VLC selected audio $selectedId by itself — back to the choice ($fix)")
            }
        } catch (e: Exception) {
            AppLogger.warning("VideoViewModel", "⚠️ Could not put the chosen track back: ${e.message}")
        }
    }

    // ───────────────────────────────────────────────────────────────
    // 🔁 Playback Event Callbacks
    // ───────────────────────────────────────────────────────────────
    fun setIsPlaying(value: Boolean) {
        _isPlaying.value = value
    }

    /** Pauses on the user's request (Play/Pause button, tap) and remembers when. */
    fun pausePlayback() {
        if (!::mediaPlayer.isInitialized) return
        mediaPlayer.pause()
        _isPlaying.value = false
        pausedAtMs = android.os.SystemClock.elapsedRealtime()
    }

    /**
     * Resumes on the user's request. After a pause longer than
     * PlayerConfig.reopenAfterPauseMs the stream is reopened at the same position (spinner
     * for a moment) instead of plain play(): the server has closed the idle connection by
     * then, and play() would run only what VLC had buffered ahead and then stop — the
     * "plays a few seconds and pauses by itself" bug. [allowReopen] false (casting) always
     * uses play(): the MediaPlayer drives the remote device then.
     */
    fun resumePlayback(allowReopen: Boolean = true) {
        if (!::mediaPlayer.isInitialized) return
        val pausedForMs = pausedAtMs?.let { android.os.SystemClock.elapsedRealtime() - it }
        pausedAtMs = null
        val threshold = playerConfig?.reopenAfterPauseMs ?: 0L
        if (allowReopen && threshold > 0 && pausedForMs != null && pausedForMs >= threshold &&
            reopenAtCurrentPosition("longPause(${pausedForMs / 1000}s)")
        ) return
        mediaPlayer.play()
        _isPlaying.value = true
    }

    /**
     * Opens the current stream again where it was, with the same recovery used for freezes
     * and errors, [RESUME_REWIND_MS] earlier: after a long pause the viewer picks the scene up
     * again and never misses a word. False when it cannot run now (another recovery in
     * flight, no network, position unknown, media not loaded) — the caller falls back to play().
     */
    private fun reopenAtCurrentPosition(source: String): Boolean {
        if (recoveringFromFreeze || !NetworkMonitor.isConnected.value || _videoLength.value <= 0) return false
        val pausedAtPositionMs = mediaPlayer.time.takeIf { it > 0 } ?: (_currentTime.value * 1000)
        if (pausedAtPositionMs <= 0) return false
        val positionMs = (pausedAtPositionMs - RESUME_REWIND_MS).coerceAtLeast(0L)
        AppLogger.info("VideoViewModel", "⏯️ [$source] Reopening the stream at ${positionMs / 1000}s (paused at ${pausedAtPositionMs / 1000}s) instead of play()")
        recoveringFromFreeze = true
        _isBuffering.value = true
        _isPlaying.value = true
        viewModelScope.launch {
            try {
                performStreamRecovery(positionMs, source)
            } finally {
                recoveringFromFreeze = false
            }
        }
        return true
    }

    fun onPlaybackChanged(playing: Boolean) {
        _isPlaying.value = playing
    }

    fun onBufferingChanged(buffering: Boolean) {
        // After a seek the spinner is the seek watch's until the picture moves: VLC's
        // "buffer full" arrives before that (see showSpinnerUntilPlaybackMoves)
        if (isAwaitingSeekPicture && !recoveringFromFreeze) return
        _isBuffering.value = buffering
    }

    /**
     * Handles LibVLC's raw `Buffering` event percentage, applying the anti-flicker
     * debounce and the intermittent "buffer lock" described in the fields section above.
     *
     * Replaces the previous direct mapping (`onBufferingChanged(percent != 100f)`), which
     * surfaced every momentary buffer dip as a spinner.
     *
     * Behavior contract (deliberately conservative):
     * - While [recoveringFromFreeze] is set (performStreamRecovery / attemptErrorRecovery /
     *   detectFreeze / stall-escalation, or our own buffer lock) this delegates to the
     *   ORIGINAL behavior unchanged. Those routines own the spinner and already wait on
     *   `_isBuffering` themselves — layering a debounce/lock on top of them could stall
     *   their wait loops, so they are explicitly excluded.
     * - VLC emits many `Buffering(<100)` events per cycle (0%, 12%, 40%...) and a single
     *   `Buffering(100)` when the cycle ends, so cycles are counted on the 100% edge, and
     *   only when a `<100` was actually seen first (guards against a lone 100% at startup).
     */
    private fun handleVlcBufferingEvent(bufferingPercent: Float) {
        // Any active recovery (including our own buffer lock) owns the spinner — preserve
        // the exact pre-existing behavior so their bounded wait loops are unaffected.
        if (recoveringFromFreeze) {
            onBufferingChanged(bufferingPercent != 100f)
            return
        }

        // The seek watch owns the spinner until the picture moves again
        if (isAwaitingSeekPicture) return

        // A user-initiated seek legitimately makes VLC drain and refill its buffer from
        // the new offset — that is expected work, not a sign of a bad connection. Without
        // this guard, two seeks within INTERMITTENT_BUFFERING_WINDOW_MS (a completely
        // normal "a bit further... no, back a little" adjustment) were counted as two
        // intermittent-buffering cycles, tripped the threshold, and engaged the buffer
        // lock: the player got paused and held for the full networkCachingMs while
        // _isPlaying stayed true, so the Pause icon kept showing but nothing played until
        // the lock's timer ran out or the user tapped Pause/Play to abort it manually.
        //
        // A grace window (not just the instantaneous _isUserSeeking flag) is needed
        // because VLC's actual Buffering(<100) → Buffering(100) cycle for the new offset
        // arrives over the following few seconds — well after onSeekFinished's ~100ms
        // delay already flips _isUserSeeking back to false.
        val sinceLastSeek = System.currentTimeMillis() - lastSeekTime
        if (_isUserSeeking.value || sinceLastSeek < POST_SEEK_BUFFERING_GRACE_MS) {
            onBufferingChanged(bufferingPercent != 100f)
            return
        }

        if (bufferingPercent != 100f) {
            // Buffer is draining/filling. Don't show the spinner yet — wait out the
            // debounce so brief dips stay invisible.
            vlcBufferingActive = true
            if (spinnerDebounceJob == null && !_isBuffering.value) {
                spinnerDebounceJob = viewModelScope.launch {
                    delay(BUFFERING_SPINNER_DEBOUNCE_MS)
                    // Re-check: the dip may have resolved (or a recovery may have taken
                    // over) while we were waiting.
                    if (vlcBufferingActive && !recoveringFromFreeze) {
                        AppLogger.debug("VideoViewModel", "🫧 Buffering persisted >${BUFFERING_SPINNER_DEBOUNCE_MS}ms — showing spinner")
                        _isBuffering.value = true
                    }
                    spinnerDebounceJob = null
                }
            }
            return
        }

        // ── Buffer reported full (100%) ──────────────────────────────────────────
        val wasBuffering = vlcBufferingActive
        vlcBufferingActive = false
        spinnerDebounceJob?.cancel()
        spinnerDebounceJob = null

        if (!wasBuffering) {
            // A 100% report with no preceding drain (e.g. right at startup) — nothing to
            // count, just mirror the original behavior.
            _isBuffering.value = false
            return
        }

        // A full buffering cycle just completed — record it and prune the rolling window.
        val now = System.currentTimeMillis()
        recentBufferingCycles.add(now)
        recentBufferingCycles.removeAll { now - it > INTERMITTENT_BUFFERING_WINDOW_MS }

        if (recentBufferingCycles.size >= INTERMITTENT_BUFFERING_THRESHOLD && bufferLockJob == null) {
            AppLogger.warning(
                "VideoViewModel",
                "🫧 Intermittent buffering detected (${recentBufferingCycles.size} cycles in " +
                    "${INTERMITTENT_BUFFERING_WINDOW_MS / 1000}s) — engaging buffer lock"
            )
            startBufferLock()
        } else {
            _isBuffering.value = false
        }
    }

    /**
     * Deliberately pauses playback and holds the spinner for the user's full configured
     * `networkCachingMs`, letting VLC read ahead and accumulate a real buffer before
     * resuming — one predictable wait instead of repeated micro-stalls.
     *
     * ## Why this reuses [recoveringFromFreeze]
     * Pausing the player while the UI still believes playback is active would otherwise
     * trip three existing safety mechanisms, all of which already honor this exact flag:
     * 1. The `Paused`/`Stopped` handler's "unsolicited pause ⇒ stream failure" auto-recovery
     *    (it checks `recoveringFromFreeze` FIRST) — without this it would immediately
     *    interpret our own pause() as a dead socket and start reconnecting.
     * 2. [detectFreeze] — position stops advancing while paused, which looks exactly like
     *    a freeze to it.
     * 3. [monitorPlaybackStall] — same reason; it would escalate to a full reconnect.
     * Reusing the already-battle-tested flag avoids threading a fourth new condition
     * through all three call sites.
     *
     * ## Why `_isPlaying` is intentionally NOT set to false
     * Keeping it true means the UI shows "playing + spinner" rather than flashing the
     * Pause icon (same rationale as the unsolicited-pause handler's comment). It also
     * gives us a free user-intent check: every real pause call site sets `_isPlaying`
     * false synchronously, so if it flips to false mid-lock we know the USER paused and
     * we must NOT auto-resume.
     */
    private fun startBufferLock() {
        if (!::mediaPlayer.isInitialized) return
        if (recoveringFromFreeze) return
        // Only meaningful while playback is supposed to be running.
        if (!_isPlaying.value) return

        val lockMs = (playerConfig?.networkCachingMs ?: 11111).toLong()

        bufferLockJob = viewModelScope.launch {
            recoveringFromFreeze = true
            try {
                _isBuffering.value = true
                // The stall poller must not later "clear" a spinner it doesn't own.
                stallPollerRaisedBuffering = false
                // Reset the window so the lock can't immediately re-trigger on the
                // buffering events its own pause/resume cycle may generate.
                recentBufferingCycles.clear()

                try {
                    mediaPlayer.pause()
                } catch (e: Exception) {
                    AppLogger.warning("VideoViewModel", "⚠️ Buffer lock pause failed: ${e.message}")
                }

                // Hold for the user's configured caching window, bailing out early if the
                // user pauses (see KDoc) or the stream changed underneath us (episode
                // change / recovery reassigned the media) so we never fight either one.
                val lockedUrl = videoUrl.value
                val start = System.currentTimeMillis()
                var aborted = false
                while (System.currentTimeMillis() - start < lockMs) {
                    delay(200)
                    if (!_isPlaying.value) {
                        aborted = true
                        AppLogger.debug("VideoViewModel", "🫧 Buffer lock aborted — user paused")
                        break
                    }
                    if (videoUrl.value != lockedUrl) {
                        aborted = true
                        AppLogger.debug("VideoViewModel", "🫧 Buffer lock aborted — stream changed")
                        break
                    }
                }

                if (!aborted) {
                    try {
                        mediaPlayer.play()
                        AppLogger.info("VideoViewModel", "🫧 Buffer lock complete (${lockMs}ms) — resuming playback")
                    } catch (e: Exception) {
                        AppLogger.warning("VideoViewModel", "⚠️ Buffer lock resume failed: ${e.message}")
                    }
                }
            } catch (e: Exception) {
                AppLogger.error("VideoViewModel", "❌ Error during buffer lock: ${e.message}")
            } finally {
                // Always release the spinner and the guard, even on cancellation/error, so
                // this can never leave the player stuck behind a permanent spinner.
                _isBuffering.value = false
                recoveringFromFreeze = false
                bufferLockJob = null
                vlcBufferingActive = false
            }
        }
    }

    fun setLoadingNextEpisode(loading: Boolean) {
        _isLoadingNextEpisode.value = loading
    }

    fun onDurationChanged(durationMs: Long) {
        _videoLength.value = durationMs / 1000
    }

    fun resetPlaybackTime() {
        _currentTime.value = 0L
        // Of the episode before: createMedia sets them for the new one
        lastValidTimeMs = 0L
        mediaOpenedAtMs = 0L
    }

    /**
     * Handles MediaPlayer events - centralized event handling
     * This can be used by WizardPlayerView to reduce code duplication
     */
    fun handleMediaPlayerEvent(
        event: MediaPlayer.Event,
        executor: ExecutorService,
        onStart: () -> Unit = {},
        onEndReached: () -> Unit = {},
        onAudioChanged: ((String) -> Unit)? = null,
        onSubtitleChanged: ((String) -> Unit)? = null
    ) {
        try {
            when (event.type) {
                MediaPlayer.Event.Vout -> {
                    voutCount = event.voutCount
                    onStart()
                    // Mark playback as having genuinely started. From this point on,
                    // freeze/stall detection is allowed to act — before this, any
                    // time==0/-1 reading is normal initial buffering, not a stall.
                    hasStartedPlayback = true
                    // Vout firing means the video track is now decoded/known, so this is
                    // the first reliable point to compute the REAL "zoom to cover" scale
                    // for FILL mode (see refreshFillCoverScaleIfNeeded's KDoc). No-op for
                    // every other aspect ratio mode or if the track still isn't available.
                    refreshFillCoverScaleIfNeeded()
                    // Same reasoning for the legacy 4:3 auto-detect feature — needs the
                    // real track dimensions to know if this content is narrow-aspect.
                    // No-op unless explicitly enabled and no explicit choice exists.
                    refreshLegacyAspectRatioIfNeeded()
                    // Clear loading state when video output is ready (video is actually starting)
                    if (_isLoadingNextEpisode.value) {
                        _isLoadingNextEpisode.value = false
                        AppLogger.debug("VideoViewModel", "✅ Video ready (Vout) - Next button enabled")
                    }
                }
                MediaPlayer.Event.Playing -> {
                    onPlaybackChanged(true)
                    hasStartedPlayback = true
                    // A successful Playing event also means we are no longer in an
                    // error-recovery loop — reset the retry counter for this stream.
                    errorRecoveryAttempts = 0
                    // Also clear loading state when playing starts (backup)
                    if (_isLoadingNextEpisode.value) {
                        _isLoadingNextEpisode.value = false
                        AppLogger.debug("VideoViewModel", "✅ Video playing - Next button enabled")
                    }
                }
                MediaPlayer.Event.Opening -> {
                    // Video is opening - this is a good sign that playback is starting
                    AppLogger.debug("VideoViewModel", "🔄 Video opening...")
                }
                MediaPlayer.Event.EndReached -> {
                    onPlaybackChanged(false)
                    // MINIMAL 99% check: Only trigger if we're actually near the end
                    // This prevents premature autoplay while keeping the existing flow
                    val currentPos = _currentTime.value
                    val totalDuration = _videoLength.value
                    val progressPercent = if (totalDuration > 0) (currentPos.toFloat() / totalDuration.toFloat()) * 100f else 100f
                    
                    AppLogger.debug("VideoViewModel", "🎬 EndReached - Progress: ${progressPercent.toInt()}% (${currentPos}s/${totalDuration}s)")
                    
                    // Only proceed if we're actually at 95%+ or if duration is unknown
                    if (progressPercent >= 95f || totalDuration <= 0) {
                        onEndReached()
                    } else if (!recoveringFromFreeze && !_isUserSeeking.value && !_isLoadingNextEpisode.value &&
                        (lastPrematureEndSec < 0 || kotlin.math.abs(currentPos - lastPrematureEndSec) > 15)
                    ) {
                        // An "end" well before the end: the connection was closed under VLC
                        // (typically after a long pause, once the read-ahead buffer ran out)
                        // and it took the closed socket for the end of the file. It used to be
                        // ignored, leaving the player paused with no way out but pressing Play
                        // again. Reconnect at the position it stopped, like a stream error.
                        AppLogger.warning("VideoViewModel", "⚠️ EndReached at ${progressPercent.toInt()}% — connection cut, reconnecting at ${currentPos}s")
                        lastPrematureEndSec = currentPos
                        stallPollerRaisedBuffering = false
                        attemptErrorRecovery(resumeAtMs = (currentPos * 1000 - RESUME_REWIND_MS).coerceAtLeast(0L))
                    } else {
                        AppLogger.debug("VideoViewModel", "🚫 EndReached ignored - not at 95%+ progress")
                    }
                }
                MediaPlayer.Event.Paused,
                MediaPlayer.Event.Stopped -> {
                    when {
                        // Stale event from an OLD media session, arriving late while
                        // performStreamRecovery is already actively reconnecting on the
                        // SAME MediaPlayer instance (it reuses the instance, doesn't create
                        // a new one). LibVLC notifies Stopped/Paused ASYNCHRONOUSLY, so this
                        // can arrive right after the new session already started playing
                        // successfully. Never let it override the state the recovery
                        // routine is actively setting.
                        recoveringFromFreeze -> {
                            AppLogger.debug("VideoViewModel", "⏸️ Ignoring stale ${event.type} event during active recovery")
                        }
                        // Legitimate episode-change teardown (Next button / auto-advance
                        // after EndReached) — expected, just reflect state, no recovery.
                        _isLoadingNextEpisode.value -> {
                            onPlaybackChanged(false)
                        }
                        // A user-initiated seek can legitimately cause a transient
                        // Paused/Stopped on some HTTP streams (VLC briefly re-requests
                        // from the new byte offset). Without this guard, a normal big
                        // seek could misfire the auto-recovery below and trigger an
                        // unwanted stop()+recreate()+play() cycle mid-seek. Same guard
                        // detectFreeze/monitorPlaybackStall already use for the same reason.
                        _isUserSeeking.value -> {
                            AppLogger.debug("VideoViewModel", "⏸️ ${event.type} during active seek — ignoring, not a failure")
                        }
                        else -> {
                            val totalDuration = _videoLength.value
                            val currentPos = _currentTime.value
                            val progressPercent = if (totalDuration > 0) (currentPos.toFloat() / totalDuration.toFloat()) * 100f else 100f

                            when {
                                // Natural end-of-content-adjacent stop — EndReached/
                                // next-episode logic already owns this case.
                                progressPercent >= 95f -> onPlaybackChanged(false)

                                // UNSOLICITED Paused/Stopped while we believed playback was
                                // actively running (_isPlaying was still true). Every
                                // intentional pause() call site in this codebase (the
                                // Play/Pause button, HandleConnectionLoss,
                                // onAppGoesToBackground) sets isPlaying=false EAGERLY and
                                // SYNCHRONOUSLY before VLC's real async event ever arrives.
                                // So if isPlaying is STILL true when this event shows up, it
                                // means VLC itself gave up on a dead stream without us asking
                                // it to. This is exactly the "resume after a long idle pause,
                                // plays a few seconds, then silently auto-pauses (no
                                // loading), requiring a manual second Play click" bug: the
                                // underlying socket died and VLC surfaced it as a plain
                                // Paused/Stopped instead of EncounteredError, so the
                                // existing error-recovery path never got a chance to run.
                                // Reusing attemptErrorRecovery() here automatically performs
                                // exactly what that manual second click used to do (bounded
                                // retries, network check, position-preserving reconnect) —
                                // WITHOUT requiring the user to notice the blip and click
                                // Play again. It intentionally does NOT flip isPlaying to
                                // false first, so the UI goes straight from "playing" to
                                // "buffering spinner" instead of flashing the Pause→Play
                                // button — a real user pause is unaffected because for that
                                // case isPlaying is already false by the time this fires.
                                _isPlaying.value -> {
                                    AppLogger.warning(
                                        "VideoViewModel",
                                        "⚠️ Unsolicited ${event.type} while playing — treating as stream failure, auto-recovering"
                                    )
                                    stallPollerRaisedBuffering = false
                                    attemptErrorRecovery()
                                }

                                // Already paused for a known reason (user pause, connection
                                // loss, etc.) — just reflect state, nothing to recover.
                                else -> onPlaybackChanged(false)
                            }
                        }
                    }
                }
                // Routed through handleVlcBufferingEvent (instead of the old direct
                // `onBufferingChanged(event.buffering != 100f)`) to apply the anti-flicker
                // debounce and the intermittent buffer lock. During any active recovery it
                // delegates back to the original behavior unchanged.
                MediaPlayer.Event.Buffering -> handleVlcBufferingEvent(event.buffering)
                MediaPlayer.Event.LengthChanged -> onDurationChanged(event.lengthChanged)
                MediaPlayer.Event.ESAdded -> {
                    // Trigger track scanning when new elementary streams are added
                    if (!tracksLoaded) {
                        scanAndLoadTracks(executor, onAudioChanged, onSubtitleChanged)
                    }
                }
                // VLC chose a track by itself (the file's default subtitle, its language hints, a reopen):
                // the choice in use is put back (2026-11-05)
                MediaPlayer.Event.ESSelected -> onVlcSelectedTrack(event.esChangedType, event.esChangedID)
                MediaPlayer.Event.EncounteredError -> {
                    AppLogger.error("VideoViewModel", "❌ Playback error encountered")
                    // Clear any spinner the stall poller raised — EncounteredError is a
                    // stronger signal that supersedes it; attemptErrorRecovery() below
                    // decides the real _isBuffering state going forward.
                    stallPollerRaisedBuffering = false
                    // Clear loading state on error to prevent button being stuck
                    if (_isLoadingNextEpisode.value) {
                        _isLoadingNextEpisode.value = false
                        AppLogger.debug("VideoViewModel", "⚠️ Error - Next button enabled")
                    }
                    attemptErrorRecovery()
                }
            }
        } catch (e: Exception) {
            AppLogger.error("VideoViewModel", "❌ Error handling MediaPlayer event: ${e.message}")
        }
    }

    // ───────────────────────────────────────────────────────────────
    // 🔌 EncounteredError recovery (bounded, network-aware, non-overlapping)
    // ───────────────────────────────────────────────────────────────
    /**
     * Reacts to [MediaPlayer.Event.EncounteredError] by attempting a bounded number of
     * automatic reconnections. This is what fixes the "pause for a few minutes then hit
     * Play and it's stuck forever, only fixed by leaving and re-entering the player" bug:
     * LibVLC's underlying socket often dies after a long idle pause, and simply calling
     * play() again on a dead socket surfaces as EncounteredError with no automatic retry
     * — this function is the retry that was missing.
     *
     * Every guard below exists specifically to avoid the "spinner stuck on screen forever"
     * regression risk that was flagged before implementing this:
     *
     * - **Near the end of content** (progress ≥95% or unknown duration): LibVLC can throw
     *   a spurious EncounteredError right at EOF on some codecs. Reconnecting here would
     *   try to "resume" a stream that already finished — an absurd loop. We just clear the
     *   spinner and do nothing; existing EndReached/next-episode logic owns this case.
     * - **Already recovering** (`recoveringFromFreeze`): [detectFreeze]'s own recovery
     *   might already be mid-flight. We never touch `mediaPlayer.media` concurrently from
     *   two places — that risks a native crash, not just a UI bug. We skip entirely and
     *   let the in-flight recovery own the spinner state.
     * - **No network**: retrying against a dead network just hammers it and burns the
     *   retry budget for no benefit. We defer to [HandleConnectionLoss]/[HandleResumePlayback]
     *   (which already own reconnecting when the network comes back) and clear the spinner
     *   so it doesn't sit there uselessly while the "no internet" toast is what the user
     *   actually needs to see.
     * - **Retry budget exhausted** (`maxErrorRecoveryAttempts`): giving up and clearing the
     *   spinner is mandatory here — an unbounded retry loop against a genuinely broken URL
     *   (expired token, removed content, unsupported codec) would otherwise spin forever.
     * - **Surface not attached**: mirrors the exact same guard already used by
     *   [detectFreeze] — reconnecting without a surface cannot show anything anyway.
     *
     * The retry counter resets to 0 whenever `Playing` fires again (see
     * [handleMediaPlayerEvent]) and whenever a new episode/URL is prepared (see
     * [prepareVideoUrl]), so a stream that recovers cleanly does not carry a "used up"
     * retry budget into its next stall.
     */
    private fun attemptErrorRecovery(resumeAtMs: Long? = null) {
        // Never played: this address cannot be opened (reconnecting to it would not help, and
        // with no duration yet the guard below would just give up). Before those guards.
        if (!hasStartedPlayback && !recoveringFromFreeze && NetworkMonitor.isConnected.value && switchToAlternativeUrl()) return

        // Near end of content: spurious EOF-adjacent errors should not trigger a
        // reconnect loop. Let EndReached/next-episode logic own this, not us.
        val totalDuration = _videoLength.value
        val currentPos = _currentTime.value
        val progressPercent = if (totalDuration > 0) (currentPos.toFloat() / totalDuration.toFloat()) * 100f else 100f
        if (progressPercent >= 95f) {
            AppLogger.debug("VideoViewModel", "🔌 EncounteredError near end of content (${progressPercent.toInt()}%) — ignoring, not retrying")
            _isBuffering.value = false
            return
        }

        // Another recovery (detectFreeze) is already in flight — never touch
        // mediaPlayer.media concurrently from two places.
        if (recoveringFromFreeze) {
            AppLogger.debug("VideoViewModel", "🔌 EncounteredError while another recovery is in flight — skipping, letting it own the spinner")
            return
        }

        if (!NetworkMonitor.isConnected.value) {
            AppLogger.warning("VideoViewModel", "🔌 EncounteredError with no network — deferring to HandleResumePlayback, clearing spinner")
            _isBuffering.value = false
            return
        }

        if (errorRecoveryAttempts >= maxErrorRecoveryAttempts) {
            if (switchToAlternativeUrl()) return
            AppLogger.warning("VideoViewModel", "🔌 EncounteredError retry budget exhausted ($maxErrorRecoveryAttempts) — giving up, clearing spinner")
            // Non-fatal report only — no behavior change. This retry-budget-exhausted
            // path already existed; we are only adding visibility into how often it fires.
            onNonFatalError?.invoke(
                Exception("attemptErrorRecovery: retry budget exhausted ($maxErrorRecoveryAttempts attempts)"),
                mapOf("context" to "attemptErrorRecovery.budgetExhausted")
            )
            _isBuffering.value = false
            return
        }

        errorRecoveryAttempts++
        val attemptNumber = errorRecoveryAttempts
        AppLogger.warning("VideoViewModel", "🔌 EncounteredError — attempting reconnect ($attemptNumber/$maxErrorRecoveryAttempts)")

        recoveringFromFreeze = true
        _isBuffering.value = true

        viewModelScope.launch {
            try {
                // Preserve position so the reconnect resumes where it died, same
                // pattern as detectFreeze's recovery path. After an EndReached the player's
                // own time is no longer reliable: the caller passes the last known one.
                val positionMs = resumeAtMs
                    ?: (if (::mediaPlayer.isInitialized) mediaPlayer.time else -1L).takeIf { it > 0 }
                    ?: (_currentTime.value * 1000)
                performStreamRecovery(positionMs.coerceAtLeast(0L), "attemptErrorRecovery#$attemptNumber")
            } finally {
                recoveringFromFreeze = false
            }
        }
    }

    /**
     * Moves the stream to the address [onStreamUrlFailed] offers, if any. Changing the URL is
     * all it takes: WizardVideoPlayer keys its surface on it, and that path opens the new media.
     * A stream already playing continues from where it was instead of the saved position.
     */
    private fun switchToAlternativeUrl(): Boolean {
        val failedUrl = _videoUrl.value
        val alternative = onStreamUrlFailed?.invoke(failedUrl)?.takeIf { it != failedUrl } ?: return false
        AppLogger.warning("VideoViewModel", "🔌 Stream address failed — opening the alternative one")
        fallbackStartSeconds = _currentTime.value.takeIf { hasStartedPlayback && it > 0 }
        _isBuffering.value = true
        _videoUrl.value = alternative
        return true
    }

    /** A stream that never reported its duration: the same as an error opening it. */
    fun onPlaybackStartTimedOut() {
        if (!hasStartedPlayback && !recoveringFromFreeze && NetworkMonitor.isConnected.value) switchToAlternativeUrl()
    }

    // ───────────────────────────────────────────────────────────────
    // ⏩ Enhanced Seek Operations (DRY - Centralized & Robust)
    // ───────────────────────────────────────────────────────────────
    
    /**
     * Starts seeking operation - prevents conflicts with position updates
     */
    fun onSeekStart() {
        seeking = true
        _isUserSeeking.value = true
        AppLogger.debug("VideoViewModel", "🎯 Seek started")
    }

    /**
     * Updates seek position during seeking - shows immediate feedback
     */
    fun onSeekUpdate(newValue: Long) {
        if (_isUserSeeking.value) {
            pendingSeekPosition = newValue
            _currentTime.value = newValue
            AppLogger.debug("VideoViewModel", "🎯 Seek update: ${newValue}s")
        }
    }

    // The pending/last seek of a burst (see onSeekFinished)
    private var seekJob: Job? = null
    // Last target actually sent to VLC, and when: the key-up that ends a burst asks for
    // the target the burst already applied — seeking there again would only re-buffer.
    private var lastAppliedSeekSeconds: Long = -1
    private var lastAppliedSeekAt: Long = 0

    /**
     * Finishes seeking. Seeks closer than [seekDebounceMs] are coalesced, not dropped: a
     * burst (→ pressed several times, the key held, +10 tapped repeatedly) ends with ONE
     * seek to the LATEST target once the burst settles.
     *
     * It used to return early for a seek arriving too soon after the previous one, which
     * lost the last target: the bar showed 08:23 while playback went to the previous
     * target (08:08) and played from there. The anti-freeze intent is kept — VLC still
     * gets at most one seek per [seekDebounceMs].
     *
     * [settleMs] > 0 (D-pad presses on the bar) waits that long for another press first, so
     * a burst of presses is ONE seek once they stop instead of one per press: every seek
     * makes VLC request and buffer the stream again, and on a TV the picture stood still
     * through the whole burst.
     */
    fun onSeekFinished(settleMs: Long = 0L) {
        val previousJob = seekJob
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                if (settleMs > 0) delay(settleMs)
                val sinceLastSeek = System.currentTimeMillis() - lastSeekTime
                if (sinceLastSeek < seekDebounceMs) {
                    AppLogger.debug("VideoViewModel", "🎯 Seek coalesced — applying the latest target in ${seekDebounceMs - sinceLastSeek}ms")
                    delay(seekDebounceMs - sinceLastSeek)
                }
                lastSeekTime = System.currentTimeMillis()

                val safeSeek = minOf(pendingSeekPosition, _videoLength.value - 1)
                val seekFraction = (safeSeek.toFloat() / _videoLength.value).coerceIn(0f, 0.999f)

                AppLogger.debug("VideoViewModel", "🎯 Seek target: ${safeSeek}s (${(seekFraction * 100).toInt()}%)")

                // Perform the actual seek (unless it is the target just applied)
                val now = System.currentTimeMillis()
                if (safeSeek == lastAppliedSeekSeconds && now - lastAppliedSeekAt < 1_500) {
                    AppLogger.debug("VideoViewModel", "🎯 Already at ${safeSeek}s — repeated seek skipped")
                } else {
                    val fromMs = mediaPlayer.time
                    mediaPlayer.setPosition(seekFraction)
                    lastAppliedSeekSeconds = safeSeek
                    lastAppliedSeekAt = now
                    showSpinnerUntilPlaybackMoves(fromMs, targetMs = safeSeek * 1000)
                }

                // Update current time to the seek position
                _currentTime.value = safeSeek

                // Small delay to let VLC process the seek
                delay(100)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // A newer target replaced this one: it carries on, nothing to reset here
                throw e
            } catch (e: Exception) {
                AppLogger.error("VideoViewModel", "❌ Error while seeking: ${e.message}")
            } finally {
                // Only the latest seek of a burst releases the seeking state
                if (seekJob === coroutineContext[Job]) {
                    seeking = false
                    _isUserSeeking.value = false
                    AppLogger.debug("VideoViewModel", "🎯 Seek finished")
                }
            }
        }
        // Assigned before it starts (LAZY): the finally above compares against it. And before
        // the previous one is cancelled: on Main.immediate its finally runs inside cancel(),
        // and while it was still "the latest" it ended the seek in the middle of a burst.
        seekJob = job
        previousJob?.cancel()
        job.start()
    }

    /**
     * Shows the spinner from a seek until the picture moves again. VLC reports its buffer
     * full (Buffering 100%) before playback really resumes at the new spot, and its clock
     * stands still meanwhile: the spinner went away and the picture sat frozen for seconds
     * with no sign of loading. Until the clock has run [SEEK_PLAYING_AGAIN_MS] from where the
     * seek landed, the spinner belongs to this watch: VLC's buffering reports and the stall
     * poller leave it alone (the poller still escalates a seek that never plays to a stream
     * recovery). [fromMs] is the clock before the seek and [targetMs] where it goes:
     * readings still near [fromMs] are not the landing.
     */
    private fun showSpinnerUntilPlaybackMoves(fromMs: Long, targetMs: Long) {
        // Paused: there is no playback to wait for
        if (!_isPlaying.value) return
        val previousJob = seekPictureJob
        isAwaitingSeekPicture = true
        // A spinner the stall poller raised before the seek is this watch's now
        stallPollerRaisedBuffering = false
        _isBuffering.value = true
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val startedAt = android.os.SystemClock.elapsedRealtime()
            var landedAtMs = -1L
            var previousMs = -1L
            var isPlayingAgain = false
            try {
                while (android.os.SystemClock.elapsedRealtime() - startedAt < SEEK_WATCH_TIMEOUT_MS) {
                    delay(SEEK_WATCH_TICK_MS)
                    // The user paused, or a recovery took the player over
                    if (!_isPlaying.value || recoveringFromFreeze) break
                    val timeMs = mediaPlayer.time
                    if (timeMs <= 0) continue
                    // Still the clock from before the seek (VLC has not applied it yet)
                    if (abs(targetMs - fromMs) > SEEK_JUMP_MS && abs(timeMs - fromMs) <= SEEK_JUMP_MS) continue
                    // The landing: the first reading, and again after any jump
                    if (landedAtMs < 0 || timeMs < previousMs || timeMs - previousMs > SEEK_JUMP_MS) landedAtMs = timeMs
                    previousMs = timeMs
                    if (timeMs - landedAtMs >= SEEK_PLAYING_AGAIN_MS) {
                        isPlayingAgain = true
                        break
                    }
                }
                val elapsedMs = android.os.SystemClock.elapsedRealtime() - startedAt
                if (isPlayingAgain) {
                    AppLogger.debug("VideoViewModel", "🎯 Playing again ${elapsedMs}ms after the seek")
                } else if (elapsedMs >= SEEK_WATCH_TIMEOUT_MS) {
                    AppLogger.warning("VideoViewModel", "⚠️ Still not playing ${elapsedMs}ms after the seek — leaving it to the stall checks")
                }
            } finally {
                // Only the latest seek's watch hands the spinner back
                if (seekPictureJob === coroutineContext[Job]) {
                    seekPictureJob = null
                    isAwaitingSeekPicture = false
                    if (!recoveringFromFreeze) _isBuffering.value = false
                }
            }
        }
        // Assigned before it starts and before the previous watch is cancelled (see seekJob)
        seekPictureJob = job
        previousJob?.cancel()
        job.start()
    }

    /**
     * Quick seek method for keyboard/remote control (DRY)
     * Handles the complete seek cycle in one call
     */
    fun quickSeek(targetTime: Long) {
        onSeekStart()
        onSeekUpdate(targetTime)
        onSeekFinished()
    }

    // ───────────────────────────────────────────────────────────────
    // 🎵 Track Selection Methods (DRY - Centralized)
    // ───────────────────────────────────────────────────────────────
    
    /**
     * Sets the audio track by ID
     */
    fun setAudioTrack(trackId: Int): Boolean {
        markTrackChange()
        return try {
            mediaPlayer.setAudioTrack(trackId)
            true
        } catch (e: Exception) {
            AppLogger.error("VideoViewModel", "❌ Error setting audio track: ${e.message}")
            false
        }
    }

    /**
     * Sets the subtitle track by ID (-1 for off)
     */
    fun setSubtitleTrack(trackId: Int): Boolean {
        markTrackChange()
        return try {
            mediaPlayer.spuTrack = trackId
            true
        } catch (e: Exception) {
            AppLogger.error("VideoViewModel", "❌ Error setting subtitle track: ${e.message}")
            false
        }
    }

    /**
     * Gets the currently selected audio track ID
     */
    fun getCurrentAudioTrack(): Int {
        return try {
            mediaPlayer.audioTrack
        } catch (e: Exception) {
            AppLogger.error("VideoViewModel", "❌ Error getting current audio track: ${e.message}")
            -1
        }
    }

    /**
     * Gets the currently selected subtitle track ID
     */
    fun getCurrentSubtitleTrack(): Int {
        return try {
            mediaPlayer.spuTrack
        } catch (e: Exception) {
            AppLogger.error("VideoViewModel", "❌ Error getting current subtitle track: ${e.message}")
            -1
        }
    }

    // ───────────────────────────────────────────────────────────────
    // 📱 Background/Foreground Management (DRY - Centralized & Junior Friendly)
    // ───────────────────────────────────────────────────────────────
    
    /**
     * Call this when app goes to background (onPause/onStop).
     * Called automatically by HandleAppLifecycle in WizardVideoPlayer.
     */
    fun onAppGoesToBackground() {
        if (backgroundOperationInProgress) return
        backgroundOperationInProgress = true
        try {
            AppLogger.debug("VideoViewModel", "📱 App going to background")
            if (::mediaPlayer.isInitialized && !mediaPlayer.isReleased) {
                // Closing the floating window destroys the surface first, and VLC, already
                // stopped by then, says 0: the last time it reported is the position
                savedPlaybackPosition =
                    FreezeResumePosition.resumeAtMs(mediaPlayer.time, lastValidTimeMs, mediaOpenedAtMs) / 1000
                wasPlayingBeforeBackground = _isPlaying.value
                AppLogger.debug("VideoViewModel", "💾 Saved position: ${savedPlaybackPosition}s")
                if (_isPlaying.value) {
                    mediaPlayer.pause()
                    _isPlaying.value = false
                    pausedAtMs = android.os.SystemClock.elapsedRealtime()
                }
            }
        } catch (e: Exception) {
            AppLogger.error("VideoViewModel", "❌ Error handling background: ${e.message}")
        } finally {
            backgroundOperationInProgress = false
        }
    }

    /**
     * Call this when app comes to foreground (onResume/onStart).
     * Called automatically by HandleAppLifecycle in WizardVideoPlayer.
     */
    fun onAppComesToForeground() {
        if (backgroundOperationInProgress) return
        backgroundOperationInProgress = true
        viewModelScope.launch {
            try {
                AppLogger.debug("VideoViewModel", "📱 App coming to foreground")
                if (::mediaPlayer.isInitialized &&
                    !mediaPlayer.isReleased &&
                    savedPlaybackPosition > 0) {

                    // Only seek + resume playback if the video was actually PLAYING when
                    // it went to background. If the user had manually paused before leaving
                    // (wasPlayingBeforeBackground == false), the position hasn't drifted —
                    // there is nothing to correct. Doing an unconditional setPosition() here
                    // was an extra network operation over a connection that may have gone
                    // idle/stale during a long pause, which could itself trigger a stall or
                    // EncounteredError before the user even presses Play. Skipping it removes
                    // that unnecessary risk without changing any user-visible behavior for the
                    // "was playing" case below.
                    val awayMs = pausedAtMs?.let { android.os.SystemClock.elapsedRealtime() - it } ?: 0L
                    val reopenAfter = playerConfig?.reopenAfterPauseMs ?: 0L
                    if (wasPlayingBeforeBackground && reopenAfter > 0 && awayMs >= reopenAfter &&
                        reopenAtCurrentPosition("foregroundAfter${awayMs / 1000}s")
                    ) {
                        // Away long enough for the server to drop the connection: reopened
                        // at the position instead of play() on a dead connection
                        pausedAtMs = null
                    } else if (wasPlayingBeforeBackground) {
                        pausedAtMs = null
                        AppLogger.debug("VideoViewModel", "🔄 Restoring position: ${savedPlaybackPosition}s")
                        delay(200)
                        val duration = _videoLength.value
                        if (duration > 0) {
                            val seekFraction = (savedPlaybackPosition.toFloat() / duration).coerceIn(0f, 0.999f)
                            mediaPlayer.setPosition(seekFraction)
                            _currentTime.value = savedPlaybackPosition
                        }
                        delay(300)
                        mediaPlayer.play()
                        _isPlaying.value = true
                        AppLogger.debug("VideoViewModel", "▶️ Playback resumed")
                    } else {
                        AppLogger.debug("VideoViewModel", "⏸️ Was manually paused before background — no seek/resume needed")
                    }
                    savedPlaybackPosition = 0
                    wasPlayingBeforeBackground = false
                }
            } catch (e: Exception) {
                AppLogger.error("VideoViewModel", "❌ Error handling foreground: ${e.message}")
            } finally {
                backgroundOperationInProgress = false
            }
        }
    }

    /**
     * Manually save current position (called on ON_STOP by HandleAppLifecycle).
     */
    fun saveCurrentPosition() {
        try {
            if (::mediaPlayer.isInitialized && !mediaPlayer.isReleased) {
                val currentPos = mediaPlayer.time / 1000
                if (currentPos > 0) {
                    savedPlaybackPosition = currentPos
                    wasPlayingBeforeBackground = _isPlaying.value
                    AppLogger.debug("VideoViewModel", "💾 Position saved (fresh): ${savedPlaybackPosition}s")
                } else {
                    AppLogger.debug("VideoViewModel", "💾 Position saved (cached): ${savedPlaybackPosition}s")
                }
            }
        } catch (e: Exception) {
            AppLogger.error("VideoViewModel", "❌ Error saving position: ${e.message}")
        }
    }

    fun getLastSavedPosition(): Long = savedPlaybackPosition

    // ───────────────────────────────────────────────────────────────
    //  Exit App (Double Back Press)
    // ───────────────────────────────────────────────────────────────
    /** Exit right away (the on-screen back arrow), without the "press back again" step. */
    fun exitNow() {
        _shouldExitApp.value = true
    }

    fun requestExit() {
        val now = System.currentTimeMillis()
        if (now - lastBackPressTime < 2000) {
            _shouldExitApp.value = true
        } else {
            _showExitPrompt.value = true
            lastBackPressTime = now
            viewModelScope.launch {
                delay(2000)
                _showExitPrompt.value = false
            }
        }
    }


    // ───────────────────────────────────────────────────────────────
    // 🧵 VLC Thread
    // ───────────────────────────────────────────────────────────────
    // VLC's stop and release wait for VLC's own threads (input, decoders, audio output). If
    // one of them hangs — the device's audio service stuck, or a stream that stopped
    // answering — the caller hangs with it: on the main thread that froze the whole app when
    // leaving the player while it was still loading. So every stop and release runs here,
    // in order, after the playback start this thread also runs (WizardPlayerView), and
    // never on the main thread. The main thread does not even ask isReleased() or touch the
    // listener of a player handed over here: VLC releases while holding the player's lock.
    //
    // One thread per player, not per app: a player stuck in VLC only blocks its own thread,
    // and the next one opens normally. The thread ends by itself once idle, so nothing has to
    // shut it down — the ViewModel is cleared before the player's last release is queued.
    private val vlcExecutor = ThreadPoolExecutor(
        0, 1, VLC_THREAD_IDLE_SECONDS, TimeUnit.SECONDS, LinkedBlockingQueue()
    ) {
        Thread(it, "VLC-Executor").apply {
            priority = Thread.MAX_PRIORITY
            isDaemon = true
        }
    }
    private val vlcDispatcher = vlcExecutor.asCoroutineDispatcher()

    fun getExecutor(): ExecutorService = vlcExecutor

    /** Runs [block] on the VLC thread and waits for it, without blocking the calling thread. */
    suspend fun <T> onVlcThread(block: () -> T): T = withContext(vlcDispatcher) { block() }

    /**
     * Stops [player] on the VLC thread, unless it was released by then. [unhook] also
     * drops its event listener and detaches its views first (the view showing it is gone).
     */
    fun stopOnVlcThread(player: MediaPlayer, unhook: Boolean = false) {
        vlcExecutor.execute {
            try {
                if (player.isReleased) return@execute
                if (unhook) {
                    player.setEventListener(null)
                    player.vlcVout.detachViews()
                }
                player.stop()
            } catch (e: Exception) {
                AppLogger.error("VideoViewModel", "❌ Error stopping VLC: ${e.message}")
            }
        }
    }

    /**
     * Stops and releases [player], then [libVLC], on the VLC thread (each only if still alive),
     * with its audio-device callback dropped first ([VlcRelease], 2026-10-24).
     */
    fun releaseOnVlcThread(player: MediaPlayer? = null, libVLC: LibVLC? = null) {
        vlcExecutor.execute {
            try {
                if (player != null && !player.isReleased) {
                    player.setEventListener(null)
                    player.vlcVout.detachViews()
                }
                VlcRelease.release(player, libVLC)
            } catch (e: Exception) {
                AppLogger.error("VideoViewModel", "❌ Error releasing VLC: ${e.message}")
            }
        }
    }

    /**
     * The player left the screen for good (HandlePlayerCleanup, after handing the player and
     * LibVLC to the VLC thread). This ViewModel is made with remember, not a ViewModelProvider,
     * so onCleared never runs: its loops (freeze, stall, controls) kept polling the released
     * player forever, holding the host's callbacks and through them the closed PlayerActivity
     * (2026-10-24). The releases already queued on the VLC thread still run.
     */
    fun shutDown() {
        onNonFatalError = null
        onPlaybackRecovered = null
        viewModelScope.cancel()
    }
}
