package com.zitel.autofreq.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetSocketAddress
import java.net.URI

/** Default candidate EARFCN values, matching the desktop tool. */
val DEFAULT_FREQUENCIES = listOf(42490, 42690, 42890)

/** What the scan is doing right now, for the UI to render. */
sealed interface ScanEvent {
    data class Step(val text: String) : ScanEvent
    data class SourceSelected(val host: String) : ScanEvent
    data class Measuring(val frequency: Int, val index: Int, val count: Int, val run: Int, val runs: Int) : ScanEvent
    data class Live(val mbps: Double, val fraction: Float) : ScanEvent
    data class Scored(val result: FrequencyResult) : ScanEvent
    data class Skipped(val frequency: Int, val reason: String) : ScanEvent
    data class Reconnecting(val frequency: Int) : ScanEvent
    data class Done(val best: FrequencyResult, val all: List<FrequencyResult>) : ScanEvent
    data class Failed(val message: String) : ScanEvent
}

/**
 * Runs the full sweep: score the current frequency, then each candidate, and
 * lock the radio onto whichever was fastest.
 *
 * Each frequency is scored by its fastest run. Throughput noise is one-sided —
 * congestion or a slow ramp-up can only make a link look slower than it is,
 * never faster — so the best run is the closest estimate of what a frequency
 * can carry, and one unlucky run cannot knock a good frequency out.
 *
 * A frequency that cannot be measured is skipped rather than fatal. Aborting
 * mid-sweep would leave the radio parked on whichever frequency happened to be
 * under test, which is how a failed scan used to leave the modem slower than
 * it started.
 */
