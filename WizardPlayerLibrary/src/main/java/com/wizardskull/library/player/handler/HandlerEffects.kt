package com.wizardskull.library.player.handler

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalLifecycleOwner

import com.example.vlc.utils.NetworkMonitor
import com.wizardskull.library.player.config.Config.createLibVlcConfig
import com.wizardskull.library.player.config.PlayerConfig
import com.wizardskull.library.player.config.VideoItem
import com.wizardskull.library.player.utils.AppLogger
import com.wizardskull.library.viewmodel.VideoViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.isActive
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.MediaPlayer
import com.wizardskull.library.player.utils.VlcRelease

// Generous bound around LibVLC(context, options) + MediaPlayer(lib) construction — this is
// a synchronous native (JNI) call, not coroutine-friendly, so it can hang without ever
// throwing a JVM exception. Normal construction takes well under a second; this only fires
// if something is genuinely stuck at the native level (see HandleMediaPlayerReinit).
private const val LIBVLC_INIT_TIMEOUT_MS = 15_000L

@Composable
fun HandlePlayerCleanup(
    viewModel: VideoViewModel,
    libVLC: LibVLC?,
    isCasting: Boolean = false
) {
    // Read when the player is disposed, not when it was first composed: a cast started (or
    // ended) after opening the player used to be ignored here.
    val isCastingNow by rememberUpdatedState(isCasting)
    // Same for LibVLC: an episode change replaces it, and the one from the first episode
    // (already released then) was the one released here, never the one in use
    val currentLibVlc by rememberUpdatedState(libVLC)
    DisposableEffect(Unit) {
        onDispose {
            // When casting through this player (VLC renderer), the MediaPlayer and LibVLC
            // must stay alive: the receiver is pulling the stream through them. Releasing
            // them here would end the cast session.
            if (isCastingNow) {
                AppLogger.debug("HandlePlayerCleanup", "📺 Casting — skipping player cleanup")
                return@onDispose
            }
            try {
                // onDispose cannot suspend, so it can't take the LibVLC lifecycle mutex.
                // Setting the flag is enough for the case that matters here: a recovery
                // coroutine still in flight (common on a device that keeps failing to open
                // the stream) would otherwise call createMedia on the instance released on
                // the next line — the same native use-after-free, but on player exit.
                viewModel.beginLibVlcTeardown()
                viewModel.disposePlayer()
                // After the player, on the same VLC thread (see VideoViewModel.onVlcThread)
                viewModel.releaseOnVlcThread(libVLC = currentLibVlc)
                // Its loops and callbacks go with it (they kept the closed screen alive)
                viewModel.shutDown()
            } catch (e: Exception) {
                AppLogger.error("HandlePlayerCleanup", "Cleanup error: ${e.message}")
            }
        }
    }
}

@Composable
fun HandleConnectionLoss(
    isConnected: Boolean,
    coroutineScope: CoroutineScope,
    mediaPlayer: MediaPlayer?,
    viewModel: VideoViewModel,
    showConnectionWarning: MutableState<Boolean>,
    onNonFatalError: ((Throwable, Map<String, String>) -> Unit)? = null
) {
    // Track whether we already paused due to connection loss so we only pause once
    var wasPausedByConnectionLoss by remember { mutableStateOf(false) }

    LaunchedEffect(isConnected) {
        if (!isConnected) {
            // Connection lost: pause playback and show warning.
            //
            // IMPORTANT: this must run SYNCHRONOUSLY (no Dispatchers.IO fire-and-forget
            // launch). The previous async dispatch created a race condition with
            // HandleResumePlayback: if the connection blip resolved (isConnected flipped
            // back to true) BEFORE this delayed coroutine got to run mediaPlayer.pause() +
            // setIsPlaying(false), then HandleResumePlayback's check of
            // `!viewModel.isPlaying.value` would still see the STALE "true" value and skip
            // the auto-resume entirely. Moments later this delayed pause would still fire,
            // leaving the video paused with nothing watching to un-pause it — requiring the
            // user to press Play again manually. This is exactly what caused the "plays ~3s
            // then auto-pauses after resuming from a long idle pause" bug: a brief WiFi
            // radio wake-up/reassociation blip (common after long idle periods) triggers
            // this isConnected false→true cycle in that same ~3s window. Direct calls
            // (mediaPlayer.pause/play/etc.) are already used from Main-dispatcher coroutines
            // elsewhere in this codebase (e.g. performStreamRecovery), so this is safe and
            // consistent — LibVLC calls do not require an IO dispatch.
            try {
                mediaPlayer?.pause()
            } catch (e: Exception) {
                AppLogger.error("HandleConnectionLoss", "❌ Error pausing on connection loss: ${e.message}")
                // Non-fatal report only — no behavior change. This catch already existed;
                // we are only adding visibility into how often it actually fires.
                onNonFatalError?.invoke(e, mapOf("context" to "HandleConnectionLoss.pause"))
            }
            viewModel.setIsPlaying(false)
            wasPausedByConnectionLoss = true
            showConnectionWarning.value = true
            // Auto-dismiss after 3 seconds.
            // If the LaunchedEffect is cancelled (because isConnected changed back
            // to true before the 3s elapsed), the finally block ensures the toast
            // is hidden — fixing the "toast stuck forever" bug on rapid reconnects.
            try {
                delay(3000)
            } finally {
                showConnectionWarning.value = false
            }
        } else {
            // Connection restored: ensure warning is hidden immediately
            showConnectionWarning.value = false
        }
    }
}

