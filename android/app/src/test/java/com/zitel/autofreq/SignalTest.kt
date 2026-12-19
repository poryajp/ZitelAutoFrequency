package com.zitel.autofreq

import com.zitel.autofreq.data.ModemSettings
import com.zitel.autofreq.data.Quality
import com.zitel.autofreq.data.Signal
import com.zitel.autofreq.data.TestTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class SignalTest {

    @Test
    fun `blank and decimal values are parsed cleanly`() {
        val signal = Signal.from(
            mapOf(
                "RSRP" to " -85 ",
                "RSRQ" to "-12.4",
                "SINR" to "",
                "Frequency Band" to "   ",
                "EARFCN/ARFCN" to "42690",
                "Physical CellID" to "101",
                "Downlink Bandwidth" to "20",
                "DL_MCS" to "64QAM",
            ),
        )

        assertEquals(-85, signal.rsrp)
        assertEquals(-12, signal.rsrq)
        assertNull(signal.sinr)
        assertNull(signal.band)
        assertEquals(42690, signal.earfcn)
        assertEquals(101, signal.pci)
        assertEquals("20", signal.bandwidth)
        assertEquals("64QAM", signal.dlModulation)
    }

    @Test
    fun `overall quality uses worst non-unknown metric`() {
        val signal = Signal(
            rsrp = -75, // EXCELLENT
            rsrq = -9, // EXCELLENT
            sinr = 5, // FAIR
            band = "42",
            earfcn = 42690,
            pci = 101,
            bandwidth = "20",
            dlModulation = "64QAM",
        )

        assertEquals(Quality.EXCELLENT, signal.rsrpQuality)
        assertEquals(Quality.FAIR, signal.sinrQuality)
        assertEquals(Quality.FAIR, signal.overall)
        assertEquals(0.5f, signal.strengthFraction, 0.001f)
    }

    @Test
    fun `parseFrequencies rejects invalid and deduplicates valid`() {
        assertNull(ModemSettings.parseFrequencies(""))
        assertNull(ModemSettings.parseFrequencies("42490, abc"))
        assertNull(ModemSettings.parseFrequencies("42490, 0"))
        assertEquals(
            listOf(42490, 42690, 42890),
            ModemSettings.parseFrequencies("42490, 42690, 42490, 42890"),
        )
    }

    @Test
    fun `each test target has at least two HTTPS fallback URLs on distinct hosts`() {
        TestTarget.entries.forEach { target ->
            assertTrue("${target.name} needs >= 2 URLs", target.urls.size >= 2)
            val parsed = target.urls.map { URI(it) }
            assertTrue(
                "${target.name} URLs must all use HTTPS",
                parsed.all { it.scheme == "https" && !it.host.isNullOrBlank() },
            )
            assertEquals(
                "${target.name} fallback hosts must be distinct",
                parsed.size,
                parsed.map { it.host.lowercase() }.toSet().size,
            )
        }
    }
}
