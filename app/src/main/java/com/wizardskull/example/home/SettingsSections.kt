package com.wizardskull.example.home

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wizardskull.example.AccentColors
import com.wizardskull.example.DemoState
import com.wizardskull.example.DoubleTapColors
import com.wizardskull.example.PanelColors
import com.wizardskull.example.R
import com.wizardskull.example.SubtitleColors
import com.wizardskull.example.player.FloatingWindow
import com.wizardskull.example.ui.theme.MistGreen
import com.wizardskull.example.ui.theme.NecroGreen
import com.wizardskull.library.player.config.BorderType
import com.wizardskull.library.player.config.FontSize
import com.wizardskull.library.player.config.PlayerConfig
import com.wizardskull.library.player.config.VideoItem
import com.wizardskull.library.player.config.VideoSizePreference

/** The home screen's sections, in order. */
enum class DemoSection(val icon: ImageVector, @StringRes val title: Int, @StringRes val description: Int) {
    VIDEOS(Icons.AutoMirrored.Filled.PlaylistPlay, R.string.section_videos, R.string.section_videos_desc),
    PLAYBACK(Icons.Default.TouchApp, R.string.section_playback, R.string.section_playback_desc),
    LANGUAGES(Icons.Default.Language, R.string.section_languages, R.string.section_languages_desc),
    SUBTITLES(Icons.Default.ClosedCaption, R.string.section_subtitles, R.string.section_subtitles_desc),
    PICTURE(Icons.Default.AspectRatio, R.string.section_picture, R.string.section_picture_desc),
    LOOK(Icons.Default.Palette, R.string.section_look, R.string.section_look_desc),
    PERFORMANCE(Icons.Default.Speed, R.string.section_performance, R.string.section_performance_desc),
    EVENTS(Icons.Default.Terminal, R.string.section_events, R.string.section_events_desc)
}

/** The cards of [section]. Every change goes straight to [state]: there is nothing to save. */
@Composable
fun SectionContent(section: DemoSection, state: DemoState, isTv: Boolean) {
    val config = state.config
    val onConfig: (PlayerConfig) -> Unit = { state.config = it }
    when (section) {
        DemoSection.VIDEOS -> VideosSection(state)
        DemoSection.PLAYBACK -> PlaybackSection(state, config, onConfig, isTv)
        DemoSection.LANGUAGES -> LanguagesSection(config, onConfig)
        DemoSection.SUBTITLES -> SubtitlesSection(config, onConfig)
        DemoSection.PICTURE -> PictureSection(config, onConfig)
        DemoSection.LOOK -> LookSection(config, onConfig, isTv)
        DemoSection.PERFORMANCE -> PerformanceSection(config, onConfig)
        DemoSection.EVENTS -> EventsSection(state)
    }
}

// ── Videos ──

@Composable
private fun VideosSection(state: DemoState) {
    val context = LocalContext.current
    var isAdding by rememberSaveable { mutableStateOf(false) }

    SettingsCard {
        state.config.videoItems.forEachIndexed { index, video ->
            VideoRow(
                number = index + 1,
                video = video,
                onPlay = { state.play(context, index) },
                onRemove = { state.removeVideo(index) }
            )
        }
        if (state.config.videoItems.isEmpty()) {
            Text(
                text = stringResource(R.string.videos_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MistGreen,
                modifier = Modifier.padding(12.dp)
            )
        }
        WizardButton(
            label = stringResource(R.string.videos_add),
            icon = Icons.Default.Add,
            onClick = { isAdding = true },
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp)
        )
    }
    if (isAdding) {
        AddVideoDialog(
            onAdd = { title, url ->
                state.addVideo(title, url)
                isAdding = false
            },
            onDismiss = { isAdding = false }
        )
    }
}

