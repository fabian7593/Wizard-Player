package com.wizardskull.library.viewmodel

/**
 * The full-screen size VLC draws for, checked against the video surface (2026-11-12).
 *
 * `VideoViewModel.configureVOut` reads the screen size once, when the player view is built.
 * When the host app rebuilds it while it is in the background (a cast that ended from the
 * notification or Android's own Cast controls, with the phone's home screen standing up), that
 * size is the standing one: VLC kept drawing a standing picture into the lying screen and only
 * a strip of it showed in the top corner. The surface then reports its real size: if it is
 * turned the other way, the screen size is the same one turned around.
 *
 * Kotlin only, so the rule has unit tests (`FullScreenVideoSizeTest`).
 */
internal object FullScreenVideoSize {

    /**
     * The size VLC should use when the surface measures [areaWidth]×[areaHeight] and VLC was
     * given [windowWidth]×[windowHeight]: the window turned around when the two lie in
     * different directions, otherwise null (nothing to change). Unknown sizes: null.
     */
    fun correctedFor(windowWidth: Int, windowHeight: Int, areaWidth: Int, areaHeight: Int): Pair<Int, Int>? {
        if (windowWidth <= 0 || windowHeight <= 0 || areaWidth <= 0 || areaHeight <= 0) return null
        if (windowWidth == windowHeight || areaWidth == areaHeight) return null
        val windowLying = windowWidth > windowHeight
        val areaLying = areaWidth > areaHeight
        return if (windowLying == areaLying) null else windowHeight to windowWidth
    }
}
