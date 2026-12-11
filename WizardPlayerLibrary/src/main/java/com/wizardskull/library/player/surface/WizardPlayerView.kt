package com.wizardskull.library.player.surface

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import org.videolan.libvlc.MediaPlayer
import java.util.concurrent.ExecutorService
import com.wizardskull.library.player.config.PlayerConfig
import com.wizardskull.library.player.utils.AppLogger

/** scheme://host:port of a stream URL, for logs — never its path (it holds the credentials). */
private fun hostOnly(url: String): String = runCatching {
    val uri = java.net.URI(url)
    "${uri.scheme}://${uri.host}" + if (uri.port != -1) ":${uri.port}" else ""
}.getOrDefault("<url>")

@Composable
fun WizardPlayerView(
    modifier: Modifier = Modifier,
    config: PlayerConfig,
    mediaPlayer: MediaPlayer,
    videoUrl: String,
    executor: ExecutorService,
    videoViewModel: com.wizardskull.library.viewmodel.VideoViewModel, // Add VideoViewModel parameter
    onTracksLoaded: (List<Pair<Int, String>>) -> Unit,
    onSubtitleLoaded: (List<Pair<Int, String>>) -> Unit,
    onPlaybackStateChanged: (Boolean) -> Unit,
    onEndReached: () -> Unit,
    onBufferingChanged: (Boolean) -> Unit,
    onDurationChanged: (Long) -> Unit,
    onStart: () -> Unit,
    onAspectRatioChanged: ((String) -> Unit)? = null,
    onAudioChanged: ((String) -> Unit)? = null,
    onSubtitleChanged: ((String) -> Unit)? = null,
    // Resume position: > 0 opens the stream there directly (one load, no seek after start)
    startAtSeconds: Long = 0L,
) {
    var surfaceHolder by remember { mutableStateOf<SurfaceHolder?>(null) }
    var surfaceViewRef by remember { mutableStateOf<SurfaceView?>(null) }

    // The Compose root View — used to force a layout traversal below (see watchdog).
    val composeView = LocalView.current

    // Configure VideoViewModel with PlayerConfig when URL changes.
    // IMPORTANT: Preserve user-updated language/subtitle preferences.
    // When the user manually changes audio/subtitle during playback, the ViewModel's
    // playerConfig is updated in-place. Re-assigning the composable's config here
    // would overwrite those changes because the composable config is immutable
    // (computed once at PlayerActivity start). We only assign if playerConfig is null
    // (first load), otherwise merge non-language fields.
    LaunchedEffect(videoUrl) {
        val existing = videoViewModel.playerConfig
        if (existing == null) {
            // First initialization — use the full config from the composable
            videoViewModel.playerConfig = config
        } else {
            // Subsequent episodes — preserve user's language/subtitle/video-size choices,
            // update everything else. preferenceVideoSize preservation mirrors the existing
            // preferenceLanguage/preferenceSubtitle pattern so a manual aspect ratio change
            // made mid-episode carries over to the next auto-played episode in the session.
            videoViewModel.playerConfig = config.copy(
                preferenceLanguage = existing.preferenceLanguage,
                preferenceSubtitle = existing.preferenceSubtitle,
                preferenceVideoSize = existing.preferenceVideoSize
            )
        }
        videoViewModel.prepareVideoUrl(videoUrl)
    }

    // Observe tracks from VideoViewModel and forward to callbacks
    LaunchedEffect(videoViewModel.audioTracks.collectAsState().value) {
        onTracksLoaded(videoViewModel.audioTracks.value)
    }

    LaunchedEffect(videoViewModel.subtitleTracks.collectAsState().value) {
        onSubtitleLoaded(videoViewModel.subtitleTracks.value)
    }

    // ───────────────────────────────────────────────────────────────
    // 🐕 Watchdog: recover from a stalled Android layout traversal.
    // ───────────────────────────────────────────────────────────────
    // Root cause: when the episode changes automatically (EndReached → currentIndex++),
    // the SurfaceView recreation triggered by key(videoUrl + mediaPlayer.hashCode()) in
    // WizardVideoPlayer is NOT the result of a user input event. Android's ViewRootImpl
    // may not schedule the next traversal needed to actually attach the new surface and
    // fire surfaceCreated() — leaving the screen black until any remote key press forces
    // a traversal (key/touch events always call scheduleTraversals()).
    //
    // The nudge in the AndroidView factory above (requestLayout + invalidate) already
    // covers the common case. This watchdog is a short-lived safety net: if the surface
    // still hasn't attached a few hundred ms later, we nudge again a few times before
    // falling back to the existing 10s "clear loading state" timeout in
    // HandleMediaPlayerReinit (HandlerEffects.kt), which remains unchanged.
    LaunchedEffect(videoUrl, mediaPlayer) {
        if (videoUrl.isBlank()) return@LaunchedEffect

        repeat(4) { attempt ->
            delay(300)
            if (surfaceHolder != null) {
                // Surface already attached — nothing to recover from.
                return@LaunchedEffect
            }
            AppLogger.warning(
                "WizardPlayerView",
                "🐕 Watchdog: surface not attached yet after ${(attempt + 1) * 300}ms — re-nudging layout traversal"
            )
            surfaceViewRef?.requestLayout()
            composeView.invalidate()
        }

        if (surfaceHolder == null) {
            AppLogger.warning(
                "WizardPlayerView",
                "🐕 Watchdog: surface still not attached after retries — relying on HandleMediaPlayerReinit's 10s timeout"
            )
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            val surfaceView = SurfaceView(context)
            surfaceViewRef = surfaceView

            // Proactively nudge Android to run a layout pass on this new SurfaceView.
            // Without this, when the SurfaceView is created as a result of a state
            // change that did NOT originate from a user input event (e.g. auto-advance
            // to the next episode after EndReached), ViewRootImpl may not schedule the
            // next traversal needed to actually attach the surface and fire
            // surfaceCreated(). See the watchdog LaunchedEffect below for the retry net.
            surfaceView.requestLayout()
            composeView.invalidate()

            surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    surfaceHolder = holder
                }

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                    // The floating window: VLC draws at the window's size (VideoViewModel)
                    videoViewModel.onVideoAreaChanged(width, height)
                }
                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    surfaceHolder = null
                    // On the VLC thread: VLC's stop can hang, and here it froze the app when
                    // leaving the player while it loaded (see VideoViewModel.onVlcThread).
                    // VLC already let go of this surface: its own callback detaches it.
                    videoViewModel.stopOnVlcThread(mediaPlayer)
                }
            })

            surfaceView
        },
        onRelease = {
            videoViewModel.stopOnVlcThread(mediaPlayer, unhook = true)
        }
    )

    // The surface of THIS composition, the value the effect below is keyed on (2026-10-27).
    // Reading the state inside the effect let the one launched before surfaceCreated (key null)
    // see the surface too once it ran, so both it and the one keyed on the surface started
    // playback: the stream was opened twice, the first open thrown away.
    val readySurface = surfaceHolder
    LaunchedEffect(readySurface, videoUrl, mediaPlayer) {
        if (readySurface == null || surfaceViewRef == null || videoUrl.isBlank()) {
            AppLogger.debug("WizardPlayerView", "⏸️ Skipping playback - surface or URL not ready")
            return@LaunchedEffect
        }

        // Host only: stream URLs carry the user's credentials in their path
        // (/movie/{user}/{password}/{id}) and AppLogger also writes in release builds.
        AppLogger.debug("WizardPlayerView", "🎬 Starting playback for: ${hostOnly(videoUrl)}/…")

        executor.execute {
            try {
                // Use centralized VOut configuration from VideoViewModel
                videoViewModel.configureVOut(surfaceViewRef!!, onAspectRatioChanged)

                // Use centralized media creation from VideoViewModel
                val media = videoViewModel.createMedia(videoUrl, startAtSeconds)
                mediaPlayer.media = media
                media.release()
                
                // The listener goes BEFORE play() (2026-11-07): set after it, the first events of the
                // new Media (Opening, ESAdded, Vout…) could arrive with nobody listening yet.
                // Use centralized event handling from VideoViewModel
                mediaPlayer.setEventListener { event ->
                    // Forward all events to VideoViewModel for centralized handling
                    videoViewModel.handleMediaPlayerEvent(
                        event = event,
                        executor = executor,
                        onStart = onStart,
                        onEndReached = onEndReached,
                        onAudioChanged = onAudioChanged,
                        onSubtitleChanged = onSubtitleChanged
                    )
                    
                    // Also handle local callbacks for backward compatibility
                    try {
                        when (event.type) {
                            MediaPlayer.Event.Playing -> onPlaybackStateChanged(true)
                            MediaPlayer.Event.EndReached -> onPlaybackStateChanged(false)
                            MediaPlayer.Event.Paused,
                            MediaPlayer.Event.Stopped -> {
                                // Same guard as VideoViewModel.handleMediaPlayerEvent: ignore
                                // stale Stopped/Paused events that arrive late from the OLD
                                // media session while performStreamRecovery is actively
                                // reconnecting on the same MediaPlayer instance. Without this,
                                // this second, duplicate callback path (kept for backward
                                // compatibility) would re-introduce the exact same "plays a
                                // few seconds then auto-pauses" bug the primary guard fixes.
                                if (!videoViewModel.isRecoveringFromFreeze()) {
                                    onPlaybackStateChanged(false)
                                }
                            }
                            MediaPlayer.Event.Buffering -> onBufferingChanged(event.buffering != 100f)
                            MediaPlayer.Event.LengthChanged -> onDurationChanged(event.lengthChanged)
                            MediaPlayer.Event.EncounteredError -> {
                                AppLogger.error("WizardPlayerView", "❌ Playback error - clearing loading state")
                                onBufferingChanged(false)
                                // Clear loading state on error
                                videoViewModel.setLoadingNextEpisode(false)
                            }
                        }
                    } catch (e: Exception) {
                        AppLogger.error("WizardPlayerView", "❌ Error in local event handling: ${e.message}")
                    }
                }

                // CRITICAL FIX: Ensure autoPlay is respected
                if (config.autoPlay) {
                    AppLogger.debug("WizardPlayerView", "▶️ AutoPlay enabled - starting playback")
                    mediaPlayer.play()
                } else {
                    AppLogger.debug("WizardPlayerView", "⏸️ AutoPlay disabled - waiting for user action")
                }
            } catch (e: Exception) {
                AppLogger.error("WizardPlayerView", "❌ Error initializing VLC player: ${e.message}")
                // Clear loading state on initialization error
                videoViewModel.setLoadingNextEpisode(false)
            }
        }
    }
}
