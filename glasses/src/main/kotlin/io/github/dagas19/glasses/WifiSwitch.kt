package io.github.dagas19.glasses

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Handler

/** Switches Wi-Fi on and tells when the glasses are in a network. */
class WifiSwitch(context: Context, handler: Handler, private val out: (there: Boolean) -> Unit) {
    private val wifi = context.getSystemService(WifiManager::class.java)
    private val networks = mutableSetOf<Network>()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            networks += network
            out(true)
        }

        /** On a change of network the new one comes before the old one goes. */
        override fun onLost(network: Network) {
            networks -= network
            out(networks.isNotEmpty())
        }
    }

    init {
        // A network without internet counts too: the hub can be reached at home.
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        context.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(request, callback, handler)
    }

    /** Works only because the app targets Android 9. The glasses switch Wi-Fi off by themselves. */
    @Suppress("DEPRECATION")
    fun on() {
        if (!wifi.isWifiEnabled) wifi.setWifiEnabled(true)
    }
}
