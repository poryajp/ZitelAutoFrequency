package com.zitel.autofreq.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.net.HttpURLConnection
import java.net.URL

/**
 * Opens every connection on the Wi-Fi network rather than whatever Android
 * considers the default route.
 *
 * This matters because changing the modem's frequency drops its uplink for a
 * few seconds. Android notices the Wi-Fi has stopped carrying internet,
 * demotes it, and moves the default route to mobile data. Without pinning,
 * two things go wrong: sockets opened during the switch time out, and — worse
 * — a speed test that does connect would be measuring the phone's SIM data
 * instead of the modem, spending the user's mobile quota to produce a number
 * that says nothing about the frequency being tested.
 */
class NetworkSource(context: Context) {

    private val manager = context.getSystemService(ConnectivityManager::class.java)

    @Volatile
    private var wifi: Network? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            wifi = network
        }

        override fun onLost(network: Network) {
            if (wifi == network) wifi = null
        }
    }

    init {
        // NET_CAPABILITY_INTERNET is deliberately removed: while the modem is
        // re-attaching, its Wi-Fi has no internet, and a request that insists
        // on internet would drop exactly the network we need to keep.
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { manager.registerNetworkCallback(request, callback) }
    }

    /** True once a Wi-Fi network has been found to pin to. */
    val pinned: Boolean get() = wifi != null

    /** Opens a connection bound to the Wi-Fi network when one is available. */
    fun open(url: URL): HttpURLConnection {
        val network = wifi
        val connection = network?.openConnection(url) ?: url.openConnection()
        return connection as HttpURLConnection
    }

    fun release() {
        runCatching { manager.unregisterNetworkCallback(callback) }
    }
}
