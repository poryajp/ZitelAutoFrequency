package com.zitel.autofreq.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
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
    private val network: NetworkSource,
    private val connections: Int = 4,
    private val windowMillis: Long = 7_000,
) {

    /**
     * Aggregate download rate in megabits per second. Sources are tried in
     * order until one serves every connection.
     */
    suspend fun measure(
        urls: List<String>,
        onProgress: suspend (mbps: Double, fraction: Float) -> Unit = { _, _ -> },
    ): Double {
        var lastError: Exception? = null
        for (url in urls) {
            try {
                return measureOne(url, onProgress)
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
        val total = AtomicLong(0)
        val remaining = AtomicLong(connections.toLong())
        val startedAt = AtomicLong(0)
        val stopAt = AtomicLong(Long.MAX_VALUE)
        val open = CompletableDeferred<Unit>()

        val workers = (1..connections).map {
            async(Dispatchers.IO) {
                val conn = network.open(URL(url)).apply {
                    connectTimeout = 12_000
                    // A read that stalls this long inside a 7s window means the
                    // connection is dead; failing fast lets the caller retry
                    // instead of hanging on a link that is still settling.
                    readTimeout = 8_000
                    instanceFollowRedirects = true
                    setRequestProperty("Accept-Encoding", "identity")
                }

                try {
                    if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                        throw IOException("HTTP ${conn.responseCode} from ${URL(url).host}")
                    }

                    // The last connection to become ready starts the clock and
                    // releases the rest, so all of them share one window.
                    if (remaining.decrementAndGet() == 0L) {
                        val now = System.nanoTime()
                        startedAt.set(now)
                        stopAt.set(now + windowMillis * 1_000_000)
                        open.complete(Unit)
                    }
                    open.await()

                    val buffer = ByteArray(64 * 1024)
                    val stream = conn.inputStream
                    while (isActive && System.nanoTime() < stopAt.get()) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        total.addAndGet(read.toLong())
                    }
                } finally {
                    conn.disconnect()
                }
            }
        }

        val ticker = launch {
            open.await()
            val start = startedAt.get()
            val windowSeconds = windowMillis / 1000.0
            while (isActive) {
                delay(100)
                val elapsed = (System.nanoTime() - start) / 1e9
                if (elapsed > 0) {
                    onProgress(
                        total.get() * 8.0 / 1_000_000.0 / elapsed,
                        (elapsed / windowSeconds).coerceIn(0.0, 1.0).toFloat(),
                    )
                }
                if (System.nanoTime() >= stopAt.get()) break
            }
        }

        // A failing connection cancels its siblings through structured
        // concurrency, so a source that cannot serve all of them is rejected
        // rather than measured at reduced concurrency.
        workers.awaitAll()
        ticker.cancel()

        val start = startedAt.get()
        val bytes = total.get()
        val elapsed = if (start == 0L) 0.0 else (System.nanoTime() - start) / 1e9
        if (bytes == 0L || elapsed <= 0) throw IOException("no data received")

        bytes * 8.0 / 1_000_000.0 / elapsed
    }
}
