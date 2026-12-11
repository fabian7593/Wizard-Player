package com.example.vlc.utils

import android.Manifest
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.annotation.RequiresPermission
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

object NetworkMonitor {
    private val _isConnected = MutableStateFlow(true)
    val isConnected: StateFlow<Boolean> get() = _isConnected

    /** Prevents registering multiple callbacks on repeated start() calls */
    private var callbackRegistered = false

    /** Reference to ConnectivityManager for active checks */
    private var connectivityManager: ConnectivityManager? = null

    @RequiresPermission(Manifest.permission.ACCESS_NETWORK_STATE)
    fun start(context: Context) {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        connectivityManager = cm

        // Only register the callback once — NetworkMonitor is a singleton and
        // registering multiple callbacks causes race conditions where the last
        // onLost can override a later onAvailable from a different callback.
        if (!callbackRegistered) {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()

            cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    _isConnected.value = true
                }

                override fun onLost(network: Network) {
                    // Before marking as disconnected, verify there isn't another active network.
                    // On devices with multiple networks (WiFi + cellular), losing one doesn't
                    // mean we lost all connectivity.
                    val stillConnected = checkActiveConnection(cm)
                    _isConnected.value = stillConnected
                }

                override fun onUnavailable() {
                    _isConnected.value = false
                }
            })
            callbackRegistered = true
        }

        // Always do a manual check on start to correct any stale state
        _isConnected.value = checkActiveConnection(cm)
    }

    /**
     * Force a synchronous connectivity re-check.
     * Call this when you suspect the cached state might be stale (e.g., player
     * controls have been disabled for too long).
     */
    @RequiresPermission(Manifest.permission.ACCESS_NETWORK_STATE)
    fun recheckConnection() {
        val cm = connectivityManager ?: return
        _isConnected.value = checkActiveConnection(cm)
    }

    /**
     * Checks the active network for internet capability.
     */
    private fun checkActiveConnection(cm: ConnectivityManager): Boolean {
        return try {
            val network = cm.activeNetwork
            val capabilities = cm.getNetworkCapabilities(network)
            capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        } catch (_: Exception) {
            false
        }
    }
}
