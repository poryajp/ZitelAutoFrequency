package com.zitel.autofreq.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zitel.autofreq.R
import com.zitel.autofreq.UiState
import com.zitel.autofreq.data.ModemSettings
import com.zitel.autofreq.data.TestTarget
import com.zitel.autofreq.ui.components.SignalCard
import com.zitel.autofreq.ui.theme.Bad
import com.zitel.autofreq.ui.theme.Good
import com.zitel.autofreq.ui.theme.Ink
import com.zitel.autofreq.ui.theme.Outline
import com.zitel.autofreq.ui.theme.Surface1
import com.zitel.autofreq.ui.theme.Surface2
import com.zitel.autofreq.ui.theme.TextMuted
import com.zitel.autofreq.ui.theme.TextPrimary
import com.zitel.autofreq.ui.theme.ZitelCyan
import com.zitel.autofreq.ui.theme.ZitelNavy
import java.net.URI

@Composable
fun HomeScreen(
    state: UiState,
    onSelectTarget: (TestTarget) -> Unit,
    onSaveSettings: (ModemSettings) -> Unit,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showSettings by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 28.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Header(state = state, onOpenSettings = { showSettings = true })

        SignalCard(signal = state.signal, connected = state.modemConnected)

        Column(
            modifier = Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.speed_test_target),
                color = TextMuted,
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 1.4.sp,
            )
            TestTarget.entries.forEach { target ->
                TargetOption(
                    target = target,
                    selected = state.target == target,
                    onClick = { onSelectTarget(target) },
                )
            }
        }

        StartButton(enabled = state.modemConnected, onStart = onStart)

        AnimatedVisibility(visible = !state.modemConnected) {
            Notice(stringResource(R.string.offline_notice, state.settings.hostLabel))
        }

        Notice(stringResource(R.string.scan_notice))
    }

    if (showSettings) {
        SettingsDialog(
            initial = state.settings,
            onDismiss = { showSettings = false },
            onSave = {
                onSaveSettings(it)
                showSettings = false
            },
        )
    }
}

@Composable
private fun Header(state: UiState, onOpenSettings: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Image(
                painter = painterResource(R.drawable.zitel_logo),
                contentDescription = "Zitel",
                contentScale = ContentScale.Fit,
                modifier = Modifier.height(34.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SettingsPill(onClick = onOpenSettings)
                ConnectionPill(connected = state.modemConnected)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.home_title),
            color = TextPrimary,
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            text = stringResource(R.string.home_subtitle),
            color = TextMuted,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun SettingsPill(onClick: () -> Unit) {
    Text(
        text = stringResource(R.string.settings_button),
        color = TextMuted,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(CircleShape)
            .background(Surface1)
            .border(1.dp, Outline, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

@Composable
private fun ConnectionPill(connected: Boolean) {
    val color by animateColorAsState(
        if (connected) Good else Bad,
        tween(400),
        label = "pill",
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(
            text = stringResource(if (connected) R.string.modem_online else R.string.modem_offline),
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun TargetOption(target: TestTarget, selected: Boolean, onClick: () -> Unit) {
    val border by animateColorAsState(
        if (selected) ZitelCyan else Outline,
        tween(250),
        label = "targetBorder",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) ZitelNavy.copy(alpha = 0.22f) else Surface1)
            .border(1.dp, border, RoundedCornerShape(16.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(if (selected) ZitelCyan else Surface2)
                .border(1.dp, if (selected) ZitelCyan else Outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(Ink))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = target.label,
                color = TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = target.description,
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun StartButton(enabled: Boolean, onStart: () -> Unit) {
    Button(
        onClick = onStart,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = ZitelCyan,
            contentColor = Ink,
            disabledContainerColor = Surface2,
            disabledContentColor = TextMuted,
        ),
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
        Text(
            text = stringResource(R.string.start_button),
            style = MaterialTheme.typography.labelLarge,
            letterSpacing = 2.sp,
        )
    }
}

@Composable
private fun Notice(text: String) {
    Text(
        text = text,
        color = TextMuted,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Surface1)
            .padding(14.dp),
    )
}

@Composable
private fun SettingsDialog(
    initial: ModemSettings,
    onDismiss: () -> Unit,
    onSave: (ModemSettings) -> Unit,
) {
    var address by remember { mutableStateOf(initial.address) }
    var username by remember { mutableStateOf(initial.username) }
    var password by remember { mutableStateOf(initial.password) }
    var frequenciesText by remember { mutableStateOf(initial.frequencies.joinToString(",")) }
    var errorRes by remember { mutableStateOf<Int?>(null) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = ZitelCyan,
        unfocusedBorderColor = Outline,
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
        focusedLabelColor = ZitelCyan,
        unfocusedLabelColor = TextMuted,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface1,
        titleContentColor = TextPrimary,
        textContentColor = TextMuted,
        title = { Text(stringResource(R.string.settings_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it; errorRes = null },
                    label = { Text(stringResource(R.string.settings_address)) },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it; errorRes = null },
                    label = { Text(stringResource(R.string.settings_username)) },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; errorRes = null },
                    label = { Text(stringResource(R.string.settings_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = frequenciesText,
                    onValueChange = { frequenciesText = it; errorRes = null },
                    label = { Text(stringResource(R.string.settings_frequencies)) },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                errorRes?.let { res ->
                    Text(stringResource(res), color = Bad, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = {
                    val defaults = ModemSettings()
                    address = defaults.address
                    username = defaults.username
                    password = defaults.password
                    frequenciesText = defaults.frequencies.joinToString(",")
                    errorRes = null
                }) {
                    Text(stringResource(R.string.settings_reset), color = TextMuted)
                }
                TextButton(onClick = {
                    val trimmedUrl = address.trim()
                    val uri = runCatching { URI(trimmedUrl) }.getOrNull()
                    val validUrl = uri != null &&
                        (uri.scheme == "http" || uri.scheme == "https") &&
                        !uri.host.isNullOrBlank()
                    val parsedFreqs = ModemSettings.parseFrequencies(frequenciesText)

                    when {
                        !validUrl -> errorRes = R.string.settings_invalid_url
                        username.isBlank() || password.isBlank() -> errorRes = R.string.settings_invalid_creds
                        parsedFreqs == null -> errorRes = R.string.settings_invalid_freqs
                        else -> onSave(
                            ModemSettings(
                                address = trimmedUrl,
                                username = username.trim(),
                                password = password,
                                frequencies = parsedFreqs,
                            ),
                        )
                    }
                }) {
                    Text(stringResource(R.string.settings_save), color = ZitelCyan)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.settings_cancel), color = TextMuted)
            }
        },
    )
}
