package com.wizardskull.example

import android.app.ActivityManager
import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import com.wizardskull.library.player.config.PlayerConfig
import com.wizardskull.library.player.config.VideoItem
import com.wizardskull.library.player.utils.DeviceTypeUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Public test videos, so the demo plays right away. */
private val demoVideos = listOf(
    // Several audio and subtitle tracks: the one to try the language settings with
    demoVideo(
        title = "Elephants Dream",
        subtitle = "MKV · multi-audio · subtitles",
        url = "https://raw.githubusercontent.com/ietf-wg-cellar/matroska-test-files/master/test_files/test5.mkv"
    ),
    demoVideo(
        title = "Sintel",
        subtitle = "MP4 · 720p",
        url = "https://download.blender.org/durian/trailer/sintel_trailer-720p.mp4"
    ),
    demoVideo(
        title = "Big Buck Bunny",
        subtitle = "HLS · 10 min",
        url = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
    )
)

private fun demoVideo(title: String, subtitle: String, url: String) =
    VideoItem(title = title, subtitle = subtitle, url = url)

/** One callback of the player, as the Events section shows it. */
data class PlayerEvent(val time: String, val name: String, val detail: String)

/**
 * What the home screen edits. Almost everything is the player's own [PlayerConfig], changed with
 * `copy`; the rest is what this demo does around the player.
 */
@Stable
class DemoState(
    config: PlayerConfig,
    remembersPosition: Boolean = true,
    hasFloatingWindow: Boolean = true,
    hasCastButton: Boolean = false
) {
    var config by mutableStateOf(config)

    /** Leaving a video saves where it was, and it resumes from there next time. */
    var remembersPosition by mutableStateOf(remembersPosition)

    /** Picture-in-picture (phones and tablets with Android 8 or later). */
    var hasFloatingWindow by mutableStateOf(hasFloatingWindow)

    /** The cast button, with a pretend cast: the library only gives the hooks. */
    var hasCastButton by mutableStateOf(hasCastButton)

    /** The player is open with this configuration; null = the home screen. */
    var playing by mutableStateOf<PlayerConfig?>(null)
        private set

    val events = mutableStateListOf<PlayerEvent>()

    fun addVideo(title: String, url: String) {
        val video = VideoItem(title = title.ifBlank { titleOf(url) }, url = url)
        config = config.copy(videoItems = config.videoItems + video)
    }

    fun removeVideo(index: Int) {
        config = config.copy(videoItems = config.videoItems.filterIndexed { i, _ -> i != index })
    }

    /** Back to the starting settings; the playlist stays. */
    fun resetSettings(context: Context) {
        config = defaultConfig(context).copy(videoItems = config.videoItems)
        remembersPosition = true
        hasFloatingWindow = true
        hasCastButton = false
    }

    /** Opens the player at [index]; the rest of the list follows it. */
    fun play(context: Context, index: Int = 0) {
        if (config.videoItems.isEmpty()) return
        playing = config.copy(
            // The player finds its first video by episode number
            videoItems = config.videoItems.mapIndexed { i, item ->
                item.copy(
                    episodeNumber = i + 1,
                    lastSecondView = item.lastSecondView.takeIf { remembersPosition }
                )
            },
            startEpisodeNumber = index + 1,
            isTv = DeviceTypeUtils.isTv(context),
            availableMemoryMb = availableMemoryMb(context)
        )
    }

    /** The player closed: [video] goes back to the list with its position, or from the start if it ended. */
    fun onPlayerClosed(video: VideoItem?, seconds: Long, durationSeconds: Long?) {
        playing = null
        if (!remembersPosition || video == null) return
        val hasEnded = durationSeconds != null && seconds >= durationSeconds * FINISHED_FRACTION
        config = config.copy(
            videoItems = config.videoItems.mapIndexed { i, item ->
                if (i + 1 == video.episodeNumber?.toInt()) item.copy(lastSecondView = if (hasEnded) null else seconds) else item
            }
        )
    }

    fun log(name: String, detail: Any? = "") {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        events.add(0, PlayerEvent(time, name, detail.toString()))
        if (events.size > MAX_EVENTS) events.removeAt(events.lastIndex)
    }

    companion object {
        private const val FINISHED_FRACTION = 0.95
        private const val MAX_EVENTS = 60

        val Saver: Saver<DemoState, Any> = listSaver(
            save = { listOf(it.config, it.remembersPosition, it.hasFloatingWindow, it.hasCastButton) },
            restore = {
                DemoState(it[0] as PlayerConfig, it[1] as Boolean, it[2] as Boolean, it[3] as Boolean)
            }
        )

        fun defaultConfig(context: Context): PlayerConfig {
            val isTv = DeviceTypeUtils.isTv(context)
            return PlayerConfig(
                videoItems = demoVideos,
                accentColor = AccentColors.first(),
                primaryColor = DoubleTapColors.first(),
                panelColor = PanelColors.first(),
                showUnifiedLanguageButton = true,
                // Not "en": the only track Elephants Dream marks as English is the directors' commentary
                preferenceLanguage = "es-mx",
                preferenceSubtitle = if (Locale.getDefault().language == "es") "es" else "en",
                watermarkResId = R.drawable.icononly_transparent_nobuffer,
                brandingSize = 48,
                playbackProgress = 30_000L,
                networkCachingMs = 11_111,
                isTv = isTv,
                exitOnBackground = isTv
            )
        }

        /** The file name of a video address, for its title. */
        private fun titleOf(url: String): String =
            url.substringBefore('?').trimEnd('/').substringAfterLast('/').ifBlank { url }

        private fun availableMemoryMb(context: Context): Int? {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
            val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
            return (info.availMem / (1024 * 1024)).toInt()
        }
    }
}

// Colors offered in the Look section (ARGB)
val AccentColors = listOf(
    0xFFB2D536.toInt(), // Necro green, Wizard Player's own
    0xFF3399FF.toInt(), // The library's default
    0xFFFF5A5F.toInt(),
    0xFFFFB020.toInt(),
    0xFFB388FF.toInt(),
    0xFFFFFFFF.toInt()
)
val DoubleTapColors = listOf(
    0xFF2C6B2F.toInt(),
    0xFF1A4E8A.toInt(),
    0xFF8A1F2B.toInt(),
    0xFF8A5A00.toInt(),
    0xFF4A2C8A.toInt(),
    0xFF333333.toInt()
)
val PanelColors = listOf(
    0xF20F1A11.toInt(),
    0xF2141B24.toInt(), // The library's default
    0xF21F1218.toInt(),
    0xF21A1426.toInt(),
    0xF2000000.toInt()
)

/** Subtitle colors have no alpha: VLC takes plain RGB. */
val SubtitleColors = listOf(0xFFFFFF, 0xFFEB3B, 0xB2D536, 0x7FDBFF, 0xFFB3C1)
