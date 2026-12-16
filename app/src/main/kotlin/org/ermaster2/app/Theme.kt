package org.ermaster2.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Calm light scheme: neutral grey surfaces without a tint, dark grey text and blue as the only accent, matching the
 * selection colour of the diagram (instead of the violet Material default).
 */
val AppColors = lightColorScheme(
    primary = Color(0xFF1565C0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9E7F8),
    onPrimaryContainer = Color(0xFF0D3C78),
    inversePrimary = Color(0xFF9CC3F5),
    secondary = Color(0xFF4F5B67),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE9F8),
    onSecondaryContainer = Color(0xFF0D3C78),
    tertiary = Color(0xFF00796B),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD3EEEA),
    onTertiaryContainer = Color(0xFF00382F),
    background = Color(0xFFFAFAFB),
    onBackground = Color(0xFF1F2328),
    surface = Color(0xFFFAFAFB),
    onSurface = Color(0xFF1F2328),
    surfaceVariant = Color(0xFFE9ECF0),
    onSurfaceVariant = Color(0xFF4A5159),
    surfaceTint = Color(0xFF1565C0),
    inverseSurface = Color(0xFF2E3237),
    inverseOnSurface = Color(0xFFF1F3F5),
    outline = Color(0xFFADB4BC),
    outlineVariant = Color(0xFFDADEE3),
    surfaceBright = Color(0xFFFAFAFB),
    surfaceDim = Color(0xFFDCDFE3),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF5F6F8),
    surfaceContainer = Color(0xFFF0F2F4),
    surfaceContainerHigh = Color(0xFFEAECEF),
    surfaceContainerHighest = Color(0xFFE4E7EA),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = AppColors, content = content)
