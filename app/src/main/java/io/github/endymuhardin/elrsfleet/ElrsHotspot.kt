package io.github.endymuhardin.elrsfleet

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Handler
import android.os.PatternMatcher

/** Joins a device's own access point. All callbacks arrive on [handler]. */
class ElrsHotspot(context: Context, private val handler: Handler) {

    interface Listener {
        fun onJoined(network: Network)
        fun onUnavailable()
        fun onLost()
    }

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var callback: ConnectivityManager.NetworkCallback? = null

    fun join(listener: Listener) {
        check(callback == null) { "A hotspot request is already active" }
        val specifier = WifiNetworkSpecifier.Builder()
            .setSsidPattern(PatternMatcher(SSID_PREFIX, PatternMatcher.PATTERN_PREFIX))
            .setWpa2Passphrase(PASSWORD)
            .build()
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifier)
            .build()
        val created = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (callback === this) listener.onJoined(network)
            }

            override fun onUnavailable() {
                // The system has already dropped the request.
                if (callback === this) {
                    callback = null
                    listener.onUnavailable()
                }
            }

            override fun onLost(network: Network) {
                if (callback === this) listener.onLost()
            }
        }
        callback = created
        connectivity.requestNetwork(request, created, handler)
    }

    /** Releasing the request makes Android leave the hotspot. */
    fun leave() {
        val active = callback ?: return
        callback = null
        connectivity.unregisterNetworkCallback(active)
    }

    private companion object {
        const val SSID_PREFIX = "ExpressLRS "
        const val PASSWORD = "expresslrs"
    }
}
