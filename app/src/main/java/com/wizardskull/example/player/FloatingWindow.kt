package com.wizardskull.example.player

import android.app.Activity
import android.app.AppOpsManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Process
import android.util.Rational
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.wizardskull.example.R
import com.wizardskull.library.player.PlayerRemote
import com.wizardskull.library.player.utils.DeviceTypeUtils

/**
 * Picture-in-picture around Wizard Player. The library only needs to know that the window is open
 * (it hides its controls) and gives a [PlayerRemote] for the window's own buttons; opening the
 * window and drawing those buttons is Android's and the app's business, so it lives here.
 */
class FloatingWindow(private val activity: Activity) {

    /** The player is inside the floating window. */
    var isOpen by mutableStateOf(false)
        private set

    /** The setting is on and this device can do it. */
    var isEnabled by mutableStateOf(false)

    private var remote: PlayerRemote? = null
    private var isOpening = false

    private val buttons = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (val seconds = intent.getIntExtra(EXTRA_SEEK, 0)) {
                0 -> remote?.togglePlayPause()
                else -> remote?.seekBy(seconds)
            }
        }
    }

    fun attach(remote: PlayerRemote) {
        this.remote = remote
    }

    /** From the player's button, or when the user goes to the phone's home screen. */
    fun open() {
        if (!isEnabled || isOpen || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        isOpening = activity.enterPictureInPictureMode(params())
    }

    /** Asked by the player when the activity pauses: going into the window is not leaving. */
    fun keepsPlaying(): Boolean = isOpen || isOpening

    /** From the activity's onPictureInPictureModeChanged. */
    fun onModeChanged(isInPictureInPicture: Boolean) {
        if (isInPictureInPicture == isOpen) return
        isOpen = isInPictureInPicture
        isOpening = false
        if (isInPictureInPicture) {
            ContextCompat.registerReceiver(
                activity, buttons, IntentFilter(ACTION_BUTTON), ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } else {
            activity.unregisterReceiver(buttons)
        }
    }

    /** From the activity's onResume: the window did not open after all. */
    fun onResumed() {
        isOpening = false
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun params(): PictureInPictureParams = PictureInPictureParams.Builder()
        .setAspectRatio(Rational(16, 9))
        .setActions(
            listOf(
                button(R.drawable.ic_replay_10, activity.getString(R.string.player_rewind, 10), seconds = -10),
                button(R.drawable.ic_play_pause, activity.getString(R.string.play_pause), seconds = 0),
                button(R.drawable.ic_forward_10, activity.getString(R.string.player_forward, 10), seconds = 10)
            )
        )
        .build()

    @RequiresApi(Build.VERSION_CODES.O)
    private fun button(icon: Int, label: String, seconds: Int): RemoteAction {
        val intent = Intent(ACTION_BUTTON).setPackage(activity.packageName).putExtra(EXTRA_SEEK, seconds)
        val tap = PendingIntent.getBroadcast(
            activity, seconds, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return RemoteAction(Icon.createWithResource(activity, icon), label, label, tap)
    }

    companion object {
        private const val ACTION_BUTTON = "com.wizardskull.example.FLOATING_WINDOW_BUTTON"
        private const val EXTRA_SEEK = "seek_seconds"

        /** Android 8 or later, not a TV, and not turned off for this app in Android's settings. */
        fun isAvailable(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
            if (DeviceTypeUtils.isTv(context)) return false
            if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return true
            @Suppress("DEPRECATION") // Its replacement needs Android 10
            val mode = appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_PICTURE_IN_PICTURE, Process.myUid(), context.packageName
            )
            return mode == AppOpsManager.MODE_ALLOWED
        }
    }
}
