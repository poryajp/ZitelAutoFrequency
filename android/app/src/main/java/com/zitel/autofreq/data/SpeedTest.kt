package com.zitel.autofreq.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Measures download bandwidth over several concurrent HTTP connections.
 *
 * Setup is deliberately outside the measured window: every connection is
 * opened first, and only once all of them are streaming does the clock start
 * and byte counting begin. On a link that has just re-attached after a
 * frequency change, setup can take seconds — charging that to the window
 * would penalise every candidate frequency against the one already running.
 *
 * Nothing is written to storage; bytes are counted and discarded.
 */
class SpeedTest(
    private val network: NetworkTransport,
    private val connections: Int = 4,
    private val windowMillis: Long = 7_000,
    private val setupTimeoutMillis: Long = 30_000,
) {

    @Volatile
    private var lastWorkingUrl: String? = null

    /**
     * Aggregate download rate in megabits per second. Sources are tried in
     * order (starting with whichever worked most recently) until one serves
     * every connection.
     */
    suspend fun measure(
        urls: List<String>,
        onProgress: suspend (mbps: Double, fraction: Float) -> Unit = { _, _ -> },
    ): Double {
        val sticky = lastWorkingUrl
        val ordered = if (sticky != null && sticky in urls) {
            listOf(sticky) + urls.filter { it != sticky }
        } else {
            urls
        }

        var lastError: Exception? = null
        for (url in ordered) {
            try {
                val mbps = measureOne(url, onProgress)
                lastWorkingUrl = url
                return mbps
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IOException("no speed test source configured")
    }

    private suspend fun measureOne(
        url: String,
        onProgress: suspend (Double, Float) -> Unit,
    ): Double = coroutineScope {
        val parsedUrl = URI(url).toURL()
        val total = AtomicLong(0)
        val remaining = AtomicLong(connections.toLong())
        val startedAt = AtomicLong(0)
        val stoppedAt = AtomicLong(0)
        val windowEnded = AtomicBoolean(false)
        val open = CompletableDeferred<Unit>()
        val activeConns = CopyOnWriteArrayList<HttpURLConnection>()

        fun closeAll() {
            activeConns.forEach { runCatching { it.disconnect() } }
        }

        val scopeCancel = coroutineContext[Job]?.invokeOnCompletion { closeAll() }

        val workers = (1..connections).map {
            async(Dispatchers.IO) {
                if (!isActive) return@async
                val conn = network.open(parsedUrl).apply {
                    connectTimeout = 12_000
                    // A read that stalls this long inside a 7s window means the
                    // connection is dead; failing fast lets the caller retry
                    // instead of hanging on a link that is still settling.
                    readTimeout = 8_000
                    instanceFollowRedirects = true
                    setRequestProperty("Accept-Encoding", "identity")
                }
                activeConns.add(conn)
                if (!isActive || windowEnded.get()) {
                    activeConns.remove(conn)
                    runCatching { conn.disconnect() }
                    return@async
                }

                try {
                    if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                        throw IOException("HTTP ${conn.responseCode} from ${parsedUrl.host}")
                    }

                    // The last connection to become ready starts the clock and
                    // releases the rest, so all of them share one window.
                    if (remaining.decrementAndGet() == 0L) {
                        startedAt.set(System.nanoTime())
                        open.complete(Unit)
                    }
                    open.await()

                    val buffer = ByteArray(64 * 1024)
                    try {
                        conn.inputStream.use { stream ->
                            while (isActive && !windowEnded.get()) {
                                val read = stream.read(buffer)
                                if (read < 0) {
                                    if (!windowEnded.get()) {
                                        throw IOException("connection closed early from ${parsedUrl.host}")
                                    }
                                    break
                                }
                                total.addAndGet(read.toLong())
                            }
                        }
                    } catch (e: IOException) {
                        if (!windowEnded.get()) throw e
                    }
                } finally {
                    activeConns.remove(conn)
                    runCatching { conn.disconnect() }
                }
            }
        }

        val setupGuard = launch {
            delay(setupTimeoutMillis)
            if (!open.isCompleted) {
                closeAll()
                throw IOException("timed out establishing connections")
            }
        }

        val windowGuard = launch {
            open.await()
            setupGuard.cancel()
            delay(windowMillis)
            stoppedAt.compareAndSet(0L, System.nanoTime())
            windowEnded.set(true)
            closeAll()
        }

        val ticker = launch {
            open.await()
            val start = startedAt.get()
            val windowSeconds = windowMillis / 1000.0
            while (isActive && !windowEnded.get()) {
                delay(100)
                if (windowEnded.get()) break
                val elapsed = (System.nanoTime() - start) / 1e9
                if (elapsed > 0) {
                    onProgress(
                        total.get() * 8.0 / 1_000_000.0 / elapsed,
                        (elapsed / windowSeconds).coerceIn(0.0, 1.0).toFloat(),
                    )
                }
            }
        }

        try {
            // A failing connection cancels its siblings through structured
            // concurrency, so a source that cannot serve all of them is rejected
            // rather than measured at reduced concurrency.
            workers.awaitAll()
        } finally {
            setupGuard.cancel()
            windowGuard.cancel()
            ticker.cancel()
            closeAll()
            scopeCancel?.dispose()
        }

        val start = startedAt.get()
        val end = stoppedAt.get().let { if (it > 0L) it else System.nanoTime() }
        val elapsed = if (start == 0L) 0.0 else (end - start) / 1e9
        val bytes = total.get()
        if (bytes == 0L || elapsed < (windowMillis / 1000.0) * 0.5) {
            throw IOException("incomplete measurement")
        }

        bytes * 8.0 / 1_000_000.0 / elapsed
    }
}
