package com.wizardskull.example.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wizardskull.example.DemoState
import com.wizardskull.example.R
import com.wizardskull.example.home.WizardButton
import com.wizardskull.example.ui.theme.MistGreen
import com.wizardskull.example.ui.theme.NecroGreen
import com.wizardskull.example.ui.theme.SpiritWhite
import com.wizardskull.example.ui.theme.VoidBlack
import com.wizardskull.library.player.WizardVideoPlayer
import com.wizardskull.library.player.config.PlayerConfig
import com.wizardskull.library.player.config.PlayerLabels
import com.wizardskull.library.player.config.VideoItem

/**
 * Wizard Player with every callback connected: each one leaves a line in the Events section, so
 * you can see when it fires and with what.
 */
@Composable
fun DemoPlayer(config: PlayerConfig, state: DemoState, floatingWindow: FloatingWindow) {
    var currentVideo by remember { mutableStateOf<VideoItem?>(null) }
    var currentDuration by remember { mutableStateOf<Long?>(null) }
    var isCasting by remember { mutableStateOf(false) }

    WizardVideoPlayer(
        config = config,
        labels = demoLabels(),
        onGetCurrentItem = { video ->
            if (video?.episodeNumber != currentVideo?.episodeNumber) currentDuration = null
            currentVideo = video
            state.log("onGetCurrentItem", video?.title)
        },
        onDurationKnown = { _, seconds ->
            currentDuration = seconds
            state.log("onDurationKnown", "$seconds s")
        },
        onGetCurrentTime = { milliseconds -> state.log("onGetCurrentTime", "$milliseconds ms") },
        onAudioChanged = { state.log("onAudioChanged", it) },
        onSubtitleChanged = { state.log("onSubtitleChanged", it) },
        onAspectRatioChanged = { state.log("onAspectRatioChanged", it) },
        onUserSelectedAspectRatio = { state.log("onUserSelectedAspectRatio", it) },
        onMediaPlayerReady = { _, _ -> state.log("onMediaPlayerReady") },
        onNonFatalError = { error, details -> state.log("onNonFatalError", "${error.message} $details") },
        onPlaybackRecovered = { source -> state.log("onPlaybackRecovered", source) },
        // The address may carry a password: never write it anywhere
        onPlaybackStartTimeout = { _, details -> state.log("onPlaybackStartTimeout", details) },
        onExit = { seconds ->
            state.log("onExit", "$seconds s")
            state.onPlayerClosed(currentVideo, seconds, currentDuration)
        },
        // Cast: the library draws the button and steps aside; sending the video is up to the app
        showCastButton = state.hasCastButton,
        isCasting = isCasting,
        onCastButtonClick = {
            state.log("onCastButtonClick")
            isCasting = true
        },
        castOverlayContent = {
            PretendCast(
                title = currentVideo?.title.orEmpty(),
                onStop = { isCasting = false }
            )
        },
        // Picture-in-picture: the library hides its controls; the window is the app's
        showPictureInPictureButton = floatingWindow.isEnabled,
        onPictureInPictureClick = floatingWindow::open,
        isInPictureInPicture = floatingWindow.isOpen,
        keepPlayingWhenLeaving = floatingWindow::keepsPlaying,
        onPlayerRemoteReady = floatingWindow::attach
    )
}

/** What covers the player while the video is on another screen. Here, only for show. */
@Composable
private fun PretendCast(title: String, onStop: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VoidBlack),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Cast, contentDescription = null, tint = NecroGreen, modifier = Modifier.size(48.dp))
        Text(text = title, style = MaterialTheme.typography.headlineSmall, color = SpiritWhite)
        Text(text = stringResource(R.string.cast_pretend), style = MaterialTheme.typography.bodyMedium, color = MistGreen)
        WizardButton(label = stringResource(R.string.cast_stop), onClick = onStop, isPrimary = true)
    }
}

/** Every text of the player, in the phone's language. */
@Composable
private fun demoLabels() = PlayerLabels(
    audioLabel = stringResource(R.string.player_audio),
    subtitleLabel = stringResource(R.string.player_subtitles),
    audioSubtitlesLabel = stringResource(R.string.player_audio_subtitles),
    audioSectionLabel = stringResource(R.string.player_audio),
    subtitlesSectionLabel = stringResource(R.string.player_subtitles),
    subtitlesOffLabel = stringResource(R.string.player_subtitles_off),
    pictureLabel = stringResource(R.string.player_picture),
    nextEpisodeLabel = stringResource(R.string.player_next),
    playLabel = stringResource(R.string.play),
    pauseLabel = stringResource(R.string.player_pause),
    rewindLabel = stringResource(R.string.player_rewind),
    forwardLabel = stringResource(R.string.player_forward),
    castLabel = stringResource(R.string.player_cast),
    pictureInPictureLabel = stringResource(R.string.floating_window),
    exitPrompt = stringResource(R.string.player_exit_prompt),
    errorConnectionMessage = stringResource(R.string.player_no_connection),
    resumingFromLabel = stringResource(R.string.player_resuming_from),
    startOverLabel = stringResource(R.string.player_start_over),
    closeLabel = stringResource(R.string.player_close),
    backLabel = stringResource(R.string.player_back),
    hintKeyBack = stringResource(R.string.player_key_back),
    hintSelect = stringResource(R.string.player_hint_select),
    hintApply = stringResource(R.string.player_hint_apply),
    hintChangeColumn = stringResource(R.string.player_hint_change_column),
    hintClose = stringResource(R.string.player_hint_close),
    videoSizeAutofitLabel = stringResource(R.string.player_size_autofit),
    videoSizeFillLabel = stringResource(R.string.player_size_fill),
    videoSizeCinematicLabel = stringResource(R.string.player_size_cinematic),
    videoSize16x9Label = stringResource(R.string.player_size_16_9),
    videoSize4x3Label = stringResource(R.string.player_size_4_3),
    videoSizeUltrawideLabel = stringResource(R.string.player_size_ultrawide),
    videoSizeAutofitDescription = stringResource(R.string.player_size_autofit_desc),
    videoSizeFillDescription = stringResource(R.string.player_size_fill_desc),
    videoSizeCinematicDescription = stringResource(R.string.player_size_cinematic_desc),
    videoSize16x9Description = stringResource(R.string.player_size_16_9_desc),
    videoSize4x3Description = stringResource(R.string.player_size_4_3_desc),
    videoSizeUltrawideDescription = stringResource(R.string.player_size_ultrawide_desc)
)
