package org.ermaster2.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.ermaster2.edit.AlignEdits.Alignment as Align
import org.ermaster2.model.tr

/** Kinds of the buttons in [AlignSection], each with its own small icon. */
internal enum class AlignAction { LEFT, CENTER, RIGHT, TOP, MIDDLE, BOTTOM, SAME_WIDTH, DISTRIBUTE_H, DISTRIBUTE_V }

/** "Ausrichten" in the panel of a multiple selection (at least two tables or notes). */
@Composable
internal fun AlignSection(editor: EditorState) {
    val count = editor.alignableCount
    if (count < 2) return
    val d = editor.diagram
    val reference = editor.alignReference
    Text(tr("Ausrichten", "Align"), style = MaterialTheme.typography.titleSmall)
    Text(
        reference?.let { id ->
            val name = d.table(id)?.let { tr("Tabelle ${it.name}", "table ${it.name}") }
                ?: tr("Notiz „${d.notes.first { it.id == id }.text.lineSequence().first().take(30)}“", "note “${d.notes.first { it.id == id }.text.lineSequence().first().take(30)}”")
            tr("Bezug: $name (zuletzt angeklickt)", "Reference: $name (clicked last)")
        } ?: tr("Bezug: gesamte Auswahl", "Reference: whole selection"),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("align-reference"),
    )
    Spacer(Modifier.height(4.dp))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            AlignButton(AlignAction.LEFT, tr("Links", "Left"), Modifier.weight(1f)) { editor.align(Align.LEFT) }
            AlignButton(AlignAction.CENTER, tr("Zentriert", "Center"), Modifier.weight(1f)) { editor.align(Align.CENTER) }
            AlignButton(AlignAction.RIGHT, tr("Rechts", "Right"), Modifier.weight(1f)) { editor.align(Align.RIGHT) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            AlignButton(AlignAction.TOP, tr("Oben", "Top"), Modifier.weight(1f)) { editor.align(Align.TOP) }
            AlignButton(AlignAction.MIDDLE, tr("Mittig", "Middle"), Modifier.weight(1f)) { editor.align(Align.MIDDLE) }
            AlignButton(AlignAction.BOTTOM, tr("Unten", "Bottom"), Modifier.weight(1f)) { editor.align(Align.BOTTOM) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            AlignButton(AlignAction.SAME_WIDTH, tr("Gleiche Breite", "Same width"), Modifier.weight(1f)) { editor.sameWidth() }
            AlignButton(AlignAction.DISTRIBUTE_H, tr("Verteilen ↔", "Distribute ↔"), Modifier.weight(1f), enabled = count >= 3) { editor.distribute(horizontal = true) }
            AlignButton(AlignAction.DISTRIBUTE_V, tr("Verteilen ↕", "Distribute ↕"), Modifier.weight(1f), enabled = count >= 3) { editor.distribute(horizontal = false) }
        }
    }
    if (count < 3) {
        Text(
            tr("Verteilen braucht mindestens drei Elemente.", "Distributing needs at least three elements."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun AlignButton(action: AlignAction, label: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    Row(
        modifier
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
            .let { if (enabled) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        AlignIcon(action, color)
        Text(label, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1)
    }
}

/** 16×16 icon: the reference line in the accent color, the boxes as outlined bars. */
@Composable
internal fun AlignIcon(action: AlignAction, color: Color) {
    Canvas(Modifier.size(16.dp)) {
        val u = size.width / 16f
        fun bar(x: Float, y: Float, w: Float, h: Float) = drawRect(color.copy(alpha = 0.55f), Offset(x * u, y * u), Size(w * u, h * u))
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), 1.5f * u)
        when (action) {
            AlignAction.LEFT -> { line(2f, 1f, 2f, 15f); bar(3f, 3f, 10f, 4f); bar(3f, 9f, 6f, 4f) }
            AlignAction.CENTER -> { line(8f, 1f, 8f, 15f); bar(3f, 3f, 10f, 4f); bar(5f, 9f, 6f, 4f) }
            AlignAction.RIGHT -> { line(14f, 1f, 14f, 15f); bar(3f, 3f, 10f, 4f); bar(7f, 9f, 6f, 4f) }
            AlignAction.TOP -> { line(1f, 2f, 15f, 2f); bar(3f, 3f, 4f, 10f); bar(9f, 3f, 4f, 6f) }
            AlignAction.MIDDLE -> { line(1f, 8f, 15f, 8f); bar(3f, 3f, 4f, 10f); bar(9f, 5f, 4f, 6f) }
            AlignAction.BOTTOM -> { line(1f, 14f, 15f, 14f); bar(3f, 3f, 4f, 10f); bar(9f, 7f, 4f, 6f) }
            AlignAction.SAME_WIDTH -> { line(2f, 1f, 2f, 15f); line(14f, 1f, 14f, 15f); bar(3f, 3f, 10f, 4f); bar(3f, 9f, 10f, 4f) }
            AlignAction.DISTRIBUTE_H -> { bar(1f, 4f, 3f, 8f); bar(6.5f, 4f, 3f, 8f); bar(12f, 4f, 3f, 8f); arrows(this, u, color, horizontal = true) }
            AlignAction.DISTRIBUTE_V -> { bar(4f, 1f, 8f, 3f); bar(4f, 6.5f, 8f, 3f); bar(4f, 12f, 8f, 3f); arrows(this, u, color, horizontal = false) }
        }
    }
}

/** Equal gaps: short marks between the bars. */
private fun arrows(scope: DrawScope, u: Float, color: Color, horizontal: Boolean) = with(scope) {
    for (c in listOf(5.25f, 10.75f)) {
        if (horizontal) drawLine(color, Offset(c * u, 6f * u), Offset(c * u, 10f * u), 1.2f * u)
        else drawLine(color, Offset(6f * u, c * u), Offset(10f * u, c * u), 1.2f * u)
    }
}
