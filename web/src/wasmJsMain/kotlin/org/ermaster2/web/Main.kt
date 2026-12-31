@file:OptIn(ExperimentalWasmJsInterop::class)

package org.ermaster2.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.window.ComposeViewport
import androidx.compose.ui.window.ComposeViewportConfiguration
import kotlinx.coroutines.MainScope
import org.ermaster2.app.EditorPage
import org.ermaster2.app.PageDocument
import org.ermaster2.app.PageState
import org.ermaster2.app.PasteTarget
import org.ermaster2.app.ProjectLinks
import org.ermaster2.app.connectClipboard
import org.ermaster2.app.connectPasteTarget
import org.ermaster2.app.connectShortcuts
import org.ermaster2.app.focusPage
import org.ermaster2.model.Database
import org.ermaster2.model.Texts
import org.ermaster2.model.Txt

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    keepSelectionInText()
    val page = PageState(BrowserHost(), MainScope())
    Texts.language = page.settings.language.resolve(page.host.language)
    if (!hasWebGl2()) {
        // Compose would only write an English line at the top, while the page seems to go on loading
        showLanguage(Texts.language.code)
        showInsteadOfPage(Txt.webMain.needsWebGl2, Txt.webMain.useDesktopApp, "${ProjectLinks.PROJECT}/releases/latest")
        return
    }
    onFileDropped(
        { handle, name, text, time -> page.open(PageDocument(PageFile(name, handle, time), text)) },
        onError = { page.openFailed(Txt.appMain.fileCouldNotOpened(message = it)) },
    )
    onMouseMoved { x, y -> page.menus.mouseAt(Offset((x * pixelRatio()).toFloat(), (y * pixelRatio()).toFloat())) }
    // for SQL of either kind; without it the database is recognized or asked for
    val database = queryParameter("database")?.let(Database::ofId)
    // ?sql opens what the website's text field left in the browser; SQL is never part of an address. Without any, the dialog to paste it
    if (queryParameter("sql") != null) handedOverSql()?.let { page.openSql(it, database) } ?: page.pasteSql()
    // ?file=<address> opens a file right away, e.g. one published next to the page
    else queryParameter("file")?.let { url ->
        fetchText(
            url,
            onText = {
                val file = PageFile(fileNameOf(url).ifBlank { Txt.editorState.untitled })
                page.openLinked(PageDocument(file, it), database)
            },
            onError = { page.openFailed(Txt.webMain.cannotLoad(url = url, message = it)) },
        )
    }
    ComposeViewport("viewer", ownFontsOnly) { Page(page) }
}

/** Compose would load fonts for characters the bundled ones lack from Google's servers; the page asks no other server on its own. */
@OptIn(ExperimentalComposeUiApi::class)
private val ownFontsOnly: ComposeViewportConfiguration.() -> Unit = { fontFallbackUrl = null }

/** The editor, once its fonts are there. */
@Composable
private fun Page(page: PageState) {
    if (!baseFontsLoaded()) return
    DisposableEffect(Unit) {
        hideLoadingText()
        val clipboard = connectClipboard { page.editor }
        val pasteTarget = connectPasteTarget()
        val shortcuts = connectShortcuts({ page.editor }, page::shortcut)
        focusPage("viewer")
        onDispose { clipboard(); pasteTarget(); shortcuts() }
    }
    JapaneseFontOnDemand(page.editor, page.editor.name + page.question?.text.orEmpty() + PasteTarget.shown)
    val title = (if (page.editor.losesWork) "* " else "") + page.editor.name + " – ERMaster2"
    LaunchedEffect(title) { showTitle(title) }
    EditorPage(page, pageVersion(), browserName())
    val language = Texts.language.code
    LaunchedEffect(language) { showLanguage(language) }
}
