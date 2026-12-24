package org.ermaster2.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.model.Rgb
import org.ermaster2.model.Txt
import javax.swing.JColorChooser

/** Light colors on which black text stays readable. */
internal val SWATCHES = listOf(
    Rgb(0xFF, 0xF1, 0x9E), Rgb(0xFF, 0xCC, 0x99), Rgb(0xFF, 0xB3, 0xB3), Rgb(0xF0, 0xB3, 0xF0),
    Rgb(0xB3, 0xCC, 0xFF), Rgb(0xA6, 0xE3, 0xF0), Rgb(0xB8, 0xE6, 0xB8), Rgb(0xDD, 0xDD, 0xDD),
)

/** Color choice for tables and notes: default, fixed colors, custom color. */
@Composable
internal fun ColorRow(editor: EditorState, ids: Set<String>, current: Rgb?) {
    fun set(c: Rgb?) {
        editor.edit { DiagramEdits.setColor(it, ids, c) }
        editor.focusCanvas()
    }
    Labeled(Txt.colorChooser.color) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Swatch(null, current == null, Txt.common.default) { set(null) }
            SWATCHES.forEach { c -> Swatch(c, current == c, "#%02x%02x%02x".format(c.r, c.g, c.b)) { set(c) } }
            val custom = current != null && current !in SWATCHES
            Swatch(if (custom) current else null, custom, Txt.colorChooser.custom, label = "…") {
                val initial = current?.let { java.awt.Color(it.r, it.g, it.b) } ?: java.awt.Color.WHITE
                JColorChooser.showDialog(null, Txt.colorChooser.chooseColor, initial)?.let { set(Rgb(it.red, it.green, it.blue)) }
                editor.focusCanvas() // also when cancelled
            }
        }
    }
}

@Composable
private fun Swatch(color: Rgb?, selected: Boolean, tag: String, label: String? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(3.dp)
    Box(
        Modifier.size(20.dp)
            .background(color?.let { Color(it.r, it.g, it.b) } ?: MaterialTheme.colorScheme.surface, shape)
            .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else extraColors.swatchBorder, shape)
            .clickable(onClick = onClick)
            .testTag("color-$tag"),
        contentAlignment = Alignment.Center,
    ) {
        when {
            label != null -> Text(label, fontSize = 10.sp)
            color == null -> Text("–", fontSize = 10.sp, color = Color.Gray)
        }
    }
}
