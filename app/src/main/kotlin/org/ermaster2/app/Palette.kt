package org.ermaster2.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.ermaster2.model.Txt

/** Tool palette modeled on ERMaster, with its own icons ([ToolIcon]).  */
@Composable
fun Palette(editor: EditorState, modifier: Modifier) {
    val groups: List<List<Tool>> = listOf(
        listOf(Tool.SELECT),
        listOf(Tool.TABLE, Tool.VIEW),
        listOf(Tool.RELATIONSHIP, Tool.EXISTING_COLUMNS_RELATIONSHIP, Tool.MANY_TO_MANY, Tool.SELF_RELATIONSHIP),
        listOf(Tool.NOTE, Tool.NOTE_CONNECTION),
        listOf(Tool.CATEGORY),
    )
    Column(modifier.padding(4.dp)) {
        groups.forEachIndexed { i, tools ->
            if (i > 0) HorizontalDivider(Modifier.padding(vertical = 4.dp))
            tools.forEach { tool ->
                val active = editor.tool == tool
                Tooltip(Txt.palette.toolKey(hint = tool.hint, key = tool.keyLabel)) {
                    TextButton(
                        onClick = { editor.tool = tool; editor.focusCanvas() },
                        modifier = Modifier.fillMaxWidth(),
                        // tool names in the text colour; the active tool is highlighted in the accent colour
                        colors = if (active) ButtonDefaults.textButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        else ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ToolIcon(tool)
                            Text(tool.label, Modifier.weight(1f))
                            // the key at the right edge, as in a menu
                            Text(tool.keyLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
