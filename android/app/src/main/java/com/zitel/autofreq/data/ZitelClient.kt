package com.zitel.autofreq.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.random.Random

/**
 * Client for the Zitel modem's cgi-bin/http.cgi JSON API — a Kotlin port of
 * the Go implementation, which in turn follows the original C# ZitelUtilLib.
 *
 * The live signal poll and a running scan share one instance, so every
 * exchange is serialised: the modem is a small embedded device, and
 * interleaving would also let one call observe another's half-built session.
 * The lock is not reentrant, hence the unlocked private helpers.
 */
class ZitelClient(
    private val network: NetworkSource,
    private val address: String = DEFAULT_ADDRESS,
) {

    companion object {
        const val DEFAULT_ADDRESS = "http://192.168.0.254/cgi-bin/http.cgi"
        const val DEFAULT_USERNAME = "farabord"
        const val DEFAULT_PASSWORD = "farabord"

        private const val CMD_GET_LTE_STATUS = 82
        private const val CMD_LOCK_ONE_CELL = 162
        private const val CMD_LOGIN = 100
        private const val CMD_CREATE_RANDOM_SALT = 997
    }

    @Volatile
    private var sessionId: String = ""

    private val lock = Mutex()

    // --- public API -------------------------------------------------------

    /** Authenticates and stores the session for subsequent calls. */
    suspend fun login(
        username: String = DEFAULT_USERNAME,
        password: String = DEFAULT_PASSWORD,
    ) = lock.withLock {
        // The throwaway id used during the handshake stays local, so a
        // concurrent call never sees a half-established session.
        val handshake = sha256((Random.nextInt() and 0x7fffffff).toString())

        val salt = post(envelope(CMD_CREATE_RANDOM_SALT, "POST", session = "")).optString("message")
        if (salt.isEmpty()) throw IOException("modem did not return a salt")

        val body = envelope(CMD_LOGIN, "POST", session = handshake).apply {
            put("username", username)
            put("passwd", sha256(salt + md5(password)))
        }

        val resp = post(body)
        if (!resp.optBoolean("success")) throw IOException("authentication failed")
        sessionId = resp.optString("sessionId")
    }

    /** Everything GET_LTE_STATUS exposes, as a key/value map. */
    suspend fun lteStatus(): Map<String, String> = lock.withLock { statusUnlocked() }

    /** The live radio reading. */
    suspend fun signal(): Signal = Signal.from(lteStatus())

    /**
     * The currently active cell. When no cell is locked the LOCK_ONE_CELL
     * query omits the frequency and cell id, so those fall back to
     * GET_LTE_STATUS.
     */
    suspend fun currentCell(): CellInfo = lock.withLock {
        val resp = post(envelope(CMD_LOCK_ONE_CELL, "QUERY"))
        val locked = resp.optString("lockedStatus") == "1"

        var freq = resp.optString("freqPoint")
        var pci = resp.optString("phyCellId")
        if (!locked) {
            val status = statusUnlocked()
            freq = status["EARFCN/ARFCN"] ?: freq
            pci = status["Physical CellID"] ?: pci
        }

        val frequency = freq.toIntOrNull() ?: throw IOException("bad frequency: $freq")
        val cellId = pci.toIntOrNull() ?: throw IOException("bad cell id: $pci")
        CellInfo(frequency, cellId, locked)
    }

    /** Locks the radio onto the given EARFCN / cell id pair. */
    suspend fun setFrequency(frequency: Int, cellId: Int): Boolean = lock.withLock {
        val body = envelope(CMD_LOCK_ONE_CELL, "POST").apply {
            put("freqPoint", frequency)
            put("phyCellId", cellId)
            put("lockedStatus", 1)
        }
        post(body).optBoolean("success")
    }

    // --- internals --------------------------------------------------------

    /** Parses the modem's "key@value$key@value..." status blob. */
    private suspend fun statusUnlocked(): Map<String, String> {
        val message = post(envelope(CMD_GET_LTE_STATUS, "POST")).optString("message")
        return message.split('$').mapNotNull { item ->
            val at = item.indexOf('@')
            if (at <= 0) null else item.substring(0, at) to item.substring(at + 1)
        }.toMap()
    }

    private suspend fun post(body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val conn = network.open(URL(address)).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    private fun envelope(cmd: Int, method: String, session: String = sessionId) = JSONObject().apply {
        put("cmd", cmd)
        put("method", method)
        put("sessionId", session)
        put("language", "EN")
    }

    private fun sha256(s: String) = hash("SHA-256", s)

    private fun md5(s: String) = hash("MD5", s)

    private fun hash(algorithm: String, s: String): String =
        MessageDigest.getInstance(algorithm)
            .digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
