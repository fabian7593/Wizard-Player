package com.wizardskull.example

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import com.wizardskull.example.home.HomeScreen
import com.wizardskull.example.player.DemoPlayer
import com.wizardskull.example.player.FloatingWindow
import com.wizardskull.example.ui.theme.WizardPlayerTheme
import com.wizardskull.library.player.utils.DeviceTypeUtils
import com.wizardskull.library.player.utils.FullscreenManager

/**
 * Wizard Player's demo: a home screen to try every setting of the player, and the player itself.
 * Its `configChanges` in the manifest matter: turning the phone must not recreate the activity
 * while a video plays.
 */
class MainActivity : ComponentActivity() {

    private val floatingWindow by lazy { FloatingWindow(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isTv = DeviceTypeUtils.isTv(this)

        setContent {
            val state = rememberSaveable(saver = DemoState.Saver) { DemoState(DemoState.defaultConfig(this)) }
            val canFloat = remember { FloatingWindow.isAvailable(this) }
            val playing = state.playing

            SideEffect { floatingWindow.isEnabled = canFloat && state.hasFloatingWindow && playing != null }

            WizardPlayerTheme {
                if (playing != null) {
                    DemoPlayer(playing, state, floatingWindow)
                } else {
                    LaunchedEffect(Unit) { leaveFullscreen(isTv) }
                    HomeScreen(state, isTv)
                }
            }
        }
    }

    /** The player sets the window up for itself (landscape, no bars, screen on); the home screen undoes it. */
    private fun leaveFullscreen(isTv: Boolean) {
        FullscreenManager.setupFullscreenMode(
            this,
            keepScreenOn = false,
            lockLandscape = false,
            showStatusBar = true,
            consumeInsets = false
        )
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (!isTv) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    // ── Floating window ──

    /** The user goes to the phone's home screen: the video follows in the floating window. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        floatingWindow.open()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        floatingWindow.onModeChanged(isInPictureInPictureMode)
    }

    override fun onResume() {
        super.onResume()
        floatingWindow.onResumed()
    }
}
