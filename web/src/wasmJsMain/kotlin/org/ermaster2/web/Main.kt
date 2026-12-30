package org.ermaster2.web

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import androidx.compose.ui.window.ComposeViewportConfiguration
import org.ermaster2.dialects.Dialects
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import org.ermaster2.model.Txt
import org.ermaster2.render.DiagramRenderer
import org.ermaster2.render.DiagramStyle
import org.ermaster2.render.ImageExport
import org.ermaster2.web.resources.Res
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr
import kotlin.coroutines.cancellation.CancellationException

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    Texts.language = Language.of(browserLanguage())
    if (queryParameter("edit") != null) {
        ComposeViewport("viewer", ownFontsOnly) { EditorPage() }
        return
    }
    val state = ViewerState()
    val appearance = ViewerAppearance()
    onFileDropped { name, text -> state.open(name, text) }
    // ?file=<address> opens a file right away, e.g. one published next to the viewer
    queryParameter("file")?.let { url ->
        fetchText(
            url,
            onText = { state.open(url.substringBefore('?').substringBefore('#').substringAfterLast('/'), it) },
            onError = { state.message = Txt.webMain.cannotLoad(url = url, message = it) },
        )
    }
    ComposeViewport("viewer", ownFontsOnly) { ViewerApp(state, appearance) }
}

/** Compose would load fonts for characters the bundled ones lack from Google's servers; the page asks no other server on its own. */
@OptIn(ExperimentalComposeUiApi::class)
private val ownFontsOnly: ComposeViewportConfiguration.() -> Unit = { fontFallbackUrl = null }

/**
 * The browser has no system fonts: text in the UI and in the diagram uses the bundled Noto Sans; Japanese text uses
 * the bundled Noto Sans JP (a subset, still several MB), which is loaded only for the Japanese UI or a model with
 * Japanese text.
 */
private data class Fonts(val regular: ByteArray, val bold: ByteArray, val japanese: ByteArray? = null)

@Composable
fun ViewerApp(state: ViewerState, appearance: ViewerAppearance = ViewerAppearance()) {
    var fonts by remember { mutableStateOf<Fonts?>(null) }
    LaunchedEffect(Unit) {
        fonts = Fonts(Res.readBytes("files/NotoSans-Regular.ttf"), Res.readBytes("files/NotoSans-Bold.ttf"))
        hideLoadingText()
    }
    val needsJapanese = remember(state.diagram) { Texts.language == Language.JAPANESE || hasJapanese(state.diagram.toString()) }
    val fontFamilyResolver = LocalFontFamilyResolver.current
    LaunchedEffect(fonts != null, needsJapanese) {
        val current = fonts ?: return@LaunchedEffect
        if (!needsJapanese || current.japanese != null) return@LaunchedEffect
        // without the font (e.g. a failed download) the viewer goes on; Japanese characters then show as boxes
        val japanese = try {
            Res.readBytes("files/NotoSansJP-Regular.ttf")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@LaunchedEffect
        }
        // a preloaded font is the UI's fallback for characters that Noto Sans lacks
        fontFamilyResolver.preload(FontFamily(Font("NotoSansJP-Regular", japanese, FontWeight.Normal)))
        fonts = current.copy(japanese = japanese)
    }
    val loaded = fonts ?: return
    val family = remember(loaded.regular) {
        FontFamily(Font("NotoSans-Regular", loaded.regular, FontWeight.Normal), Font("NotoSans-Bold", loaded.bold, FontWeight.Bold))
    }
    // the light renderer draws the PNG download; the screen follows the theme
    val exportRenderer = remember(loaded) {
        // the browser has no system fonts: the typefaces are made from the bundled font data
        DiagramRenderer(
            DiagramStyle(
                typeface = FontMgr.default.makeFromData(Data.makeFromBytes(loaded.regular)),
                boldTypeface = FontMgr.default.makeFromData(Data.makeFromBytes(loaded.bold)),
                fallbackTypefaces = listOfNotNull(loaded.japanese?.let { FontMgr.default.makeFromData(Data.makeFromBytes(it)) }),
                systemFallback = false,
            ),
        )
    }
    val dark = appearance.dark
    val renderer = remember(exportRenderer, dark) {
        if (dark) DiagramRenderer(exportRenderer.style, DiagramStyle.Colors.DARK) else exportRenderer
    }
    CompositionLocalProvider(LocalViewerExtras provides if (dark) DarkViewerExtras else LightViewerExtras) {
        MaterialTheme(colorScheme = if (dark) ViewerDarkColors else ViewerColors, typography = remember(family) { typography(family) }) {
            // texts shown before the Japanese font came keep their boxes unless they are made anew
            key(loaded.japanese != null) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize()) {
                        Toolbar(state, exportRenderer, appearance)
                        HorizontalDivider()
                        Row(Modifier.weight(1f)) {
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                ViewerCanvas(state, renderer, Modifier.fillMaxSize())
                                if (state.fileName == null) {
                                    Text(
                                        Txt.webMain.openFileDropHere,
                                        Modifier.align(Alignment.Center),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            VerticalDivider()
                            DetailsPanel(state, Modifier.width(340.dp).fillMaxHeight())
                        }
                        if (state.diagram.categories.isNotEmpty()) {
                            HorizontalDivider()
                            CategoryTabs(state)
                        }
                        HorizontalDivider()
                        Text(
                            state.message.orEmpty(),
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp).testTag("status"),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Toolbar(state: ViewerState, renderer: DiagramRenderer, appearance: ViewerAppearance) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Button(onClick = { chooseFile { name, text -> state.open(name, text) } }) { Text(Txt.webMain.open) }
        Spacer(Modifier.width(8.dp))
        Text(
            state.fileName ?: Txt.webMain.ermaster2Viewer,
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
        )
        val open = state.fileName != null
        TextButton(onClick = state::fitAll, enabled = open) { Text(Txt.common.showEverything) }
        TextButton(onClick = state::actualSize, enabled = open) { Text(Txt.webMain.actualSize) }
        TextButton(
            enabled = open,
            onClick = { downloadBytes("${state.baseName}.png", ImageExport.png(state.shown, scale = 2f, renderer = renderer), "image/png") },
        ) { Text(Txt.webMain.imagePng) }
        TextButton(
            enabled = open,
            onClick = { downloadText("${state.baseName}.sql", Dialects.of(state.diagram.database).generate(state.diagram)) },
        ) { Text("SQL (${Dialects.of(state.diagram.database).config.name})") }
        AppearanceMenu(appearance)
    }
}

/** Light, dark or like the browser. */
@Composable
private fun AppearanceMenu(appearance: ViewerAppearance) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, Modifier.testTag("appearance")) { Text(Txt.common.appearance) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            val browser = if (appearance.browserDark) Txt.common.darkNow else Txt.common.lightNow
            listOf(
                ViewerTheme.SYSTEM to Txt.webMain.likeBrowser(browser = browser),
                ViewerTheme.LIGHT to Txt.common.lightTheme,
                ViewerTheme.DARK to Txt.common.darkTheme,
            ).forEach { (theme, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    leadingIcon = { RadioButton(appearance.setting == theme, onClick = null) },
                    onClick = { appearance.choose(theme); open = false },
                    modifier = Modifier.testTag("appearance-${theme.key}"),
                )
            }
        }
    }
}

