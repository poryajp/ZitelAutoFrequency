package com.zitel.autofreq.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zitel.autofreq.Phase
import com.zitel.autofreq.UiState
import com.zitel.autofreq.data.FrequencyResult
import com.zitel.autofreq.ui.components.SignalCard
import com.zitel.autofreq.ui.components.SpeedGauge
import com.zitel.autofreq.ui.theme.Bad
import com.zitel.autofreq.ui.theme.Fair
import com.zitel.autofreq.ui.theme.Good
import com.zitel.autofreq.ui.theme.Ink
import com.zitel.autofreq.ui.theme.Outline
import com.zitel.autofreq.ui.theme.Surface1
import com.zitel.autofreq.ui.theme.Surface2
import com.zitel.autofreq.ui.theme.TextMuted
import com.zitel.autofreq.ui.theme.TextPrimary
import com.zitel.autofreq.ui.theme.ZitelCyan
import com.zitel.autofreq.ui.theme.ZitelCyanBright
import java.util.Locale

@Composable
fun TestScreen(
    state: UiState,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(0f to Color(0xFF071119), 0.5f to Ink, 1f to Ink),
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 24.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StatusLine(state)

        SpeedGauge(
            mbps = if (state.phase == Phase.DONE) (state.best?.mbps ?: 0.0) else state.liveMbps,
            caption = gaugeCaption(state),
            modifier = Modifier.fillMaxWidth(0.82f),
        )

        if (state.phase == Phase.RUNNING) {
            RunProgress(state)
        }

        if (state.results.isNotEmpty()) {
            ResultsCard(state.results, state.best?.frequency)
        }

        if (state.skipped.isNotEmpty()) {
            SkippedCard(state.skipped)
        }

        if (state.phase == Phase.FAILED && state.error != null) {
            ErrorCard(state.error)
        }

        SignalCard(signal = state.signal, connected = state.modemConnected)

        when (state.phase) {
            Phase.RUNNING -> OutlinedButton(
                onClick = onCancel,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text("CANCEL", color = TextMuted, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            }

            else -> Button(
                onClick = onDone,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ZitelCyan, contentColor = Ink),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text("DONE", fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            }
        }
    }
}

private fun gaugeCaption(state: UiState): String = when {
    state.phase == Phase.DONE -> "best of ${state.results.size} frequencies"
    state.reconnecting -> "reconnecting"
    state.currentFrequency != null -> "EARFCN ${state.currentFrequency}"
    else -> state.target.label.lowercase() + " target"
}

@Composable
private fun StatusLine(state: UiState) {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val alpha by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulseAlpha",
    )
    val running = state.phase == Phase.RUNNING

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(8.dp)
                .alpha(if (running) alpha else 1f)
                .clip(CircleShape)
                .background(
                    when (state.phase) {
                        Phase.DONE -> Good
                        Phase.FAILED -> Bad
                        else -> ZitelCyan
                    },
                ),
        )
        Spacer(Modifier.width(10.dp))
        Text(state.status, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun RunProgress(state: UiState) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (state.frequencyCount > 0) {
                    "Frequency ${state.frequencyIndex} of ${state.frequencyCount}"
                } else {
                    "Preparing"
                },
                color = TextMuted,
                fontSize = 12.sp,
            )
            if (state.runs > 0) {
                Text("Run ${state.run}/${state.runs}", color = TextMuted, fontSize = 12.sp)
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(CircleShape)
                .background(Outline),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(state.progress.coerceIn(0f, 1f))
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(ZitelCyan, ZitelCyanBright))),
            )
        }
    }
}

@Composable
private fun ResultsCard(results: List<FrequencyResult>, bestFrequency: Int?) {
    val peak = results.maxOfOrNull { it.mbps }?.coerceAtLeast(0.1) ?: 0.1

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Surface1)
            .border(1.dp, Outline, RoundedCornerShape(20.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            "RESULTS",
            color = TextMuted,
            fontSize = 11.sp,
            letterSpacing = 1.4.sp,
            fontWeight = FontWeight.Medium,
        )

        results.sortedByDescending { it.mbps }.forEach { result ->
            val isBest = result.frequency == bestFrequency
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = result.frequency.toString(),
                            color = if (isBest) ZitelCyan else TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = if (isBest) FontWeight.Bold else FontWeight.Medium,
                        )
                        if (isBest) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "FASTEST",
                                color = Ink,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(ZitelCyan)
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = String.format(Locale.US, "%.1f Mbps", result.mbps),
                        color = if (isBest) ZitelCyan else TextMuted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(Surface2),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth((result.mbps / peak).toFloat().coerceIn(0.02f, 1f))
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(
                                if (isBest) {
                                    Brush.horizontalGradient(listOf(ZitelCyan, ZitelCyanBright))
                                } else {
                                    Brush.horizontalGradient(listOf(Outline, TextMuted))
                                },
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun SkippedCard(entries: List<String>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface1)
            .border(1.dp, Outline, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            "SKIPPED",
            color = TextMuted,
            fontSize = 11.sp,
            letterSpacing = 1.4.sp,
            fontWeight = FontWeight.Medium,
        )
        entries.forEach { entry ->
            Text(entry, color = Fair, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ErrorCard(message: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Bad.copy(alpha = 0.10f))
            .border(1.dp, Bad.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Something went wrong", color = Bad, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(message, color = TextMuted, fontSize = 12.sp)
    }
}