@Composable
private fun VideoRow(number: Int, video: VideoItem, onPlay: () -> Unit, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SelectableRow(onClick = onPlay, modifier = Modifier.weight(1f)) { isFocused ->
            Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                if (isFocused) Icon(Icons.Default.PlayArrow, contentDescription = null)
                else Text(text = "$number", style = MaterialTheme.typography.bodyLarge, color = MistGreen)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val savedAt = video.lastSecondView?.toLong()?.takeIf { it > 0 }
                Text(
                    text = if (savedAt != null) stringResource(R.string.videos_resume_at, clock(savedAt))
                    else video.subtitle ?: video.url,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isFocused) Color.Black.copy(alpha = 0.75f) else if (savedAt != null) NecroGreen else MistGreen,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        WizardIconButton(
            icon = Icons.Default.Delete,
            description = stringResource(R.string.videos_remove, video.title),
            onClick = onRemove
        )
    }
}

private fun clock(seconds: Long): String {
    val hours = seconds / 3600
    val minutes = seconds % 3600 / 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds % 60)
    else "%d:%02d".format(minutes, seconds % 60)
}

// ── Playback ──

@Composable
private fun PlaybackSection(
    state: DemoState,
    config: PlayerConfig,
    onConfig: (PlayerConfig) -> Unit,
    isTv: Boolean
) {
    SettingsCard(title = stringResource(R.string.card_playlist)) {
        SwitchRow(
            title = stringResource(R.string.autoplay),
            description = stringResource(R.string.autoplay_desc),
            isChecked = config.autoPlay,
            onCheckedChange = { onConfig(config.copy(autoPlay = it)) }
        )
        SwitchRow(
            title = stringResource(R.string.remember_position),
            description = stringResource(R.string.remember_position_desc),
            isChecked = state.remembersPosition,
            onCheckedChange = { state.remembersPosition = it }
        )
    }
    SettingsCard(title = stringResource(R.string.card_leaving)) {
        SwitchRow(
            title = stringResource(R.string.exit_on_background),
            description = stringResource(R.string.exit_on_background_desc),
            isChecked = config.exitOnBackground,
            onCheckedChange = { onConfig(config.copy(exitOnBackground = it)) }
        )
        ChoiceRow(
            title = stringResource(R.string.reopen_after_pause),
            description = stringResource(R.string.reopen_after_pause_desc),
            options = listOf(
                Option(0L, stringResource(R.string.never)),
                Option(30_000L, stringResource(R.string.seconds, 30)),
                Option(120_000L, stringResource(R.string.minutes, 2)),
                Option(600_000L, stringResource(R.string.minutes, 10))
            ),
            selected = config.reopenAfterPauseMs,
            onSelect = { onConfig(config.copy(reopenAfterPauseMs = it)) }
        )
        ChoiceRow(
            title = stringResource(R.string.progress_interval),
            description = stringResource(R.string.progress_interval_desc),
            options = listOf(
                Option(5_000L, stringResource(R.string.seconds, 5)),
                Option(30_000L, stringResource(R.string.seconds, 30)),
                Option(180_000L, stringResource(R.string.minutes, 3))
            ),
            selected = config.playbackProgress,
            onSelect = { onConfig(config.copy(playbackProgress = it)) }
        )
    }
    // Nothing here exists on a TV: no touch screen, no floating window, nowhere to cast to
    if (!isTv) TouchCard(state, config, onConfig)
}

@Composable
private fun TouchCard(state: DemoState, config: PlayerConfig, onConfig: (PlayerConfig) -> Unit) {
    val context = LocalContext.current
    SettingsCard(title = stringResource(R.string.card_touch)) {
        SwitchRow(
            title = stringResource(R.string.double_tap),
            description = stringResource(R.string.double_tap_desc),
            isChecked = config.touchSeekEnabled,
            onCheckedChange = { onConfig(config.copy(touchSeekEnabled = it)) }
        )
        if (config.touchSeekEnabled) {
            ChoiceRow(
                title = stringResource(R.string.double_tap_step),
                description = stringResource(R.string.double_tap_step_desc),
                options = listOf(5, 10, 15, 30).map { Option(it, stringResource(R.string.seconds, it)) },
                selected = config.touchSeekStepSeconds,
                onSelect = { onConfig(config.copy(touchSeekStepSeconds = it)) }
            )
        }
        SwitchRow(
            title = stringResource(R.string.floating_window),
            description = stringResource(R.string.floating_window_desc),
            isChecked = state.hasFloatingWindow,
            onCheckedChange = { state.hasFloatingWindow = it },
            isEnabled = FloatingWindow.isAvailable(context)
        )
        SwitchRow(
            title = stringResource(R.string.cast_button),
            description = stringResource(R.string.cast_button_desc),
            isChecked = state.hasCastButton,
            onCheckedChange = { state.hasCastButton = it }
        )
    }
}