@Composable
fun HandleNetworkMonitor(context: Context) {
    LaunchedEffect(Unit) {
        NetworkMonitor.start(context)
        AppLogger.debug("HandleNetworkMonitor", "Started monitoring network")
    }
}

@Composable
fun HandleMediaPlayerReinit(
    context: Context,
    config: PlayerConfig,
    currentItem: VideoItem?,
    mediaPlayer: MediaPlayer?,
    libVLC: LibVLC?,
    setMediaPlayer: (MediaPlayer?) -> Unit,
    setLibVLC: (LibVLC?) -> Unit,
    viewModel: VideoViewModel,
    onGetCurrentItem: ((VideoItem?) -> Unit)? = null,
    onGetCurrentTime: ((Long) -> Unit)? = null,
    onNonFatalError: ((Throwable, Map<String, String>) -> Unit)? = null
) {
    // Track previous item to detect episode changes
    var previousItem by remember { mutableStateOf<VideoItem?>(null) }
    
    LaunchedEffect(currentItem) {
        currentItem?.let { item ->
            try {
                // FIXED: Save progress of previous episode before switching
                // This ensures progress is saved even on rapid Next Episode clicks
                if (previousItem != null && previousItem != item) {
                    val currentTimeMs = mediaPlayer?.time ?: 0L
                    if (currentTimeMs > 0) {
                        onGetCurrentTime?.invoke(currentTimeMs)
                        AppLogger.debug("HandleMediaPlayerReinit", "💾 Saved progress for previous episode: ${currentTimeMs}ms")
                    }
                }
                
                // Set loading state at the start of episode change
                viewModel.setLoadingNextEpisode(true)
                
                // Serialized against HandleResumePlayback / performStreamRecovery: both
                // build a Media from mediaPlayer.libVLC and, without this gate, could do
                // so in the window between the releases below and the rebuild — a native
                // use-after-free (SIGABRT in libvlc_retain). See VideoViewModel's
                // LibVLC Lifecycle Gate for the full rationale.
                viewModel.withLibVlcLifecycle {
                    viewModel.beginLibVlcTeardown()

                    // On the VLC thread, waiting without blocking the main one: stop and
                    // release can hang inside VLC (see VideoViewModel.onVlcThread)
                    // (its audio-device callback dropped first: VlcRelease)
                    viewModel.onVlcThread {
                        VlcRelease.release(mediaPlayer, libVLC)
                    }

                    delay(100)

                    // The languages in use now (2026-11-05): a pick in the panel during the episode before changed
                    // viewModel.playerConfig, not [config]; VLC's language hints must be those, or the next episode
                    // starts on the old ones (VideoViewModel.onVlcSelectedTrack would still put them back)
                    val inUse = viewModel.playerConfig
                    val options = createLibVlcConfig(
                        if (inUse == null) config
                        else config.copy(preferenceLanguage = inUse.preferenceLanguage, preferenceSubtitle = inUse.preferenceSubtitle)
                    )

                    val (newLib, newPlayer) = try {
                        withTimeout(LIBVLC_INIT_TIMEOUT_MS) {
                            withContext(Dispatchers.IO) {
                                val lib = LibVLC(context, options)
                                val player = MediaPlayer(lib)
                                // Cancelled while VLC was being built (Back right away, the next
                                // episode, the timeout): nobody takes these, so they go now
                                // instead of staying in native memory (2026-10-24)
                                if (!isActive) {
                                    player.release()
                                    lib.release()
                                }
                                lib to player
                            }
                        }
                    } catch (e: TimeoutCancellationException) {
                        // LibVLC's native constructor never returned within the bound. This is a
                        // NATIVE hang (JNI), not a JVM exception — it will NEVER show up in
                        // Crashlytics on its own (no crash, just a stuck thread), which is
                        // exactly the "black screen forever, no spinner, no Firebase error"
                        // pattern this instrumentation exists to catch. We cannot forcibly
                        // unblock the native thread from here (that would require killing the
                        // process); we can only detect, report with device/config context, and
                        // stop pretending playback will start so the UI shows an error state
                        // instead of hanging forever.
                        AppLogger.error("HandleMediaPlayerReinit", "⏱️ LibVLC construction timed out after ${LIBVLC_INIT_TIMEOUT_MS}ms — likely native hang")
                        onNonFatalError?.invoke(
                            e,
                            mapOf(
                                "context" to "HandleMediaPlayerReinit.libvlcInit",
                                "player_hw_decoding" to "${config.preferHardwareDecoding}",
                                "player_is_tv" to "${config.isTv}",
                                "device_model" to android.os.Build.MODEL,
                                "device_manufacturer" to android.os.Build.MANUFACTURER
                            )
                        )
                        viewModel.setLoadingNextEpisode(false)
                        throw e
                    }

                    setLibVLC(newLib)
                    setMediaPlayer(newPlayer)
                    viewModel.mediaPlayer = newPlayer
                    // Native stack is valid again from here on.
                    viewModel.endLibVlcTeardown()
                    viewModel.observeVideoPosition()
                    viewModel.prepareVideoUrl(item.url)
                    viewModel.resetPlaybackTime()
                    viewModel.mediaPlayer.position = 0f
                }

                // Execute onGetCurrentItem callback immediately when episode changes
                // This ensures watch history is updated right when the new episode starts
                onGetCurrentItem?.invoke(item)
                
                // NOTE: We intentionally do NOT call play() here.
                // WizardPlayerView handles playback start in its LaunchedEffect once the
                // SurfaceView is created and VOut is properly configured. Calling play()
                // before VOut is attached causes LibVLC to decode audio without a video
                // output surface, resulting in black screen with audible audio on physical
                // TV devices (90% of the time).
                //
                // The key(videoUrl + mediaPlayer.hashCode()) in WizardVideoPlayer forces
                // WizardPlayerView recreation, which triggers surfaceCreated → configureVOut
                // → media assign → play(). This is the correct and complete path.

                // Update previous item for next change detection
                previousItem = item

                AppLogger.info("HandleMediaPlayerReinit", "Media player reinitialized for ${item.title}")
                AppLogger.debug("HandleMediaPlayerReinit", "onGetCurrentItem callback executed for episode change")
                
                // CRITICAL FIX: Set a timeout to clear loading state if video doesn't start
                // This prevents the Next button from being stuck disabled if autoPlay fails
                launch {
                    delay(10000) // 10 second timeout
                    if (viewModel.isLoadingNextEpisode.value) {
                        AppLogger.warning("HandleMediaPlayerReinit", "⚠️ Video didn't start after 10s - clearing loading state")
                        viewModel.setLoadingNextEpisode(false)
                    }
                }
            } catch (e: Exception) {
                AppLogger.error("HandleMediaPlayerReinit", "⚠️ Error switching media player: ${e.message}")
                // Clear loading state even on error to prevent button being stuck disabled
                viewModel.setLoadingNextEpisode(false)
            }
        }
    }
}

