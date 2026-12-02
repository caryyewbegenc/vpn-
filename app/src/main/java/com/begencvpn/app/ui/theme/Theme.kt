package com.begencvpn.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object BegencColors {
    val BgPrimary = Color(0xFF080C14)
    val BgElevated = Color(0xFF101724)
    val BgCard = Color(0xFF151F30)
    val BorderSubtle = Color(0xFF233047)

    val CyanAccent = Color(0xFF00E5FF)
    val EmeraldConnected = Color(0xFF10B981)
    val AmberConnecting = Color(0xFFF59E0B)
    val RedError = Color(0xFFEF4444)
    val IndigoAccent = Color(0xFF6366F1)

    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)
}

private val BegencDarkColorScheme = darkColorScheme(
    primary = BegencColors.CyanAccent,
    onPrimary = Color(0xFF001F24),
    secondary = BegencColors.IndigoAccent,
    onSecondary = Color.White,
    tertiary = BegencColors.EmeraldConnected,
    background = BegencColors.BgPrimary,
    onBackground = BegencColors.TextPrimary,
    surface = BegencColors.BgElevated,
    onSurface = BegencColors.TextPrimary,
    surfaceVariant = BegencColors.BgCard,
    onSurfaceVariant = BegencColors.TextSecondary,
    outline = BegencColors.BorderSubtle,
    error = BegencColors.RedError
)

private val BegencTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium
    )
)

@Composable
fun BegencVpnTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BegencDarkColorScheme,
        typography = BegencTypography,
        content = content
    )
}
