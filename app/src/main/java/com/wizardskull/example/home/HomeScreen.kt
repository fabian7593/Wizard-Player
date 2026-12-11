package com.wizardskull.example.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.wizardskull.example.DemoState
import com.wizardskull.example.R
import com.wizardskull.example.ui.theme.MistGreen
import com.wizardskull.example.ui.theme.VoidBlack

/**
 * The demo's home: the sections, the settings of the one that is open and the Play button, always
 * in sight. Side by side on a TV or a phone held sideways; stacked on a phone held upright.
 */
@Composable
fun HomeScreen(state: DemoState, isTv: Boolean) {
    // Above the layouts: turning the phone keeps the section and how far it was scrolled
    var section by rememberSaveable { mutableStateOf(DemoSection.VIDEOS) }
    val scrolls = remember { DemoSection.entries.associateWith { ScrollState(0) } }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(VoidBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        if (isTv || maxWidth > maxHeight) {
            WideHome(state, isTv, section, scrolls.getValue(section), onSection = { section = it })
        } else {
            TallHome(state, section, scrolls.getValue(section), onSection = { section = it })
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun WideHome(
    state: DemoState,
    isTv: Boolean,
    section: DemoSection,
    scroll: ScrollState,
    onSection: (DemoSection) -> Unit
) {
    val context = LocalContext.current
    val playFocus = remember { FocusRequester() }
    val sectionFocus = remember { DemoSection.entries.associateWith { FocusRequester() } }

    if (isTv) LaunchedEffect(Unit) { playFocus.requestFocus() }
    // With a remote, Back inside the settings goes to the list of sections first
    var isInSettings by remember { mutableStateOf(false) }
    BackHandler(enabled = isTv && isInSettings) { sectionFocus.getValue(section).requestFocus() }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = if (isTv) 40.dp else 16.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 32.dp else 20.dp)
    ) {
        Column(
            modifier = Modifier
                .width(if (isTv) 264.dp else 220.dp)
                .fillMaxHeight()
                .padding(top = if (isTv) 28.dp else 12.dp)
                // Coming back from the settings lands on the section that is open
                .focusProperties {
                    enter = { if (it == FocusDirection.Left) sectionFocus.getValue(section) else FocusRequester.Default }
                }
                .focusGroup()
        ) {
            Logo(Modifier.padding(horizontal = 8.dp).fillMaxWidth().height(if (isTv) 72.dp else 48.dp))
            WizardButton(
                label = stringResource(R.string.play),
                icon = Icons.Default.PlayArrow,
                onClick = { state.play(context) },
                isPrimary = true,
                isEnabled = state.config.videoItems.isNotEmpty(),
                modifier = Modifier
                    .padding(top = if (isTv) 16.dp else 8.dp, bottom = 8.dp)
                    .fillMaxWidth()
                    .focusRequester(playFocus)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp)
                    .focusProperties {
                        enter = { if (it == FocusDirection.Down) sectionFocus.getValue(section) else FocusRequester.Default }
                    }
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                DemoSection.entries.forEach { item ->
                    SelectableRow(
                        onClick = { onSection(item) },
                        isSelected = item == section,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(sectionFocus.getValue(item))
                            // With a remote, moving over the list already shows each section
                            .onFocusChanged { if (it.isFocused) onSection(item) }
                    ) {
                        Icon(item.icon, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(text = stringResource(item.title), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                    }
                }
            }
        }
        SectionPane(
            state = state,
            isTv = isTv,
            section = section,
            scroll = scroll,
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { isInSettings = it.hasFocus }
        )
    }
}

@Composable
private fun TallHome(
    state: DemoState,
    section: DemoSection,
    scroll: ScrollState,
    onSection: (DemoSection) -> Unit
) {
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxSize()) {
        Logo(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).height(56.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DemoSection.entries.forEach { item ->
                SelectableRow(onClick = { onSection(item) }, isSelected = item == section) {
                    Icon(item.icon, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(text = stringResource(item.title), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
        SectionPane(
            state = state,
            isTv = false,
            section = section,
            scroll = scroll,
            modifier = Modifier
                .weight(1f)
                .align(Alignment.CenterHorizontally)
                .widthIn(max = 640.dp)
                .padding(horizontal = 16.dp)
        )
        WizardButton(
            label = stringResource(R.string.play),
            icon = Icons.Default.PlayArrow,
            onClick = { state.play(context) },
            isPrimary = true,
            isEnabled = state.config.videoItems.isNotEmpty(),
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

/** The open section: its title, what it is for and its cards. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SectionPane(
    state: DemoState,
    isTv: Boolean,
    section: DemoSection,
    scroll: ScrollState,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val firstSetting = remember { FocusRequester() }
    // The subtitle preview stays in sight while its settings change
    val hasPreview = section == DemoSection.SUBTITLES
    Column(
        modifier = modifier
            .fillMaxHeight()
            .padding(top = if (isTv) 32.dp else 16.dp)
    ) {
        if (hasPreview) {
            SectionTitle(section)
            SubtitlePreview(state.config, Modifier.padding(vertical = 12.dp))
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .padding(bottom = if (isTv) 48.dp else 24.dp)
                // Coming from the list of sections, always start at the top
                .focusProperties {
                    enter = { if (it == FocusDirection.Right) firstSetting else FocusRequester.Default }
                }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!hasPreview) SectionTitle(section)
            Column(
                modifier = Modifier.focusRequester(firstSetting),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SectionContent(section, state, isTv)
            }
            if (section != DemoSection.VIDEOS && section != DemoSection.EVENTS) {
                WizardButton(
                    label = stringResource(R.string.reset),
                    icon = Icons.Default.Refresh,
                    onClick = { state.resetSettings(context) }
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(section: DemoSection) {
    Column(modifier = Modifier.padding(horizontal = 4.dp)) {
        Text(text = stringResource(section.title), style = MaterialTheme.typography.headlineSmall)
        Text(
            text = stringResource(section.description),
            style = MaterialTheme.typography.bodyMedium,
            color = MistGreen
        )
    }
}

@Composable
private fun Logo(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.fulllogo_nobuffer),
        contentDescription = stringResource(R.string.app_name),
        contentScale = ContentScale.Fit,
        alignment = Alignment.CenterStart,
        modifier = modifier
    )
}

/** Any address VLC can open: a file on a server, HLS, DASH, RTSP… */
@Composable
fun AddVideoDialog(onAdd: (title: String, url: String) -> Unit, onDismiss: () -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    val urlFocus = remember { FocusRequester() }
    val canAdd = url.contains("://")

    Dialog(onDismissRequest = onDismiss) {
        Box(modifier = Modifier.imePadding()) {
            SettingsCard(
                title = stringResource(R.string.videos_add),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it.trim() },
                        label = { Text(stringResource(R.string.videos_url)) },
                        placeholder = { Text("https://…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth().focusRequester(urlFocus).leavesWithArrows()
                    )
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text(stringResource(R.string.videos_title)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (canAdd) onAdd(title.trim(), url) }),
                        modifier = Modifier.fillMaxWidth().leavesWithArrows()
                    )
                    Row(
                        modifier = Modifier.align(Alignment.End).padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WizardButton(label = stringResource(R.string.cancel), onClick = onDismiss)
                        WizardButton(
                            label = stringResource(R.string.add),
                            onClick = { onAdd(title.trim(), url) },
                            isPrimary = true,
                            isEnabled = canAdd
                        )
                    }
                }
            }
        }
        LaunchedEffect(Unit) { urlFocus.requestFocus() }
    }
}

/** A text field keeps the arrows for itself: with a remote, ↑ and ↓ have to leave it. */
@Composable
private fun Modifier.leavesWithArrows(): Modifier {
    val focusManager = LocalFocusManager.current
    return onPreviewKeyEvent { event ->
        val direction = when (event.key) {
            Key.DirectionUp -> FocusDirection.Up
            Key.DirectionDown -> FocusDirection.Down
            else -> return@onPreviewKeyEvent false
        }
        if (event.type == KeyEventType.KeyDown) focusManager.moveFocus(direction)
        true
    }
}
