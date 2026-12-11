package com.wizardskull.library.widgets

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.animation.core.animateDpAsState
import com.wizardskull.library.utils.GeneralUtils

/**
 * Custom video slider that supports keyboard, touch, and drag interactions.
 *
 * @param currentTime Current playback time in seconds.
 * @param videoLength Total video duration in seconds.
 * @param onSeekChanged Called continuously while user is changing the seek position.
 * @param onSeekFinished Called once when user finishes seeking.
 * @param focusColor Color of the thumb when focused or dragging (default: white).
 * @param inactiveColor Color of the track's background (default: gray).
 * @param activeColor Color of the filled track (default: theme's primary).
 * @param onFocusDown Triggered when user presses the DOWN key (useful for D-pad).
 * @param onUserInteracted Called when the user interacts, to keep UI controls visible.
 * @param isBuffering Whether the player is currently buffering. Shows a subtle pulsing
 *                    indicator just ahead of the current position on the track.
 * @param modifier Modifier to apply to the slider.
 */
@Composable
fun CustomVideoSlider(
    currentTime: Long,
    videoLength: Long,
    onSeekChanged: (Long) -> Unit,
    onSeekFinished: (Long) -> Unit,
    focusColor: Color? = null,
    inactiveColor: Color? = null,
    activeColor: Color? = null,
    onFocusDown: (() -> Unit)? = null,
    onUserInteracted: (() -> Unit)? = null,
    enabled: Boolean = true,
    isBuffering: Boolean = false,
    modifier: Modifier = Modifier
) {
    // ─────────────────────────────────────────────────────────────
    // ▶️ State & Initialization
    // ─────────────────────────────────────────────────────────────

    var sliderPosition by remember { mutableStateOf(currentTime.toFloat()) } // Seek position in seconds
    var isDragging by remember { mutableStateOf(false) }                     // Whether user is dragging
    val isFocused = remember { mutableStateOf(false) }                       // Whether component is focused
    val keyHoldStartTime = remember { mutableStateOf<Long?>(null) }         // Track how long key is held
    val focusRequester = remember { FocusRequester() }

    // ─────────────────────────────────────────────────────────────
    // 🎨 Visual Parameters
    // ─────────────────────────────────────────────────────────────

    val density = LocalDensity.current
    val finalFocusColor = focusColor ?: Color.White
    val finalInactiveColor = inactiveColor ?: Color.Gray
    val finalActiveColor = activeColor ?: Color.Cyan

    // Thin track at rest, thicker with the focus (TV) so it reads as "selected" from afar.
    // The thumb is always white: the accent-colored thumb got lost over dark scenes.
    val trackHeight by animateDpAsState(if (isFocused.value) 6.dp else 4.dp, tween(150), label = "trackHeight")
    val thumbRadius = 8.dp
    val thumbColor = finalFocusColor

    // Seek preview: while the user moves the position (D-pad or drag) a bubble above the
    // thumb shows the target time; it fades shortly after the last change.
    var previewTick by remember { mutableIntStateOf(0) }
    var showPreview by remember { mutableStateOf(false) }
    LaunchedEffect(previewTick) {
        if (previewTick == 0) return@LaunchedEffect
        showPreview = true
        kotlinx.coroutines.delay(1_500)
        showPreview = false
    }
    var sliderWidthPx by remember { mutableIntStateOf(0) }
    var bubbleSize by remember { mutableStateOf(IntSize.Zero) }

    // ─────────────────────────────────────────────────────────────
    // 🔁 Update sliderPosition when not seeking (Enhanced - Prevents conflicts)
    // ─────────────────────────────────────────────────────────────

    LaunchedEffect(currentTime) {
        // ✅ Only update slider position when user is NOT actively seeking
        if (!isDragging && !isFocused.value) {
            sliderPosition = currentTime.toFloat()
        }
    }

    // ─────────────────────────────────────────────────────────────
    // 📦 Main Container
    // ─────────────────────────────────────────────────────────────

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .height(thumbRadius * 2)
            .onSizeChanged { sliderWidthPx = it.width }
            .alpha(if (enabled) 1f else 0.4f)
            .focusRequester(focusRequester)

            // 🧠 Track focus state (for keyboard)
            .onFocusChanged { focusState ->
                isFocused.value = focusState.isFocused
                if (!focusState.isFocused) {
                    keyHoldStartTime.value = null
                }
            }

            // ⌨️ Handle D-pad key events (Left/Right/Down)
            .onKeyEvent { event ->
                if (!isFocused.value || !enabled) return@onKeyEvent false

                try {
                    onUserInteracted?.invoke()

                    when {
                        event.key == Key.DirectionRight && event.type == KeyEventType.KeyDown -> {
                            val now = System.currentTimeMillis()
                            val start = keyHoldStartTime.value ?: now
                            keyHoldStartTime.value = start

                            val held = now - start
                            val step = when {
                                held >= 7_000 -> 30L
                                held >= 5_000 -> 20L
                                else -> 15L
                            }

                            val newPosition = (sliderPosition + step).coerceAtMost(videoLength.toFloat())
                            sliderPosition = newPosition
                            previewTick++
                            
                            // ✅ Enhanced: Start seeking only once, then update
                            if (!isDragging) {
                                onSeekChanged(newPosition.toLong())
                            }
                            true
                        }

                        event.key == Key.DirectionLeft && event.type == KeyEventType.KeyDown -> {
                            val now = System.currentTimeMillis()
                            val start = keyHoldStartTime.value ?: now
                            keyHoldStartTime.value = start

                            val held = now - start
                            val step = when {
                                held >= 10_000 -> 30L
                                held >= 5_000 -> 20L
                                else -> 10L
                            }

                            val newPosition = (sliderPosition - step).coerceAtLeast(0f)
                            sliderPosition = newPosition
                            previewTick++
                            
                            // ✅ Enhanced: Start seeking only once, then update
                            if (!isDragging) {
                                onSeekChanged(newPosition.toLong())
                            }
                            true
                        }

                        // ✅ Enhanced: Finish seeking when key is released
                        (event.key == Key.DirectionRight || event.key == Key.DirectionLeft) && 
                        event.type == KeyEventType.KeyUp -> {
                            keyHoldStartTime.value = null
                            onSeekFinished(sliderPosition.toLong())
                            true
                        }

                        event.key == Key.DirectionDown && event.type == KeyEventType.KeyDown -> {
                            onFocusDown?.invoke()
                            true
                        }

                        else -> false
                    }
                } catch (e: Exception) {
                    println("⚠️ Error processing key event: ${e.message}")
                    false
                }
            }

            // 🖱 Handle taps to seek (Enhanced - Proper seek cycle)
            .pointerInput(videoLength) {
                if (!enabled) return@pointerInput

                detectTapGestures(onTap = { offset ->
                    try {
                        val width = size.width.toFloat()
                        val positionFraction = (offset.x / width).coerceIn(0f, 1f)
                        val newTime = (positionFraction * videoLength).toLong()

                        sliderPosition = newTime.toFloat()
                        
                        // ✅ Enhanced: Proper seek cycle for tap
                        onSeekChanged(newTime)
                        onSeekFinished(newTime)
                        onUserInteracted?.invoke()
                    } catch (e: Exception) {
                        println("⚠️ Error during tap seek: ${e.message}")
                    }
                })
            }

            // 🖱 Handle drag gestures to seek (Enhanced - Proper seek cycle)
            .pointerInput(videoLength) {
                if (!enabled) return@pointerInput

                detectDragGestures(
                    onDragStart = {
                        onUserInteracted?.invoke()
                        isDragging = true
                        // ✅ Enhanced: Start seeking when drag begins
                        onSeekChanged(sliderPosition.toLong())
                    },
                    onDragEnd = {
                        isDragging = false
                        try {
                            // ✅ Enhanced: Finish seeking when drag ends
                            onSeekFinished(sliderPosition.toLong())
                        } catch (e: Exception) {
                            println("⚠️ Error finishing drag: ${e.message}")
                        }
                    },
                    onDragCancel = {
                        isDragging = false
                        // ✅ Enhanced: Finish seeking even if drag is cancelled
                        try {
                            onSeekFinished(sliderPosition.toLong())
                        } catch (e: Exception) {
                            println("⚠️ Error finishing cancelled drag: ${e.message}")
                        }
                    },
                    onDrag = { change, dragAmount ->
                        try {
                            val width = size.width
                            val currentX = (sliderPosition / videoLength.toFloat()) * width
                            val newX = (currentX + dragAmount.x).coerceIn(0f, width.toFloat())
                            val newPos = ((newX / width) * videoLength).coerceIn(0f, videoLength.toFloat())

                            sliderPosition = newPos
                            previewTick++
                            // ✅ Enhanced: Only update during drag, don't finish
                            onSeekChanged(newPos.toLong())

                            onUserInteracted?.invoke()
                            change.consume()
                        } catch (e: Exception) {
                            println("⚠️ Error during drag seek: ${e.message}")
                        }
                    }
                )
            }

            .focusable()
    ) {

        val animatedThumbRadius by animateFloatAsState(
            targetValue = if (isFocused.value || isDragging) thumbRadius.value * 1.4f else thumbRadius.value,
            animationSpec = tween(durationMillis = 150),
            label = "Slider Focus Thumb Animation"
        )

        // ─────────────────────────────────────────────────────────
        // 🔄 Buffering pulse animation (subtle, only when buffering)
        // ─────────────────────────────────────────────────────────
        val bufferingTransition = rememberInfiniteTransition(label = "BufferingPulse")
        val bufferingAlpha by bufferingTransition.animateFloat(
            initialValue = 0.15f,
            targetValue = 0.45f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900),
                repeatMode = RepeatMode.Reverse
            ),
            label = "BufferingAlpha"
        )

        // ─────────────────────────────────────────────────────────
        // 🎨 Draw slider: background, progress, buffering hint, thumb
        // ─────────────────────────────────────────────────────────

        Canvas(modifier = Modifier.fillMaxSize()) {
            val canvasWidth = size.width
            val canvasHeight = size.height

            val thumbPx = with(density) { animatedThumbRadius.dp.toPx() }


            val trackY = canvasHeight / 2
            val progressFraction = sliderPosition / videoLength.toFloat()
            val thumbX = progressFraction * canvasWidth

            // Background line (inactive track)
            drawLine(
                color = finalInactiveColor,
                start = Offset(0f, trackY),
                end = Offset(canvasWidth, trackY),
                strokeWidth = with(density) { trackHeight.toPx() },
                cap = StrokeCap.Round // rounded ends on the track, the progress and the buffering hint
            )

            // Buffering hint: a pulsing segment just ahead of current position
            // Subtle visual cue that data is being loaded (only when controls visible)
            if (isBuffering && videoLength > 0) {
                // Show a small segment (~5% of total width) ahead of the thumb
                val bufferHintWidth = canvasWidth * 0.05f
                val bufferHintStart = thumbX
                val bufferHintEnd = (thumbX + bufferHintWidth).coerceAtMost(canvasWidth)
                drawLine(
                    color = finalActiveColor.copy(alpha = bufferingAlpha),
                    start = Offset(bufferHintStart, trackY),
                    end = Offset(bufferHintEnd, trackY),
                    strokeWidth = with(density) { trackHeight.toPx() },
                cap = StrokeCap.Round // rounded ends on the track, the progress and the buffering hint
                )
            }

            // Foreground line (active progress)
            drawLine(
                color = finalActiveColor,
                start = Offset(0f, trackY),
                end = Offset(thumbX, trackY),
                strokeWidth = with(density) { trackHeight.toPx() },
                cap = StrokeCap.Round // rounded ends on the track, the progress and the buffering hint
            )

            // Halo around the thumb while focused / dragging
            if (isFocused.value || isDragging) {
                drawCircle(
                    color = thumbColor.copy(alpha = 0.28f),
                    radius = thumbPx * 1.6f,
                    center = Offset(thumbX, trackY)
                )
            }

            // Thumb (circular progress handle)
            drawCircle(
                color = thumbColor,
                radius = thumbPx,
                center = Offset(thumbX, trackY)
            )
        }

        if ((showPreview || isDragging) && videoLength > 0) {
            val fraction = (sliderPosition / videoLength.toFloat()).coerceIn(0f, 1f)
            val gapPx = with(density) { 10.dp.roundToPx() }
            Text(
                text = GeneralUtils.formatTime(sliderPosition.toLong()),
                color = Color(0xFF0B0F14),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    // The slider box is only as tall as the thumb: let the bubble take its
                    // own size instead of being squashed into it.
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .onSizeChanged { bubbleSize = it }
                    .offset {
                        val maxX = (sliderWidthPx - bubbleSize.width).coerceAtLeast(0)
                        val x = (fraction * sliderWidthPx - bubbleSize.width / 2f).toInt().coerceIn(0, maxX)
                        IntOffset(x, -bubbleSize.height - gapPx)
                    }
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}
