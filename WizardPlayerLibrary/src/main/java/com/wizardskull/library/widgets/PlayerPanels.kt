package com.wizardskull.library.widgets

import android.view.WindowManager
import com.wizardskull.library.player.utils.FullscreenManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay

/** One choice of a player panel (an audio track, a subtitle track, a picture size). */
data class PanelOption<T>(val id: T, val title: String, val description: String? = null)

/** A remote-control hint at the bottom of a TV panel: "[OK] select", "[←][→] change column". */
data class PanelHint(val keys: List<String>, val action: String)

/**
 * Full-height panel on the right side of the player, over the dimmed video (which stays
 * visible on the left, so the effect of a choice is seen right away).
 *
 * Its own window (like a dialog): the D-pad cannot leave it and Back closes it. The
 * window is edge to edge with the system bars hidden, like the player.
 *
 * Width: [widthFraction] of the screen, kept between [minWidth] and [maxWidth] and never
 * wider than the screen, so it works from a small phone to a 4K TV.
 *
 * @param closeLabel shown as an "X" button on touch screens (TV closes with Back).
 * @param hints remote-control hints shown at the bottom on TV (touch has the X instead).
 */
@Composable
fun PlayerSidePanel(
    title: String,
    isTv: Boolean,
    colors: PlayerUiColors,
    closeLabel: String,
    onDismiss: () -> Unit,
    widthFraction: Float,
    minWidth: Dp,
    maxWidth: Dp,
    hints: List<PanelHint> = emptyList(),
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false, // handled below: only taps outside the panel
            decorFitsSystemWindows = false
        )
    ) {
        PlayerFullScreenWindow(dimAmount = 0.4f)

        val screenWidth = LocalConfiguration.current.screenWidthDp.dp
        val panelWidth = (screenWidth * widthFraction).coerceIn(minWidth, maxWidth).coerceAtMost(screenWidth)
        val enter = remember { MutableTransitionState(false).apply { targetState = true } }

        Box(
            modifier = Modifier
                .fillMaxSize()
                // Tap outside the panel closes it. A gesture, not clickable(): clickable
                // would make this full-screen box a D-pad focus target on TV.
                .pointerInput(Unit) { detectTapGestures(onTap = { onDismiss() }) },
            contentAlignment = Alignment.CenterEnd
        ) {
            AnimatedVisibility(
                visibleState = enter,
                enter = slideInHorizontally(tween(180)) { it / 3 } + fadeIn(tween(180))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(panelWidth)
                        .background(colors.panel)
                        // Taps on the panel itself must not reach the "outside" handler
                        .pointerInput(Unit) { detectTapGestures { } }
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.End))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 24.dp, end = 12.dp, top = if (isTv) 28.dp else 16.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = if (isTv) 22.sp else 18.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        if (!isTv) {
                            Surface(
                                onClick = onDismiss,
                                modifier = Modifier.size(40.dp),
                                shape = CircleShape,
                                color = Color.Transparent,
                                contentColor = colors.content
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Close, contentDescription = closeLabel, modifier = Modifier.size(22.dp))
                                }
                            }
                        }
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        content()
                    }
                    if (isTv && hints.isNotEmpty()) {
                        PanelHints(hints, colors)
                    }
                }
            }
        }
    }
}

@Composable
private fun PanelHints(hints: List<PanelHint>, colors: PlayerUiColors) {
    HorizontalDivider(color = colors.panelDivider)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        hints.forEach { hint ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                hint.keys.forEach { key ->
                    Text(
                        text = key,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .border(1.dp, colors.track, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
                Text(text = hint.action, color = colors.contentDim, fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

/**
 * A list of [options] with the active one checked. Used as one column of a panel.
 *
 * @param takeInitialFocus the column that gets the focus when the panel opens (on the
 *  active option, or the first one).
 */
@Composable
fun <T> PanelOptionColumn(
    options: List<PanelOption<T>>,
    selectedId: T?,
    onSelect: (PanelOption<T>) -> Unit,
    isTv: Boolean,
    colors: PlayerUiColors,
    modifier: Modifier = Modifier,
    header: String? = null,
    takeInitialFocus: Boolean = false
) {
    val listState = rememberLazyListState()
    val requesters = remember(options.size) { List(options.size) { FocusRequester() } }

    Column(modifier = modifier) {
        if (header != null) {
            Text(
                text = header.uppercase(),
                color = colors.contentDim,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 1.sp,
                modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 6.dp)
            )
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            itemsIndexed(options) { index, option ->
                PanelOptionRow(
                    option = option,
                    selected = option.id == selectedId,
                    onClick = { onSelect(option) },
                    isTv = isTv,
                    colors = colors,
                    focusRequester = requesters[index]
                )
            }
        }
    }

    if (takeInitialFocus && options.isNotEmpty()) {
        LaunchedEffect(Unit) {
            val initial = options.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
            listState.scrollToItem(initial)
            for (attempt in 0 until 5) {
                delay(80)
                if (runCatching { requesters[initial].requestFocus() }.isSuccess) break
            }
        }
    }
}

@Composable
private fun <T> PanelOptionRow(
    option: PanelOption<T>,
    selected: Boolean,
    onClick: () -> Unit,
    isTv: Boolean,
    colors: PlayerUiColors,
    focusRequester: FocusRequester
) {
    var isFocused by remember { mutableStateOf(false) }
    val showFocus = isFocused && isTv
    val textColor = if (showFocus) colors.onFocus else if (selected) Color.White else colors.content

    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (option.description != null) 60.dp else 48.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { isFocused = it.isFocused }
            .semantics {
                this.selected = selected
                role = Role.RadioButton
            },
        shape = RoundedCornerShape(10.dp),
        color = if (showFocus) colors.focusContainer else Color.Transparent,
        contentColor = textColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OptionTexts(option, selected, textColor, showFocus, isTv, colors)
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = if (showFocus) colors.onFocus else colors.accent,
                    modifier = Modifier.size(22.dp)
                )
            } else {
                Spacer(Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun <T> RowScope.OptionTexts(
    option: PanelOption<T>,
    selected: Boolean,
    textColor: Color,
    showFocus: Boolean,
    isTv: Boolean,
    colors: PlayerUiColors
) {
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = option.title,
            color = textColor,
            fontSize = if (isTv) 17.sp else 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (option.description != null) {
            Text(
                text = option.description,
                color = if (showFocus) colors.onFocus.copy(alpha = 0.7f) else colors.contentDim,
                fontSize = if (isTv) 13.sp else 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Thin line between the header of a panel and its content. */
@Composable
fun PanelDivider(colors: PlayerUiColors) {
    HorizontalDivider(color = colors.panelDivider, modifier = Modifier.padding(bottom = 8.dp))
}

/**
 * Makes the dialog window it is called from cover the whole screen, edge to edge, with
 * the system bars hidden like the player. Without it a dialog window keeps the system bar
 * insets as margins on some devices and shows the status bar on phones.
 */
@Composable
internal fun PlayerFullScreenWindow(dimAmount: Float) {
    val view = LocalView.current
    DisposableEffect(view) {
        (view.parent as? DialogWindowProvider)?.window?.let { window ->
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            window.setDimAmount(dimAmount)
            FullscreenManager.extendIntoCutout(window)
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose { }
    }
}
