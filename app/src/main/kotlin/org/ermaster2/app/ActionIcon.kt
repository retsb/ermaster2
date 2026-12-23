package org.ermaster2.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Small actions of a row, drawn on a 16×16 grid as strokes: from x, y to x, y. */
internal enum class RowAction(vararg val strokes: List<Float>) {
    UP(listOf(8f, 13f, 8f, 3f), listOf(8f, 3f, 4f, 7f), listOf(8f, 3f, 12f, 7f)),
    DOWN(listOf(8f, 3f, 8f, 13f), listOf(8f, 13f, 4f, 9f), listOf(8f, 13f, 12f, 9f)),
    REMOVE(listOf(4f, 4f, 12f, 12f), listOf(12f, 4f, 4f, 12f)),
}

/** Icon button of a row; [label] is its tooltip and what a screen reader says. */
@Composable
internal fun ActionIcon(action: RowAction, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Tooltip(label) {
        Canvas(
            modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label }.padding(4.dp).size(14.dp),
        ) {
            scale(size.width / 16f, size.height / 16f, pivot = Offset.Zero) {
                action.strokes.forEach { (x1, y1, x2, y2) -> drawLine(color, Offset(x1, y1), Offset(x2, y2), strokeWidth = 1.6f, cap = StrokeCap.Round) }
            }
        }
    }
}