@Composable
fun HandleResumePlayback(
    isConnected: Boolean,
    currentItem: VideoItem?,
    mediaPlayer: MediaPlayer?,
    viewModel: VideoViewModel,
    coroutineScope: CoroutineScope
) {
    LaunchedEffect(isConnected, currentItem) {
        if (isConnected && !viewModel.isPlaying.value) {
            coroutineScope.launch(Dispatchers.IO) {
                try {
                    // Same gate as HandleMediaPlayerReinit: this branch calls createMedia
                    // on mediaPlayer.libVLC, which is exactly the pointer reinit releases.
                    // videoLength is a StateFlow read, not a native call — hoisted out of
                    // the gate so the buffer wait below can run without holding it.
                    val videoDuration = viewModel.videoLength.value
                    var awaitBuffer = false

                    viewModel.withLibVlcLifecycle {
                        if (viewModel.isLibVlcTornDown) {
                            AppLogger.debug("HandleResumePlayback", "⏸️ LibVLC is being rebuilt — skipping resume")
                            return@withLibVlcLifecycle
                        }

                        if (videoDuration > 0) {
                            // Normal case: media was loaded before connection loss.
                            // A simple play() resumes buffering from where it left off.
                            mediaPlayer?.play()
                            viewModel.setIsPlaying(true)

                            // Show the spinner HONESTLY instead of force-clearing it right after
                            // play() (the old, buggy behavior). play() returning does not mean
                            // VLC has actually resumed streaming — after a WiFi blip the
                            // underlying socket can still be dead, and VLC needs time to
                            // reconnect/re-buffer. Force-clearing here created a window where the
                            // UI showed "isPlaying=true, no spinner" while VLC was still silently
                            // failing to reconnect — occasionally ending in an unsolicited
                            // Paused/Stopped event that left the player stuck with zero visual
                            // feedback (no video, no spinner, Play button hidden behind Pause).
                            viewModel.onBufferingChanged(true)

                            // We can't just trust VLC to clear this spinner on its own, either.
                            // LibVLC does NOT always re-emit Buffering(100%) after a pause→play
                            // cycle — this exact gap is already documented in WizardVideoPlayer.kt
                            // (onBufferingChanged pass-through comment) as the cause of a
                            // PERMANENTLY stuck spinner the one time this codebase relied on that
                            // event alone. So we bound our own wait, mirroring the same pattern
                            // performStreamRecovery already uses elsewhere in this file's sibling
                            // ViewModel:
                            // - Best case: VLC's Buffering(100%) fires normally and
                            //   handleVlcBufferingEvent clears the spinner before our timeout.
                            // - Stall case: if playback genuinely never resumes, monitorPlaybackStall
                            //   / detectFreeze will detect it first (they poll every ~1-15s) and
                            //   escalate to performStreamRecovery, which flips
                            //   `recoveringFromFreeze = true`. We watch for that flag and back off
                            //   immediately instead of racing it — that routine owns the spinner
                            //   from that point on and guarantees its own clear in a `finally`.
                            // - Otherwise (connection actually recovered fine but VLC simply never
                            //   re-emitted the event): we force-clear ourselves once the timeout
                            //   elapses, so the spinner can never stay stuck forever.
                            // Buffer wait moved outside the gate — see below.
                            awaitBuffer = true
                        } else if (currentItem != null && mediaPlayer != null) {
                            // Media never loaded (player opened without internet).
                            // LibVLC's internal media state is broken — we need to
                            // re-assign the media and call play() to force a fresh connection.
                            AppLogger.info("HandleResumePlayback", "🔄 Media never loaded (duration=0) — reinitializing media for: ${currentItem.title}")

                            // Force a fresh track scan for the new Media session so the
                            // series-specific language override (or the user's manual
                            // in-episode choice, already stored in viewModel.playerConfig)
                            // gets re-applied to the new session's track IDs. VLC track IDs
                            // are per-Media-session — without this, the stale tracksLoaded
                            // flag from the previous (never-fully-loaded) session blocks the
                            // re-scan, and VLC falls back to its own default track selection.
                            // Deliberately using resetTrackScanState() (not prepareVideoUrl)
                            // so we don't reset errorRecoveryAttempts or other retry state —
                            // see VideoViewModel.resetTrackScanState's KDoc for the full reason.
                            viewModel.resetTrackScanState()

                            val media = viewModel.createMedia(currentItem.url)
                            mediaPlayer.media = media
                            media.release()

                            // Re-apply aspect ratio/video-size preference (including any
                            // per-series override) to this fresh Media session — same reason
                            // as resetTrackScanState() above: the vout module is reconfigured
                            // whenever a new Media is assigned, so the previously-applied
                            // aspect ratio would otherwise silently fall back to VLC's default.
                            // Passing the cached window size lets FILL mode's cover-zoom
                            // compute correctly right away if the track parses fast enough;
                            // otherwise the Vout event's refinement pass covers it.
                            viewModel.playerConfig?.let { cfg ->
                                val (windowWidthPx, windowHeightPx) = viewModel.getLastWindowSize()
                                com.wizardskull.library.player.config.Config.applyAspectRatio(
                                    mediaPlayer,
                                    cfg.preferenceVideoSize.value,
                                    windowWidthPx,
                                    windowHeightPx
                                )
                            }

                            mediaPlayer.play()
                            viewModel.setIsPlaying(true)
                            viewModel.onBufferingChanged(true) // Show buffering while it connects
                            AppLogger.debug("HandleResumePlayback", "▶️ Media reinitialized and playback started")
                        }
                    }

                    if (awaitBuffer) {
                        val maxWaitMs = (viewModel.playerConfig?.networkCachingMs ?: 11111).toLong() + 5000L
                        val waitStart = System.currentTimeMillis()
                        while (viewModel.isBuffering.value &&
                            !viewModel.isRecoveringFromFreeze() &&
                            (System.currentTimeMillis() - waitStart) < maxWaitMs
                        ) {
                            delay(200)
                        }

                        if (viewModel.isBuffering.value && !viewModel.isRecoveringFromFreeze()) {
                            AppLogger.warning(
                                "HandleResumePlayback",
                                "⚠️ Buffer wait timeout (${maxWaitMs}ms) after resume — clearing spinner (VLC likely resumed without re-emitting Buffering(100%))"
                            )
                            viewModel.onBufferingChanged(false)
                        }

                        AppLogger.debug("HandleResumePlayback", "▶️ Playback resumed (media was loaded, duration=${videoDuration}s)")
                    }
                } catch (e: Exception) {
                    AppLogger.error("HandleResumePlayback", "❌ Resume playback error: ${e.message}")
                }
            }
        }
    }
}

