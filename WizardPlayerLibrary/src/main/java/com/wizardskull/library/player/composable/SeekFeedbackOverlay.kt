package com.wizardskull.library.player.composable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Half-moon style seek feedback overlay (Netflix-style).
 *
 * Renders a circle whose center is placed exactly on the screen edge so that only the inner
 * half is visible — producing a clean half-moon shape. Subtle and lightweight: low background
 * opacity, smaller icons and a maximum of two chevrons regardless of how many taps the user
 * accumulates (the seconds label keeps growing: +10s, +20s, +30s, +40s…).
 *
 * @param visible          Whether the overlay is currently shown.
 * @param isForward        true = right side (fast-forward), false = left side (rewind).
 * @param tapCount         Number of consecutive double-taps in the current burst.
 * @param seekStepSeconds  Seconds added per tap (driven by PlayerConfig.touchSeekStepSeconds).
 * @param primaryColor     Accent color used for the brief pulse on each tap.
 */
@Composable
fun SeekFeedbackOverlay(
    visible: Boolean,
    isForward: Boolean,
    tapCount: Int,
    seekStepSeconds: Int,
    primaryColor: Color,
    modifier: Modifier = Modifier
) {
    // Visual cap: never render more than two chevrons, regardless of accumulated taps.
    // The seconds label still grows (+30s, +40s, …) so the user knows the seek will be larger.
    val chevronCount = tapCount.coerceIn(1, 2)
    val seconds = tapCount * seekStepSeconds

    // Half-moon dimensions. The whole circle is twice as wide as the visible half — keeping it
    // moderate avoids the overlay covering the video while still feeling premium.
    val circleSize = 220.dp
    val halfOffset = circleSize / 2

    // Brief accent pulse on every new tap (very light, matches Netflix vibe)
    val pulseAlpha = remember { Animatable(0f) }

    LaunchedEffect(tapCount, visible) {
        if (visible) {
            pulseAlpha.snapTo(0.18f)
            pulseAlpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 350, easing = LinearEasing)
            )
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(120)),
        exit = fadeOut(animationSpec = tween(280)),
        modifier = modifier
    ) {
        // Outer container — pushed half its size off-screen so only the inner half remains visible.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(circleSize)
                // Push half the circle outside the screen edge to produce the half-moon look.
                .offset(x = if (isForward) halfOffset else -halfOffset)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.22f))
        ) {
            // Pulse ring — appears briefly on each tap to acknowledge the gesture.
            Box(
                modifier = Modifier
                    .size(circleSize)
                    .alpha(pulseAlpha.value)
                    .clip(CircleShape)
                    .background(primaryColor.copy(alpha = 0.45f))
            )

            // Content shifted back into the visible half of the circle so it is not hidden by
            // the off-screen portion.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.offset(x = if (isForward) -halfOffset / 2 else halfOffset / 2)
            ) {
                // Chevron row — animated set of 1 or 2 arrows pointing in the seek direction.
                Row(
                    horizontalArrangement = Arrangement.spacedBy((-4).dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(chevronCount) { index ->
                        val iconAlpha = 0.55f + (index.toFloat() / chevronCount) * 0.45f
                        Icon(
                            imageVector = if (isForward) Icons.Default.FastForward else Icons.Default.FastRewind,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = iconAlpha),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Text(
                    text = if (isForward) "+${seconds}s" else "-${seconds}s",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}
