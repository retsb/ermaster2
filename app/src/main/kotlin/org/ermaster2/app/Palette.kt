package org.ermaster2.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Tool palette modeled on ERMaster. Tools not implemented yet are greyed out. */
@Composable
fun Palette(editor: EditorState, modifier: Modifier) {
    val groups: List<List<Pair<String, Tool?>>> = listOf(
        listOf("Auswahl" to Tool.SELECT),
        listOf("Tabelle" to Tool.TABLE, "View" to Tool.VIEW),
        listOf(
            "1:N-Beziehung" to Tool.RELATIONSHIP, "Beziehung über Spalten" to Tool.EXISTING_COLUMNS_RELATIONSHIP,
            "N:M-Beziehung" to Tool.MANY_TO_MANY, "Selbstbeziehung" to Tool.SELF_RELATIONSHIP,
        ),
        listOf("Notiz" to Tool.NOTE, "Notiz verbinden" to Tool.NOTE_CONNECTION),
        listOf("Kategorie" to Tool.CATEGORY),
    )
    Column(modifier.padding(4.dp)) {
        groups.forEachIndexed { i, tools ->
            if (i > 0) HorizontalDivider(Modifier.padding(vertical = 4.dp))
            tools.forEach { (label, tool) ->
                val active = tool != null && editor.tool == tool
                TextButton(
                    onClick = { if (tool != null) editor.tool = tool },
                    enabled = tool != null,
                    modifier = Modifier.fillMaxWidth(),
                    colors = if (active) ButtonDefaults.textButtonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                    else ButtonDefaults.textButtonColors(),
                ) { Text(label, Modifier.fillMaxWidth()) }
            }
        }
    }
}