@Composable
fun HandleExitRequest(
    shouldExitApp: Boolean,
    currentTime: Long,
    onExit: (Long) -> Unit,
    onGetCurrentTime: (Long) -> Unit
) {
    LaunchedEffect(shouldExitApp) {
        if (shouldExitApp) {
            // Convert currentTime from seconds to milliseconds for consistency
            val currentTimeMs = currentTime * 1000L
            onGetCurrentTime(currentTimeMs)
            // Pass currentTime in seconds to onExit (as expected by PlayerActivity)
            onExit(currentTime)
            AppLogger.info("HandleExitRequest", "Exit requested at ${currentTime}s (${currentTimeMs}ms)")
        }
    }
}

@Composable
fun ReportCurrentPlaybackStatus(
    currentItem: VideoItem?,
    currentTime: Long,
    mediaPlayer: MediaPlayer?,
    onGetCurrentTime: (Long) -> Unit,
    onGetCurrentItem: (VideoItem?) -> Unit,
    intervalMillis: Long = 120_000L // 2 minutes = 120,000 ms
) {
    // SIMPLIFIED: Only use periodic reporting.
    //
    // The VLC event listener approach (TimeChanged/PositionChanged) was causing
    // duplicate records because it fires on every frame (~30fps) and even with
    // debouncing, it triggered onGetCurrentTime too frequently during seeks.
    //
    // The periodic report every 2 minutes is the correct approach:
    // - Predictable frequency (no race conditions)
    // - Works identically for normal playback and seeks
    // - Matches the original design intent (playbackProgress = 120_000L)
    //
    // Seek progress is NOT lost because:
    // - saveProgressOnExit captures the final position when the user leaves
    // - The periodic report captures intermediate positions every 2 minutes
    DisposableEffect(mediaPlayer, currentItem) {
        var reportJob: Job? = null

        reportJob = CoroutineScope(Dispatchers.Main).launch {
            while (true) {
                delay(intervalMillis)

                try {
                    // Get time from MediaPlayer (in milliseconds) or fallback to ViewModel currentTime (in seconds)
                    val realTimeMs = mediaPlayer?.time ?: (currentTime * 1000L)
                    if (realTimeMs > 0) {
                        onGetCurrentTime(realTimeMs)
                        onGetCurrentItem(currentItem)
                        AppLogger.debug("ReportPlayback", "📊 Periodic report: ${realTimeMs / 1000}s | Item: ${currentItem?.title}")
                    }
                } catch (e: Exception) {
                    AppLogger.error("ReportPlayback", "Error in periodic report: ${e.message}")
                }
            }
        }

        onDispose {
            reportJob?.cancel()
            AppLogger.debug("ReportPlayback", "Periodic reporter stopped")
        }
    }
}


