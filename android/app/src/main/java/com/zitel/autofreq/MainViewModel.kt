package com.zitel.autofreq

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.zitel.autofreq.data.FrequencyResult
import com.zitel.autofreq.data.ModemSettings
import com.zitel.autofreq.data.ModemSettingsStore
import com.zitel.autofreq.data.NetworkSource
import com.zitel.autofreq.data.NetworkTransport
import com.zitel.autofreq.data.ScanEngine
import com.zitel.autofreq.data.ScanEvent
import com.zitel.autofreq.data.SharedPrefsSettingsStore
import com.zitel.autofreq.data.Signal
import com.zitel.autofreq.data.SpeedTest
import com.zitel.autofreq.data.TestTarget
import com.zitel.autofreq.data.ZitelClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

enum class Phase { IDLE, RUNNING, CANCELLING, DONE, FAILED }

data class UiState(
    val phase: Phase = Phase.IDLE,
    val target: TestTarget = TestTarget.EXTERNAL,
    val settings: ModemSettings = ModemSettings(),
    val signal: Signal = Signal.EMPTY,
    val modemConnected: Boolean = false,
    val liveMbps: Double = 0.0,
    val progress: Float = 0f,
    val status: String = "Ready",
    val serverHost: String? = null,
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
) {
    fun clearedToIdle(): UiState = copy(
        phase = Phase.IDLE,
        liveMbps = 0.0,
        progress = 0f,
        status = "Ready",
        serverHost = null,
        currentFrequency = null,
        frequencyIndex = 0,
        frequencyCount = 0,
        run = 0,
        runs = 0,
        results = emptyList(),
        skipped = emptyList(),
        best = null,
        error = null,
        reconnecting = false,
    )
}

class MainViewModel(
    private val network: NetworkTransport,
    private val settingsStore: ModemSettingsStore,
    private val clientFactory: (NetworkTransport, ModemSettings) -> ZitelClient = { net, s ->
        ZitelClient(net, s.address)
    },
    private val speedTestFactory: (NetworkTransport) -> SpeedTest = { net -> SpeedTest(net) },
    private val scanEngineFactory: (NetworkTransport, ZitelClient, SpeedTest, ModemSettings) -> ScanEngine = { net, c, st, s ->
        ScanEngine(
            network = net,
            client = c,
            speedTest = st,
            frequencies = s.frequencies,
            username = s.username,
            password = s.password,
        )
    },
) : ViewModel() {

    private val initialSettings = settingsStore.load()

    @Volatile
    private var client: ZitelClient = clientFactory(network, initialSettings)
    private val speedTest: SpeedTest = speedTestFactory(network)
    private val settingsVersion = AtomicInteger(0)

    private val _state = MutableStateFlow(UiState(settings = initialSettings))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var scanJob: Job? = null

    /**
     * Keeps the live signal readout fresh while the UI is started, including
     * while a scan runs.
     */
    suspend fun pollSignal() {
        network.awaitWifi(2_000)
        var authenticated = false
        var seenVersion = settingsVersion.get()

        while (currentCoroutineContext().isActive) {
            val currentVersion = settingsVersion.get()
            if (currentVersion != seenVersion) {
                authenticated = false
                seenVersion = currentVersion
            }

            val currentClient = client
            val currentSettings = _state.value.settings
            try {
                if (!authenticated) {
                    currentClient.login(currentSettings.username, currentSettings.password)
                    authenticated = true
                }
                val signal = currentClient.signal()
                _state.update { it.copy(signal = signal, modemConnected = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                authenticated = false
                _state.update { it.copy(modemConnected = false, signal = Signal.EMPTY) }
            }
            delay(if (_state.value.modemConnected) 2_000 else 5_000)
        }
    }

    fun selectTarget(target: TestTarget) {
        val phase = _state.value.phase
        if (phase != Phase.RUNNING && phase != Phase.CANCELLING) {
            _state.update { it.copy(target = target) }
        }
    }

    fun updateSettings(newSettings: ModemSettings) {
        val phase = _state.value.phase
        if (phase == Phase.RUNNING || phase == Phase.CANCELLING) return

        settingsStore.save(newSettings)
        client = clientFactory(network, newSettings)
        settingsVersion.incrementAndGet()
        _state.update {
            it.copy(
                settings = newSettings,
                modemConnected = false,
                signal = Signal.EMPTY,
            )
        }
    }

    fun start() {
        val phase = _state.value.phase
        if (scanJob?.isActive == true || phase == Phase.RUNNING || phase == Phase.CANCELLING) return

        val currentSettings = _state.value.settings
        val currentClient = client
        val target = _state.value.target

        _state.update {
            it.copy(
                phase = Phase.RUNNING,
                serverHost = null,
                currentFrequency = null,
                frequencyIndex = 0,
                frequencyCount = 0,
                run = 0,
                runs = 0,
                results = emptyList(),
                skipped = emptyList(),
                best = null,
                error = null,
                liveMbps = 0.0,
                progress = 0f,
                reconnecting = false,
                status = "Starting",
            )
        }

        scanJob = viewModelScope.launch {
            scanEngineFactory(network, currentClient, speedTest, currentSettings)
                .run(target) { event -> apply(event) }
        }
    }

    fun cancel() {
        if (_state.value.phase != Phase.RUNNING) return

        _state.update {
            it.copy(
                phase = Phase.CANCELLING,
                status = "Restoring frequency...",
                liveMbps = 0.0,
                progress = 0f,
                reconnecting = false,
            )
        }

        val job = scanJob
        viewModelScope.launch {
            job?.cancelAndJoin()
            if (scanJob === job) scanJob = null
            _state.update { it.clearedToIdle() }
        }
    }

    fun reset() {
        val phase = _state.value.phase
        if (phase == Phase.RUNNING || phase == Phase.CANCELLING) return
        _state.update { it.clearedToIdle() }
    }

    override fun onCleared() {
        network.release()
        super.onCleared()
    }

    private fun apply(event: ScanEvent) {
        _state.update { state ->
            when (event) {
                is ScanEvent.Step ->
                    state.copy(status = event.text, reconnecting = false)

                is ScanEvent.SourceSelected ->
                    state.copy(serverHost = event.host)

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

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val appContext = context.applicationContext
                return MainViewModel(
                    network = NetworkSource(appContext),
                    settingsStore = SharedPrefsSettingsStore(appContext),
                ) as T
            }
        }
    }
}