// ── Languages ──

/** The languages the player knows, each in its own name. */
private val languages = listOf(
    Option("en", "English"),
    Option("es-mx", "Español (Latinoamérica)"),
    Option("es-es", "Español (España)"),
    Option("es", "Español"),
    Option("pt", "Português"),
    Option("fr", "Français"),
    Option("de", "Deutsch"),
    Option("it", "Italiano"),
    Option("ja", "日本語"),
    Option("ko", "한국어"),
    Option("zh", "中文")
)

private enum class LanguageButtons { TOGETHER, SEPARATE, HIDDEN }

@Composable
private fun LanguagesSection(config: PlayerConfig, onConfig: (PlayerConfig) -> Unit) {
    SettingsCard {
        ChoiceRow(
            title = stringResource(R.string.audio_language),
            description = stringResource(R.string.audio_language_desc),
            options = languages,
            selected = config.preferenceLanguage,
            onSelect = { onConfig(config.copy(preferenceLanguage = it)) }
        )
    }
    SettingsCard {
        ChoiceRow(
            title = stringResource(R.string.subtitle_language),
            description = stringResource(R.string.subtitle_language_desc),
            options = listOf(Option(SUBTITLES_OFF, stringResource(R.string.player_subtitles_off))) + languages,
            selected = config.preferenceSubtitle ?: SUBTITLES_OFF,
            onSelect = { onConfig(config.copy(preferenceSubtitle = it)) }
        )
    }
    SettingsCard {
        ChoiceRow(
            title = stringResource(R.string.language_buttons),
            description = stringResource(R.string.language_buttons_desc),
            options = listOf(
                Option(LanguageButtons.TOGETHER, stringResource(R.string.language_buttons_together)),
                Option(LanguageButtons.SEPARATE, stringResource(R.string.language_buttons_separate)),
                Option(LanguageButtons.HIDDEN, stringResource(R.string.language_buttons_hidden))
            ),
            selected = when {
                config.showUnifiedLanguageButton -> LanguageButtons.TOGETHER
                config.showAudioButton || config.showSubtitleButton -> LanguageButtons.SEPARATE
                else -> LanguageButtons.HIDDEN
            },
            onSelect = { buttons ->
                onConfig(
                    config.copy(
                        showUnifiedLanguageButton = buttons == LanguageButtons.TOGETHER,
                        showAudioButton = buttons == LanguageButtons.SEPARATE,
                        showSubtitleButton = buttons == LanguageButtons.SEPARATE
                    )
                )
            }
        )
    }
}

private const val SUBTITLES_OFF = "off"

// ── Subtitles ──

@Composable
private fun SubtitlesSection(config: PlayerConfig, onConfig: (PlayerConfig) -> Unit) {
    SettingsCard {
        ChoiceRow(
            title = stringResource(R.string.subtitle_size),
            description = stringResource(R.string.subtitle_size_desc),
            options = listOf(
                Option(FontSize.XSMALL, stringResource(R.string.size_xsmall)),
                Option(FontSize.SMALL, stringResource(R.string.size_small)),
                Option(FontSize.MEDIUM, stringResource(R.string.size_medium)),
                Option(FontSize.HIGH, stringResource(R.string.size_large))
            ),
            selected = config.fontSize,
            onSelect = { onConfig(config.copy(fontSize = it)) }
        )
        ChoiceRow(
            title = stringResource(R.string.subtitle_border),
            description = stringResource(R.string.subtitle_border_desc),
            options = listOf(
                Option(BorderType.NONE, stringResource(R.string.border_none)),
                Option(BorderType.BASIC, stringResource(R.string.border_thin)),
                Option(BorderType.NORMAL, stringResource(R.string.border_thick))
            ),
            selected = config.borderType,
            onSelect = { onConfig(config.copy(borderType = it)) }
        )
        ColorRow(
            title = stringResource(R.string.subtitle_color),
            description = stringResource(R.string.subtitle_color_desc),
            colors = SubtitleColors,
            selected = config.textColor,
            onSelect = { onConfig(config.copy(textColor = it)) }
        )
        SwitchRow(
            title = stringResource(R.string.subtitle_shadow),
            description = stringResource(R.string.subtitle_shadow_desc),
            isChecked = config.hasShadowText,
            onCheckedChange = { onConfig(config.copy(hasShadowText = it)) }
        )
    }
}

