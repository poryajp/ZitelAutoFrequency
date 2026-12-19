package com.zitel.autofreq.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zitel.autofreq.R
import com.zitel.autofreq.data.Quality
import com.zitel.autofreq.data.Signal
import com.zitel.autofreq.ui.theme.Outline
import com.zitel.autofreq.ui.theme.Surface1
import com.zitel.autofreq.ui.theme.TextMuted
import com.zitel.autofreq.ui.theme.TextPrimary
import com.zitel.autofreq.ui.theme.color
import com.zitel.autofreq.ui.theme.label

@Composable
fun SignalCard(signal: Signal, connected: Boolean, modifier: Modifier = Modifier) {
    val accent by animateColorAsState(
        targetValue = if (connected) signal.overall.color() else TextMuted,
        animationSpec = tween(400),
        label = "signalAccent",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Surface1)
            .border(1.dp, Outline, RoundedCornerShape(20.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SignalBars(if (connected) signal.strengthFraction else 0f, accent)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (connected) signal.overall.label() else stringResource(R.string.signal_disconnected),
                    color = accent,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(if (connected) R.string.signal_live else R.string.signal_join_wifi),
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (connected && signal.band != null) {
                Badge(text = "Band ${signal.band}", color = accent)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Metric(
                name = "RSRP",
                value = if (connected) signal.rsrp?.toString() else null,
                unit = "dBm",
                quality = signal.rsrpQuality,
                modifier = Modifier.weight(1f),
            )
            Metric(
                name = "SINR",
                value = if (connected) signal.sinr?.toString() else null,
                unit = "dB",
                quality = signal.sinrQuality,
                modifier = Modifier.weight(1f),
            )
            Metric(
                name = "RSRQ",
                value = if (connected) signal.rsrq?.toString() else null,
                unit = "dB",
                quality = signal.rsrqQuality,
                modifier = Modifier.weight(1f),
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Detail("EARFCN", if (connected) signal.earfcn?.toString() else null, Modifier.weight(1f))
            Detail("PCI", if (connected) signal.pci?.toString() else null, Modifier.weight(1f))
            Detail("Width", if (connected) signal.bandwidth?.let { "$it MHz" } else null, Modifier.weight(1f))
            Detail("Mod", if (connected) signal.dlModulation else null, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SignalBars(fraction: Float, color: Color) {
    val animated by animateFloatAsState(fraction, tween(500), label = "bars")
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        val heights = listOf(10.dp, 16.dp, 22.dp, 28.dp)
        heights.forEachIndexed { index, height ->
            val lit = animated >= (index + 1) / 4f - 0.01f
            Box(
                Modifier
                    .width(5.dp)
                    .height(height)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (lit) color else Outline),
            )
        }
    }
}

@Composable
private fun Badge(text: String, color: Color) {
    Text(
        text = text,
        color = color,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun Metric(
    name: String,
    value: String?,
    unit: String,
    quality: Quality,
    modifier: Modifier = Modifier,
) {
    val color = if (value == null) TextMuted else quality.color()
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.10f))
            .padding(vertical = 10.dp, horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(name, color = TextMuted, fontSize = 10.sp, letterSpacing = 1.sp)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value ?: "--",
                color = color,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(3.dp))
            Text(unit, color = TextMuted, fontSize = 10.sp, modifier = Modifier.padding(bottom = 3.dp))
        }
    }
}

@Composable
private fun Detail(name: String, value: String?, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(name, color = TextMuted, fontSize = 10.sp, letterSpacing = 0.8.sp)
        Text(value ?: "--", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
