package com.zitel.autofreq

import com.sun.net.httpserver.HttpServer
import com.zitel.autofreq.data.ZitelClient
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class ZitelClientTest {

    private lateinit var server: HttpServer
    private lateinit var address: String
    private val expireNextSession = AtomicBoolean(false)
    private val loginCount = AtomicInteger(0)
    private var currentSession = "sess-1"
    private var lockedStatus = "1"
    private var currentFreq = 42690
    private var currentPci = 101

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/cgi-bin/http.cgi") { ex ->
            val req = JSONObject(ex.requestBody.bufferedReader().readText())
            val cmd = req.getInt("cmd")
            val method = req.getString("method")
            val sid = req.optString("sessionId")

            val resp = JSONObject()
            when (cmd) {
                997 -> {
                    resp.put("success", true)
                    resp.put("message", "SALT123")
                }

                100 -> {
                    val expected = sha256("SALT123" + md5("farabord"))
                    if (req.optString("username") == "farabord" && req.optString("passwd") == expected) {
                        val n = loginCount.incrementAndGet()
                        currentSession = "sess-$n"
                        resp.put("success", true)
                        resp.put("sessionId", currentSession)
                    } else {
                        resp.put("success", false)
                    }
                }

                82 -> {
                    if (expireNextSession.compareAndSet(true, false) || sid != currentSession) {
                        resp.put("success", false)
                    } else {
                        resp.put("success", true)
                        resp.put(
                            "message",
                            "RSRP@-82\$RSRQ@-11\$SINR@18\$Frequency Band@42\$EARFCN/ARFCN@$currentFreq\$Physical CellID@$currentPci\$Downlink Bandwidth@20\$DL_MCS@64QAM",
                        )
                    }
                }

                162 -> {
                    if (sid != currentSession) {
                        resp.put("success", false)
                    } else if (method == "QUERY") {
                        resp.put("success", true)
                        resp.put("lockedStatus", lockedStatus)
                        if (lockedStatus == "1") {
                            resp.put("freqPoint", currentFreq.toString())
                            resp.put("phyCellId", currentPci.toString())
                        }
                    } else {
                        currentFreq = req.getInt("freqPoint")
                        currentPci = req.getInt("phyCellId")
                        lockedStatus = "1"
                        resp.put("success", true)
                    }
                }

                else -> resp.put("success", false)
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
    }

    @Test
    fun `login, signal, unlocked cell fallback, and auto reauth work`() = runTest {
        val client = ZitelClient(FakeNetworkTransport(), address)
        client.login("farabord", "farabord")

        lockedStatus = "0"
        val unlockedCell = client.currentCell()
        assertFalse(unlockedCell.locked)
        assertEquals(42690, unlockedCell.frequency)
        assertEquals(101, unlockedCell.cellId)

        expireNextSession.set(true)
        val signal = client.signal()
        assertEquals(-82, signal.rsrp)
        assertEquals(2, loginCount.get())

        assertTrue(client.setFrequency(42890, 101))
        val lockedCell = client.currentCell()
        assertTrue(lockedCell.locked)
        assertEquals(42890, lockedCell.frequency)
    }

    @Test(expected = IOException::class)
    fun `failed login throws IOException`() = runTest {
        val client = ZitelClient(FakeNetworkTransport(), address)
        client.login("farabord", "wrong")
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun md5(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
