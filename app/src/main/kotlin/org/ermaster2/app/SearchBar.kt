package org.ermaster2.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.ermaster2.model.tr

/**
 * Search bar above the canvas (Ctrl+F): finds tables, columns, comments, notes and relationships while typing.
 * Enter/↓ next hit, Shift+Enter/↑ previous hit, Esc closes.
 */
@Composable
internal fun SearchBar(editor: EditorState) {
    val query = editor.searchQuery ?: return
    val state = rememberTextFieldState(query)
    val focus = remember { FocusRequester() }
    LaunchedEffect(editor.searchFocusRequests) { focus.requestFocus() }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { if (it != editor.searchQuery) editor.search(it) }
    }
    val matches = editor.searchMatches
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 12.dp, vertical = 4.dp).testTag("search"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(tr("Suchen:", "Find:"), style = MaterialTheme.typography.bodyMedium)
        BasicTextField(
            state = state,
            modifier = Modifier.width(240.dp).focusRequester(focus).testTag("search-field")
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.Enter, Key.NumPadEnter -> { editor.showMatch(editor.searchIndex + if (e.isShiftPressed) -1 else 1); true }
                        Key.DirectionDown -> { editor.showMatch(editor.searchIndex + 1); true }
                        Key.DirectionUp -> { editor.showMatch(editor.searchIndex - 1); true }
                        Key.Escape -> { editor.closeSearch(); true }
                        else -> false
                    }
                }
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(4.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
                .padding(horizontal = 6.dp, vertical = 4.dp),
            lineLimits = TextFieldLineLimits.SingleLine,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorator = { inner ->
                Box {
                    if (state.text.isEmpty()) {
                        Text(tr("Name, Spalte, Kommentar …", "Name, column, comment …"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
                    }
                    inner()
                }
            },
        )
        val status = when {
            query.isBlank() -> ""
            matches.isEmpty() -> tr("Keine Treffer", "No matches")
            else -> {
                val i = editor.searchIndex.coerceIn(matches.indices)
                tr("${i + 1} von ${matches.size}: ${matches[i].label}", "${i + 1} of ${matches.size}: ${matches[i].label}")
            }
        }
        Text(
            status, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1,
            color = if (query.isNotBlank() && matches.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (matches.size > 1) {
            TinyButton("↑") { editor.showMatch(editor.searchIndex - 1) }
            TinyButton("↓") { editor.showMatch(editor.searchIndex + 1) }
        }
        TinyButton("✕", editor::closeSearch)
    }
}
