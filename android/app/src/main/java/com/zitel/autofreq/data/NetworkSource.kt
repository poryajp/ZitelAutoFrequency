package com.zitel.autofreq.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL

/** Abstraction over network transport so Wi-Fi pinning can be tested in isolation. */
interface NetworkTransport {
    val pinned: Boolean
    suspend fun awaitWifi(timeoutMillis: Long = 3_000): Boolean
    fun open(url: URL): HttpURLConnection
    fun createSocket(): Socket
    fun release()
}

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
class NetworkSource(context: Context) : NetworkTransport {

    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val wifiFlow = MutableStateFlow<Network?>(null)
    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            wifiFlow.value = network
        }

        override fun onLost(network: Network) {
            wifiFlow.compareAndSet(network, null)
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
        registered = runCatching { manager.registerNetworkCallback(request, callback) }.isSuccess
    }

    /** True once a Wi-Fi network has been found to pin to. */
    override val pinned: Boolean get() = wifiFlow.value != null

    /** Waits briefly for a Wi-Fi network to appear before failing fast. */
    override suspend fun awaitWifi(timeoutMillis: Long): Boolean {
        if (wifiFlow.value != null) return true
        return withTimeoutOrNull(timeoutMillis) { wifiFlow.filterNotNull().first() } != null
    }

    /** Opens a connection strictly bound to the Wi-Fi network. */
    override fun open(url: URL): HttpURLConnection {
        val network = wifiFlow.value ?: throw IOException("Not connected to Wi-Fi")
        return network.openConnection(url) as HttpURLConnection
    }

    /** Creates an unconnected socket strictly bound to the Wi-Fi network. */
    override fun createSocket(): Socket {
        val network = wifiFlow.value ?: throw IOException("Not connected to Wi-Fi")
        return network.socketFactory.createSocket()
    }

    override fun release() {
        if (registered) {
            registered = false
            runCatching { manager.unregisterNetworkCallback(callback) }
        }
    }
}
