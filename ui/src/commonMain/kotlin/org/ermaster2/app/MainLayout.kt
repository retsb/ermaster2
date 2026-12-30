package org.ermaster2.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.ermaster2.model.Txt

/** Width of the comparison with an older version, with its line. */
private const val COMPARE_WIDTH = 330f
private const val MIN_COMPARE_WIDTH = 200f

@Composable
fun MainLayout(editor: EditorState, initialWidths: PanelWidths = PanelWidths(), onWidths: (PanelWidths) -> Unit = {}, onShowScript: () -> Unit = {}, onEndComparison: () -> Unit = { editor.comparison = null }, onShowWarnings: () -> Unit) {
    var widths by remember { mutableStateOf(initialWidths) }
    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.weight(1f)) {
            val comparison = editor.comparison
            // in a narrow window the canvas keeps some room
            val compareWidth = if (comparison == null) 0f else (maxWidth.value - PanelWidths.NARROWEST).coerceIn(MIN_COMPARE_WIDTH, COMPARE_WIDTH)
            val total = maxWidth.value - compareWidth
            val fitted = widths.fitted(total)
            fun resize(palette: Dp = 0.dp, properties: Dp = 0.dp) {
                val now = widths.fitted(total)
                val next = PanelWidths(now.palette + palette.value, now.properties + properties.value).fitted(total)
                // the other one keeps the width it has with more room
                widths = PanelWidths(if (palette == 0.dp) widths.palette else next.palette, if (properties == 0.dp) widths.properties else next.properties)
            }
            Row(Modifier.fillMaxSize()) {
                if (!editor.readOnly) Palette(editor, Modifier.width(fitted.palette.dp).fillMaxHeight())
                if (!editor.readOnly) Splitter("splitter-palette", { resize(palette = it) }, { widths = widths.copy(palette = PanelWidths.PALETTE); onWidths(widths) }) { onWidths(widths) }
                if (comparison != null) {
                    ComparePanel(editor, comparison, Modifier.width((compareWidth - 1).dp).fillMaxHeight(), onShowScript, onEndComparison)
                    VerticalDivider()
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    ExternalChangeBar(editor)
                    SearchBar(editor)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        DiagramCanvas(editor, Modifier.fillMaxSize())
                        if (editor.readOnly && !editor.opened) {
                            Text(
                                Txt.webMain.openFileDropHere, Modifier.align(Alignment.Center),
                                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    HorizontalDivider()
                    CategoryTabs(editor)
                }
                val panel = editor.readOnly || !editor.propertiesInDialogs
                if (panel) Splitter("splitter-properties", { resize(properties = -it) }, { widths = widths.copy(properties = PanelWidths.PROPERTIES); onWidths(widths) }) { onWidths(widths) }
                if (panel) {
                    val place = Modifier.width(fitted.properties.dp).fillMaxHeight()
                    if (editor.readOnly) DetailsPanel(editor, place) else PropertiesPanel(editor, place)
                }
            }
        }
        HorizontalDivider()
        StatusBar(editor, onShowWarnings)
    }
    ExistingColumnsDialog(editor)
}

/** Bar above the canvas after the open file was changed outside or an AI changed the model: summary, problems, keep or discard. */
@Composable
fun ExternalChangeBar(editor: EditorState) {
    val change = editor.externalChange ?: return
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer).padding(horizontal = 12.dp, vertical = 4.dp).testTag("external-change"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (change.fromAi) Txt.common.changeAi(summary = change.diff.summary)
                else Txt.common.fileChangedOutside(summary = change.diff.summary),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            if (change.problems.isNotEmpty()) {
                HintText(isError = false, Txt.appMain.repairedFound(problems = change.problems.joinToString("; ") { it.message }), maxLines = 2)
            }
        }
        TextButton(onClick = { editor.keepExternalChange(); editor.focusCanvas() }) { Text(Txt.appMain.keep) }
        TextButton(onClick = { editor.discardExternalChange(); editor.focusCanvas() }) { Text(Txt.appMain.discard) }
    }
}