class ScanEngine(
    private val network: NetworkTransport,
    private val client: ZitelClient,
    private val speedTest: SpeedTest,
    private val frequencies: List<Int> = DEFAULT_FREQUENCIES,
    private val runsPerFrequency: Int = 2,
    private val attemptsPerRun: Int = 3,
    private val settleMillis: Long = 5_000,
    private val waitHost: String = "4.2.2.4",
    private val waitPort: Int = 53,
    private val waitTimeoutMillis: Long = 90_000,
    private val username: String = ZitelClient.DEFAULT_USERNAME,
    private val password: String = ZitelClient.DEFAULT_PASSWORD,
) {

    suspend fun run(target: TestTarget, emit: suspend (ScanEvent) -> Unit) {
        val results = mutableListOf<FrequencyResult>()
        var origin: CellInfo? = null
        var activeFrequency = -1
        var activeLocked = false

        try {
            emit(ScanEvent.Step("Signing in to the modem"))
            client.login(username, password)

            val current = client.currentCell()
            origin = current
            activeFrequency = current.frequency
            activeLocked = current.locked

            val statusPrefix = if (current.locked) "Locked on" else "Connected to"
            emit(ScanEvent.Step("$statusPrefix ${current.frequency} - cell ${current.cellId}"))

            val candidates = (listOf(current.frequency) + frequencies).distinct()
            var lockedUrl: String? = null

            candidates.forEachIndexed { index, frequency ->
                if (frequency != current.frequency) {
                    emit(ScanEvent.Step("Switching to $frequency"))
                    if (!client.setFrequency(frequency, current.cellId)) {
                        emit(ScanEvent.Skipped(frequency, "the modem refused it"))
                        return@forEachIndexed
                    }
                    activeFrequency = frequency
                    activeLocked = true

                    emit(ScanEvent.Reconnecting(frequency))
                    if (!awaitInternet()) {
                        emit(ScanEvent.Skipped(frequency, "no connection came back"))
                        return@forEachIndexed
                    }

                    // The first packet getting through does not mean the radio
                    // has settled; measuring now would score this frequency
                    // while it is still ramping up.
                    delay(settleMillis)
                }

                // Lock onto one working server per scan so a transient blip
                // never switches to a fallback mirror mid-scan and skews comparisons.
                val sourceUrl = lockedUrl ?: run {
                    emit(ScanEvent.Step("Checking test server"))
                    try {
                        val selected = speedTest.selectSource(target.urls)
                        val host = runCatching { URI(selected).host }.getOrNull() ?: selected
                        lockedUrl = selected
                        emit(ScanEvent.SourceSelected(host))
                        selected
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val reason = e.message ?: e.javaClass.simpleName
                        emit(ScanEvent.Skipped(frequency, "no test server reachable: $reason"))
                        return@forEachIndexed
                    }
                }

                val score = measure(frequency, index + 1, candidates.size, sourceUrl, emit)
                if (score == null) {
                    emit(ScanEvent.Skipped(frequency, "the speed test kept failing"))
                    return@forEachIndexed
                }

                val result = FrequencyResult(frequency, score, frequency == current.frequency)
                results += result
                emit(ScanEvent.Scored(result))
            }

            val best = results.maxByOrNull { it.mbps }
                ?: throw IOException("no frequency could be measured")

            if (activeFrequency != best.frequency || !activeLocked) {
                emit(ScanEvent.Step("Applying ${best.frequency}"))
                if (!client.setFrequency(best.frequency, current.cellId)) {
                    throw IOException("modem refused to lock on ${best.frequency}")
                }
                activeFrequency = best.frequency
                activeLocked = true

                emit(ScanEvent.Reconnecting(best.frequency))
                if (!awaitInternet()) {
                    throw IOException("connection did not return after locking on ${best.frequency}")
                }
            }

            emit(ScanEvent.Done(best, results.sortedByDescending { it.mbps }))
        } catch (e: CancellationException) {
            // Cancelling still has to hand the radio back in a good state, and
            // the surrounding scope is already cancelled, hence NonCancellable.
            withContext(NonCancellable) {
                withTimeoutOrNull(12_000) {
                    restore(results, origin, activeFrequency, activeLocked, waitForLink = false)
                }
            }
            throw e
        } catch (e: Exception) {
            restore(results, origin, activeFrequency, activeLocked, waitForLink = false)
            emit(ScanEvent.Failed(e.message ?: e.javaClass.simpleName))
        }
    }

    /**
     * Scores one frequency, retrying a failed run before giving up on it. A
     * link that has just re-attached drops connections for a while, so a
     * single timeout says nothing about the frequency itself.
     */
    private suspend fun measure(
        frequency: Int,
        index: Int,
        count: Int,
        sourceUrl: String,
        emit: suspend (ScanEvent) -> Unit,
    ): Double? {
        var best: Double? = null

        repeat(runsPerFrequency) { run ->
            var attempt = 0
            while (attempt < attemptsPerRun) {
                attempt++
                emit(ScanEvent.Measuring(frequency, index, count, run + 1, runsPerFrequency))
                try {
                    val mbps = speedTest.measureUrl(sourceUrl) { live, fraction ->
                        emit(ScanEvent.Live(live, fraction))
                    }
                    if (best == null || mbps > best!!) best = mbps
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val reason = e.message ?: e.javaClass.simpleName
                    if (attempt >= attemptsPerRun) {
                        emit(ScanEvent.Step("Run ${run + 1} on $frequency failed: $reason"))
                    } else {
                        emit(ScanEvent.Step("Retrying $frequency after $reason"))
                        delay(2_000)
                    }
                }
            }
            // If Run 1 failed every attempt, don't waste another cycle on Run 2.
            if (run == 0 && best == null) return null
        }
        return best
    }

    /** Parks the radio on the best frequency measured so far, or where it started. */
    private suspend fun restore(
        results: List<FrequencyResult>,
        origin: CellInfo?,
        activeFrequency: Int,
        activeLocked: Boolean,
        waitForLink: Boolean,
    ) {
        val cell = origin ?: return
        val targetFreq = results.maxByOrNull { it.mbps }?.frequency ?: cell.frequency
        if (targetFreq == activeFrequency && activeLocked) return
        if (targetFreq == cell.frequency && activeFrequency == cell.frequency && !cell.locked) return

        runCatching {
            if (client.setFrequency(targetFreq, cell.cellId) && waitForLink) {
                awaitInternet()
            }
        }
    }

    /**
     * Waits until a TCP handshake succeeds over the pinned Wi-Fi network, i.e.
     * the modem's link is carrying traffic again.
     */
    private suspend fun awaitInternet(): Boolean =
        withTimeoutOrNull(waitTimeoutMillis) {
            withContext(Dispatchers.IO) {
                while (isActive) {
                    val up = runCatching {
                        val socket = network.createSocket()
                        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion {
                            runCatching { socket.close() }
                        }
                        try {
                            socket.use { it.connect(InetSocketAddress(waitHost, waitPort), 2_000) }
                        } finally {
                            cancelHandle?.dispose()
                        }
                    }.isSuccess
                    if (up) return@withContext true
                    delay(1_000)
                }
                false
            }
        } ?: false
}
