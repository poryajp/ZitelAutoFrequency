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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zitel.autofreq.R
import com.zitel.autofreq.UiState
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

@Composable
fun HomeScreen(
    state: UiState,
    onSelectTarget: (TestTarget) -> Unit,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to Color(0xFF071119),
                    0.45f to Ink,
                    1f to Ink,
                ),
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 28.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Header(state)

        SignalCard(signal = state.signal, connected = state.modemConnected)

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "SPEED TEST TARGET",
                color = TextMuted,
                fontSize = 11.sp,
                letterSpacing = 1.4.sp,
                fontWeight = FontWeight.Medium,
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
            Notice(
                "Can't reach the modem at 192.168.0.254. Connect this phone to the modem's Wi-Fi.",
            )
        }

        Notice(
            "Testing switches frequencies, so your connection drops for a few seconds each time. " +
                "Takes about a minute.",
        )
    }
}

@Composable
private fun Header(state: UiState) {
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
        ConnectionPill(connected = state.modemConnected)
    }
    Spacer(Modifier.height(2.dp))
    Text(
        text = "Auto Frequency",
        color = TextPrimary,
        fontSize = 26.sp,
        fontWeight = FontWeight.SemiBold,
    )
    Text(
        text = "Find the fastest band and lock your modem onto it.",
        color = TextMuted,
        fontSize = 13.sp,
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
            text = if (connected) "Modem online" else "Offline",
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
            .clickable(onClick = onClick)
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
            Text(text = target.description, color = TextMuted, fontSize = 12.sp)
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
        Text("START", fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
    }
}

@Composable
private fun Notice(text: String) {
    Text(
        text = text,
        color = TextMuted,
        fontSize = 12.sp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Surface1)
            .padding(14.dp),
    )
}
