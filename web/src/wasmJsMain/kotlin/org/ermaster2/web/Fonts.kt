package org.ermaster2.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import kotlinx.coroutines.delay
import org.ermaster2.app.EditorState
import org.ermaster2.app.PageFonts
import org.ermaster2.app.ViewCommand
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import org.ermaster2.web.resources.Res
import kotlin.coroutines.cancellation.CancellationException

/** Loads Noto Sans (and the few symbols it lacks), which the user interface and the diagram use, since the browser has no fonts for them; `false` until it is there. */
@Composable
fun baseFontsLoaded(): Boolean {
    var loaded by remember { mutableStateOf(false) }
    val resolver = LocalFontFamilyResolver.current
    LaunchedEffect(Unit) {
        val symbols = Res.readBytes("files/NotoSansSymbols-Subset.ttf")
        resolver.preload(FontFamily(Font("NotoSansSymbols-Subset", symbols, FontWeight.Normal)))
        PageFonts.start(Res.readBytes("files/NotoSans-Regular.ttf"), Res.readBytes("files/NotoSans-Bold.ttf"), symbols)
        loaded = true
    }
    return loaded
}

/**
 * Loads Noto Sans JP (a subset, still several MB) once Japanese text comes up: the Japanese user interface, a model with
 * Japanese text, or typing some. [shown] are further texts of the page, such as the name of the file.
 */
@Composable
fun JapaneseFontOnDemand(editor: EditorState, shown: String) {
    var needed by remember { mutableStateOf(Texts.language == Language.JAPANESE) }
    if (!needed && Texts.language == Language.JAPANESE) needed = true // chosen in the menu
    val resolver = LocalFontFamilyResolver.current
    val current by rememberUpdatedState(editor)
    if (!needed) {
        LaunchedEffect(shown) { if (hasJapanese(shown)) needed = true }
        LaunchedEffect(editor) { if (hasJapanese(editor.diagram.toString())) needed = true }
        // an older version may have names the model no longer has
        val older = editor.comparison
        LaunchedEffect(older) { if (older != null && hasJapanese(older.title + older.diagram)) needed = true }
        // what comes in without typing, such as a paste; a large model is long, so not while somebody types
        val diagram = editor.diagram
        val query = editor.searchQuery.orEmpty()
        LaunchedEffect(diagram, query) {
            delay(SCAN_DELAY)
            if (hasJapanese(query) || hasJapanese(diagram.toString())) needed = true
        }
        DisposableEffect(Unit) {
            val end = onTextTyped { if (hasJapanese(it)) needed = true }
            onDispose(end)
        }
    }
    if (needed) {
        LaunchedEffect(Unit) {
            // without the font (e.g. a failed download) the page goes on; Japanese characters then show as boxes
            val japanese = try {
                Res.readBytes("files/NotoSansJP-Regular.ttf")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@LaunchedEffect
            }
            // a preloaded font is the user interface's fallback for characters that Noto Sans lacks
            resolver.preload(FontFamily(Font("NotoSansJP-Regular", japanese, FontWeight.Normal)))
            PageFonts.addFallback(japanese)
            // boxes have other widths; once somebody works on the model the view stays where it is
            if (!current.history.canUndo && current.searchQuery == null) current.view(ViewCommand.FIT_ALL)
        }
    }
}

private const val SCAN_DELAY = 1000L

/** Whether [text] has kana, kanji or full-width forms, which Noto Sans lacks. */
private fun hasJapanese(text: String): Boolean =
    text.any { it.code in 0x3000..0x9FFF || it.code in 0xF900..0xFAFF || it.code in 0xFF00..0xFFEF }
