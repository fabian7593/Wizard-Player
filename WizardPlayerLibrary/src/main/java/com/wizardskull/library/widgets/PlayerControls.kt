package com.wizardskull.library.widgets

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wizardskull.library.player.config.PlayerConfig
import kotlinx.coroutines.delay

/**
 * Colors and sizes of the player overlay (controls, panels, resume prompt).
 *
 * The overlay sits on top of video, so the focus is WHITE (the app's catalog blue is too
 * dark to read over a dark scene) — the same pattern every big streaming app uses.
 * Focus and "this one is active" are told apart by fill vs. an accent check, never by a
 * border hue alone.
 */
@Immutable
data class PlayerUiColors(
    val accent: Color,
    val content: Color = Color.White.copy(alpha = 0.92f),
    val contentDim: Color = Color.White.copy(alpha = 0.66f),
    val focusContainer: Color = Color.White,
    val onFocus: Color = Color(0xFF0B0F14),
    val panel: Color = Color(0xF2141B24),
    val panelDivider: Color = Color.White.copy(alpha = 0.08f),
    val track: Color = Color.White.copy(alpha = 0.30f)
) {
    companion object {
        /**
         * The overlay's colors for [config]: the host's accent (its brand: the played part of
         * the progress bar, the check of the active option, the ring of the resume prompt's
         * button) and its panel color. The rest (the white focus, text, track) never changes.
         */
        fun of(config: PlayerConfig) = PlayerUiColors(
            accent = Color(config.accentColor),
            panel = Color(config.panelColor)
        )
    }
}

/** Sizes that change between a TV (D-pad, seen from the couch) and a touch screen. */
@Immutable
data class PlayerUiDimens(
    val edgePadding: Dp,
    val buttonHeight: Dp,
    val buttonIconSize: Dp,
    val buttonLabelSize: TextUnit,
    val buttonGap: Dp,
    val titleSize: TextUnit,
    val subtitleSize: TextUnit,
    val timeSize: TextUnit,
    val topScrimHeight: Dp,
    val bottomScrimHeight: Dp
) {
    companion object {
        fun of(isTv: Boolean) = if (isTv) {
            PlayerUiDimens(
                edgePadding = 48.dp, buttonHeight = 44.dp, buttonIconSize = 22.dp, buttonLabelSize = 15.sp,
                buttonGap = 12.dp, titleSize = 26.sp, subtitleSize = 15.sp, timeSize = 14.sp,
                topScrimHeight = 170.dp, bottomScrimHeight = 230.dp
            )
        } else {
            PlayerUiDimens(
                edgePadding = 24.dp, buttonHeight = 40.dp, buttonIconSize = 20.dp, buttonLabelSize = 14.sp,
                buttonGap = 8.dp, titleSize = 18.sp, subtitleSize = 13.sp, timeSize = 13.sp,
                topScrimHeight = 120.dp, bottomScrimHeight = 170.dp
            )
        }
    }
}

/**
 * A control of the player overlay: an icon, optionally with a text label next to it.
 *
 * TV: focused = white pill with dark icon and text, slightly scaled up. Touch: no focus
 * look. A disabled button keeps its focusability (so the D-pad never lands on nothing
 * while the stream is still loading) but is dimmed and ignores clicks.
 *
 * @param size [PlayerButtonSize.Regular] for the rows; the touch center controls use
 *  [PlayerButtonSize.Seek] (±10 s) and [PlayerButtonSize.Primary] (play/pause), which sit
 *  on a translucent dark circle so they read over a bright scene.
 */
