package org.ermaster2.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import org.ermaster2.model.Language
import org.ermaster2.model.LanguageStore
import org.ermaster2.model.Texts
import org.ermaster2.render.BundledFonts
import org.ermaster2.render.DiagramStyle
import java.util.concurrent.TimeUnit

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

/** The dark counterpart: neutral dark grey surfaces, light grey text, a lighter blue as the accent. */
val AppDarkColors = darkColorScheme(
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

/** Material typography in the shipped Noto Sans, the font of the diagram; the system's fonts for characters it lacks. */
internal val AppTypography: Typography by lazy {
    val family = FontFamily(
        Font("NotoSans-Regular", BundledFonts.regular, FontWeight.Normal),
        Font("NotoSans-Bold", BundledFonts.bold, FontWeight.Bold),
    )
    fun TextStyle.f() = copy(fontFamily = family)
    val t = Typography()
    Typography(
        displayLarge = t.displayLarge.f(), displayMedium = t.displayMedium.f(), displaySmall = t.displaySmall.f(),
        headlineLarge = t.headlineLarge.f(), headlineMedium = t.headlineMedium.f(), headlineSmall = t.headlineSmall.f(),
        titleLarge = t.titleLarge.f(), titleMedium = t.titleMedium.f(), titleSmall = t.titleSmall.f(),
        bodyLarge = t.bodyLarge.f(), bodyMedium = t.bodyMedium.f(), bodySmall = t.bodySmall.f(),
        labelLarge = t.labelLarge.f(), labelMedium = t.labelMedium.f(), labelSmall = t.labelSmall.f(),
    )
}

/** Colors outside the Material scheme: key columns, warnings, SQL highlighting, tool icons and the diagram. */
@Immutable
data class ExtraColors(
    /** Key columns, as in the diagram; gold and teal, since red means an error. */
    val primaryKey: Color,
    val foreignKey: Color,
    /** Only for warnings; errors have the scheme's `error`. */
    val warning: Color,
    /** Text in an empty field: weaker than a value, but readable. */
    val placeholder: Color,
    /** Background of the drawing area. */
    val canvas: Color,
    val sqlKeyword: Color,
    val sqlString: Color,
    val sqlComment: Color,
    val sqlIdentifier: Color,
    val sqlNumber: Color,
    val sqlFunction: Color,
    /** Outlines in the tool icons. */
    val iconInk: Color,
    /** Body of tables and the select arrow in the tool icons. */
    val iconFill: Color,
    val iconRowLine: Color,
    val iconNoteFill: Color,
    /** Neutral border of the color swatches. */
    val swatchBorder: Color,
    val diagram: DiagramStyle.Colors,
)

val LightExtraColors = ExtraColors(
    primaryKey = Color(DiagramStyle.Colors.LIGHT.primaryKeyText),
    foreignKey = Color(DiagramStyle.Colors.LIGHT.foreignKeyText),
    warning = Color(0xFFA64B00),
    placeholder = Color(0xFF6B737B),
    canvas = Color(0xFFF7F8FC),
    sqlKeyword = Color(0xFF1A4FA0),
    sqlString = Color(0xFF2E7D32),
    sqlComment = Color(0xFF6B7075),
    sqlIdentifier = Color(0xFF6A1B9A),
    sqlNumber = Color(0xFFA33B00),
    sqlFunction = Color(0xFF00657A),
    iconInk = Color(0xFF3C4150),
    iconFill = Color.White,
    iconRowLine = Color(0xFFB8BED0),
    iconNoteFill = Color(0xFFFFFBE6),
    swatchBorder = Color(0xFF9E9E9E),
    diagram = DiagramStyle.Colors.LIGHT,
)

val DarkExtraColors = ExtraColors(
    primaryKey = Color(DiagramStyle.Colors.DARK.primaryKeyText),
    foreignKey = Color(DiagramStyle.Colors.DARK.foreignKeyText),
    warning = Color(0xFFFFA04D),
    placeholder = Color(0xFF8E969F),
    canvas = Color(0xFF1B1D21),
    sqlKeyword = Color(0xFF8AB8F2),
    sqlString = Color(0xFF9CD69F),
    sqlComment = Color(0xFF8D949C),
    sqlIdentifier = Color(0xFFD3A6F0),
    sqlNumber = Color(0xFFF2B07C),
    sqlFunction = Color(0xFF79D0DE),
    iconInk = Color(0xFFC9CED6),
    iconFill = Color(0xFF2A2D33),
    iconRowLine = Color(0xFF5E6573),
    iconNoteFill = Color(0xFF5A5230),
    swatchBorder = Color(0xFF7A828C),
    diagram = DiagramStyle.Colors.DARK,
)

val LocalExtraColors = staticCompositionLocalOf { LightExtraColors }

/** The extra colors of the current theme. */
val extraColors: ExtraColors @Composable get() = LocalExtraColors.current

/** The user's choice of light or dark; [SYSTEM] follows the operating system. */
enum class ThemeSetting(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark"),
}

/** Whether the windows are drawn dark: one state for the main window and every dialog window. */
object Appearance {
    var dark by mutableStateOf(false)
}

/**
 * Wraps every window's content. [dark] defaults to the app-wide [Appearance]; the main window sets it from the
 * setting, dialog windows simply follow.
 */
@Composable
fun AppTheme(dark: Boolean = Appearance.dark, content: @Composable () -> Unit) {
    ObservableLanguage.install()
    CompositionLocalProvider(LocalExtraColors provides if (dark) DarkExtraColors else LightExtraColors) {
        MaterialTheme(colorScheme = if (dark) AppDarkColors else AppColors, typography = AppTypography) {
            // no drag handles at marked text: Compose shows those meant for touch until the mouse has been over a field,
            // so also where a new name is marked for typing over it
            val selection = TextSelectionColors(handleColor = Color.Transparent, backgroundColor = LocalTextSelectionColors.current.backgroundColor)
            CompositionLocalProvider(LocalTextSelectionColors provides selection, content = content)
        }
    }
}

/**
 * The UI language as Compose state: composables that read `Txt` recompose when it changes, and keep their state
 * (expanded rows, open menus). Installed by [AppTheme], so it is in place before any text is read.
 */
internal object ObservableLanguage : LanguageStore {
    private val state = mutableStateOf(Language.GERMAN)
    override var language: Language
        get() = state.value
        set(value) {
            state.value = value
        }

    fun install() {
        if (Texts.store !== this) Texts.store = this
    }
}

/**
 * Whether the operating system prefers a dark appearance. On Linux Compose does not know it: the desktop portal
 * (`org.freedesktop.appearance color-scheme`, 1 = dark) answers for GNOME, KDE, Cinnamon and others; without it the
 * GNOME setting `color-scheme`. Windows and macOS: Compose's own answer.
 */
@Composable
fun systemPrefersDark(): Boolean {
    val composeAnswer = isSystemInDarkTheme()
    return if (System.getProperty("os.name").orEmpty().lowercase().startsWith("linux")) linuxPrefersDark ?: composeAnswer else composeAnswer
}

private val linuxPrefersDark: Boolean? by lazy {
    command(
        "gdbus", "call", "--session", "--dest", "org.freedesktop.portal.Desktop", "--object-path", "/org/freedesktop/portal/desktop",
        "--method", "org.freedesktop.portal.Settings.ReadOne", "org.freedesktop.appearance", "color-scheme",
    )?.let { Regex("""uint32 (\d)""").find(it)?.groupValues?.get(1) }?.let { if (it == "0") null else it == "1" }
        ?: command("gsettings", "get", "org.gnome.desktop.interface", "color-scheme")?.let { if ("dark" in it) true else null }
}

/** Output of a short command, `null` if it is missing, fails or takes too long. */
private fun command(vararg args: String): String? = runCatching {
    val process = ProcessBuilder(*args).redirectErrorStream(true).start()
    if (!process.waitFor(2, TimeUnit.SECONDS)) {
        process.destroy()
        return null
    }
    process.inputStream.bufferedReader().readText().takeIf { process.exitValue() == 0 }
}.getOrNull()