/** Tabs: "Alle" and one per category, as in the app. */
@Composable
private fun CategoryTabs(state: ViewerState) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Tab(Txt.common.all, null, state.activeCategoryId == null) { state.showCategory(null) }
        state.diagram.categories.forEach { c ->
            Tab("${c.name} (${c.nodeIds.size})", c.color?.let { Color(it.r, it.g, it.b) }, state.activeCategoryId == c.id) { state.showCategory(c.id) }
        }
    }
}

@Composable
private fun Tab(label: String, color: Color?, active: Boolean, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Column(Modifier.clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (color != null) {
                Box(Modifier.size(9.dp).background(color, CircleShape))
                Spacer(Modifier.width(5.dp))
            }
            Text(label, style = MaterialTheme.typography.bodyMedium, color = if (active) accent else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(3.dp))
        Box(Modifier.height(2.dp).fillMaxWidth().background(if (active) accent else Color.Transparent))
    }
}

/** Material typography with the bundled font in every style. */
private fun typography(family: FontFamily): Typography {
    val t = Typography()
    fun TextStyle.f() = copy(fontFamily = family)
    return Typography(
        displayLarge = t.displayLarge.f(), displayMedium = t.displayMedium.f(), displaySmall = t.displaySmall.f(),
        headlineLarge = t.headlineLarge.f(), headlineMedium = t.headlineMedium.f(), headlineSmall = t.headlineSmall.f(),
        titleLarge = t.titleLarge.f(), titleMedium = t.titleMedium.f(), titleSmall = t.titleSmall.f(),
        bodyLarge = t.bodyLarge.f(), bodyMedium = t.bodyMedium.f(), bodySmall = t.bodySmall.f(),
        labelLarge = t.labelLarge.f(), labelMedium = t.labelMedium.f(), labelSmall = t.labelSmall.f(),
    )
}

/** Whether [text] has kana, kanji or full-width forms, which Noto Sans lacks. */
internal fun hasJapanese(text: String): Boolean =
    text.any { it.code in 0x3000..0x9FFF || it.code in 0xF900..0xFAFF || it.code in 0xFF00..0xFFEF }
