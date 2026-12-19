package com.zitel.autofreq

import com.sun.net.httpserver.HttpServer
import com.zitel.autofreq.data.ScanEngine
import com.zitel.autofreq.data.ScanEvent
import com.zitel.autofreq.data.SpeedTest
import com.zitel.autofreq.data.TestTarget
import com.zitel.autofreq.data.ZitelClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.Executors

class ScanEngineTest {

    private lateinit var server: HttpServer
    private lateinit var pingSocket: ServerSocket
    private lateinit var address: String
    private val setCalls = mutableListOf<Int>()
    private var refuseFinalApply = false
    private var initialLocked = "0"
    private var currentFreq = 42490

    @Before
    fun setUp() {
        pingSocket = ServerSocket(0, 50, InetSocketAddress("127.0.0.1", 0).address)
        Executors.newSingleThreadExecutor().submit {
            while (!pingSocket.isClosed) {
                runCatching { pingSocket.accept().close() }
            }
        }

        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/cgi-bin/http.cgi") { ex ->
            val req = JSONObject(ex.requestBody.bufferedReader().readText())
            val cmd = req.getInt("cmd")
            val method = req.getString("method")
            val resp = JSONObject()

            when (cmd) {
                997 -> {
                    resp.put("success", true)
                    resp.put("message", "SALT")
                }

                100 -> {
                    resp.put("success", true)
                    resp.put("sessionId", "s1")
                }

                82 -> {
                    resp.put("success", true)
                    resp.put("message", "EARFCN/ARFCN@$currentFreq\$Physical CellID@101\$RSRP@-80\$SINR@15\$RSRQ@-10")
                }

                162 -> {
                    if (method == "QUERY") {
                        resp.put("success", true)
                        resp.put("lockedStatus", initialLocked)
                        if (initialLocked == "1") {
                            resp.put("freqPoint", currentFreq.toString())
                            resp.put("phyCellId", "101")
                        }
                    } else {
                        val freq = req.getInt("freqPoint")
                        setCalls += freq
                        if (refuseFinalApply && setCalls.size >= 2) {
                            resp.put("success", false)
                        } else {
                            currentFreq = freq
                            initialLocked = "1"
                            resp.put("success", true)
                        }
                    }
                }
            }
            val bytes = resp.toString().toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        address = "http://127.0.0.1:${server.address.port}/cgi-bin/http.cgi"
    }

    @After
    fun tearDown() {
        server.stop(0)
        runCatching { pingSocket.close() }
    }

    @Test
    fun `refusing final setFrequency emits Failed and uses pinned createSocket`() = runBlocking {
        val network = FakeNetworkTransport()
        val client = ZitelClient(network, address)
        val speedServer = startSpeedServer()
        try {
            refuseFinalApply = true
            initialLocked = "1"
            currentFreq = 42490
            val engine = ScanEngine(
                network = network,
                client = client,
                speedTest = SpeedTest(network, connections = 1, windowMillis = 300),
                frequencies = listOf(42690),
                runsPerFrequency = 1,
                attemptsPerRun = 1,
                settleMillis = 10,
                waitHost = "127.0.0.1",
                waitPort = pingSocket.localPort,
            )

            val events = mutableListOf<ScanEvent>()
            val targetField = TestTarget::class.java.getDeclaredField("urls")
            targetField.isAccessible = true
            val originalUrls = TestTarget.EXTERNAL.urls
            targetField.set(TestTarget.EXTERNAL, listOf("http://127.0.0.1:${speedServer.address.port}/fast"))
            try {
                engine.run(TestTarget.EXTERNAL) { events += it }
            } finally {
                targetField.set(TestTarget.EXTERNAL, originalUrls)
            }

            assertTrue(network.createSocketCalls > 0)
            assertTrue(events.any { it is ScanEvent.Failed })
            assertTrue(events.none { it is ScanEvent.Done })
        } finally {
            speedServer.stop(0)
        }
    }

    @Test
    fun `cancelling before switching away from unlocked cell does not lock`() = runBlocking {
        val network = FakeNetworkTransport()
        val client = ZitelClient(network, address)
        initialLocked = "0"
        val engine = ScanEngine(
            network = network,
            client = client,
            speedTest = SpeedTest(network, connections = 1, windowMillis = 300),
            frequencies = listOf(42690),
            runsPerFrequency = 1,
            attemptsPerRun = 1,
            settleMillis = 10,
            waitHost = "127.0.0.1",
            waitPort = pingSocket.localPort,
        )

        val job = launch {
            engine.run(TestTarget.EXTERNAL) { event ->
                if (event is ScanEvent.Measuring) {
                    this@launch.cancel(CancellationException("user cancelled"))
                }
            }
        }
        job.join()
        assertEquals(emptyList<Int>(), setCalls)
    }

    private fun startSpeedServer(): HttpServer =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = Executors.newCachedThreadPool()
            createContext("/fast") { ex ->
                ex.sendResponseHeaders(200, 0)
                val isFirstFreq = currentFreq == 42490
                val buf = ByteArray(if (isFirstFreq) 32 * 1024 else 4 * 1024) { 1 }
                val delayMs = if (isFirstFreq) 5L else 30L
                try {
                    ex.responseBody.use { out ->
                        repeat(100) {
                            out.write(buf)
                            out.flush()
                            Thread.sleep(delayMs)
                        }
                    }
                } catch (_: Exception) {
                }
            }
            start()
        }
}
