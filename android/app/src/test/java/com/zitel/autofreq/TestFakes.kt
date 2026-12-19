package com.zitel.autofreq

import com.zitel.autofreq.data.ModemSettings
import com.zitel.autofreq.data.ModemSettingsStore
import com.zitel.autofreq.data.NetworkTransport
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL

class FakeNetworkTransport(
    var wifiAvailable: Boolean = true,
) : NetworkTransport {

    var createSocketCalls = 0
        private set

    var released = false
        private set

    override val pinned: Boolean
        get() = wifiAvailable

    override suspend fun awaitWifi(timeoutMillis: Long): Boolean = wifiAvailable

    override fun open(url: URL): HttpURLConnection {
        if (!wifiAvailable) throw IOException("Not connected to Wi-Fi")
        return url.openConnection() as HttpURLConnection
    }

    override fun createSocket(): Socket {
        createSocketCalls++
        if (!wifiAvailable) throw IOException("Not connected to Wi-Fi")
        return Socket()
    }

    override fun release() {
        released = true
    }
}

class InMemorySettingsStore(
    initial: ModemSettings = ModemSettings(),
) : ModemSettingsStore {
    var current: ModemSettings = initial
        private set

    override fun load(): ModemSettings = current

    override fun save(settings: ModemSettings) {
        current = settings
    }
}