@Composable
fun PlayerControlButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    isTv: Boolean,
    colors: PlayerUiColors,
    dimens: PlayerUiDimens,
    modifier: Modifier = Modifier,
    label: String? = null,
    enabled: Boolean = true,
    size: PlayerButtonSize = PlayerButtonSize.Regular,
    focusRequester: FocusRequester? = null,
    onFocusChanged: (Boolean) -> Unit = {}
) {
    var isFocused by remember { mutableStateOf(false) }
    val showFocus = isFocused && isTv
    val scale by animateFloatAsState(if (showFocus) 1.08f else 1f, tween(120), label = "playerButtonScale")

    val height = when (size) {
        PlayerButtonSize.Regular -> dimens.buttonHeight
        PlayerButtonSize.Seek -> 56.dp
        PlayerButtonSize.Primary -> 72.dp
    }
    val iconSize = when (size) {
        PlayerButtonSize.Regular -> dimens.buttonIconSize
        PlayerButtonSize.Seek -> 32.dp
        PlayerButtonSize.Primary -> 44.dp
    }
    val content = when {
        showFocus -> colors.onFocus
        enabled -> colors.content
        else -> colors.content.copy(alpha = 0.4f)
    }
    val container = when {
        showFocus -> colors.focusContainer
        size != PlayerButtonSize.Regular -> Color.Black.copy(alpha = 0.35f)
        else -> Color.Transparent
    }

    Surface(
        onClick = { if (enabled) onClick() },
        modifier = modifier
            .height(height)
            .then(if (label == null) Modifier.width(height) else Modifier)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged {
                isFocused = it.isFocused
                onFocusChanged(it.isFocused)
            }
            .semantics { this.contentDescription = contentDescription },
        shape = CircleShape,
        color = container,
        contentColor = content,
        shadowElevation = if (showFocus) 6.dp else 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = if (label == null) 0.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(iconSize))
            if (label != null) {
                Text(
                    text = label,
                    color = content,
                    fontSize = dimens.buttonLabelSize,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Sizes of [PlayerControlButton]. */
enum class PlayerButtonSize { Regular, Seek, Primary }

/**
 * Dark gradients behind the top and bottom controls, so the title and the time stay
 * readable over a bright scene without darkening the whole picture.
 */
@Composable
fun BoxScope.PlayerScrims(dimens: PlayerUiDimens) {
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .height(dimens.topScrimHeight)
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)))
    )
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(dimens.bottomScrimHeight)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
    )
}

/**
 * "Resuming from 04:14 · [Start over]" — replaces the old blocking "continue watching?"
 * dialog: playback has already jumped to the saved position, and this offers the way
 * back to the beginning for [durationMs] of actual playback ([isCountdownRunning] pauses
 * the countdown, e.g. while the video loads); then [onDismiss] runs (also on Back).
 *
 * TV: the button takes the focus as soon as the prompt appears, so a single OK starts
 * over. It is shown while the controls are hidden (the caller hides them), so it never
 * overlaps them.
 */
@Composable
fun ResumePrompt(
    message: String,
    actionLabel: String,
    isTv: Boolean,
    colors: PlayerUiColors,
    dimens: PlayerUiDimens,
    onStartOver: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    durationMs: Int = 7_000,
    isCountdownRunning: Boolean = true
) {
    val focusRequester = remember { FocusRequester() }
    val remaining = remember { Animatable(1f) }
    var isActionFocused by remember { mutableStateOf(false) }
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    // OK pressed on this button: the click only counts when its key went down here. The
    // button takes the focus right away, and the release of the OK that opened the video
    // (held a little longer) used to land on it and restart from 0 (01:39 → 00:11).
    var okWentDownHere by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (isTv) {
            for (attempt in 0 until 5) {
                delay(80)
                if (runCatching { focusRequester.requestFocus() }.isSuccess) break
            }
        }
    }
    // Paused (keeps its progress) while isCountdownRunning is false
    LaunchedEffect(isCountdownRunning) {
        if (!isCountdownRunning) return@LaunchedEffect
        val remainingMs = (remaining.value * durationMs).toInt()
        remaining.animateTo(0f, tween(remainingMs, easing = LinearEasing))
        latestOnDismiss()
    }

    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(colors.panel)
            .padding(start = 20.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(text = message, color = colors.content, fontSize = dimens.buttonLabelSize, maxLines = 1)
        Box(
            Modifier
                .width(48.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(colors.track)
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(remaining.value)
                    .background(colors.content)
            )
        }
        Surface(
            onClick = onStartOver,
            modifier = Modifier
                .height(dimens.buttonHeight)
                .focusRequester(focusRequester)
                .onFocusChanged { isActionFocused = it.isFocused }
                // Back closes the prompt and keeps watching. Consumed (down and up) so it
                // does not also reach the player, where Back starts the exit.
                .onPreviewKeyEvent { event ->
                    val isOk = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                    when {
                        isOk && event.type == KeyEventType.KeyDown -> { okWentDownHere = true; false }
                        // A release without its press is a leftover from the previous screen
                        isOk && event.type == KeyEventType.KeyUp -> {
                            val stray = !okWentDownHere
                            okWentDownHere = false
                            stray
                        }
                        event.key != Key.Back -> false
                        else -> {
                            if (event.type == KeyEventType.KeyDown) onDismiss()
                            true
                        }
                    }
                },
            shape = CircleShape,
            color = colors.focusContainer,
            contentColor = colors.onFocus,
            // TV: an accent ring shows it holds the focus (OK = start over)
            border = if (isTv && isActionFocused) BorderStroke(3.dp, colors.accent) else null
        ) {
            Box(Modifier.padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                Text(text = actionLabel, fontSize = dimens.buttonLabelSize, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}