@Composable
fun HandleInitialFocus(
    showControls: Boolean,
    playFocusRequester: FocusRequester
) {
    LaunchedEffect(showControls) {
        if (showControls) {
            delay(200)
            // The controls can be asked for while they are not drawn (floating window, casting):
            // Compose before 1.8 throws then
            runCatching { playFocusRequester.requestFocus() }
        }
    }
}

/**
 * Handles app lifecycle events for background/foreground transitions
 * Automatically saves and restores playback position
 *
 * @param isCasting When true, ON_PAUSE does NOT pause the MediaPlayer. This is critical
 *   for cast sessions where the MediaPlayer drives the remote device (VLC-renderer) or
 *   where keeping the process alive is all that matters (LocalServer). Pausing the player
 *   while casting would halt the TV stream the moment the user locks their phone.
 * @param exitOnBackground PlayerConfig.exitOnBackground: on ON_STOP, exit through
 *   [onBackgroundExit] with the position in seconds instead of waiting to resume. Called
 *   right from the lifecycle event, not through a recomposition: with the screen off there
 *   are no frames, and an effect would only run once the TV is back on.
 * @param keepPlayingWhenLeaving Asked at ON_PAUSE: true (the host's floating window is
 *   opening) keeps the video playing. The ON_RESUME that follows (back to full screen) leaves
 *   it alone, and an ON_STOP before that (the window was closed, or the screen turned off)
 *   exits through [onBackgroundExit], so the position is saved and the player closes.
 */
