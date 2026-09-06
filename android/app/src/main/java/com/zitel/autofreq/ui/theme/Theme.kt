package com.zitel.autofreq.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.zitel.autofreq.data.Quality

/** Zitel brand palette, taken from zi-tel.com. */
val ZitelCyan = Color(0xFF00A8E0)
val ZitelCyanBright = Color(0xFF0BB7E0)
val ZitelNavy = Color(0xFF294A73)

val Ink = Color(0xFF000000)
val Surface1 = Color(0xFF0B0F12)
val Surface2 = Color(0xFF141A1F)
val Outline = Color(0xFF1F2933)
val TextPrimary = Color(0xFFF2F5F7)
val TextMuted = Color(0xFF8A9AA6)

val Good = Color(0xFF22C55E)
val Fair = Color(0xFFF59E0B)
val Bad = Color(0xFFEF4444)

fun Quality.color(): Color = when (this) {
    Quality.EXCELLENT -> Good
    Quality.GOOD -> Good
    Quality.FAIR -> Fair
    Quality.POOR -> Bad
    Quality.UNKNOWN -> TextMuted
}

fun Quality.label(): String = when (this) {
    Quality.EXCELLENT -> "Excellent"
    Quality.GOOD -> "Good"
    Quality.FAIR -> "Fair"
    Quality.POOR -> "Poor"
    Quality.UNKNOWN -> "No data"
}

private val Scheme = darkColorScheme(
    primary = ZitelCyan,
    onPrimary = Ink,
    secondary = ZitelNavy,
    background = Ink,
    onBackground = TextPrimary,
    surface = Surface1,
    onSurface = TextPrimary,
    surfaceVariant = Surface2,
    onSurfaceVariant = TextMuted,
    outline = Outline,
    error = Bad,
)

private val ZitelTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Light,
        fontSize = 64.sp,
        letterSpacing = (-2).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 1.2.sp,
    ),
)

@Composable
fun ZitelTheme(content: @Composable () -> Unit) {
    // The app is dark by design; the system setting is read only so the
    // reference is explicit rather than accidental.
    isSystemInDarkTheme()
    MaterialTheme(colorScheme = Scheme, typography = ZitelTypography, content = content)
}
