package com.wizardskull.library.player.utils

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

@Composable
fun SetupFullscreenLandscape(context: Context) {
    val activity = context as? Activity

    SideEffect {
        activity?.let { act ->
            FullscreenManager.setupFullscreenMode(act, keepScreenOn = true)
        }
    }
}
