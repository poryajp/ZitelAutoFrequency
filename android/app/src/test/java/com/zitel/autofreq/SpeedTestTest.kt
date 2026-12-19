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
    private val goodHits = AtomicInteger(0)
    private val rateLimitedHits = AtomicInteger(0)

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()

        server.createContext("/stream") { ex ->
            goodHits.incrementAndGet()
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
                // Client disconnected at window end.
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
    fun `rejects early EOF and 429 then remembers sticky working URL`() = runBlocking {
        val speedTest = SpeedTest(
            network = FakeNetworkTransport(),
            connections = 2,
            windowMillis = 400,
            setupTimeoutMillis = 5_000,
        )

        val first = speedTest.measure(listOf("$baseUrl/429", "$baseUrl/stream"))
        assertTrue("Expected positive Mbps, got $first", first > 0.0)
        val hitsBeforeSticky = rateLimitedHits.get()
        assertTrue(hitsBeforeSticky > 0)

        // Second call should try /stream first (sticky) and not hit /429 again.
        val second = speedTest.measure(listOf("$baseUrl/429", "$baseUrl/stream"))
        assertTrue(second > 0.0)
        assertEquals(hitsBeforeSticky, rateLimitedHits.get())
    }

    @Test(expected = IOException::class)
    fun `early EOF 200 OK page is rejected`() {
        runBlocking {
            val speedTest = SpeedTest(
                network = FakeNetworkTransport(),
                connections = 2,
                windowMillis = 400,
                setupTimeoutMillis = 5_000,
            )
            speedTest.measure(listOf("$baseUrl/early-eof"))
        }
    }
}
