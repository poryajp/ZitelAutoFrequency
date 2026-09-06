package com.zitel.autofreq

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zitel.autofreq.data.FrequencyResult
import com.zitel.autofreq.data.NetworkSource
import com.zitel.autofreq.data.ScanEngine
import com.zitel.autofreq.data.ScanEvent
import com.zitel.autofreq.data.Signal
import com.zitel.autofreq.data.SpeedTest
import com.zitel.autofreq.data.TestTarget
import com.zitel.autofreq.data.ZitelClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class Phase { IDLE, RUNNING, DONE, FAILED }

data class UiState(
    val phase: Phase = Phase.IDLE,
    val target: TestTarget = TestTarget.EXTERNAL,
    val signal: Signal = Signal.EMPTY,
    val modemConnected: Boolean = false,
    val liveMbps: Double = 0.0,
    val progress: Float = 0f,
    val status: String = "Ready",
    val currentFrequency: Int? = null,
    val frequencyIndex: Int = 0,
    val frequencyCount: Int = 0,
    val run: Int = 0,
    val runs: Int = 0,
    val results: List<FrequencyResult> = emptyList(),
    val skipped: List<String> = emptyList(),
    val best: FrequencyResult? = null,
    val error: String? = null,
    val reconnecting: Boolean = false,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val network = NetworkSource(application)
    private val client = ZitelClient(network)
    private val speedTest = SpeedTest(network)
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var scanJob: Job? = null

    init {
        pollSignal()
    }

    /** Keeps the live signal readout fresh, including while a scan runs. */
    private fun pollSignal() = viewModelScope.launch {
        var authenticated = false
        while (isActive) {
            try {
                if (!authenticated) {
                    client.login()
                    authenticated = true
                }
                val signal = client.signal()
                _state.update { it.copy(signal = signal, modemConnected = true) }
            } catch (e: Exception) {
                authenticated = false
                _state.update { it.copy(modemConnected = false) }
            }
            delay(if (_state.value.modemConnected) 2_000 else 5_000)
        }
    }

    fun selectTarget(target: TestTarget) {
        if (_state.value.phase != Phase.RUNNING) {
            _state.update { it.copy(target = target) }
        }
    }

    fun start() {
        if (scanJob?.isActive == true) return

        _state.update {
            it.copy(
                phase = Phase.RUNNING,
                results = emptyList(),
                skipped = emptyList(),
                best = null,
                error = null,
                liveMbps = 0.0,
                progress = 0f,
                status = "Starting",
            )
        }

        scanJob = viewModelScope.launch {
            ScanEngine(client, speedTest).run(_state.value.target) { event -> apply(event) }
        }
    }

    override fun onCleared() {
        network.release()
        super.onCleared()
    }

    fun cancel() {
        scanJob?.cancel()
        scanJob = null
        _state.update {
            it.copy(
                phase = Phase.IDLE,
                status = "Restoring the previous frequency",
                liveMbps = 0.0,
                progress = 0f,
                reconnecting = false,
            )
        }
    }

    fun reset() {
        _state.update {
            it.copy(phase = Phase.IDLE, status = "Ready", liveMbps = 0.0, progress = 0f, error = null)
        }
    }

    private fun apply(event: ScanEvent) {
        _state.update { state ->
            when (event) {
                is ScanEvent.Step ->
                    state.copy(status = event.text, reconnecting = false)

                is ScanEvent.Measuring -> state.copy(
                    status = "Testing ${event.frequency}",
                    currentFrequency = event.frequency,
                    frequencyIndex = event.index,
                    frequencyCount = event.count,
                    run = event.run,
                    runs = event.runs,
                    liveMbps = 0.0,
                    progress = 0f,
                    reconnecting = false,
                )

                is ScanEvent.Live ->
                    state.copy(liveMbps = event.mbps, progress = event.fraction)

                is ScanEvent.Scored ->
                    state.copy(results = state.results + event.result)

                is ScanEvent.Skipped -> state.copy(
                    status = "Skipped ${event.frequency}: ${event.reason}",
                    skipped = state.skipped + "${event.frequency} - ${event.reason}",
                )

                is ScanEvent.Reconnecting -> state.copy(
                    status = "Waiting for the link to come back",
                    reconnecting = true,
                    liveMbps = 0.0,
                    progress = 0f,
                )

                is ScanEvent.Done -> state.copy(
                    phase = Phase.DONE,
                    best = event.best,
                    results = event.all,
                    status = "Locked on ${event.best.frequency}",
                    reconnecting = false,
                    progress = 1f,
                )

                is ScanEvent.Failed -> state.copy(
                    phase = Phase.FAILED,
                    error = event.message,
                    status = "Failed",
                    reconnecting = false,
                )
            }
        }
    }
}
