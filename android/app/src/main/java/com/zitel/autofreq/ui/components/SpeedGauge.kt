package com.zitel.autofreq.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zitel.autofreq.ui.theme.Outline
import com.zitel.autofreq.ui.theme.TextMuted
import com.zitel.autofreq.ui.theme.ZitelCyan
import com.zitel.autofreq.ui.theme.ZitelCyanBright
import java.util.Locale
import kotlin.math.cbrt

/**
 * Circular speed readout.
 *
 * The needle is placed on a cube-root scale: real links bunch up at the low
 * end of any linear dial, so a linear sweep would leave most readings crowded
 * near zero and make small differences invisible.
 */
@Composable
fun SpeedGauge(
    mbps: Double,
    caption: String,
    modifier: Modifier = Modifier,
    maxMbps: Double = 200.0,
) {
    val fraction = (cbrt(mbps.coerceAtLeast(0.0)) / cbrt(maxMbps)).coerceIn(0.0, 1.0).toFloat()
    val sweep by animateFloatAsState(
        targetValue = fraction,
        animationSpec = tween(durationMillis = 420),
        label = "gaugeSweep",
    )

    Box(modifier = modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
            val stroke = size.minDimension * 0.075f
            val inset = stroke / 2 + size.minDimension * 0.06f
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            val topLeft = Offset(inset, inset)
            val startAngle = 135f
            val fullSweep = 270f

            drawArc(
                color = Outline,
                startAngle = startAngle,
                sweepAngle = fullSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )

            if (sweep > 0f) {
                drawArc(
                    brush = Brush.sweepGradient(
                        0f to ZitelCyan,
                        0.5f to ZitelCyanBright,
                        1f to ZitelCyan,
                    ),
                    startAngle = startAngle,
                    sweepAngle = fullSweep * sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                // Locale.US keeps the readout in Latin digits regardless of
                // the phone's language, since the UI is English throughout.
                text = if (mbps <= 0) "--" else String.format(Locale.US, "%.1f", mbps),
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "Mbps",
                fontSize = 13.sp,
                letterSpacing = 3.sp,
                color = ZitelCyan,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
        }
    }
}
