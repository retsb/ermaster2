package org.ermaster2.web

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.ermaster2.app.AppTheme
import org.ermaster2.app.EditorState
import org.ermaster2.app.MainLayout
import org.ermaster2.app.PageFonts
import org.ermaster2.app.UiFonts
import org.ermaster2.app.connectClipboard
import org.ermaster2.app.connectShortcuts
import org.ermaster2.app.focusPage
import org.ermaster2.web.resources.Res

/** The editor in the page, only for trying it so far (`?edit`): files, menu and settings come with #226. */
@Composable
fun EditorPage() {
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        PageFonts.ui = UiFonts(Res.readBytes("files/NotoSans-Regular.ttf"), Res.readBytes("files/NotoSans-Bold.ttf"))
        hideLoadingText()
        ready = true
    }
    if (!ready) return
    val editor = remember { EditorState() }
    DisposableEffect(Unit) {
        val clipboard = connectClipboard { editor }
        val shortcuts = connectShortcuts { editor }
        focusPage("viewer")
        onDispose { clipboard(); shortcuts() }
    }
    AppTheme { Surface(Modifier.fillMaxSize()) { MainLayout(editor) {} } }
}
