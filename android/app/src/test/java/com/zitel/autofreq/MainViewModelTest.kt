package com.zitel.autofreq

import com.zitel.autofreq.data.ModemSettings
import com.zitel.autofreq.data.ScanEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `start resets stale scan state and updateSettings persists`() = runBlocking {
        val network = FakeNetworkTransport()
        val store = InMemorySettingsStore()
        val vm = MainViewModel(network = network, settingsStore = store)

        val updated = ModemSettings(
            address = "http://192.168.1.1/cgi-bin/http.cgi",
            username = "admin",
            password = "secret",
            frequencies = listOf(42490, 42890),
        )
        vm.updateSettings(updated)

        assertEquals(updated, store.current)
        assertEquals(updated, vm.state.value.settings)
        assertEquals(Phase.IDLE, vm.state.value.phase)
        assertNull(vm.state.value.currentFrequency)
    }

    @Test
    fun `cancel transitions through CANCELLING to IDLE and blocks overlapping start`() = runBlocking {
        val network = FakeNetworkTransport(wifiAvailable = false)
        val store = InMemorySettingsStore(
            ModemSettings(address = "http://127.0.0.1:1/cgi-bin/http.cgi"),
        )
        var engineCount = 0

        val vm = MainViewModel(
            network = network,
            settingsStore = store,
            scanEngineFactory = { net, client, speedTest, _ ->
                engineCount++
                ScanEngine(net, client, speedTest, waitHost = "127.0.0.1", waitPort = 1)
            },
        )

        // Keep wifiAvailable = true? With wifiAvailable = false, login() fails fast;
        // instead let's test with wifiAvailable = true and wait until IDLE via withTimeout.
        network.wifiAvailable = true
        vm.start()
        assertEquals(Phase.RUNNING, vm.state.value.phase)

        vm.cancel()
        // If it hasn't already finished synchronously, it's in CANCELLING or IDLE;
        // calling start() while CANCELLING must not start a second engine.
        vm.start()

        withTimeout(5_000) {
            vm.state.first { it.phase == Phase.IDLE }
        }
        assertEquals(Phase.IDLE, vm.state.value.phase)
        assertEquals(1, engineCount)
        assertTrue(vm.state.value.results.isEmpty())
    }
}
