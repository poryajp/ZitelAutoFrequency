package com.zitel.autofreq.data

data class CellInfo(val frequency: Int, val cellId: Int, val locked: Boolean)

/** How good a reading is. Drives the colour it is drawn in. */
enum class Quality { EXCELLENT, GOOD, FAIR, POOR, UNKNOWN }

/**
 * One live radio reading, as reported by GET_LTE_STATUS.
 *
 * Thresholds are the usual LTE field-engineering bands: RSRP is the wanted
 * signal power, SINR how far it stands above noise and interference, and RSRQ
 * the quality of the reference signal under load.
 */
data class Signal(
    val rsrp: Int?,
    val rsrq: Int?,
    val sinr: Int?,
    val rssi: Int?,
    val band: String?,
    val earfcn: Int?,
    val pci: Int?,
    val servingCell: String?,
    val bandwidth: String?,
    val dlModulation: String?,
    val ulModulation: String?,
    val rrcState: String?,
    val dlFrequencyMhz: String?,
) {
    val rsrpQuality: Quality get() = band(rsrp, -80, -90, -100)
    val sinrQuality: Quality get() = band(sinr, 20, 13, 0)
    val rsrqQuality: Quality get() = band(rsrq, -10, -15, -20)

    /** Worst of the three headline metrics — the honest summary. */
    val overall: Quality
        get() {
            val parts = listOf(rsrpQuality, sinrQuality, rsrqQuality).filter { it != Quality.UNKNOWN }
            if (parts.isEmpty()) return Quality.UNKNOWN
            return parts.maxByOrNull { it.ordinal } ?: Quality.UNKNOWN
        }

    /** 0..1, for the signal bars. */
    val strengthFraction: Float
        get() = when (overall) {
            Quality.EXCELLENT -> 1f
            Quality.GOOD -> 0.75f
            Quality.FAIR -> 0.5f
            Quality.POOR -> 0.25f
            Quality.UNKNOWN -> 0f
        }

    private fun band(value: Int?, excellent: Int, good: Int, fair: Int): Quality = when {
        value == null -> Quality.UNKNOWN
        value >= excellent -> Quality.EXCELLENT
        value >= good -> Quality.GOOD
        value >= fair -> Quality.FAIR
        else -> Quality.POOR
    }

    companion object {
        fun from(status: Map<String, String>) = Signal(
            rsrp = status["RSRP"]?.toIntOrNull(),
            rsrq = status["RSRQ"]?.toIntOrNull(),
            sinr = status["SINR"]?.toIntOrNull(),
            rssi = status["RSSI"]?.toIntOrNull(),
            band = status["Frequency Band"],
            earfcn = status["EARFCN/ARFCN"]?.toIntOrNull(),
            pci = status["Physical CellID"]?.toIntOrNull(),
            servingCell = status["Serving CellID"],
            bandwidth = status["Downlink Bandwidth"],
            dlModulation = status["DL_MCS"],
            ulModulation = status["UL_MCS"],
            rrcState = status["RRCState"],
            dlFrequencyMhz = status["DLFREQUENCY"],
        )

        val EMPTY = Signal(null, null, null, null, null, null, null, null, null, null, null, null, null)
    }
}

/** Which server pool the speed test downloads from. */
enum class TestTarget(val label: String, val description: String, val urls: List<String>) {
    INTERNAL(
        label = "Internal",
        description = "Domestic servers - measures your speed inside Iran",
        urls = listOf(
            "https://edge09.83.ir.cdn.ir/win/Windows.XP.Professional.SP3.Integrated.June.2014.Sata.rar?1788678964",
        ),
    ),
    EXTERNAL(
        label = "External",
        description = "International servers - measures your speed abroad",
        urls = listOf(
            "https://github.com/szalony9szymek/large/releases/download/free/large",
        ),
    ),
}

data class FrequencyResult(
    val frequency: Int,
    val mbps: Double,
    val isCurrent: Boolean = false,
)
