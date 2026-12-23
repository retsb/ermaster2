package org.ermaster2.web

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import org.ermaster2.render.DiagramStyle

/** The same calm colour scheme as the desktop app (app/…/Theme.kt): neutral grey surfaces, blue accent. */
val ViewerColors = lightColorScheme(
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

/** The dark scheme, the same as the desktop app's (app/…/Theme.kt). */
val ViewerDarkColors = darkColorScheme(
    primary = Color(0xFF8AB8F2),
    onPrimary = Color(0xFF0A2F5C),
    primaryContainer = Color(0xFF1F4A7E),
    onPrimaryContainer = Color(0xFFD9E7F8),
    inversePrimary = Color(0xFF1565C0),
    secondary = Color(0xFFB4BEC9),
    onSecondary = Color(0xFF242A31),
    secondaryContainer = Color(0xFF2C3F55),
    onSecondaryContainer = Color(0xFFD9E7F8),
    tertiary = Color(0xFF7FD1C4),
    onTertiary = Color(0xFF00382F),
    tertiaryContainer = Color(0xFF1C4F47),
    onTertiaryContainer = Color(0xFFD3EEEA),
    background = Color(0xFF1E2024),
    onBackground = Color(0xFFE1E4E8),
    surface = Color(0xFF1E2024),
    onSurface = Color(0xFFE1E4E8),
    surfaceVariant = Color(0xFF33373D),
    onSurfaceVariant = Color(0xFFB9C0C8),
    surfaceTint = Color(0xFF8AB8F2),
    inverseSurface = Color(0xFFE1E4E8),
    inverseOnSurface = Color(0xFF2E3237),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF5C0E0A),
    errorContainer = Color(0xFF7A1F1A),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF6C747E),
    outlineVariant = Color(0xFF3E434A),
    surfaceBright = Color(0xFF3A3E44),
    surfaceDim = Color(0xFF1E2024),
    surfaceContainerLowest = Color(0xFF17191C),
    surfaceContainerLow = Color(0xFF23262A),
    surfaceContainer = Color(0xFF282B30),
    surfaceContainerHigh = Color(0xFF2E3237),
    surfaceContainerHighest = Color(0xFF353940),
)

/** Key column colors and the drawing area's background per scheme. */
class ViewerExtraColors(val primaryKey: Color, val foreignKey: Color, val canvas: Color)

val LightViewerExtras = ViewerExtraColors(Color(DiagramStyle.Colors.LIGHT.primaryKeyText), Color(DiagramStyle.Colors.LIGHT.foreignKeyText), Color(0xFFF7F8FC))
val DarkViewerExtras = ViewerExtraColors(Color(DiagramStyle.Colors.DARK.primaryKeyText), Color(DiagramStyle.Colors.DARK.foreignKeyText), Color(0xFF1B1D21))

val LocalViewerExtras = staticCompositionLocalOf { LightViewerExtras }

/** Light, dark or like the browser (default); the choice is kept in the browser's local storage. */
enum class ViewerTheme(val key: String) { SYSTEM("system"), LIGHT("light"), DARK("dark") }

/** The theme choice and the browser's preference, both observable by Compose. */
class ViewerAppearance {
    var setting by mutableStateOf(ViewerTheme.entries.firstOrNull { it.key == storedValue("theme") } ?: ViewerTheme.SYSTEM)
        private set
    var browserDark by mutableStateOf(browserPrefersDark())
        private set

    init {
        onBrowserThemeChanged { browserDark = it }
    }

    val dark: Boolean get() = when (setting) {
        ViewerTheme.SYSTEM -> browserDark
        ViewerTheme.LIGHT -> false
        ViewerTheme.DARK -> true
    }

    fun choose(theme: ViewerTheme) {
        setting = theme
        storeValue("theme", theme.key)
    }
}