@Composable
fun HandleAppLifecycle(
    viewModel: VideoViewModel,
    isCasting: Boolean = false,
    exitOnBackground: Boolean = false,
    keepPlayingWhenLeaving: () -> Boolean = { false },
    onBackgroundExit: (Long) -> Unit = {}
) {
    // ✅ Get lifecycle in @Composable context (outside DisposableEffect)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentExitOnBackground by rememberUpdatedState(exitOnBackground && !isCasting)
    val currentOnBackgroundExit by rememberUpdatedState(onBackgroundExit)
    val currentKeepPlayingWhenLeaving by rememberUpdatedState(keepPlayingWhenLeaving)

    DisposableEffect(Unit) {
        val leaving = LeavingScreen(keepPlayingWhenLeaving = { currentKeepPlayingWhenLeaving() })
        // Create lifecycle observer
        val lifecycleObserver = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> when (leaving.onPause(isCasting)) {
                    LeavingScreen.Action.PAUSE -> {
                        AppLogger.debug("HandleAppLifecycle", "📱 App paused - saving position")
                        viewModel.onAppGoesToBackground()
                    }
                    LeavingScreen.Action.KEEP_PLAYING ->
                        AppLogger.debug("HandleAppLifecycle", "🪟 Floating window — NOT pausing player")
                    else ->
                        AppLogger.debug("HandleAppLifecycle", "📺 App paused while casting — NOT pausing player")
                }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> when (leaving.onResume(isCasting)) {
                    LeavingScreen.Action.RESTORE -> {
                        AppLogger.debug("HandleAppLifecycle", "📱 App resumed - restoring position")
                        viewModel.onAppComesToForeground()
                    }
                    // Back from the floating window (it never stopped) or casting: nothing to restore
                    else -> Unit
                }
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    val action = leaving.onStop(isCasting)
                    if (action == LeavingScreen.Action.EXIT) {
                        // The floating window was closed (or the screen turned off): the player
                        // closes with its position saved, like the back arrow
                        viewModel.onAppGoesToBackground()
                        val positionSeconds = viewModel.getLastSavedPosition()
                        AppLogger.info("HandleAppLifecycle", "🪟 Floating window closed — exiting at ${positionSeconds}s")
                        currentOnBackgroundExit(positionSeconds)
                        return@LifecycleEventObserver
                    }
                    if (action == LeavingScreen.Action.SAVE_POSITION) {
                        AppLogger.debug("HandleAppLifecycle", "📱 App stopped - ensuring position saved")
                        viewModel.saveCurrentPosition()
                    }
                    if (currentExitOnBackground) {
                        val positionSeconds = viewModel.getLastSavedPosition()
                        AppLogger.info("HandleAppLifecycle", "🚪 Player hidden — exiting at ${positionSeconds}s")
                        currentOnBackgroundExit(positionSeconds)
                    }
                }
                else -> { /* Other events not needed */ }
            }
        }
        
        // Add observer to lifecycle
        lifecycle.addObserver(lifecycleObserver)
        
        onDispose {
            lifecycle.removeObserver(lifecycleObserver)
            AppLogger.debug("HandleAppLifecycle", "🗑️ Lifecycle observer removed")
        }
    }
}
