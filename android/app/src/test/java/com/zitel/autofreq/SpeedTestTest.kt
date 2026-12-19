package com.zitel.autofreq

import com.sun.net.httpserver.HttpServer
import com.zitel.autofreq.data.SpeedTest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class SpeedTestTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val primaryHits = AtomicInteger(0)
    private val fallbackHits = AtomicInteger(0)
    private val rateLimitedHits = AtomicInteger(0)

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()

        server.createContext("/primary") { ex ->
            primaryHits.incrementAndGet()
            ex.sendResponseHeaders(200, 0)
            val chunk = ByteArray(16 * 1024) { 0x5A }
            try {
                ex.responseBody.use { out ->
                    repeat(200) {
                        out.write(chunk)
                        out.flush()
                        Thread.sleep(15)
                    }
                }
            } catch (_: Exception) {
                // Client disconnected at window end or probe end.
            }
        }

        server.createContext("/fallback") { ex ->
            fallbackHits.incrementAndGet()
            ex.sendResponseHeaders(200, 0)
            val chunk = ByteArray(16 * 1024) { 0x3C }
            try {
                ex.responseBody.use { out ->
                    repeat(200) {
                        out.write(chunk)
                        out.flush()
                        Thread.sleep(15)
                    }
                }
            } catch (_: Exception) {
            }
        }

        server.createContext("/early-eof") { ex ->
            val body = "<html>Captive portal</html>".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }

        server.createContext("/429") { ex ->
            rateLimitedHits.incrementAndGet()
            ex.sendResponseHeaders(429, -1)
            ex.close()
        }

        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `selectSource picks primary and never touches fallback`() = runBlocking {
        val speedTest = SpeedTest(
            network = FakeNetworkTransport(),
            connections = 2,
            windowMillis = 400,
            setupTimeoutMillis = 5_000,
        )

        val selected = speedTest.selectSource(listOf("$baseUrl/primary", "$baseUrl/fallback"))
        assertEquals("$baseUrl/primary", selected)
        assertTrue(primaryHits.get() >= 2)
        assertEquals(0, fallbackHits.get())
    }

    @Test
    fun `selectSource falls back immediately on HTTP 429`() = runBlocking {
        val speedTest = SpeedTest(
            network = FakeNetworkTransport(),
            connections = 2,
            windowMillis = 400,
            setupTimeoutMillis = 5_000,
        )

        val selected = speedTest.selectSource(listOf("$baseUrl/429", "$baseUrl/fallback"))
        assertEquals("$baseUrl/fallback", selected)
        assertTrue(rateLimitedHits.get() > 0)
        // Definitive 4xx should not trigger a second probe cycle.
        assertTrue(rateLimitedHits.get() <= 2)
    }

    @Test
    fun `measureUrl returns positive rate and rejects early EOF`() = runBlocking {
        val speedTest = SpeedTest(
            network = FakeNetworkTransport(),
            connections = 2,
            windowMillis = 400,
            setupTimeoutMillis = 5_000,
        )

        val mbps = speedTest.measureUrl("$baseUrl/primary")
        assertTrue("Expected positive Mbps, got $mbps", mbps > 0.0)

        var threw = false
        try {
            speedTest.measureUrl("$baseUrl/early-eof")
        } catch (_: IOException) {
            threw = true
        }
        assertTrue("Expected IOException on early EOF", threw)
    }
}
