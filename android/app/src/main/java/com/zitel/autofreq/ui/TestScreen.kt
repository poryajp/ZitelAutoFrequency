package com.zitel.autofreq.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zitel.autofreq.Phase
import com.zitel.autofreq.R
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
    var showCancelDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = true) {
        when (state.phase) {
            Phase.RUNNING -> showCancelDialog = true
            Phase.CANCELLING -> Unit
            Phase.DONE, Phase.FAILED -> onDone()
            Phase.IDLE -> Unit
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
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
                Text(
                    text = stringResource(R.string.cancel_button),
                    color = TextMuted,
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Phase.CANCELLING, Phase.IDLE -> OutlinedButton(
                onClick = {},
                enabled = false,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(
                    text = stringResource(R.string.cancelling_button),
                    color = TextMuted,
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Phase.DONE, Phase.FAILED -> Button(
                onClick = onDone,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ZitelCyan, contentColor = Ink),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(
                    text = stringResource(R.string.done_button),
                    style = MaterialTheme.typography.labelLarge,
                    letterSpacing = 2.sp,
                )
            }
        }
    }

    if (showCancelDialog && state.phase == Phase.RUNNING) {
        AlertDialog(
            onDismissRequest = { showCancelDialog = false },
            containerColor = Surface1,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            title = { Text(stringResource(R.string.cancel_dialog_title)) },
            text = { Text(stringResource(R.string.cancel_dialog_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showCancelDialog = false
                    onCancel()
                }) {
                    Text(stringResource(R.string.cancel_dialog_confirm), color = Bad)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelDialog = false }) {
                    Text(stringResource(R.string.cancel_dialog_keep), color = ZitelCyan)
                }
            },
        )
    }
}

private fun gaugeCaption(state: UiState): String = when {
    state.phase == Phase.DONE -> "best of ${state.results.size} frequencies"
    state.phase == Phase.CANCELLING -> "restoring"
    state.reconnecting -> "reconnecting"
    state.currentFrequency != null -> "EARFCN ${state.currentFrequency}"
    else -> state.target.label.lowercase(Locale.ROOT) + " target"
}

@Composable
private fun StatusLine(state: UiState) {
    val active = state.phase == Phase.RUNNING || state.phase == Phase.CANCELLING
    val alpha = if (active) {
        val pulse = rememberInfiniteTransition(label = "pulse")
        val animated by pulse.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "pulseAlpha",
        )
        animated
    } else {
        1f
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .alpha(alpha)
                    .clip(CircleShape)
                    .background(
                        when (state.phase) {
                            Phase.DONE -> Good
                            Phase.FAILED -> Bad
                            Phase.CANCELLING -> Fair
                            else -> ZitelCyan
                        },
                    ),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = state.status,
                color = TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
        }
        state.serverHost?.let { host ->
            Text(
                text = "Server: $host",
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
        }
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
                style = MaterialTheme.typography.bodySmall,
            )
            if (state.runs > 0) {
                Text(
                    text = "Run ${state.run}/${state.runs}",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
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
    val sorted = remember(results) { results.sortedByDescending { it.mbps } }
    val peak = remember(sorted) { sorted.maxOfOrNull { it.mbps }?.coerceAtLeast(0.1) ?: 0.1 }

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
            text = stringResource(R.string.results_heading),
            color = TextMuted,
            style = MaterialTheme.typography.labelSmall,
            letterSpacing = 1.4.sp,
        )

        sorted.forEach { result ->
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
                                text = stringResource(R.string.fastest_badge),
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
                        if (result.isCurrent) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.start_badge),
                                color = TextMuted,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 0.8.sp,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Surface2)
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
            text = stringResource(R.string.skipped_heading),
            color = TextMuted,
            style = MaterialTheme.typography.labelSmall,
            letterSpacing = 1.4.sp,
        )
        entries.forEach { entry ->
            Text(entry, color = Fair, style = MaterialTheme.typography.bodySmall)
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
        Text(
            text = stringResource(R.string.error_heading),
            color = Bad,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(message, color = TextMuted, style = MaterialTheme.typography.bodySmall)
    }
}
