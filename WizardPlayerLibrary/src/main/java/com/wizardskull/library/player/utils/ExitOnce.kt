package com.wizardskull.library.player.utils

/**
 * The player leaves once. A Back exit closes the host screen, and the ON_STOP that follows
 * (PlayerConfig.exitOnBackground) reported the same exit again: the host saved the final
 * progress twice.
 */
class ExitOnce(private val onExit: (Long) -> Unit) {
    var hasExited: Boolean = false
        private set

    /** Reports the exit at [seconds]; later calls do nothing. */
    fun exit(seconds: Long) {
        if (hasExited) return
        hasExited = true
        onExit(seconds)
    }
}
