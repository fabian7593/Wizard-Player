package com.wizardskull.library.player.utils

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.WeakHashMap

/**
 * Gestor centralizado de configuración de pantalla completa
 * Evita duplicación de código y asegura configuración consistente
 * IMPORTANTE: 
 * - TV: Oculta todas las barras (no hay botones físicos)
 * - Mobile/Tablet: Oculta status bar, hace navigation bar transparente (mantiene botones accesibles)
 */
object FullscreenManager {

    /** What the last [setupFullscreenMode] asked for each activity, for [reaffirmFullscreenMode]. */
    private data class BarsOptions(val showStatusBar: Boolean)

    private val lastOptions = WeakHashMap<Activity, BarsOptions>()

    /**
     * Configuración inteligente de pantalla completa según tipo de dispositivo
     * - TV: Oculta status bar y navigation bar completamente
     * - Mobile/Tablet: Oculta status bar, navigation bar transparente (botones accesibles)
     * 
     * @param activity La actividad donde aplicar la configuración
     * @param keepScreenOn Si mantener la pantalla encendida (default: true)
     * @param lockLandscape asks for landscape (default: true). An app that decides its own
     *  orientation passes false and requests it itself
     * @param showStatusBar phone or tablet only: keeps the status bar visible (default: false)
     * @param consumeInsets phone or tablet only: consumes every inset at the root, so Compose
     *  draws edge to edge and sees no bars (default: true). False lets the content pad itself
     */
    fun setupFullscreenMode(
        activity: Activity,
        keepScreenOn: Boolean = true,
        lockLandscape: Boolean = true,
        showStatusBar: Boolean = false,
        consumeInsets: Boolean = true
    ) {
        try {
            // Detectar tipo de dispositivo
            val isTv = isActuallyTv(activity)
            
            // Orientación landscape
            if (lockLandscape) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }

            // Mantener pantalla encendida si se solicita
            if (keepScreenOn) {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }

            // Barras del sistema transparentes, de borde a borde (2026-10-31, Play Console): antes
            // con window.statusBarColor / navigationBarColor, que Android 15 ignora y Play marca como
            // obsoletas. enableEdgeToEdge las deja transparentes en todas las versiones (con
            // íconos claros, como isAppearanceLight* = false abajo).
            (activity as? ComponentActivity)?.enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
            )
            WindowCompat.setDecorFitsSystemWindows(activity.window, false)

            // También bajo el notch o la cámara
            extendIntoCutout(activity.window)

            // Desactivar contraste de navigation bar (Android 10+)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try { 
                    activity.window.isNavigationBarContrastEnforced = false 
                } catch (_: Throwable) {}
            }

            // Configurar controller de window insets
            val controller = WindowInsetsControllerCompat(activity.window, activity.window.decorView)

            // Configuración de apariencia
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false

            // Configuración diferenciada por tipo de dispositivo
            if (isTv) {
                // TV: Ocultar TODAS las barras del sistema (no hay botones físicos)
                controller.hide(
                    WindowInsetsCompat.Type.statusBars() or 
                    WindowInsetsCompat.Type.navigationBars() or
                    WindowInsetsCompat.Type.systemGestures() or
                    WindowInsetsCompat.Type.mandatorySystemGestures()
                )
                
                // Consumir todos los window insets en TV
                ViewCompat.setOnApplyWindowInsetsListener(activity.window.decorView) { _, _ ->
                    WindowInsetsCompat.CONSUMED
                }
            } else {
                // Mobile/Tablet: Ocultar SOLO status bar (o mostrarla, si se pide)
                // Navigation bar se mantiene transparente pero accesible
                if (showStatusBar) {
                    controller.show(WindowInsetsCompat.Type.statusBars())
                } else {
                    controller.hide(WindowInsetsCompat.Type.statusBars())
                }

                if (consumeInsets) {
                    // Consumir todos los insets para que Compose dibuje edge-to-edge
                    // Esto hace que el contenido se dibuje detrás de la navigation bar
                    ViewCompat.setOnApplyWindowInsetsListener(activity.window.decorView) { _, _ ->
                        WindowInsetsCompat.CONSUMED
                    }
                } else {
                    // The bars reach Compose: the content pads itself from them
                    ViewCompat.setOnApplyWindowInsetsListener(activity.window.decorView, null)
                    ViewCompat.requestApplyInsets(activity.window.decorView)
                }
            }
            synchronized(lastOptions) { lastOptions[activity] = BarsOptions(showStatusBar) }

            // Comportamiento: mostrar barras temporalmente al hacer swipe
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        } catch (e: Exception) {
            AppLogger.warning("FullscreenManager", "⚠️ Error configuring fullscreen mode: ${e.message}")
        }
    }

    /**
     * The window also draws under the notch or the camera, on every edge (Android 11+), as the
     * player always did. 2026-10-31: SHORT_EDGES is deprecated in Android 15 (Play Console flags
     * it); ALWAYS is its replacement. Below Android 11 the window keeps the system's default.
     */
    fun extendIntoCutout(window: Window) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
    }

    /**
     * Detecta si el dispositivo es realmente una TV.
     * Delega en [DeviceTypeUtils] para que la detección sea idéntica en todo el player.
     */
    private fun isActuallyTv(context: Context): Boolean = DeviceTypeUtils.isTv(context)

    /**
     * Reafirmar configuración de pantalla completa (útil en onWindowFocusChanged)
     * Respeta la configuración diferenciada por tipo de dispositivo
     * @param activity La actividad donde reafirmar la configuración
     */
    fun reaffirmFullscreenMode(activity: Activity) {
        try {
            val isTv = isActuallyTv(activity)
            val controller = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
            
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
            
            if (isTv) {
                // TV: Ocultar todas las barras
                controller.hide(
                    WindowInsetsCompat.Type.statusBars() or 
                    WindowInsetsCompat.Type.navigationBars()
                )
            } else {
                // Mobile/Tablet: Solo ocultar status bar, salvo que la última configuración la muestre
                val showStatusBar = synchronized(lastOptions) { lastOptions[activity]?.showStatusBar } ?: false
                if (!showStatusBar) controller.hide(WindowInsetsCompat.Type.statusBars())
            }
            
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } catch (e: Exception) {
            AppLogger.warning("FullscreenManager", "⚠️ Error reaffirming fullscreen mode: ${e.message}")
        }
    }
}