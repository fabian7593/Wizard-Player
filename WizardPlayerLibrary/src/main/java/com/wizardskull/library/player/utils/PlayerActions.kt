package com.wizardskull.library.player.utils

import androidx.compose.runtime.MutableState
import com.wizardskull.library.player.config.PlayerConfig
import com.wizardskull.library.viewmodel.VideoViewModel

fun playNextOrExit(
    config: PlayerConfig,
    currentIndex: MutableState<Int>,
    currentTime: Long,
    onGetCurrentTime: (Long) -> Unit,
    onExit: (Long) -> Unit,
    viewModel: VideoViewModel? = null
) {
    if (config.autoPlay) {
        if (currentIndex.value < config.videoItems.lastIndex) {
            // Set loading state to prevent issues during auto-play
            viewModel?.setLoadingNextEpisode(true)
            
            // Save current time before switching episode
            onGetCurrentTime(currentTime * 1000L)
            
            // Switch to next episode
            currentIndex.value += 1
            
            // The onGetCurrentItem callback will be executed automatically
            // by HandleMediaPlayerReinit when currentItem changes
            
            AppLogger.debug("playNextOrExit", "🎬 Auto-play next episode - index changed to ${currentIndex.value}")
        } else {
            onGetCurrentTime(currentTime * 1000L)
            onExit(currentTime)
        }
    } else {
        onGetCurrentTime(currentTime * 1000L)
        onExit(currentTime)
    }
}