/** A phone held sideways. */
private const val SHORT_SCREEN_DP = 480

/** A subtitle over a scene, at the size it has on this screen: VLC measures the text against the picture's height. */
@Composable
fun SubtitlePreview(config: PlayerConfig, modifier: Modifier = Modifier) {
    val screen = LocalConfiguration.current
    val pictureHeight = minOf(screen.screenWidthDp, screen.screenHeightDp)
    val size = pictureHeight / when (config.fontSize) {
        FontSize.XSMALL -> 25f
        FontSize.SMALL -> 22f
        FontSize.MEDIUM -> 19f
        FontSize.HIGH -> 16f
    }
    val outline = when (config.borderType) {
        BorderType.NONE -> 0f
        BorderType.BASIC -> 0.08f
        BorderType.NORMAL -> 0.16f
    }
    // In dp, not sp: the system's font size does not change the video's subtitles
    val density = LocalDensity.current
    val style = TextStyle(
        fontSize = with(density) { size.dp.toSp() },
        lineHeight = with(density) { (size * 1.3f).dp.toSp() },
        textAlign = TextAlign.Center,
        fontFamily = FontFamily.SansSerif
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(if (screen.screenHeightDp < SHORT_SCREEN_DP) 64.dp else 112.dp)
            .clip(CardShape)
            .background(
                Brush.linearGradient(listOf(Color(0xFF4C6F87), Color(0xFFB7A27C), Color(0xFF3E5A3B)))
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        val text = stringResource(R.string.subtitle_preview)
        if (outline > 0f) {
            Text(
                text = text,
                color = Color.Black,
                style = style.copy(drawStyle = Stroke(width = with(density) { (size * outline).dp.toPx() }))
            )
        }
        Text(
            text = text,
            color = Color(config.textColor or 0xFF000000.toInt()),
            style = if (config.hasShadowText) style.copy(shadow = Shadow(Color.Black, Offset(4f, 4f), blurRadius = 6f)) else style
        )
    }
}

// ── Picture ──

@Composable
private fun PictureSection(config: PlayerConfig, onConfig: (PlayerConfig) -> Unit) {
    SettingsCard {
        ChoiceRow(
            title = stringResource(R.string.video_size),
            description = stringResource(R.string.video_size_desc),
            options = listOf(
                Option(VideoSizePreference.AUTOFIT, stringResource(R.string.player_size_autofit)),
                Option(VideoSizePreference.FILL, stringResource(R.string.player_size_fill)),
                Option(VideoSizePreference.CINEMATIC, stringResource(R.string.player_size_cinematic)),
                Option(VideoSizePreference.RATIO_16_9, stringResource(R.string.player_size_16_9)),
                Option(VideoSizePreference.RATIO_4_3, stringResource(R.string.player_size_4_3)),
                Option(VideoSizePreference.RATIO_ULTRAWIDE, stringResource(R.string.player_size_ultrawide))
            ),
            selected = config.preferenceVideoSize,
            onSelect = { onConfig(config.copy(preferenceVideoSize = it)) }
        )
        SwitchRow(
            title = stringResource(R.string.picture_button),
            description = stringResource(R.string.picture_button_desc),
            isChecked = config.showAspectRatioButton,
            onCheckedChange = { onConfig(config.copy(showAspectRatioButton = it)) }
        )
        SwitchRow(
            title = stringResource(R.string.stretch_old_videos),
            description = stringResource(R.string.stretch_old_videos_desc),
            isChecked = config.enableLegacyAspectRatioAutoDetect,
            onCheckedChange = { onConfig(config.copy(enableLegacyAspectRatioAutoDetect = it)) }
        )
    }
}

// ── Look ──

@Composable
private fun LookSection(config: PlayerConfig, onConfig: (PlayerConfig) -> Unit, isTv: Boolean) {
    SettingsCard(title = stringResource(R.string.card_colors)) {
        ColorRow(
            title = stringResource(R.string.accent_color),
            description = stringResource(R.string.accent_color_desc),
            colors = AccentColors,
            selected = config.accentColor,
            onSelect = { onConfig(config.copy(accentColor = it)) }
        )
        ColorRow(
            title = stringResource(R.string.panel_color),
            description = stringResource(R.string.panel_color_desc),
            colors = PanelColors,
            selected = config.panelColor,
            onSelect = { onConfig(config.copy(panelColor = it)) }
        )
        if (!isTv) {
            ColorRow(
                title = stringResource(R.string.double_tap_color),
                description = stringResource(R.string.double_tap_color_desc),
                colors = DoubleTapColors,
                selected = config.primaryColor,
                onSelect = { onConfig(config.copy(primaryColor = it)) }
            )
        }
    }
    SettingsCard(title = stringResource(R.string.card_brand)) {
        SwitchRow(
            title = stringResource(R.string.watermark),
            description = stringResource(R.string.watermark_desc),
            isChecked = config.showWatermark,
            onCheckedChange = { onConfig(config.copy(showWatermark = it)) }
        )
        if (config.showWatermark) {
            ChoiceRow(
                title = stringResource(R.string.watermark_size),
                description = stringResource(R.string.watermark_size_desc),
                options = listOf(
                    Option(32, stringResource(R.string.size_small)),
                    Option(48, stringResource(R.string.size_medium)),
                    Option(72, stringResource(R.string.size_large))
                ),
                selected = config.brandingSize,
                onSelect = { onConfig(config.copy(brandingSize = it)) }
            )
        }
    }
}

// ── Performance ──

/** Everything that depends on how much the device can take, in one go. */
private enum class DevicePower { STRONG, NORMAL, WEAK }

private fun PlayerConfig.withPower(power: DevicePower): PlayerConfig = when (power) {
    DevicePower.STRONG -> copy(decodePerformance = "quality", networkCachingMs = 25_000)
    DevicePower.NORMAL -> copy(decodePerformance = "quality", networkCachingMs = 11_111)
    DevicePower.WEAK -> copy(decodePerformance = "performance", networkCachingMs = 7_777)
}.copy(
    preferHardwareDecoding = true,
    forceHardwareStrict = false,
    forceNoDropLateFrames = false,
    forceNoSkipFrames = false,
    hasShadowText = power != DevicePower.WEAK,
    borderType = if (power == DevicePower.WEAK) BorderType.NONE else BorderType.BASIC
)

@Composable
private fun PerformanceSection(config: PlayerConfig, onConfig: (PlayerConfig) -> Unit) {
    SettingsCard {
        ChoiceRow(
            title = stringResource(R.string.device_power),
            description = stringResource(R.string.device_power_desc),
            options = listOf(
                Option(DevicePower.STRONG, stringResource(R.string.device_strong)),
                Option(DevicePower.NORMAL, stringResource(R.string.device_normal)),
                Option(DevicePower.WEAK, stringResource(R.string.device_weak))
            ),
            // None, once a setting below was changed by hand
            selected = DevicePower.entries.firstOrNull { config.withPower(it) == config },
            onSelect = { power -> power?.let { onConfig(config.withPower(it)) } }
        )
    }
    SettingsCard(title = stringResource(R.string.card_video)) {
        ChoiceRow(
            title = stringResource(R.string.buffer),
            description = stringResource(R.string.buffer_desc),
            options = listOf(
                Option<Int?>(7_777, "4 MB"),
                Option<Int?>(11_111, "16 MB"),
                Option<Int?>(15_000, "32 MB"),
                Option<Int?>(25_000, "48 MB")
            ),
            selected = config.networkCachingMs,
            onSelect = { onConfig(config.copy(networkCachingMs = it)) }
        )
        ChoiceRow(
            title = stringResource(R.string.decoding),
            description = stringResource(R.string.decoding_desc),
            options = listOf(
                Option<Boolean?>(true, stringResource(R.string.decoding_hardware)),
                Option<Boolean?>(null, stringResource(R.string.decoding_auto)),
                Option<Boolean?>(false, stringResource(R.string.decoding_software))
            ),
            selected = config.preferHardwareDecoding,
            onSelect = { onConfig(config.copy(preferHardwareDecoding = it)) }
        )
        ChoiceRow(
            title = stringResource(R.string.decode_quality),
            description = stringResource(R.string.decode_quality_desc),
            options = listOf(
                Option("quality", stringResource(R.string.decode_quality_best)),
                Option("balanced", stringResource(R.string.decode_quality_balanced)),
                Option("performance", stringResource(R.string.decode_quality_fast))
            ),
            selected = config.decodePerformance,
            onSelect = { onConfig(config.copy(decodePerformance = it)) }
        )
        SwitchRow(
            title = stringResource(R.string.strict_hardware),
            description = stringResource(R.string.strict_hardware_desc),
            isChecked = config.forceHardwareStrict == true,
            onCheckedChange = { onConfig(config.copy(forceHardwareStrict = it)) }
        )
        SwitchRow(
            title = stringResource(R.string.no_drop_frames),
            description = stringResource(R.string.no_drop_frames_desc),
            isChecked = config.forceNoDropLateFrames == true,
            onCheckedChange = { onConfig(config.copy(forceNoDropLateFrames = it)) }
        )
        SwitchRow(
            title = stringResource(R.string.no_skip_frames),
            description = stringResource(R.string.no_skip_frames_desc),
            isChecked = config.forceNoSkipFrames == true,
            onCheckedChange = { onConfig(config.copy(forceNoSkipFrames = it)) }
        )
    }
    SettingsCard(title = stringResource(R.string.card_sound)) {
        SwitchRow(
            title = stringResource(R.string.software_audio),
            description = stringResource(R.string.software_audio_desc),
            isChecked = config.forceSoftwareAudio,
            onCheckedChange = { onConfig(config.copy(forceSoftwareAudio = it)) }
        )
        SwitchRow(
            title = stringResource(R.string.normalize_volume),
            description = stringResource(R.string.normalize_volume_desc),
            isChecked = config.normalizeVolume,
            onCheckedChange = { onConfig(config.copy(normalizeVolume = it)) }
        )
        SwitchRow(
            title = stringResource(R.string.stereo_downmix),
            description = stringResource(R.string.stereo_downmix_desc),
            isChecked = config.stereoDownmix,
            onCheckedChange = { onConfig(config.copy(stereoDownmix = it)) }
        )
    }
}

// ── Events ──

@Composable
private fun EventsSection(state: DemoState) {
    SettingsCard {
        if (state.events.isEmpty()) {
            Text(
                text = stringResource(R.string.events_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MistGreen,
                modifier = Modifier.padding(12.dp)
            )
        } else {
            // Newest first; the rows take the focus so a remote can scroll through them
            state.events.forEach { event ->
                SelectableRow(onClick = {}, modifier = Modifier.fillMaxWidth()) { isFocused ->
                    Text(text = event.time, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = if (isFocused) Color.Black else MistGreen)
                    Text(
                        text = event.name,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        color = if (isFocused) Color.Black else NecroGreen,
                        modifier = Modifier.weight(1.2f)
                    )
                    Text(
                        text = event.detail,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        WizardButton(
            label = stringResource(R.string.events_clear),
            icon = Icons.Default.DeleteSweep,
            onClick = { state.events.clear() },
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp)
        )
    }
}
