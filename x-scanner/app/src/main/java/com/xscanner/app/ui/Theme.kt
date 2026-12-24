package com.xscanner.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xscanner.app.R

val Crown = Color(0xFFF07A13)

private val Light = lightColorScheme(
    primary = Color(0xFF0869E0), onPrimary = Color.White,
    primaryContainer = Color(0xFFE3EFFF), onPrimaryContainer = Color(0xFF0452B4),
    secondaryContainer = Color(0xFFE3EFFF), onSecondaryContainer = Color(0xFF0452B4),
    background = Color(0xFFF7F9FD), onBackground = Color(0xFF10182B),
    surface = Color(0xFFF7F9FD), onSurface = Color(0xFF10182B),
    surfaceVariant = Color(0xFFEAEFF7), onSurfaceVariant = Color(0xFF5A6478),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFEAEFF7),
    outline = Color(0xFF8A94A8), outlineVariant = Color(0xFFDDE4EF),
    error = Color(0xFFC9302C),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF7DB4FF), onPrimary = Color(0xFF00295C),
    primaryContainer = Color(0xFF123A6E), onPrimaryContainer = Color(0xFFD5E6FF),
    secondaryContainer = Color(0xFF123A6E), onSecondaryContainer = Color(0xFFD5E6FF),
    background = Color(0xFF0D121C), onBackground = Color(0xFFE8ECF5),
    surface = Color(0xFF0D121C), onSurface = Color(0xFFE8ECF5),
    surfaceVariant = Color(0xFF232B3A), onSurfaceVariant = Color(0xFFA5AFC2),
    surfaceContainerLowest = Color(0xFF161D2A), surfaceContainerLow = Color(0xFF161D2A), surfaceContainer = Color(0xFF1A2231),
    surfaceContainerHigh = Color(0xFF1E2737), surfaceContainerHighest = Color(0xFF283245),
    outline = Color(0xFF768198), outlineVariant = Color(0xFF2C3648),
)

private val Jakarta = FontFamily(
    Font(R.font.jakarta_regular, FontWeight.Normal),
    Font(R.font.jakarta_medium, FontWeight.Medium),
    Font(R.font.jakarta_semibold, FontWeight.SemiBold),
    Font(R.font.jakarta_bold, FontWeight.Bold),
)

private fun type(size: Int, line: Int, weight: FontWeight) =
    TextStyle(fontFamily = Jakarta, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

private val Type = Typography(
    headlineSmall = type(24, 30, FontWeight.Bold),
    titleLarge = type(20, 26, FontWeight.Bold),
    titleMedium = type(16, 22, FontWeight.SemiBold),
    titleSmall = type(14, 20, FontWeight.SemiBold),
    bodyLarge = type(16, 24, FontWeight.Normal),
    bodyMedium = type(14, 20, FontWeight.Normal),
    bodySmall = type(12, 17, FontWeight.Normal),
    labelLarge = type(14, 20, FontWeight.SemiBold),
    labelMedium = type(12, 16, FontWeight.Medium),
    labelSmall = type(11, 14, FontWeight.SemiBold),
)

@Composable
fun XTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (isSystemInDarkTheme()) Dark else Light,
    typography = Type,
    shapes = Shapes(small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(28.dp)),
    content = content,
)
