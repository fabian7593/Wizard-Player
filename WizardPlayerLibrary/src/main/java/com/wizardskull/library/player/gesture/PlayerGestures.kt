package com.wizardskull.library.player.gesture

import android.content.Context
import android.content.pm.PackageManager
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import com.wizardskull.library.player.utils.AppLogger
import com.wizardskull.library.utils.GeneralUtils.isTelevision
import com.wizardskull.library.viewmodel.VideoViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.videolan.libvlc.MediaPlayer

/**
 * Returns true when the device is a TV that relies on D-pad/focus only (no touchscreen).
 *
 * On such devices we keep the legacy behaviour: tap = toggle play/pause when controls are visible.
 * On TVs that DO have a touchscreen (rare hybrid devices) we fall through to the touch behaviour
 * so the user gets the same mobile/tablet experience.
 */
private fun Context.isFocusOnlyTv(): Boolean {
    if (!isTelevision()) return false
    val hasTouch = packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    return !hasTouch
}

/**
 * Attaches gesture handling to the main player container.
 *
 * Behaviour summary:
 *   - **TV without touchscreen** (D-pad only): tap toggles play/pause when controls are visible
 *     (legacy behaviour preserved). Double-tap is ignored — focus-driven seek is via the slider.
 *   - **Touch devices** (mobile, tablet, TV with touchscreen):
 *       - Single tap → only shows the controls (no play/pause).
 *       - Double tap right half  → invokes [onSeekTap] with isForward = true.
 *       - Double tap left half   → invokes [onSeekTap] with isForward = false.
 *
 * Accumulation, debounce and the actual VLC seek live in the caller (WizardVideoPlayer) because
 * they need composable state and a coroutine scope.
 *
 * @param mediaPlayer   Restored for backward compatibility — used by the focus-only TV branch
 *                      to toggle playback. Touch branch ignores it.
 * @param onSeekTap     Called on every double-tap with [isForward] = true (right) / false (left).
 *                      Has a no-op default so existing call sites do not need to change.
 */
fun Modifier.handlePlayerGestures(
    isPlaying: Boolean,
    videoUrl: String,
    showControls: Boolean,
    viewModel: VideoViewModel,
    isPlayButtonEnabled: Boolean,
    mediaPlayer: MediaPlayer? = null,
    onSeekTap: (isForward: Boolean) -> Unit = {},
    /** False while casting: Play never reopens the stream then (see VideoViewModel.resumePlayback). */
    allowReopen: Boolean = true
): Modifier = this
    .composed {
        val context = LocalContext.current
        val isFocusOnlyTv = context.isFocusOnlyTv()

        Modifier.pointerInput(isPlaying, isFocusOnlyTv) {
            // Container width is captured here so we can split the screen into left/right halves.
            val containerWidth = size.width

            if (isFocusOnlyTv) {
                // ── Focus-only TV: legacy tap-toggles-play behaviour ────────────────────────
                detectTapGestures(
                    onTap = {
                        viewModel.toggleControls(true)
                        viewModel.setUserInteracting(true)
                        viewModel.startUserInteractionTimeout()

                        if (!isPlayButtonEnabled) return@detectTapGestures

                        if (showControls && videoUrl.isNotEmpty() && mediaPlayer != null) {
                            CoroutineScope(Dispatchers.IO).launch {
                                try {
                                    // Through the view model: it reopens the stream after a
                                    // long pause (see VideoViewModel.resumePlayback)
                                    if (isPlaying) viewModel.pausePlayback() else viewModel.resumePlayback(allowReopen)
                                } catch (e: Exception) {
                                    AppLogger.error(
                                        "PlayerGestures",
                                        "❌ Error toggling play/pause: ${e.message}"
                                    )
                                }
                            }
                        }
                    }
                )
            } else {
                // ── Touch devices: tap shows controls only, double-tap seeks ────────────────
                detectTapGestures(
                    onTap = {
                        // Single tap is purely for revealing the controls; play/pause is handled
                        // exclusively by the on-screen play button. This avoids the double-tap
                        // gesture accidentally pausing/playing on the way to a seek.
                        viewModel.toggleControls(true)
                        viewModel.setUserInteracting(true)
                        viewModel.startUserInteractionTimeout()
                    },
                    onDoubleTap = { offset ->
                        val isForward = offset.x >= (containerWidth / 2f)

                        AppLogger.debug(
                            "PlayerGestures",
                            "⏩ Double-tap at x=${offset.x.toInt()} / width=$containerWidth → ${if (isForward) "forward" else "rewind"}"
                        )

                        viewModel.toggleControls(true)
                        viewModel.setUserInteracting(true)
                        viewModel.startUserInteractionTimeout()

                        onSeekTap(isForward)
                    }
                )
            }
        }
    }
    .onKeyEvent { keyEvent ->
        val isBack = keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BACK
        val isDown = keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN

        when {
            isDown && isBack -> {
                if (viewModel.showControls.value) {
                    viewModel.toggleControls(false)
                } else {
                    viewModel.requestExit()
                }
                true
            }

            isDown -> {
                viewModel.toggleControls(true)
                viewModel.setUserInteracting(true)
                viewModel.startUserInteractionTimeout()
                false
            }

            else -> false
        }
    }
    .focusable()


@Composable
fun HandleBackPressVisibleControls(viewModel: VideoViewModel) {
    BackHandler {
        if (viewModel.showControls.value) {
            viewModel.toggleControls(false)
        } else {
            viewModel.requestExit()
        }
    }
}
