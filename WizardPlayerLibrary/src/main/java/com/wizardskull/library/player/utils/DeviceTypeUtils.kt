package com.wizardskull.library.player.utils

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration

/**
 * Detección de tipo de dispositivo dentro de la librería.
 *
 * Misma lógica que `DeviceUtils` de la app host, pero sin dependencias hacia ella
 * (la librería es autónoma). Es la ÚNICA fuente de verdad de "¿esto es una TV?"
 * para el player: FullscreenManager y la UI de controles la comparten.
 */
object DeviceTypeUtils {

    /**
     * True si el dispositivo es una TV.
     *
     * Se consultan cuatro señales y basta con que una responda TV, porque ningún
     * indicador es fiable por sí solo: hay cajas Android TV donde
     * `UiModeManager.currentModeType` devuelve NORMAL, y emuladores/dispositivos
     * sin leanback declarado cuya `Configuration` sí reporta TELEVISION.
     */
    fun isTv(context: Context): Boolean {
        return try {
            val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
            val packageManager = context.packageManager

            val modeIsTv = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
            val configIsTv = (context.resources.configuration.uiMode and
                    Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
            val hasLeanback = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
            val hasOldTvFlag = packageManager.hasSystemFeature(PackageManager.FEATURE_TELEVISION)

            modeIsTv || configIsTv || hasLeanback || hasOldTvFlag
        } catch (e: Exception) {
            AppLogger.warning("DeviceTypeUtils", "⚠️ Error detecting TV: ${e.message}")
            false
        }
    }
}
