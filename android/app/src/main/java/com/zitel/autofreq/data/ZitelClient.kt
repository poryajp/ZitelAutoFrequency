package com.zitel.autofreq.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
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
    private val network: NetworkTransport,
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
        private const val HEX_DIGITS = "0123456789abcdef"
    }

    private val endpoint: URL by lazy { URI(address).toURL() }

    @Volatile
    private var sessionId: String = ""

    private var lastUsername: String = DEFAULT_USERNAME
    private var lastPassword: String = DEFAULT_PASSWORD

    private val lock = Mutex()

    // --- public API -------------------------------------------------------

    /** Authenticates and stores the session for subsequent calls. */
    suspend fun login(
        username: String = DEFAULT_USERNAME,
        password: String = DEFAULT_PASSWORD,
    ) = lock.withLock {
        loginUnlocked(username, password)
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
        val resp = postWithReauth(CMD_LOCK_ONE_CELL, "QUERY")
        if (!resp.optBoolean("success")) throw IOException("cell query failed")

        val locked = resp.optString("lockedStatus") == "1"

        var freq = resp.optString("freqPoint")
        var pci = resp.optString("phyCellId")
        if (!locked) {
            val status = statusUnlocked()
            freq = status["EARFCN/ARFCN"]?.takeIf { it.isNotBlank() } ?: freq
            pci = status["Physical CellID"]?.takeIf { it.isNotBlank() } ?: pci
        }

        val frequency = freq.toIntOrNull() ?: throw IOException("bad frequency: $freq")
        val cellId = pci.toIntOrNull() ?: throw IOException("bad cell id: $pci")
        CellInfo(frequency, cellId, locked)
    }

    /** Locks the radio onto the given EARFCN / cell id pair. */
    suspend fun setFrequency(frequency: Int, cellId: Int): Boolean = lock.withLock {
        val resp = postWithReauth(CMD_LOCK_ONE_CELL, "POST") {
            put("freqPoint", frequency)
            put("phyCellId", cellId)
            put("lockedStatus", 1)
        }
        resp.optBoolean("success")
    }

    // --- internals --------------------------------------------------------

    private suspend fun loginUnlocked(username: String, password: String) {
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
        val sid = resp.optString("sessionId")
        if (sid.isEmpty()) throw IOException("modem did not return a session id")

        sessionId = sid
        lastUsername = username
        lastPassword = password
    }

    /**
     * Executes an authenticated command, transparently re-logging in once if
     * the modem rejected the current session.
     */
    private suspend fun postWithReauth(
        cmd: Int,
        method: String,
        extra: JSONObject.() -> Unit = {},
    ): JSONObject {
        val first = post(envelope(cmd, method).apply(extra))
        if (first.optBoolean("success") || sessionId.isEmpty()) return first

        loginUnlocked(lastUsername, lastPassword)
        return post(envelope(cmd, method).apply(extra))
    }

    /** Parses the modem's "key@value$key@value..." status blob. */
    private suspend fun statusUnlocked(): Map<String, String> {
        val resp = postWithReauth(CMD_GET_LTE_STATUS, "POST")
        if (!resp.optBoolean("success")) throw IOException("LTE status request failed")

        val message = resp.optString("message")
        val parsed = message.split('$').mapNotNull { item ->
            val at = item.indexOf('@')
            if (at <= 0) null else item.substring(0, at) to item.substring(at + 1)
        }.toMap()
        if (parsed.isEmpty()) throw IOException("modem returned empty LTE status")
        return parsed
    }

    private suspend fun post(body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val conn = network.open(endpoint).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("Content-Type", "application/json")
        }
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion {
            runCatching { conn.disconnect() }
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code from modem")
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            JSONObject(text)
        } finally {
            cancelHandle?.dispose()
            runCatching { conn.disconnect() }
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

    private fun hash(algorithm: String, s: String): String {
        val bytes = MessageDigest.getInstance(algorithm).digest(s.toByteArray(Charsets.UTF_8))
        val out = CharArray(bytes.size * 2)
        bytes.forEachIndexed { index, b ->
            val v = b.toInt() and 0xff
            out[index * 2] = HEX_DIGITS[v ushr 4]
            out[index * 2 + 1] = HEX_DIGITS[v and 0x0f]
        }
        return String(out)
    }
}
