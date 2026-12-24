package org.ermaster2.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.Txt
import kotlin.math.roundToInt

/** Below everything: hint or last message on the left, the lasting state (findings, zoom, database) on the right. */
@Composable
internal fun StatusBar(editor: EditorState, onShowWarnings: () -> Unit) {
    val style = MaterialTheme.typography.bodySmall
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(editor.message ?: editor.tool.hint, style = style, modifier = Modifier.weight(1f))
        if (editor.importWarnings.isNotEmpty()) {
            Text(
                if (editor.imported) Txt.appMain.importNotes(importWarningsCount = editor.importWarnings.size)
                else Txt.appMain.notesCount(importWarningsCount = editor.importWarnings.size),
                Modifier.clickable { onShowWarnings(); editor.focusCanvas() }.padding(horizontal = 8.dp, vertical = 3.dp),
                style = style, color = MaterialTheme.colorScheme.primary,
            )
        }
        val errors = editor.errors.size
        FindingCount(editor, isError = true, errors, "status-errors")
        FindingCount(editor, isError = false, editor.issues.size - errors + editor.missingForeignKeyIndexes.size, "status-warnings")
        ZoomMenu(editor)
        Text(
            DialectConfig.of(editor.diagram.database).name, Modifier.padding(horizontal = 8.dp).testTag("status-database"),
            style = style, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Number of errors or warnings, nothing without any; a click opens the list of hints. */
@Composable
private fun FindingCount(editor: EditorState, isError: Boolean, count: Int, tag: String) {
    if (count == 0) return
    Tooltip(Txt.statusBar.showHints) {
        HintText(isError, count.toString(), Modifier.clickable { editor.showHints(); editor.focusCanvas() }.padding(horizontal = 8.dp, vertical = 3.dp).testTag(tag))
    }
}

@Composable
private fun ZoomMenu(editor: EditorState) {
    var open by remember { mutableStateOf(false) }
    fun close() {
        open = false
        editor.focusCanvas()
    }
    Box {
        Text(
            Txt.statusBar.zoom(percent = (editor.zoom * 100).roundToInt()),
            Modifier.clickable { open = true }.padding(horizontal = 8.dp, vertical = 3.dp).testTag("status-zoom"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        DropdownMenu(expanded = open, onDismissRequest = ::close) {
            @Composable
            fun entry(label: String, command: ViewCommand) = DropdownMenuItem(text = { Text(label) }, onClick = { close(); editor.view(command) })
            entry(Txt.appMain.zoomIn, ViewCommand.ZOOM_IN)
            entry(Txt.appMain.zoomOut, ViewCommand.ZOOM_OUT)
            entry(Txt.appMain.actualSize100, ViewCommand.ACTUAL_SIZE)
            entry(Txt.common.showEverything, ViewCommand.FIT_ALL)
        }
    }
}

/**
 * Ctrl++ and Ctrl+- of the whole window. Not shortcuts of the menu: an entry has only one, but the plus is on
 * different keys (German and US layout, number pad).
 */
internal fun zoomByKey(editor: EditorState, e: KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown || !(e.isCtrlPressed || e.isMetaPressed) || e.isAltPressed) return false
    when {
        // Shift+";" is "+" on a Japanese keyboard
        e.key == Key.Semicolon && e.isShiftPressed -> editor.view(ViewCommand.ZOOM_IN)
        e.key in listOf(Key.Plus, Key.Equals, Key.NumPadAdd) -> editor.view(ViewCommand.ZOOM_IN)
        e.key in listOf(Key.Minus, Key.NumPadSubtract) -> editor.view(ViewCommand.ZOOM_OUT)
        else -> return false
    }
    return true
}

/** Shows [text] while the mouse rests on [content]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Tooltip(text: String, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(4.dp)
    TooltipArea(
        tooltip = {
            Box(
                Modifier.widthIn(max = 320.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, shape)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape).padding(horizontal = 8.dp, vertical = 4.dp),
            ) { Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface) }
        },
        content = content,
    )
}
